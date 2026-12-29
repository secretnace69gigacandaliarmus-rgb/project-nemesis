package com.projectnemesis.brain;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.brain.dream.RealOpponent;
import com.projectnemesis.brain.fight.Aim;
import com.projectnemesis.brain.fight.Gun;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.memory.BrainMemory;
import com.projectnemesis.brain.memory.Knowledge;
import com.projectnemesis.brain.memory.MobProfile;
import com.projectnemesis.brain.memory.PlayerProfile;
import com.projectnemesis.brain.memory.Skill;
import com.projectnemesis.brain.net.Region;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.config.NemesisConfig;
import net.minecraft.server.MinecraftServer;

import java.util.Comparator;
import java.util.Random;
import java.util.UUID;

/**
 * Turns fights into experience. It belongs to the rival and not to his body, so he goes on thinking about a lost fight
 * while he is dead.
 */
public final class Learning {
    /** Below this chance he goes on practicing against somebody even without a new fight. */
    private static final float GOOD_ENOUGH = 0.85F;
    /** But not more often than this. Then he needs a real fight to learn something new. */
    private static final int MAX_PRACTICES = 5;
    /** Several Nemesis can fight each other all day long. So often they think about it, in ticks. */
    private static final long OWN_KIND_PAUSE = 20L * 60L * 10L;
    /** Mobs he practices against right after he has got a larger brain. */
    private static final int RELEARN_MOBS = 6;

    private final MinecraftServer server;
    private final UUID id;
    private final BrainMemory memory;
    private final Dreamer dreamer;
    private final Random random = new Random();
    private Personality personality;
    /** What he had with him in the last fight. */
    private final Kit lastKit = new Kit();
    private long lastOwnKind = -OWN_KIND_PAUSE;

    public Learning(MinecraftServer server, UUID id, BrainMemory memory, Dreamer dreamer, Personality personality) {
        this.server = server;
        this.id = id;
        this.memory = memory;
        this.dreamer = dreamer;
        this.personality = personality;
    }

    public BrainMemory memory() {
        return this.memory;
    }

    public Knowledge knowledge() {
        return this.memory.knowledge();
    }

    public void personality(Personality personality) {
        this.personality = personality;
    }

    public float courage() {
        return (float) Math.max(0.6, Math.min(1.6, this.personality.courage * NemesisConfig.COURAGE.get()));
    }

    public boolean thinking() {
        return this.dreamer.busyWith(this.id);
    }

    public void remember(Kit kit) {
        this.lastKit.set(kit);
    }

    /** @param guns at least one of the two has a gun. This is a different kind of fight, so it has a region of its own. */
    Region region(Opponent opponent, boolean guns) {
        Instinct instinct = Instinct.get();
        return !opponent.isPlayer() ? this.memory.region(opponent.key, instinct.mob)
                : guns ? this.memory.region(opponent.key + Knowledge.GUNS, instinct.gun) : this.memory.region(opponent.key, instinct.player);
    }

    private long now() {
        return this.server.overworld().getGameTime();
    }

    // ------------------------------------------------------------------ After a fight

