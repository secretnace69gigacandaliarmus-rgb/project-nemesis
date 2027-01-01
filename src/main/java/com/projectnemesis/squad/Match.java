package com.projectnemesis.squad;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.hunt.Spots;
import com.projectnemesis.rival.Physique;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * A game with rules, points, a clock and a winner. As long as it runs it tells those who take part what to do. Afterwards
 * their old orders count again, nothing has to be restored.
 */
public final class Match {
    private static final int COUNTDOWN = 20 * 5;
    /** So long the dead ones wait. If it is about treasures a little longer, otherwise nobody would ever get past the guards. */
    private static final int COMES_BACK_AFTER = 20 * 6;
    private static final int BACK_TO_TREASURE_AFTER = 20 * 11;
    private static final int LAST_WORDS = 20 * 6;
    /** Players this close take part in a survival game. */
    private static final double NEARBY = 64.0;

    public enum Mode {
        /** Team against team. */
        TEAMS,
        /** Everybody for himself. */
        EVERYONE,
        /** One team watches over a treasure, the others want it. If every team has a treasure, all of them do both. */
        TREASURE,
        /** Who stays alive longest? */
        SURVIVAL,
        /** One of them becomes a giant, and all the others fight against him together. */
        BOSS;

        public String key() {
            return "match.projectnemesis." + this.name().toLowerCase(Locale.ROOT);
        }

        public static Mode byName(String name) {
            for (Mode mode : values()) {
                if (mode.name().equalsIgnoreCase(name)) {
                    return mode;
                }
            }
            return TEAMS;
        }
    }

    /**
     * How a game is played.
     *
     * @param minutes  0 for no limit
     * @param goal     points that decide the game, 0 for "until the time is over or nobody else is left". For a boss it is the
     *                 number of victims after which he has won
     * @param comeBack the dead ones return after a moment, but never the boss
     * @param who      for survival: who has to survive. For a boss: who it is, one of these if there are several
     * @param danger   for survival: a kind of mob that comes in waves, {@link Waves#MONSTERS} for a mixture, empty if the world
     *                 (or another mod) is dangerous enough
     * @param players  for survival and against a boss: whether real players nearby take part
     */
    public record Rules(Mode mode, int minutes, int goal, boolean comeBack, Group who, String danger, boolean players) {
        public static final Rules DEFAULT = usual(Mode.TEAMS, 10);

        /** How this game is played if nobody has changed anything. */
        public static Rules usual(Mode mode, int minutes) {
            int goal = switch (mode) {
                case TEAMS, EVERYONE -> 10;
                case TREASURE -> 3;
                case SURVIVAL, BOSS -> 0;
            };
            return new Rules(mode, minutes, goal, mode != Mode.SURVIVAL && mode != Mode.BOSS, Group.ALL, "", mode == Mode.BOSS);
        }

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("Mode", this.mode.name());
            tag.putInt("Minutes", this.minutes);
            tag.putInt("Goal", this.goal);
            tag.putBoolean("ComeBack", this.comeBack);
            tag.putString("Who", this.who.write());
            tag.putString("Danger", this.danger);
            tag.putBoolean("Players", this.players);
            return tag;
        }

