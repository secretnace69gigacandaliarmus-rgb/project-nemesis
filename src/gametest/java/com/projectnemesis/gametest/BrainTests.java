package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.Learning;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.fight.Traits;
import com.projectnemesis.brain.memory.BrainMemory;
import com.projectnemesis.brain.memory.Habit;
import com.projectnemesis.brain.memory.MobProfile;
import com.projectnemesis.brain.memory.PlayerProfile;
import com.projectnemesis.brain.sense.MobLook;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.CriticalHitEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.function.Consumer;

/** Real fights on a real server, and what he learns from them. */
@GameTestHolder(ProjectNemesis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BrainTests {
    private BrainTests() {
    }

    static Style critter() {
        Style style = new Style();
        style.jump = 0.8F;
        style.strafe = 0.5F;
        style.block = 0.2F;
        style.fleeHealth = 0.0F;
        return style;
    }

    @GameTest(template = Arena.TEMPLATE, batch = "duels", timeoutTicks = 30000)
    public static void holdsHisOwnInDuels(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.DIFFICULTY.set(NemesisConfig.Difficulty.HARD);
        Duels series = new Duels(arena, critter(), "Critter", 16);
        helper.onEachTick(() -> {
            if (!series.over() && series.tick()) {
                ProjectNemesis.LOGGER.info("[Measured] Duels in the game: {}", series.result());
                arena.check(series.won() >= 6, "He is worse than in his imagination: " + series.result());
                helper.succeed();
            }
        });
    }

    /** The whole way: fight, notice habits, copy the player, dream, keep it on the disk. */
    @GameTest(template = Arena.TEMPLATE, batch = "learns", timeoutTicks = 60000)
    public static void learnsFromFightsAndRemembers(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        Duels series = new Duels(arena, critter(), "Teacher", 5);
        Learning learning = series.rival().learning(arena.server());
        boolean[] ordered = {false};
        int[] swings = {0, 0};
        Consumer<CriticalHitEvent> listener = event -> {
            if (event.getEntity() instanceof Puppet) {
                swings[0]++;
                swings[1] += event.isVanillaCritical() ? 1 : 0;
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);
        helper.onEachTick(() -> {
            if (!series.over()) {
                series.tick();
                return;
            }
            PlayerProfile profile = learning.knowledge().knownPlayer(series.player());
            if (!ordered[0]) {
                ordered[0] = true;
                MinecraftForge.EVENT_BUS.unregister(listener);
                double critical = swings[1] / (double) Math.max(1, swings[0]);
                ProjectNemesis.LOGGER.info("[Measured] {} of {} hits were critical, he believes {}", swings[1], swings[0], profile == null ? "nothing" : profile.rate(Habit.CRITICAL));
                arena.check(profile != null && profile.fights >= 3, "He does not remember the fights: " + (profile == null ? "no profile" : profile.fights));
                arena.check(profile.kitKnown && profile.kit.armor == 15.0F && profile.kit.shield, "He did not notice the gear");
                arena.check(learning.memory().records(profile.id).size() > 200, "He watched only " + learning.memory().records(profile.id).size() + " moments");
                arena.check(profile.seen(Habit.SWORD) >= 5.0 && profile.rate(Habit.SWORD) > 0.7, "He did not notice the sword: " + profile.rate(Habit.SWORD));
                arena.check(Math.abs(profile.rate(Habit.CRITICAL) - critical) < 0.2, "He believes that " + profile.rate(Habit.CRITICAL) + " of the hits are critical, but it is " + critical);
                NemesisConfig.LEARNING.set(true);
                NemesisConfig.DREAM_DECISIONS.set(24_000);
                arena.check(learning.dreamAbout(profile), "He does not want to dream");
                return;
            }
            if (profile.dreams == 0) {
                Arena.waitInRealTime();
                return;
            }
            ProjectNemesis.LOGGER.info("[Measured] After {}: {} imagined fights, chance {} -> {}, predicts {} of the actions", series.result(), profile.dreams,
                    profile.chanceAtFirst, profile.chance, profile.understanding);
            arena.check(profile.understanding > 0.1F, "He cannot predict anything: " + profile.understanding);
            learning.memory().save(true);
            BrainMemory again = new BrainMemory(arena.server().getWorldPath(LevelResource.ROOT).resolve("projectnemesis").resolve(series.rival().id().toString()));
            PlayerProfile loaded = again.knowledge().knownPlayer(profile.id);
            arena.check(loaded != null && loaded.dreams == profile.dreams && loaded.fights == profile.fights, "The profile was not saved");
            arena.check(again.records(profile.id).size() == learning.memory().records(profile.id).size(), "The moments were not saved");
            arena.check(again.mirror(profile.id) != com.projectnemesis.brain.Instinct.get().human, "The copy was not saved");
            helper.succeed();
        });
    }

    private static <T extends Mob> void beats(GameTestHelper helper, EntityType<T> type, int need, Consumer<MobProfile> check) {
        Arena arena = Arena.enter(helper);
        arena.player(2, 2, GameType.CREATIVE);
        NemesisConfig.HUNTING.set(false);
        NemesisPlayer nemesis = arena.nemesis(6, 12, Duels.IRON);
        MobProfile profile = nemesis.nemesisBrain().learning().knowledge().mob(MobLook.key(type));
        Mob[] mob = {null};
        int[] wins = {0};
        helper.onEachTick(() -> {
            if (nemesis.isDeadOrDying()) {
                helper.fail("He was killed after " + wins[0] + " wins against " + type.getDescriptionId());
            }
            if (mob[0] == null) {
                mob[0] = arena.spawn(type, 18, 12);
                if (mob[0] instanceof net.minecraft.world.entity.monster.Zombie zombie) {
                    // Some of them are children, and those are much faster
                    zombie.setBaby(false);
                }
            } else if (mob[0].isRemoved()) {
                mob[0] = null;
                nemesis.setHealth(20.0F);
                if (++wins[0] >= need) {
                    ProjectNemesis.LOGGER.info("[Measured] {}: damage {}, reach {}, interval {}, speed {}, shot {} at {}, fights {}, won {}", profile.key,
                            profile.traits.meleeDamage, profile.traits.meleeReach, profile.traits.meleeInterval, profile.traits.speed,
                            profile.traits.shotDamage, profile.traits.shotSpeed, profile.fights, profile.wins);
                    check.accept(profile);
                    helper.succeed();
                }
            } else if (mob[0].getTarget() != nemesis) {
                mob[0].setTarget(nemesis);
            }
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "zombies", timeoutTicks = 6000)
    public static void beatsZombiesAndMeasuresThem(GameTestHelper helper) {
        beats(helper, EntityType.ZOMBIE, 4, profile -> {
            helper.assertTrue(profile.wins >= 3, "He does not count his wins: " + profile.wins);
            helper.assertTrue(profile.traits.speed > 0.08F && profile.traits.speed < 0.2F, "Wrong speed " + profile.traits.speed);
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "skeletons", timeoutTicks = 8000)
    public static void beatsSkeletonsAndNoticesTheirBow(GameTestHelper helper) {
        beats(helper, EntityType.SKELETON, 3, profile -> helper.assertTrue(profile.traits.shotRange > 0.0F && profile.traits.shotSpeed > 1.0F,
                "He did not notice the arrows: " + profile.traits.shotSpeed));
    }

    @GameTest(template = Arena.TEMPLATE, batch = "vindicators", timeoutTicks = 8000)
    public static void beatsAVindicator(GameTestHelper helper) {
        beats(helper, EntityType.VINDICATOR, 1, profile -> { });
    }

    /** Nothing about this mob is prepared. He has to manage with what every living being tells and what he sees. */
    @GameTest(template = Arena.TEMPLATE, batch = "strangers")
    public static void copesWithMobsThatLackAttributes(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        Traits bat = MobLook.firstImpression(arena.spawn(EntityType.BAT, 5, 5));
        arena.check(bat.meleeDamage == Traits.UNKNOWN, "A bat has no attack damage, but he believes " + bat.meleeDamage);
        Traits golem = MobLook.firstImpression(arena.spawn(EntityType.IRON_GOLEM, 9, 5));
        arena.check(golem.boss && golem.meleeDamage == 15.0F && golem.knockbackResistance == 1.0F, "Wrong impression of the golem");
        Traits wither = MobLook.firstImpression(arena.spawn(EntityType.WITHER, 15, 15));
        arena.check(wither.boss && wither.maxHealth == 300.0F, "He does not recognize a boss");
        Traits zombie = MobLook.firstImpression(arena.spawn(EntityType.ZOMBIE, 5, 9));
        arena.check(!zombie.boss, "He takes a zombie for a boss");
        helper.succeed();
    }
}