    /** @param result 1 he has won, -1 he has lost, 0 nobody has */
    void fought(Opponent opponent, int result) {
        Knowledge knowledge = this.knowledge();
        knowledge.fights++;
        double before = knowledge.experience;
        double effort;
        if (opponent.player != null) {
            PlayerProfile player = opponent.player;
            player.fought(result, opponent.dealt, opponent.taken, this.now());
            player.guns = opponent.guns;
            effort = result > 0 ? 24.0 : result < 0 ? 16.0 : 6.0;
            if (!opponent.real) {
                // Always the same sparring partner, so there is less and less to learn
                effort *= 0.5 / Math.sqrt(1.0 + player.fights * 0.15);
            }
        } else {
            MobProfile mob = opponent.mob;
            mob.fights++;
            mob.wins += result > 0 ? 1 : 0;
            mob.losses += result < 0 ? 1 : 0;
            mob.danger.add(opponent.dealt / Math.max(1.0F, opponent.traits.maxHealth) * 20.0F, opponent.taken);
            mob.lastMet = this.now();
            // A strong enemy teaches more than the tenth chicken
            double strength = Math.min(20.0, opponent.traits.maxHealth / 20.0 + Math.max(0.0F, opponent.traits.meleeDamage) / 5.0);
            effort = strength * (result > 0 ? 1.0 : 0.7) / Math.sqrt(1.0 + mob.fights * 0.2);
        }
        knowledge.experience += effort * NemesisConfig.EXPERIENCE_FACTOR.get();
        String name = opponent.player != null ? opponent.player.name : opponent.mob.key;
        if (result > 0) {
            knowledge.wins++;
        } else if (result < 0) {
            knowledge.losses++;
        }
        boolean important = opponent.real || opponent.mob != null && (opponent.mob.traits.boss || result < 0) || opponent.player != null && result < 0;
        if (important && result != 0) {
            knowledge.write(this.now(), result > 0 ? "won" : "lost", name, 0);
        }
        this.levelUp(before);
        if (opponent.real) {
            this.dreamAbout(opponent.player);
        } else if (opponent.player != null) {
            this.dreamAboutOwnKind(opponent);
        } else if (result < 0 || opponent.mob.traits.boss || opponent.mob.dreams == 0 && opponent.mob.fights >= 2
                || opponent.mob.chance >= 0.0F && opponent.mob.chance < GOOD_ENOUGH && opponent.mob.fights % 4 == 0) {
            this.dreamAbout(opponent.mob);
        }
    }

    private void levelUp(double before) {
        int level = Skill.level(this.knowledge().experience);
        if (level > Skill.level(before)) {
            this.knowledge().write(this.now(), "level", "", level);
        }
    }

    // ------------------------------------------------------------------ Dreams

    /** Everything that is the same for every opponent. */
    private Dreamer.Order order(String key, String name, Region start, Kit mine) {
        double experience = this.knowledge().experience;
        Aim aim = new Aim();
        Skill.apply(aim, experience);
        return new Dreamer.Order(this.id, key, name, start, aim.speed, aim.jitter, Skill.delay(experience), this.courage(), mine,
                NemesisConfig.CALM.get().floatValue(), NemesisConfig.DREAM_DECISIONS.get());
    }

    /** Without the gun, for practice with other weapons. */
    private static Kit withoutGun(Kit kit) {
        Kit copy = kit.copy();
        copy.gun.set(new Gun());
        copy.bullets = 0;
        return copy;
    }

    public boolean dreamAbout(PlayerProfile player) {
        if (!NemesisConfig.LEARNING.get()) {
            return false;
        }
        boolean guns = player.guns;
        String key = Knowledge.playerKey(player.id) + (guns ? Knowledge.GUNS : "");
        Kit theirs = player.kitKnown ? player.kit.copy() : RealOpponent.guessKit(this.lastKit, this.random);
        Dreamer.Order order = this.order(key, player.name, this.memory.region(key, guns ? Instinct.get().gun : Instinct.get().player),
                guns ? this.lastKit.copy() : withoutGun(this.lastKit));
        order.guns = guns;
        order.moments = this.memory.records(player.id).copy();
        order.mirror = this.memory.mirror(player.id);
        order.theirs = guns ? theirs : withoutGun(theirs);
        order.style = player.style();
        order.danger = player.danger.ratio();
        order.met = player.fights;
        return this.dreamer.dream(order, result -> {
            player.practices++;
            if (result.mirror() != null) {
                this.memory.copied(player.id, result.mirror());
            }
            if (result.understanding() != null) {
                player.understanding = result.understanding();
            }
            if (result.helped()) {
                this.memory.learned(key, result.region());
            }
            player.chance = result.chance();
            if (player.chanceAtFirst < 0.0F) {
                player.chanceAtFirst = result.before();
            }
            player.dreams += result.fights();
            this.woke(player.name, result);
        });
    }

