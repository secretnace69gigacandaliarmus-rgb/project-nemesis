package com.projectnemesis.squad;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.kit.GearKit;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.ChatFormatting;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * Teams and orders of all Nemesis in a world: who belongs together, who does what, and who is switched off. Belongs to
 * {@link Rivals} and is saved with it.
 */
public final class Squads {
    private static final int SYNC_TICKS = 40;
    /** After this time without a trace of it, the target of an attack counts as gone. */
    private static final int LOST_TICKS = 20 * 60;

    private final MinecraftServer server;
    private final Rivals rivals;
    private final List<Squad> squads = new ArrayList<>();
    private final Treasures treasures;
    private final Captain captain;
    /** For everybody without a team and without an order of his own. */
    private Order standing = Order.HUNT;
    private GearChoice gear = GearChoice.OWN;
    /** Everybody is switched off, also those who come later. */
    private boolean paused;
    private int nextId = 1;
    @Nullable
    private Match match;
    private boolean boardChanged = true;
    @Nullable
    private UUID searched;
    private int lostFor;

    public Squads(MinecraftServer server, Rivals rivals) {
        this.server = server;
        this.rivals = rivals;
        this.treasures = new Treasures(server, this);
        this.captain = new Captain(this);
    }

    public static Squads get(MinecraftServer server) {
        return Rivals.get(server).squads();
    }

    public MinecraftServer server() {
        return this.server;
    }

    public Rivals rivals() {
        return this.rivals;
    }

    public Treasures treasures() {
        return this.treasures;
    }

    /** Hands out the work in games and orders that are about treasures. */
    public Captain captain() {
        return this.captain;
    }

    public void changed() {
        this.boardChanged = true;
        this.rivals.setDirty();
    }

    // ------------------------------------------------------------------ Teams

    public List<Squad> all() {
        return Collections.unmodifiableList(this.squads);
    }

    @Nullable
    public Squad byId(int id) {
        for (Squad squad : this.squads) {
            if (squad.id() == id) {
                return squad;
            }
        }
        return null;
    }

    @Nullable
    public Squad byName(String name) {
        return this.squads.stream().filter(squad -> squad.plainName().getString().equalsIgnoreCase(name) || squad.ownName().equalsIgnoreCase(name)
                || squad.color().getName().equalsIgnoreCase(name)).findFirst().orElse(null);
    }

    @Nullable
    public Squad of(Rival rival) {
        return rival.squad() == 0 ? null : this.byId(rival.squad());
    }

    @Nullable
    public Squad ofPlayer(UUID player) {
        for (Squad squad : this.squads) {
            if (squad.players().containsKey(player)) {
                return squad;
            }
        }
        return null;
    }

    @Nullable
    public Squad ofAnyone(Entity entity) {
        return entity instanceof NemesisPlayer nemesis ? this.of(nemesis.rival()) : entity instanceof ServerPlayer player ? this.ofPlayer(player.getUUID()) : null;
    }

    /** @return null if every color is taken already */
    @Nullable
    public Squad create() {
        Set<ChatFormatting> taken = new HashSet<>();
        this.squads.forEach(squad -> taken.add(squad.color()));
        for (ChatFormatting color : Squad.COLORS) {
            if (!taken.contains(color)) {
                Squad squad = new Squad(this.nextId++, color, this.standing);
                squad.gear(this.gear);
                this.squads.add(squad);
                this.changed();
                return squad;
            }
        }
        return null;
    }

    public void remove(Squad squad) {
        for (UUID player : List.copyOf(squad.players().keySet())) {
            this.leave(player);
        }
        for (Rival rival : this.rivals.all()) {
            if (rival.squad() == squad.id()) {
                rival.join(0);
            }
        }
        this.squads.remove(squad);
        this.changed();
    }

    public void rename(Squad squad, String name) {
        squad.rename(name);
        this.changed();
    }

    /** Two teams never have the same color, so the other one gets the old color. */
    public void paint(Squad squad, ChatFormatting color) {
        for (Squad other : this.squads) {
            if (other != squad && other.color() == color) {
                other.paint(squad.color());
            }
        }
        squad.paint(color);
        this.changed();
    }

