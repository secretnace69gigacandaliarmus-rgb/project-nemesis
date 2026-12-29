package com.projectnemesis.brain;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.brain.dream.RealOpponent;
import com.projectnemesis.brain.dream.Records;
import com.projectnemesis.brain.fight.Aim;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.memory.BrainMemory;
import com.projectnemesis.brain.memory.Knowledge;
import com.projectnemesis.brain.memory.MobProfile;
import com.projectnemesis.brain.memory.PlayerProfile;
import com.projectnemesis.brain.memory.Skill;
import com.projectnemesis.brain.net.Region;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.config.NemesisConfig;
import net.minecraft.server.MinecraftServer;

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

    private final MinecraftServer server;
    private final UUID id;
    private final BrainMemory memory;
    private final Dreamer dreamer;
    private final Random random = new Random();
    private Personality personality;
    /** What he had with him in the last fight. */
    private final Kit lastKit = new Kit();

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

    Region region(Opponent opponent) {
        return this.memory.region(opponent.key, opponent.isPlayer() ? Instinct.get().player : Instinct.get().mob);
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
            effort = result > 0 ? 24.0 : result < 0 ? 16.0 : 6.0;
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
        boolean important = opponent.player != null || opponent.mob.traits.boss || result < 0;
        if (important && result != 0) {
            knowledge.write(this.now(), result > 0 ? "won" : "lost", name, 0);
        }
        this.levelUp(before);
        if (opponent.player != null) {
            this.dreamAbout(opponent.player);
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

    private Dreamer.Order order(String key, String name, Region start, Records moments, Region mirror, PlayerProfile player, MobProfile mob) {
        double experience = this.knowledge().experience;
        Aim aim = new Aim();
        Skill.apply(aim, experience);
        Kit theirs = player == null ? null : player.kitKnown ? player.kit.copy() : RealOpponent.guessKit(this.lastKit, this.random);
        float danger = player != null ? player.danger.ratio() : mob.danger.ratio();
        int met = player != null ? player.fights : mob.fights;
        return new Dreamer.Order(this.id, key, name, start, aim.speed, aim.jitter, Skill.delay(experience), this.courage(), this.lastKit.copy(),
                moments, mirror, theirs, player == null ? null : player.style(),
                mob == null ? null : mob.traits.copy(), mob == null ? 1 : mob.group,
                danger, met, mob == null ? 1.0F : mob.toughness, NemesisConfig.CALM.get().floatValue(), NemesisConfig.DREAM_DECISIONS.get());
    }

    public boolean dreamAbout(PlayerProfile player) {
        if (!NemesisConfig.LEARNING.get()) {
            return false;
        }
        String key = Knowledge.playerKey(player.id);
        Records moments = this.memory.records(player.id).copy();
        Dreamer.Order order = this.order(key, player.name, this.memory.region(key, Instinct.get().player), moments,
                this.memory.mirror(player.id), player, null);
        return this.dreamer.dream(order, result -> {
            player.practices++;
            if (result.mirror() != null) {
                this.memory.copied(player.id, result.mirror());
            }
            if (result.understanding() != null) {
                player.understanding = result.understanding();
            }
            boolean better = result.after() >= result.before() - 0.04F;
            if (better) {
                this.memory.learned(key, result.region());
                player.chance = result.after();
            }
            if (player.chanceAtFirst < 0.0F) {
                player.chanceAtFirst = result.before();
                player.chance = Math.max(player.chance, 0.0F);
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
        Dreamer.Order order = this.order(key, mob.key, this.memory.region(key, Instinct.get().mob), null, null, null, mob);
        return this.dreamer.dream(order, result -> {
            if (result.after() >= result.before() - 0.04F) {
                this.memory.learned(key, result.region());
                mob.chance = result.after();
            }
            if (mob.chanceAtFirst < 0.0F) {
                mob.chanceAtFirst = result.before();
                mob.chance = Math.max(mob.chance, 0.0F);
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
        ProjectNemesis.LOGGER.info("Nemesis has imagined {} fights against {}. His chance to win went from {} % to {} %.",
                result.fights(), name, Math.round(result.before() * 100.0F), Math.round(result.after() * 100.0F));
    }

    /** Goes on practicing against a player who is still too strong. Called now and then while nothing else happens. */
    void practice(PlayerProfile player) {
        if (player.fights > 0 && player.practices < MAX_PRACTICES && player.chance >= 0.0F && player.chance < GOOD_ENOUGH && !this.thinking()) {
            this.dreamAbout(player);
        }
    }
}