        public static Rules load(CompoundTag tag) {
            return new Rules(Mode.byName(tag.getString("Mode")), Math.max(0, Math.min(600, tag.getInt("Minutes"))), Math.max(0, Math.min(1000, tag.getInt("Goal"))),
                    tag.getBoolean("ComeBack"), Group.read(tag.getString("Who")), tag.getString("Danger"), tag.getBoolean("Players"));
        }
    }

    /** Somebody who takes part: a Nemesis or a real player. */
    private static final class Fighter {
        private final UUID id;
        private final Component name;
        /** 0 in games without teams. */
        private final int squad;
        private final boolean real;
        private int points;
        private int deaths;
        /** Dead and not coming back, together with the time at which that happened. */
        private boolean out;
        private int survived;
        @Nullable
        private GlobalPos start;
        private Order order = Order.of(Duty.REST);

        private Fighter(UUID id, Component name, int squad, boolean real) {
            this.id = id;
            this.name = name;
            this.squad = squad;
            this.real = real;
        }
    }

    private final MinecraftServer server;
    private final Squads squads;
    private final Rules rules;
    private final Map<UUID, Fighter> fighters = new LinkedHashMap<>();
    /** Points of whole teams. */
    private final Map<Integer, Integer> points = new LinkedHashMap<>();
    private final ServerBossEvent bar;
    @Nullable
    private final Waves waves;
    /** The one everybody else fights against, if there is one. */
    @Nullable
    private Fighter boss;
    private int age;
    /** Counts down once the game is decided. */
    private int ending = -1;

    private Match(Squads squads, Rules rules) {
        this.server = squads.server();
        this.squads = squads;
        this.rules = rules;
        this.bar = new ServerBossEvent(Component.translatable(rules.mode().key()), BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.PROGRESS);
        this.waves = rules.mode() == Mode.SURVIVAL && !rules.danger().isEmpty() ? new Waves(rules.danger()) : null;
    }

    public Rules rules() {
        return this.rules;
    }

    // ------------------------------------------------------------------ Getting started

    /**
     * Prepares a game and starts it.
     *
     * @return null if it runs, otherwise the reason why it does not
     */
    @Nullable
    public static Component start(Squads squads, Rules rules, @Nullable ServerPlayer by) {
        Rivals rivals = squads.rivals();
        List<Rival> present = rivals.all().stream().filter(rival -> rival.state() != Rival.State.DISMISSED).toList();
        if (present.isEmpty()) {
            return Component.translatable("message.projectnemesis.nobody");
        }
        if (rules.mode() == Mode.SURVIVAL && !rules.danger().isEmpty() && !Waves.exists(rules.danger())) {
            return Component.translatable("message.projectnemesis.match.no_such_mob", rules.danger());
        }
        if (rules.mode() == Mode.TREASURE && squads.treasures().all().isEmpty()) {
            return Component.translatable("message.projectnemesis.match.no_treasure");
        }
        Match match = new Match(squads, rules);
        if (rules.mode() == Mode.TEAMS || rules.mode() == Mode.TREASURE) {
            if (match.teamsWithMembers(present).size() < 2) {
                if (present.size() < 2) {
                    return Component.translatable("message.projectnemesis.match.too_few");
                }
                squads.split(2);
            }
        }
        match.gather(present, by);
        long needed = rules.mode() == Mode.SURVIVAL ? 1 : 2;
        if (match.fighters.size() < needed) {
            return Component.translatable("message.projectnemesis.match.too_few");
        }
        if (rules.mode() == Mode.BOSS) {
            match.chooseBoss(present);
        }
        squads.start(match);
        return null;
    }

    private void chooseBoss(List<Rival> present) {
        List<Rival> candidates = present.stream().filter(this.rules.who()::contains).toList();
        List<Rival> from = candidates.isEmpty() ? present : candidates;
        this.boss = this.fighters.get(from.get(this.server.overworld().getRandom().nextInt(from.size())).id());
    }

    /**
     * As strong as all the others together, more or less. Whoever has been given a special body before keeps it, so everybody can
     * make a boss of his own.
     */
    private Physique bossBody(Rival rival) {
        Physique own = rival.ownPhysique();
        if (!own.isNormal()) {
            return own;
        }
        int others = this.fighters.size() - 1;
        return new Physique(Math.min(Physique.MOST_HEALTH, 30.0F + 55.0F * others), Math.min(3.0F, 1.5F + 0.25F * others), 1.05F, Math.min(2.5F, 1.1F + 0.15F * others), false);
    }

    private List<Squad> teamsWithMembers(List<Rival> present) {
        return this.squads.all().stream().filter(squad -> !squad.players().isEmpty() && squad.players().keySet().stream()
                .anyMatch(id -> this.server.getPlayerList().getPlayer(id) != null) || present.stream().anyMatch(rival -> rival.squad() == squad.id())).toList();
    }

    private void gather(List<Rival> present, @Nullable ServerPlayer by) {
        boolean teams = this.rules.mode() == Mode.TEAMS || this.rules.mode() == Mode.TREASURE;
        for (Rival rival : present) {
            // Against a boss everybody is needed
            if (teams ? rival.squad() != 0 : this.rules.mode() != Mode.SURVIVAL || this.rules.who().contains(rival)) {
                this.fighters.put(rival.id(), new Fighter(rival.id(), Rivals.displayName(rival), teams ? rival.squad() : 0, false));
            }
        }
        for (ServerPlayer player : this.server.getPlayerList().getPlayers()) {
            if (player instanceof NemesisPlayer) {
                continue;
            }
            Squad squad = this.squads.ofPlayer(player.getUUID());
            boolean plays = teams ? squad != null : this.rules.players() && !player.isCreative() && !player.isSpectator()
                    && (by == null || player.level() == by.level() && player.distanceTo(by) < NEARBY);
            if (plays) {
                this.fighters.put(player.getUUID(), new Fighter(player.getUUID(), player.getName(), teams ? squad.id() : 0, true));
            }
        }
        for (Fighter fighter : this.fighters.values()) {
            if (fighter.squad != 0) {
                this.points.putIfAbsent(fighter.squad, 0);
            }
        }
    }

    /** Everybody healthy, with fresh gear and at his place. */
    void begin() {
        Map<Integer, List<BlockPos>> starts = new HashMap<>();
        Rival giant = this.boss == null ? null : this.squads.rivals().byId(this.boss.id);
        if (giant != null) {
            this.squads.rivals().transform(giant, this.bossBody(giant));
            this.bar.setColor(BossEvent.BossBarColor.RED);
            this.bar.setOverlay(BossEvent.BossBarOverlay.NOTCHED_10);
        }
        for (NemesisPlayer body : this.squads.rivals().bodies()) {
            Fighter fighter = this.fighters.get(body.rival().id());
            if (fighter == null || body.isDeadOrDying()) {
                continue;
            }
            Squad squad = this.byFighter(fighter);
            body.nemesisBrain().forgetFights();
            body.setHealth(body.getMaxHealth());
            body.removeAllEffects();
            body.clearFire();
            body.getFoodData().setFoodLevel(20);
            body.getFoodData().setSaturation(5.0F);
            this.squads.rivals().equip(body);
            ServerLevel level = squad == null || squad.base() == null ? null : this.server.getLevel(squad.base().dimension());
            if (level != null) {
                level.getChunkAt(squad.base().pos());
                // Next to each other, not all in one block, and nobody in a wall or outside of the house
                List<BlockPos> spots = starts.computeIfAbsent(squad.id(), id -> Spots.ring(level, squad.base().pos(), 0.0, 4.5, 12));
                Vec3 place = spots.isEmpty() ? Vec3.atBottomCenterOf(squad.base().pos()) : Spots.footing(level, spots.get(this.indexOf(fighter) % spots.size()));
                body.teleportTo(level, place.x, place.y, place.z, body.getYRot(), 0.0F);
            }
            fighter.start = GlobalPos.of(body.level().dimension(), Hunter.cell(body));
        }
        this.assign();
        for (ServerPlayer player : this.server.getPlayerList().getPlayers()) {
            Fighter fighter = this.fighters.get(player.getUUID());
            if (fighter != null && fighter.start == null) {
                fighter.start = GlobalPos.of(player.level().dimension(), Hunter.cell(player));
            }
            this.show(player);
        }
        this.announce(Component.translatable(this.rules.mode().key()).withStyle(ChatFormatting.GOLD), Component.translatable(this.rules.mode().key() + ".goal"), SoundEvents.NOTE_BLOCK_PLING.value());
    }

    private int indexOf(Fighter fighter) {
        int index = 0;
        for (Fighter other : this.fighters.values()) {
            if (other == fighter) {
                return index;
            }
            index += other.squad == fighter.squad && !other.real ? 1 : 0;
        }
        return index;
    }

    @Nullable
    private Squad byFighter(Fighter fighter) {
        return fighter.squad == 0 ? null : this.squads.byId(fighter.squad);
    }

    /** The bar at the top of the screen. */
    void show(ServerPlayer player) {
        if (!(player instanceof NemesisPlayer)) {
            this.bar.addPlayer(player);
        }
    }

    // ------------------------------------------------------------------ Who does what

    /** Before the countdown is over nobody moves. */
    public boolean started() {
        return this.age >= COUNTDOWN;
    }

    public boolean everybodyForHimself() {
        return this.rules.mode() == Mode.EVERYONE;
    }

    /** In this game it does not matter who is in which team. */
    public boolean ignoresTeams() {
        return this.rules.mode() == Mode.EVERYONE || this.rules.mode() == Mode.BOSS;
    }

    /**
     * Who belongs together in a game without the usual teams.
     *
     * @return null if this game says nothing about these two
     */
    @Nullable
    Boolean together(UUID a, UUID b) {
        if (this.rules.mode() == Mode.EVERYONE) {
            return false;
        }
        if (this.boss == null || !this.fighters.containsKey(a) || !this.fighters.containsKey(b)) {
            return null;
        }
        return this.boss.id.equals(a) == this.boss.id.equals(b);
    }

    /** The one all the others fight against, null in every other game. */
    @Nullable
    public UUID boss() {
        return this.boss == null ? null : this.boss.id;
    }

    /** Whether somebody still has a chance, so it makes sense to fight against him. */
    public boolean plays(UUID id) {
        Fighter fighter = this.fighters.get(id);
        return fighter != null && !fighter.out;
    }

    /** @return null for everybody who does not take part */
    @Nullable
    Order orderOf(Rival rival) {
        Fighter fighter = this.fighters.get(rival.id());
        return fighter == null ? null : fighter.order;
    }

    /** Where somebody was when the game began, null if he does not take part. */
    @Nullable
    GlobalPos startOf(UUID id) {
        Fighter fighter = this.fighters.get(id);
        return fighter == null ? null : fighter.start;
    }

    private void assign() {
        for (Fighter fighter : this.fighters.values()) {
            fighter.order = !this.started() || this.ending >= 0 ? Order.of(Duty.REST).at(fighter.start) : switch (this.rules.mode()) {
                case TEAMS, EVERYONE, BOSS -> Order.of(Duty.BATTLE);
                case SURVIVAL -> Order.of(Duty.SURVIVE);
                case TREASURE -> this.treasureOrder(fighter);
            };
        }
    }

    /** Teams that have something to lose and something to win do both. Who does what at the moment is up to their {@link Captain}. */
    private Order treasureOrder(Fighter fighter) {
        List<Treasure> all = this.squads.treasures().all();
        boolean ours = all.stream().anyMatch(treasure -> treasure.squad() == fighter.squad || this.watchesOver(fighter.squad, treasure));
        boolean theirs = all.stream().anyMatch(treasure -> treasure.squad() != fighter.squad && !this.watchesOver(fighter.squad, treasure));
        return Order.of(all.isEmpty() ? Duty.BATTLE : ours && theirs ? Duty.TREASURES : ours ? Duty.PROTECT : Duty.STEAL);
    }

    /** If the treasure belongs to nobody, the first team watches over it. */
    private int guards() {
        return this.squads.treasures().all().stream().anyMatch(treasure -> treasure.squad() != 0) ? -1 : this.points.keySet().stream().findFirst().orElse(-1);
    }

    /** Whether this team watches over a treasure during the game, no matter what its orders are otherwise. */
    boolean watchesOver(int squad, Treasure treasure) {
        return this.rules.mode() == Mode.TREASURE && treasure.squad() == 0 && this.guards() == squad;
    }

    // ------------------------------------------------------------------ Points

    /** @return false if this has nothing to do with the game */
    boolean stole(LivingEntity thief) {
        Fighter fighter = this.fighters.get(thief.getUUID());
        if (fighter == null || this.rules.mode() != Mode.TREASURE) {
            return false;
        }
        if (this.ending < 0) {
            this.score(fighter);
        }
        return true;
    }

    private void score(Fighter fighter) {
        fighter.points++;
        if (fighter.squad != 0) {
            this.points.merge(fighter.squad, 1, Integer::sum);
        }
        if (this.boss != null && fighter != this.boss) {
            return;
        }
        int reached = fighter.squad != 0 ? this.points.get(fighter.squad) : fighter.points;
        if (this.rules.goal() > 0 && reached >= this.rules.goal()) {
            this.finish();
        }
    }

    void died(LivingEntity victim, @Nullable Entity killer) {
        if (this.waves != null) {
            this.waves.died(victim);
        }
        Fighter fighter = this.fighters.get(victim.getUUID());
        if (fighter == null || !this.started() || this.ending >= 0) {
            return;
        }
        fighter.deaths++;
        if (!this.rules.comeBack() || this.rules.mode() == Mode.SURVIVAL || fighter == this.boss) {
            fighter.out = true;
            fighter.survived = this.age - COUNTDOWN;
            if (this.rules.mode() == Mode.SURVIVAL) {
                this.tell(Component.translatable("message.projectnemesis.match.out", fighter.name, clock(fighter.survived)).withStyle(ChatFormatting.RED));
            }
        }
        Fighter winner = killer == null ? null : this.fighters.get(killer.getUUID());
        boolean fight = this.rules.mode() == Mode.TEAMS || this.ignoresTeams();
        if (fight && winner != null && winner != fighter && (winner.squad == 0 || winner.squad != fighter.squad)) {
            this.score(winner);
        }
        this.lookForWinner();
    }

    /** Is there still somebody left to fight against? */
    private void lookForWinner() {
        if (this.ending >= 0) {
            return;
        }
        List<Fighter> left = this.fighters.values().stream().filter(fighter -> !fighter.out).toList();
        if (left.isEmpty() || this.boss != null && (this.boss.out || left.size() == 1)) {
            this.finish();
        } else if (this.rules.mode() != Mode.SURVIVAL && this.boss == null) {
            int squad = left.get(0).squad;
            if (this.everybodyForHimself() ? left.size() == 1 : left.stream().allMatch(fighter -> fighter.squad == squad)) {
                this.finish();
            }
        }
    }

    // ------------------------------------------------------------------ Coming back

    public boolean takesPart(Rival rival) {
        return this.fighters.containsKey(rival.id());
    }

    /** Whether a dead one may return now. */
    public boolean mayReturn(Rival rival, long gone) {
        Fighter fighter = this.fighters.get(rival.id());
        return fighter == null || !fighter.out && gone >= (this.rules.mode() == Mode.TREASURE ? BACK_TO_TREASURE_AFTER : COMES_BACK_AFTER);
    }

    /** Where he comes back: at the base of his team, or where he has started. */
    @Nullable
    public GlobalPos returnPlace(Rival rival) {
        Fighter fighter = this.fighters.get(rival.id());
        if (fighter == null) {
            return null;
        }
        Squad squad = this.byFighter(fighter);
        return squad != null && squad.base() != null ? squad.base() : fighter.start;
    }

    // ------------------------------------------------------------------ Every tick

    void tick() {
        this.age++;
        if (this.age % 10 == 0 || this.age == COUNTDOWN || this.ending == LAST_WORDS) {
            this.assign();
        }
        if (this.ending >= 0) {
            this.ending--;
            return;
        }
        if (this.age < COUNTDOWN) {
            if (this.age % 20 == 0) {
                int left = (COUNTDOWN - this.age) / 20;
                this.announce(Component.literal(Integer.toString(left)).withStyle(ChatFormatting.YELLOW), Component.empty(), SoundEvents.NOTE_BLOCK_HAT.value());
            }
            return;
        }
        if (this.age == COUNTDOWN) {
            this.announce(Component.translatable("message.projectnemesis.match.go").withStyle(ChatFormatting.GREEN), Component.empty(), SoundEvents.NOTE_BLOCK_BELL.value());
        }
        if (this.age % 10 == 0) {
            this.showBar();
        }
        if (this.waves != null) {
            this.waves.tick(this.survivors());
        }
        int limit = this.rules.minutes() * 1200;
        if (limit > 0 && this.age - COUNTDOWN >= limit) {
            this.finish();
        }
        if (this.age % 40 == 0) {
            // Somebody may have left the game or been sent away
            for (Fighter fighter : this.fighters.values()) {
                boolean gone = fighter.real ? this.server.getPlayerList().getPlayer(fighter.id) == null
                        : this.squads.rivals().byId(fighter.id) == null || this.squads.rivals().byId(fighter.id).state() == Rival.State.DISMISSED;
                if (gone && !fighter.out) {
                    fighter.out = true;
                    fighter.survived = this.age - COUNTDOWN;
                }
            }
            this.lookForWinner();
        }
    }

    /** The points of all teams in one line, for the log. */
    public String pointsText() {
        return this.points.values().toString();
    }

    private List<LivingEntity> survivors() {
        List<LivingEntity> alive = new ArrayList<>();
        for (Fighter fighter : this.fighters.values()) {
            ServerPlayer player = fighter.out ? null : this.server.getPlayerList().getPlayer(fighter.id);
            if (player != null && player.isAlive()) {
                alive.add(player);
            }
        }
        return alive;
    }

    private void showBar() {
        int played = this.age - COUNTDOWN;
        int limit = this.rules.minutes() * 1200;
        MutableComponent text = Component.translatable(this.rules.mode().key()).append("  ").append(clock(limit > 0 ? Math.max(0, limit - played) : played));
        if (this.rules.mode() == Mode.SURVIVAL) {
            text.append("  ").append(Component.translatable("message.projectnemesis.match.alive", this.survivors().size(), this.fighters.size()));
            if (this.waves != null) {
                text.append("  ").append(Component.translatable("message.projectnemesis.match.wave", this.waves.number()));
            }
        } else if (this.boss != null) {
            this.showBoss(text);
            return;
        } else if (this.everybodyForHimself()) {
            Fighter best = this.fighters.values().stream().max(Comparator.comparingInt(fighter -> fighter.points)).orElse(null);
            if (best != null && best.points > 0) {
                text.append("  ").append(best.name).append(" " + best.points);
            }
        } else {
            this.points.forEach((id, points) -> {
                Squad squad = this.squads.byId(id);
                if (squad != null) {
                    text.append("  ").append(Component.literal("\u25CF " + points).withStyle(squad.color()));
                }
            });
        }
        this.bar.setName(text);
        this.bar.setProgress(limit > 0 ? Math.max(0.0F, 1.0F - played / (float) limit) : 1.0F);
    }

    /** His health instead of the time, like that of every other boss. */
    private void showBoss(MutableComponent text) {
        NemesisPlayer body = this.server.getPlayerList().getPlayer(this.boss.id) instanceof NemesisPlayer nemesis ? nemesis : null;
        float health = body == null || body.isDeadOrDying() ? 0.0F : body.getHealth();
        float most = body == null ? 1.0F : Math.max(1.0F, body.getMaxHealth());
        long left = this.fighters.values().stream().filter(fighter -> fighter != this.boss && !fighter.out).count();
        text.append("  ").append(this.boss.name).append(" " + Math.round(health) + "/" + Math.round(most)).append("  ")
                .append(Component.translatable("message.projectnemesis.match.against_him", left));
        this.bar.setName(text);
        this.bar.setProgress(Math.max(0.0F, Math.min(1.0F, health / most)));
    }

    static String clock(int ticks) {
        return String.format(Locale.ROOT, "%d:%02d", ticks / 1200, ticks / 20 % 60);
    }

    // ------------------------------------------------------------------ The end

    private void finish() {
        this.ending = LAST_WORDS;
        int played = Math.max(0, this.age - COUNTDOWN);
        Component winner;
        List<Component> ranking = new ArrayList<>();
        if (this.rules.mode() == Mode.SURVIVAL) {
            this.fighters.values().stream().filter(fighter -> !fighter.out).forEach(fighter -> fighter.survived = played);
            List<Fighter> best = this.fighters.values().stream().sorted(Comparator.comparingInt((Fighter fighter) -> -fighter.survived)).toList();
            best.forEach(fighter -> ranking.add(Component.translatable("message.projectnemesis.match.survived", fighter.name, clock(fighter.survived))));
            long alive = best.stream().filter(fighter -> !fighter.out).count();
            winner = alive == 1 || alive == 0 && best.size() > 1 ? Component.translatable("message.projectnemesis.match.winner", best.get(0).name)
                    : alive == 0 ? Component.translatable("message.projectnemesis.match.nobody_left") : Component.translatable("message.projectnemesis.match.survivors", alive);
        } else if (this.boss != null) {
            List<Fighter> others = this.fighters.values().stream().filter(fighter -> fighter != this.boss).toList();
            ranking.add(Component.translatable("message.projectnemesis.match.victims", this.boss.name, this.boss.points));
            others.stream().filter(fighter -> !fighter.out).forEach(fighter -> ranking.add(Component.translatable("message.projectnemesis.match.still_there", fighter.name)));
            winner = Component.translatable(this.boss.out ? "message.projectnemesis.match.boss_down" : "message.projectnemesis.match.boss_won", this.boss.name);
        } else if (this.everybodyForHimself()) {
            List<Fighter> best = this.fighters.values().stream().sorted(Comparator.comparingInt((Fighter fighter) -> fighter.out ? 1 : 0)
                    .thenComparingInt(fighter -> -fighter.points)).toList();
            if (this.rules.comeBack() || this.rules.goal() > 0) {
                best = best.stream().sorted(Comparator.comparingInt((Fighter fighter) -> -fighter.points)).toList();
            }
            best.forEach(fighter -> ranking.add(Component.translatable("message.projectnemesis.match.points", fighter.name, fighter.points, fighter.deaths)));
            winner = Component.translatable("message.projectnemesis.match.winner", best.get(0).name);
        } else {
            winner = this.teamResult(ranking);
        }
        this.announce(winner.copy().withStyle(ChatFormatting.GOLD), Component.translatable("message.projectnemesis.match.over"), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE);
        this.tell(Component.translatable("message.projectnemesis.match.result", Component.translatable(this.rules.mode().key()), winner).withStyle(ChatFormatting.GOLD));
        ranking.stream().limit(10).forEach(this::tell);
    }

    private Component teamResult(List<Component> ranking) {
        List<Squad> standing = this.points.keySet().stream().map(this.squads::byId).filter(Objects::nonNull)
                .sorted(Comparator.comparingInt((Squad squad) -> -this.points.get(squad.id()))).toList();
        standing.forEach(squad -> ranking.add(Component.translatable("message.projectnemesis.match.points", squad.displayName(), this.points.get(squad.id()),
                this.fighters.values().stream().filter(fighter -> fighter.squad == squad.id()).mapToInt(fighter -> fighter.deaths).sum())));
        List<Integer> left = this.fighters.values().stream().filter(fighter -> !fighter.out).map(fighter -> fighter.squad).distinct().toList();
        Squad winner = null;
        if (!this.rules.comeBack() && left.size() == 1) {
            winner = this.squads.byId(left.get(0));
        } else if (this.rules.mode() == Mode.TREASURE && this.guards() >= 0 && (this.rules.goal() <= 0 || standing.stream()
                .noneMatch(squad -> this.points.get(squad.id()) >= this.rules.goal())) && standing.stream().allMatch(squad -> this.points.get(squad.id()) == 0)) {
            // Nobody has got the treasure
            winner = this.squads.byId(this.guards());
        } else if (standing.size() > 1 && this.points.get(standing.get(0).id()) > this.points.get(standing.get(1).id())) {
            winner = standing.get(0);
        }
        return winner == null ? Component.translatable("message.projectnemesis.match.draw") : Component.translatable("message.projectnemesis.match.winner", winner.displayName());
    }

    boolean over() {
        return this.ending == 0;
    }

    /** Takes everything away that only belonged to the game. */
    void close() {
        this.bar.removeAllPlayers();
        Rival giant = this.boss == null ? null : this.squads.rivals().byId(this.boss.id);
        if (giant != null) {
            this.squads.rivals().transform(giant, null);
        }
        if (this.waves != null) {
            this.waves.close();
        }
        if (this.rules.mode() == Mode.TREASURE) {
            this.squads.treasures().all().forEach(this.squads.treasures()::bringHome);
        }
        this.squads.rivals().comeBackSoon(this.fighters.keySet());
    }

    public static boolean cameWithAGame(Entity entity) {
        return Waves.isFromAWave(entity);
    }

    /**
     * Somebody is there again because his land was loaded.
     *
     * @return false for a monster of a game that is over. It has no business here anymore.
     */
    static boolean mayBeThere(@Nullable Match match, Entity entity) {
        if (!cameWithAGame(entity)) {
            return true;
        }
        if (match == null || match.waves == null) {
            return false;
        }
        match.waves.comesBack((Mob) entity);
        return true;
    }

    private void tell(Component text) {
        this.server.getPlayerList().broadcastSystemMessage(text, false);
    }

    private void announce(Component title, Component subtitle, SoundEvent sound) {
        for (ServerPlayer player : this.bar.getPlayers()) {
            player.connection.send(new ClientboundSetTitlesAnimationPacket(3, 40, 10));
            player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
            player.connection.send(new ClientboundSetTitleTextPacket(title));
            player.playNotifySound(sound, SoundSource.MASTER, 1.0F, 1.0F);
        }
    }
}