    public void join(Rival rival, @Nullable Squad squad) {
        rival.join(squad == null ? 0 : squad.id());
        // Whoever joins a team does what the team does
        rival.order(null);
        this.changed();
    }

    public void join(ServerPlayer player, @Nullable Squad squad) {
        this.leave(player.getUUID());
        if (squad != null) {
            PlayerTeam before = this.server.getScoreboard().getPlayersTeam(player.getScoreboardName());
            if (before != null && !isOurs(before)) {
                squad.former().put(player.getUUID(), before.getName());
            }
            squad.players().put(player.getUUID(), player.getGameProfile().getName());
        }
        this.changed();
    }

    public void leave(UUID player) {
        Squad squad = this.ofPlayer(player);
        if (squad == null) {
            return;
        }
        String name = squad.players().remove(player);
        String former = squad.former().remove(player);
        Scoreboard board = this.server.getScoreboard();
        PlayerTeam ours = board.getPlayersTeam(name);
        if (ours != null && isOurs(ours)) {
            board.removePlayerFromTeam(name);
        }
        PlayerTeam team = former == null ? null : board.getPlayerTeam(former);
        if (team != null) {
            board.addPlayerToTeam(name, team);
        }
        this.changed();
    }

    public void base(Squad squad, @Nullable GlobalPos base) {
        squad.base(base);
        this.changed();
    }

    /** Deals everybody who is in the game out into so many teams of about the same size. */
    public List<Squad> split(int teams) {
        List<Rival> players = new ArrayList<>(this.rivals.all().stream().filter(rival -> rival.state() != Rival.State.DISMISSED).toList());
        while (this.squads.size() < teams && this.create() != null) {
            continue;
        }
        List<Squad> chosen = this.squads.subList(0, Math.min(teams, this.squads.size())).stream().toList();
        for (int i = 0; i < players.size(); i++) {
            this.join(players.get(i), chosen.get(i % chosen.size()));
        }
        return chosen;
    }

    // ------------------------------------------------------------------ Orders

    public Order standing() {
        return this.standing;
    }

    /** What somebody has to do right now. While a game is running, the game decides. */
    public Order orderOf(Rival rival) {
        if (this.match != null) {
            Order order = this.match.orderOf(rival);
            if (order != null) {
                return order;
            }
        }
        if (rival.order() != null) {
            return rival.order();
        }
        Squad squad = this.of(rival);
        return squad == null ? this.standing : squad.order();
    }

    /** Gives an order to everybody, to a team or to a single one. */
    public void command(Group group, Order order) {
        switch (group.kind()) {
            case ALL -> {
                this.standing = order.after(this.standing);
                this.squads.forEach(squad -> squad.order(order.after(squad.order())));
                this.rivals.all().forEach(rival -> rival.order(null));
            }
            case SQUAD -> {
                Squad squad = this.byId(group.squad());
                if (squad != null) {
                    squad.order(order.after(squad.order()));
                    this.rivals.all().stream().filter(group::contains).forEach(rival -> rival.order(null));
                }
            }
            case ONE -> this.rivals.all().stream().filter(group::contains).forEach(rival -> rival.order(order.after(this.orderOf(rival))));
        }
        this.changed();
    }

    /** The target of an attack is dead or gone, so everybody goes on with what he did before. */
    private void finished(UUID target, @Nullable Component name) {
        boolean anyone = false;
        if (this.standing.duty() == Duty.ATTACK && this.standing.isAbout(target)) {
            this.standing = this.standing.next();
            anyone = !this.rivals.all().isEmpty();
        }
        for (Squad squad : this.squads) {
            if (squad.order().duty() == Duty.ATTACK && squad.order().isAbout(target)) {
                squad.order(squad.order().next());
                anyone = true;
            }
        }
        for (Rival rival : this.rivals.all()) {
            if (rival.order() != null && rival.order().duty() == Duty.ATTACK && rival.order().isAbout(target)) {
                rival.order(rival.order().next());
                anyone = true;
            }
        }
        if (anyone) {
            this.changed();
            if (name != null) {
                this.server.getPlayerList().broadcastSystemMessage(Component.translatable("message.projectnemesis.target_down", name)
                        .withStyle(ChatFormatting.GREEN), false);
            }
        }
    }