    /** Practices against somebody like himself. What he learns there he uses against every other Nemesis. */
    private void dreamAboutOwnKind(Opponent opponent) {
        long now = this.now();
        if (!NemesisConfig.LEARNING.get() || this.dreamer.busy() || now - this.lastOwnKind < OWN_KIND_PAUSE) {
            return;
        }
        this.lastOwnKind = now;
        PlayerProfile player = opponent.player;
        boolean guns = opponent.guns;
        String key = Knowledge.OWN_KIND + (guns ? Knowledge.GUNS : "");
        Dreamer.Order order = this.order(key, player.name, this.memory.region(key, guns ? Instinct.get().gun : Instinct.get().player),
                guns ? this.lastKit.copy() : withoutGun(this.lastKit));
        order.guns = guns;
        order.theirs = guns ? opponent.kit.copy() : withoutGun(opponent.kit);
        order.style = new Style();
        order.style.delay = order.delay;
        order.style.turnSpeed = order.turnSpeed;
        order.style.jitter = order.jitter;
        order.masters = 0.85F;
        order.kin = true;
        this.dreamer.dream(order, result -> {
            if (result.helped()) {
                this.memory.learned(key, result.region());
            }
            player.chance = result.chance();
            if (player.chanceAtFirst < 0.0F) {
                player.chanceAtFirst = result.before();
            }
            player.dreams += result.fights();
            this.woke(player.name, result);
        });
    }

    public boolean dreamAbout(MobProfile mob) {
        if (!NemesisConfig.LEARNING.get()) {
            return false;
        }
        String key = Knowledge.mobKey(mob.key);
        Dreamer.Order order = this.order(key, mob.key, this.memory.region(key, Instinct.get().mob), this.lastKit.copy());
        order.guns = this.lastKit.gun.exists();
        order.traits = mob.traits.copy();
        order.group = mob.group;
        order.danger = mob.danger.ratio();
        order.met = mob.fights;
        order.toughness = mob.toughness;
        return this.dreamer.dream(order, result -> {
            if (result.helped()) {
                this.memory.learned(key, result.region());
            }
            mob.chance = result.chance();
            if (mob.chanceAtFirst < 0.0F) {
                mob.chanceAtFirst = result.before();
            }
            mob.dreams += result.fights();
            mob.toughness = result.toughness();
            this.woke(mob.key, result);
        });
    }

    private void woke(String name, Dreamer.Result result) {
        Knowledge knowledge = this.knowledge();
        double before = knowledge.experience;
        knowledge.dreams += result.fights();
        knowledge.experience += 5.0 * NemesisConfig.EXPERIENCE_FACTOR.get();
        knowledge.write(this.now(), "dreamed", name, result.fights());
        this.levelUp(before);
        ProjectNemesis.LOGGER.info("Nemesis has imagined {} fights against {}. His chance to win went from {} % to {} %{}.", result.fights(), name,
                Math.round(result.before() * 100.0F), Math.round(result.after() * 100.0F), result.helped() ? "" : ", so he stays as he was");
    }

    /**
     * His brain has become larger, so he starts practicing against everybody he knows: first the players, then the strongest
     * mobs.
     */
    public void relearn() {
        this.knowledge().outgrown = false;
        this.knowledge().write(this.now(), "grown", "", Instinct.get().size() / 100_000);
        this.knowledge().players().stream().filter(player -> player.fights > 0).sorted(Comparator.comparingLong(player -> -player.lastMet))
                .forEach(this::dreamAbout);
        this.knowledge().mobs().stream().filter(mob -> mob.fights > 0 && (mob.traits.boss || mob.losses > 0))
                .sorted(Comparator.comparingInt(mob -> mob.wins - mob.losses)).limit(RELEARN_MOBS).toList().forEach(this::dreamAbout);
    }

    /** Goes on practicing against a player who is still too strong. Called now and then while nothing else happens. */
    void practice(PlayerProfile player) {
        if (player.fights > 0 && player.practices < MAX_PRACTICES && player.chance >= 0.0F && player.chance < GOOD_ENOUGH && !this.thinking()) {
            this.dreamAbout(player);
        }
    }
}
