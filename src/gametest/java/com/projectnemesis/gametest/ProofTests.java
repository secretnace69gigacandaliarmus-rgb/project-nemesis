package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.Learning;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.memory.MobProfile;
import com.projectnemesis.brain.memory.PlayerProfile;
import com.projectnemesis.brain.sense.MobLook;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.Locale;

/**
 * Does he really get better? Many fights in the real game against the same opponent, then he practices in his imagination,
 * then the same fights again. Only what he has learned about this opponent changes, his reaction time stays the same.
 *
 * <p>This takes several minutes, so it is not part of the normal tests: {@code ./gradlew runGameTestServer -Pproof}
 */
@GameTestHolder(ProofTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class ProofTests {
    static final String NAMESPACE = ProjectNemesis.MOD_ID + "_proof";
    private static final int FIGHTS = 40;
    private static final int MOB_FIGHTS = 30;
    private static final int PRACTICES = 2;
    private static final int DECISIONS = 250_000;
    private static final int LONG = 250_000;

    private ProofTests() {
    }

    @GameTest(template = Arena.TEMPLATE, batch = "proof_1", timeoutTicks = LONG)
    public static void learnsToBeatAPlayerWithCriticalHits(GameTestHelper helper) {
        prove(helper, BrainTests.critter(), "Critter");
    }

    @GameTest(template = Arena.TEMPLATE, batch = "proof_2", timeoutTicks = LONG)
    public static void learnsToBeatAPlayerBehindAShield(GameTestHelper helper) {
        Style style = new Style();
        style.turtle = true;
        style.block = 0.9F;
        style.jump = 0.0F;
        style.strafe = 0.2F;
        style.fleeHealth = 0.0F;
        // He brings an axe because he remembers the shield. Learning what to do with it is another matter.
        prove(helper, style, "Turtle", new ItemStack(Items.IRON_AXE));
    }

    @GameTest(template = Arena.TEMPLATE, batch = "proof_3", timeoutTicks = LONG)
    public static void learnsToBeatAVeryGoodPlayer(GameTestHelper helper) {
        Style style = new Style();
        style.delay = 3;
        style.turnSpeed = 44.0F;
        style.jitter = 1.0F;
        style.patience = 0.97F;
        style.waitDistance = 3.4F;
        style.jump = 0.35F;
        style.strafe = 0.9F;
        style.strafeTicks = 12;
        style.sprint = 1.0F;
        style.block = 0.5F;
        style.blockTicks = 10;
        style.fleeHealth = 0.0F;
        style.healHealth = 0.6F;
        style.distraction = 0.0F;
        prove(helper, style, "Champion");
    }

    private static void prove(GameTestHelper helper, Style style, String name, ItemStack... more) {
        Arena arena = Arena.enter(helper);
        Duels[] series = {new Duels(arena, style, name, FIGHTS, more), null};
        Learning learning = series[0].rival().learning(arena.server());
        helper.onEachTick(() -> {
            learning.knowledge().experience = 0.0;
            if (!series[0].over()) {
                series[0].tick();
                return;
            }
            PlayerProfile profile = learning.knowledge().knownPlayer(series[0].player());
            if (series[1] == null) {
                if (profile.dreams == 0) {
                    order(() -> learning.dreamAbout(profile), learning);
                    Arena.waitInRealTime();
                    return;
                }
                NemesisConfig.LEARNING.set(false);
                series[1] = new Duels(series[0], FIGHTS);
                return;
            }
            if (!series[1].over() && series[1].tick()) {
                ProjectNemesis.LOGGER.info("[Measured] {} before: {}", name, series[0].result());
                ProjectNemesis.LOGGER.info("[Measured] {} after {} imagined fights ({} -> {}, guesses {} of the actions): {}", name, profile.dreams,
                        percent(profile.chanceAtFirst), percent(profile.chance), percent(profile.understanding), series[1].result());
                // If the practice did not help he stays as he was, and then every difference is luck. The rest allows for luck as well:
                // without any practice, 54 series of 40 fights against the good player ended with 24 to 36 victories.
                arena.check(profile.chance <= profile.chanceAtFirst || series[1].winRate() > series[0].winRate() - 0.35,
                        "He got worse: " + series[0].result() + " -> " + series[1].result());
                helper.succeed();
            }
        });
    }

    private static void order(Runnable dream, Learning learning) {
        if (!learning.thinking()) {
            NemesisConfig.LEARNING.set(true);
            NemesisConfig.DREAM_DECISIONS.set(DECISIONS);
            dream.run();
        }
    }

    private static String percent(float share) {
        return String.format(Locale.ROOT, "%.0f %%", share * 100.0F);
    }

    // ------------------------------------------------------------------ Mobs and bosses

    @GameTest(template = Arena.TEMPLATE, batch = "proof_4", timeoutTicks = LONG)
    public static void learnsToBeatAnIronGolem(GameTestHelper helper) {
        prove(helper, EntityType.IRON_GOLEM);
    }

    @GameTest(template = Arena.TEMPLATE, batch = "proof_5", timeoutTicks = LONG)
    public static void learnsToBeatARavager(GameTestHelper helper) {
        prove(helper, EntityType.RAVAGER);
    }

    /** The same series against one kind of mob, always with the same gear. */
    private static final class Hunts {
        private final Arena arena;
        private final EntityType<? extends Mob> type;
        private final Rival rival;
        private NemesisPlayer nemesis;
        private Mob mob;
        private int won;
        private int lost;
        private int open;
        private int clock;
        private int pause;
        private float dealt;
        private float taken;

        private Hunts(Arena arena, EntityType<? extends Mob> type, Rival rival) {
            this.arena = arena;
            this.type = type;
            this.rival = rival;
            this.next();
        }

        private boolean over() {
            return this.won + this.lost + this.open >= MOB_FIGHTS;
        }

        private void next() {
            Rivals rivals = Rivals.get(this.arena.server());
            rivals.dismiss(this.rival);
            if (this.mob != null) {
                this.mob.discard();
            }
            this.arena.itemsAround(this.arena.outside(0, 0)).forEach(Entity::discard);
            this.nemesis = rivals.summon(this.arena.level, this.arena.outside(-7, 0), null);
            this.arena.equip(this.nemesis, Duels.IRON);
            this.nemesis.setHealth(20.0F);
            this.nemesis.removeAllEffects();
            Arena.feed(this.nemesis);
            this.mob = this.arena.spawn(this.type, 18, 12);
            Vec3 place = this.arena.outside(6, 0);
            this.mob.moveTo(place.x, place.y, place.z, 0.0F, 0.0F);
            this.clock = 0;
        }

        private void tick() {
            if (this.pause > 0) {
                if (--this.pause == 0) {
                    this.next();
                }
                return;
            }
            boolean mobDead = this.mob.isDeadOrDying();
            boolean nemesisDead = this.nemesis.isDeadOrDying();
            if (!mobDead && !nemesisDead && ++this.clock < 2400) {
                if (this.mob.getTarget() != this.nemesis) {
                    this.mob.setTarget(this.nemesis);
                }
                return;
            }
            this.won += mobDead && !nemesisDead ? 1 : 0;
            this.lost += nemesisDead ? 1 : 0;
            this.open += !mobDead && !nemesisDead ? 1 : 0;
            this.dealt += (this.mob.getMaxHealth() - Math.max(0.0F, this.mob.getHealth())) / this.mob.getMaxHealth();
            this.taken += 20.0F - Math.max(0.0F, this.nemesis.getHealth());
            this.pause = this.over() ? 0 : 30;
        }

        private String result() {
            return String.format(Locale.ROOT, "%d won, %d lost, %d open, took %.0f %% of its health and lost %.1f per fight", this.won, this.lost, this.open,
                    this.dealt / MOB_FIGHTS * 100.0F, this.taken / MOB_FIGHTS);
        }
    }

    /** Fights, practices, fights again, practices with what he has seen since, and fights once more. */
    static void prove(GameTestHelper helper, EntityType<? extends Mob> type) {
        Arena arena = Arena.enter(helper);
        arena.player(2, 2, GameType.CREATIVE);
        NemesisConfig.HUNTING.set(false);
        Rival rival = arena.nemesis(5, 12).rival();
        Learning learning = rival.learning(arena.server());
        MobProfile profile = learning.knowledge().mob(MobLook.key(type));
        Hunts[] series = new Hunts[1 + PRACTICES];
        int[] dreams = new int[series.length];
        String[] chances = new String[series.length];
        series[0] = new Hunts(arena, type, rival);
        helper.onEachTick(() -> {
            learning.knowledge().experience = 0.0;
            for (int i = 0; i < series.length; i++) {
                if (series[i] == null) {
                    if (dreams[i - 1] == profile.dreams) {
                        order(() -> learning.dreamAbout(profile), learning);
                        Arena.waitInRealTime();
                        return;
                    }
                    NemesisConfig.LEARNING.set(false);
                    dreams[i] = profile.dreams;
                    chances[i] = percent(profile.chanceAtFirst) + " -> " + percent(profile.chance);
                    series[i - 1].mob.discard();
                    series[i] = new Hunts(arena, type, rival);
                    return;
                }
                if (!series[i].over()) {
                    series[i].tick();
                    return;
                }
            }
            var t = profile.traits;
            ProjectNemesis.LOGGER.info("[Measured] {} as he sees it: speed {}, damage {}, reach {}, every {} ticks, pushes {}, area {} within {} every {}, {} at once, {} times as dangerous",
                    profile.key, t.speed, t.meleeDamage, t.meleeReach, t.meleeInterval, t.meleeKnockback, t.areaDamage, t.areaRadius, t.areaInterval, profile.group, profile.toughness);
            ProjectNemesis.LOGGER.info("[Measured] {} before: {}", profile.key, series[0].result());
            for (int i = 1; i < series.length; i++) {
                ProjectNemesis.LOGGER.info("[Measured] {} after {} imagined fights ({}): {}", profile.key, dreams[i], chances[i], series[i].result());
            }
            Hunts last = series[series.length - 1];
            arena.check(last.won >= series[0].won - MOB_FIGHTS / 6, "He got worse: " + series[0].result() + " -> " + last.result());
            helper.succeed();
        });
    }
}