    /** Somebody has died, no matter who and why. */
    public void died(LivingEntity victim, @Nullable Entity killer) {
        this.finished(victim.getUUID(), victim.getName());
        this.treasures.died(victim);
        if (this.match != null) {
            this.match.died(victim, killer);
        }
    }

    /** Looks for a living being in all dimensions. */
    @Nullable
    public LivingEntity find(@Nullable UUID id) {
        if (id == null) {
            return null;
        }
        ServerPlayer player = this.server.getPlayerList().getPlayer(id);
        if (player != null) {
            return player;
        }
        for (ServerLevel level : this.server.getAllLevels()) {
            if (level.getEntity(id) instanceof LivingEntity living) {
                return living;
            }
        }
        return null;
    }

    /** Nobody can fight a target that has vanished, for example because it has despawned. */
    private void lookForTarget() {
        UUID target = null;
        for (Rival rival : this.rivals.all()) {
            Order order = this.orderOf(rival);
            if (order.duty() == Duty.ATTACK && order.target() != null && this.find(order.target()) == null) {
                target = order.target();
                break;
            }
        }
        if (target == null || !target.equals(this.searched)) {
            this.searched = target;
            this.lostFor = 0;
        } else if ((this.lostFor += SYNC_TICKS) >= LOST_TICKS) {
            this.finished(target, null);
            this.searched = null;
        }
    }

    // ------------------------------------------------------------------ Gear

    /** What somebody brings along: what was chosen for him alone, otherwise what his team has. */
    public GearChoice gearOf(Rival rival) {
        Squad squad = this.of(rival);
        return rival.choice() != null ? rival.choice() : squad == null ? this.gear : squad.gear();
    }

    /** What everybody without a team brings along. */
    public GearChoice gear() {
        return this.gear;
    }

    /**
     * Chooses what everybody, a team or a single one brings along, and gives it to those who are here.
     *
     * @param gear null for a single one who shall bring again what his team brings
     */
    public void equip(Group group, @Nullable GearChoice gear) {
        if (gear == null) {
            this.rivals.all().stream().filter(group::contains).forEach(rival -> rival.choose(null));
        } else if (group.kind() == Group.Kind.ONE) {
            this.rivals.all().stream().filter(group::contains).forEach(rival -> rival.choose(gear));
        } else {
            this.gear = group.kind() == Group.Kind.ALL ? gear : this.gear;
            this.squads.stream().filter(squad -> group.kind() == Group.Kind.ALL || group.squad() == squad.id()).forEach(squad -> squad.gear(gear));
            this.rivals.all().stream().filter(group::contains).forEach(rival -> rival.choose(null));
        }
        for (NemesisPlayer body : this.rivals.bodies()) {
            if (group.contains(body.rival())) {
                this.rivals.equip(body);
            }
        }
        this.changed();
    }

    /** Somebody has changed or renamed a kit. Whoever uses it keeps using it, and gets the new things the next time he comes. */
    public void kitChanged(String before, GearKit now) {
        UnaryOperator<GearChoice> change = gear -> gear.loadout() == Loadout.KIT && gear.kit().equalsIgnoreCase(before) ? GearChoice.of(now) : gear;
        this.gear = change.apply(this.gear);
        this.squads.forEach(squad -> squad.gear(change.apply(squad.gear())));
        this.rivals.all().stream().filter(rival -> rival.choice() != null).forEach(rival -> rival.choose(change.apply(rival.choice())));
        this.changed();
    }

    // ------------------------------------------------------------------ On and off

    public boolean paused() {
        return this.paused;
    }

    public boolean awake(Rival rival) {
        return !this.paused && rival.awake();
    }

    /** Switches them on or off. Nobody is deleted, whoever is off just stands there and nothing can happen to him. */
    public void wake(Group group, boolean awake) {
        if (group.kind() == Group.Kind.ALL) {
            this.paused = !awake;
            if (awake) {
                this.rivals.all().forEach(rival -> rival.wake(true));
            }
        } else {
            if (awake && this.paused) {
                // Only these wake up, all the others stay as they are
                this.rivals.all().forEach(rival -> rival.wake(false));
                this.paused = false;
            }
            this.rivals.all().stream().filter(group::contains).forEach(rival -> rival.wake(awake));
        }
        this.rivals.showState();
        this.changed();
    }

    // ------------------------------------------------------------------ Friends

    /** A game is running in which the teams do not count. */
    public boolean ignoresTeams() {
        return this.match != null && this.match.ignoresTeams();
    }

    /** Whether somebody is on the same side as this Nemesis. Everybody else is not automatically an enemy. */
    public boolean friends(NemesisPlayer me, Entity other) {
        if (other == me) {
            return true;
        }
        if (other instanceof NemesisPlayer nemesis) {
            return this.friends(me.rival(), nemesis.rival());
        }
        if (other instanceof ServerPlayer player) {
            return this.friends(me.rival(), player.getUUID());
        }
        if (other instanceof OwnableEntity pet && pet.getOwnerUUID() != null) {
            Rival owner = this.rivals.byId(pet.getOwnerUUID());
            return owner != null ? this.friends(me.rival(), owner) : this.friends(me.rival(), pet.getOwnerUUID());
        }
        return false;
    }

    public boolean friends(Rival a, Rival b) {
        if (a == b) {
            return true;
        }
        Boolean together = this.match == null ? null : this.match.together(a.id(), b.id());
        if (together != null) {
            return together;
        }
        Order ofA = this.orderOf(a);
        Order ofB = this.orderOf(b);
        if (ofA.duty() == Duty.ATTACK && ofA.isAbout(b.id()) || ofB.duty() == Duty.ATTACK && ofB.isAbout(a.id())) {
            return false;
        }
        if (this.threatens(b, ofA) || this.threatens(a, ofB)) {
            return false;
        }
        if (a.squad() == b.squad()) {
            return a.squad() != 0 || ofA.duty() != Duty.BATTLE && ofB.duty() != Duty.BATTLE && !quarrel(ofA, ofB) && !quarrel(ofB, ofA);
        }
        return ofA.sameGoal(ofB);
    }

    /** One watches over what the other one wants to have. */
    private static boolean quarrel(Order guard, Order thief) {
        return guard.duty() == Duty.PROTECT && (thief.duty() == Duty.STEAL || thief.duty() == Duty.TREASURES)
                && (guard.target() == null || thief.target() == null || guard.target().equals(thief.target()));
    }

    /**
     * Whether somebody who is no friend is on another side as soon as it is about treasures: in a game everybody from another
     * team, otherwise whoever has such an order as well, and players from other teams.
     */
    public boolean opposes(NemesisPlayer me, ServerPlayer other) {
        if (this.match != null && this.match.takesPart(me.rival())) {
            return this.match.plays(other.getUUID());
        }
        if (other instanceof NemesisPlayer nemesis) {
            return this.orderOf(nemesis.rival()).duty().aboutTreasure();
        }
        return me.rival().squad() != 0 && this.ofPlayer(other.getUUID()) != null;
    }

    /** A bodyguard has no friends among those who go after the one he guards, not even in his own team. */
    private boolean threatens(Rival other, Order guard) {
        if (guard.duty() != Duty.GUARD || guard.target() == null || other.id().equals(guard.target())) {
            return false;
        }
        NemesisPlayer body = this.rivals.body(other);
        LivingEntity prey = body == null ? null : body.nemesisBrain().prey();
        return prey != null && prey.getUUID().equals(guard.target());
    }

    public boolean friends(Rival rival, UUID player) {
        Boolean together = this.match == null ? null : this.match.together(rival.id(), player);
        if (together != null) {
            return together;
        }
        Order order = this.orderOf(rival);
        if (order.isAbout(player)) {
            // Bodyguards never hurt the one they guard, and an order to attack counts more than the team
            return order.duty() == Duty.GUARD;
        }
        Squad squad = this.of(rival);
        return squad != null && squad.players().containsKey(player);
    }

    // ------------------------------------------------------------------ Games

    @Nullable
    public Match match() {
        return this.match;
    }

    public void start(Match match) {
        this.stopMatch();
        this.match = match;
        match.begin();
        this.changed();
    }

    /** Whether somebody may be in the world whose land has just been loaded. Monsters of a game leave together with it. */
    public boolean mayBeThere(Entity entity) {
        return Match.mayBeThere(this.match, entity);
    }

    /** Ends the running game without a winner. */
    public void stopMatch() {
        if (this.match != null) {
            this.match.close();
            this.match = null;
            this.changed();
        }
    }

    // ------------------------------------------------------------------ Every tick

    public void tick() {
        this.treasures.tick();
        if (this.match != null) {
            this.match.tick();
            if (this.match.over()) {
                this.stopMatch();
            }
        }
        if (this.server.getTickCount() % SYNC_TICKS == 0) {
            this.lookForTarget();
            this.boardChanged = true;
        }
        if (this.boardChanged) {
            this.boardChanged = false;
            this.showTeams();
        }
    }

    private static boolean isOurs(PlayerTeam team) {
        return team.getName().startsWith("nemesis_");
    }

    /**
     * The game itself knows teams as well. With them everybody sees the colors, and arrows, sweeping swords and the bullets
     * of gun mods spare friends.
     */
    private void showTeams() {
        ServerScoreboard board = this.server.getScoreboard();
        for (PlayerTeam team : List.copyOf(board.getPlayerTeams())) {
            if (isOurs(team) && this.squads.stream().noneMatch(squad -> squad.scoreboardName().equals(team.getName()))) {
                board.removePlayerTeam(team);
            }
        }
        for (Squad squad : this.squads) {
            PlayerTeam team = board.getPlayerTeam(squad.scoreboardName());
            if (team == null) {
                team = board.addPlayerTeam(squad.scoreboardName());
            }
            Component name = squad.plainName();
            if (!team.getDisplayName().equals(name)) {
                team.setDisplayName(name);
            }
            if (team.getColor() != squad.color()) {
                team.setColor(squad.color());
                team.setPlayerPrefix(Component.literal("\u25CF ").withStyle(squad.color()));
            }
            boolean friendlyFire = this.ignoresTeams();
            if (team.isAllowFriendlyFire() != friendlyFire) {
                team.setAllowFriendlyFire(friendlyFire);
            }
            Set<String> members = new HashSet<>(squad.players().values());
            for (NemesisPlayer body : this.rivals.bodies()) {
                if (body.rival().squad() == squad.id()) {
                    members.add(body.getScoreboardName());
                }
            }
            for (String member : List.copyOf(team.getPlayers())) {
                if (!members.contains(member)) {
                    board.removePlayerFromTeam(member, team);
                }
            }
            for (String member : members) {
                if (board.getPlayersTeam(member) != team) {
                    board.addPlayerToTeam(member, team);
                }
            }
        }
    }

    /** A player has joined. He may have changed his name since the last time. */
    public void loggedIn(ServerPlayer player) {
        Squad squad = this.ofPlayer(player.getUUID());
        if (squad != null) {
            squad.players().put(player.getUUID(), player.getGameProfile().getName());
            this.changed();
        }
        if (this.match != null) {
            this.match.show(player);
        }
    }

    /** The server stops. A game does not go on in the next session. */
    public void stop() {
        this.stopMatch();
        this.treasures.stop();
    }

    // ------------------------------------------------------------------ Saving

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.put("Standing", this.standing.save());
        this.gear.save(tag);
        tag.putBoolean("Paused", this.paused);
        tag.putInt("NextId", this.nextId);
        ListTag list = new ListTag();
        this.squads.forEach(squad -> list.add(squad.save()));
        tag.put("Teams", list);
        tag.put("Treasures", this.treasures.save());
        return tag;
    }

    public void load(CompoundTag tag) {
        if (tag.isEmpty()) {
            return;
        }
        this.standing = Order.load(tag.getCompound("Standing"));
        this.gear = GearChoice.load(tag);
        this.paused = tag.getBoolean("Paused");
        this.nextId = Math.max(1, tag.getInt("NextId"));
        for (Tag entry : tag.getList("Teams", Tag.TAG_COMPOUND)) {
            try {
                Squad squad = Squad.load((CompoundTag) entry);
                if (squad.id() > 0 && this.byId(squad.id()) == null) {
                    this.squads.add(squad);
                    this.nextId = Math.max(this.nextId, squad.id() + 1);
                }
            } catch (RuntimeException e) {
                ProjectNemesis.LOGGER.error("Skipping a damaged team", e);
            }
        }
        this.treasures.load(tag.getList("Treasures", Tag.TAG_COMPOUND));
    }
}
