package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Match;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.Locale;
import java.util.stream.Stream;

/**
 * What the server spends its time on while many of them are busy. Nothing can fail here, it is for whoever wants to make the mod
 * faster: {@code ./gradlew runGameTestServer -Psuite=profile}
 */
@GameTestHolder(ProfileTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class ProfileTests {
    static final String NAMESPACE = ProjectNemesis.MOD_ID + "_profile";
    /** First everything has to be compiled, otherwise only the compiler would be measured. */
    private static final int WARM_UP = 1200;
    private static final int TICKS = 2400;
    private static final ItemStack[] GEAR = Stream.concat(Stream.of(Duels.IRON), Stream.of(new ItemStack(Items.COOKED_BEEF, 16), new ItemStack(Items.IRON_PICKAXE),
            new ItemStack(Items.IRON_SHOVEL), new ItemStack(Items.COBBLESTONE, 64))).toArray(ItemStack[]::new);

    private ProfileTests() {
    }

    /** Lets it run for a while and then counts. */
    private static void profile(GameTestHelper helper, String title, Runnable everyTick) {
        int[] clock = {0};
        double[] sum = {0.0};
        double[] worst = {0.0};
        int[] slow = {0};
        Sampler[] sampler = {null};
        helper.onEachTick(() -> {
            everyTick.run();
            int now = clock[0]++;
            if (now == WARM_UP) {
                sampler[0] = Sampler.start();
            } else if (now > WARM_UP) {
                // The server measures its own ticks
                double last = helper.getLevel().getServer().tickTimes[(helper.getLevel().getServer().getTickCount() - 1) % 100] / 1.0E6;
                sum[0] += last;
                worst[0] = Math.max(worst[0], last);
                slow[0] += last > 15.0 ? 1 : 0;
            }
            if (now == WARM_UP + TICKS) {
                sampler[0].stop(title, TICKS, sum[0]);
                ProjectNemesis.LOGGER.info(String.format(Locale.ROOT, "[Profile] = %s: %.2f ms per tick on average, at most %.1f ms, %d of %d ticks took longer than 15 ms", title, sum[0] / TICKS,
                        worst[0], slow[0], TICKS));
                helper.succeed();
            }
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "profile_1", timeoutTicks = WARM_UP + TICKS + 100)
    public static void sixteenInOneFight(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(2, 2, GameType.CREATIVE);
        arena.loadAround(arena.outside(0, 0), 5);
        NemesisConfig.MIN_RETURN.set(5);
        for (int i = 0; i < 16; i++) {
            arena.nemesis(arena.outside(i % 2 * 24 - 12, i * 2 - 16), GEAR);
        }
        Squads squads = SquadTests.squads(arena);
        squads.split(2);
        squads.command(Group.ALL, Order.of(Duty.BATTLE));
        profile(helper, "16 in one fight", () -> { });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "profile_2", timeoutTicks = WARM_UP + TICKS + 100)
    public static void sixteenInATreasureGame(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(2, 2, GameType.CREATIVE);
        arena.loadAround(arena.outside(0, 0), 7);
        Squads squads = SquadTests.squads(arena);
        for (int side = 0; side < 2; side++) {
            Squad team = squads.create();
            BlockPos pos = BlockPos.containing(arena.outside(side * 60 - 30, 0));
            arena.level.setBlockAndUpdate(pos, Blocks.GOLD_BLOCK.defaultBlockState());
            squads.treasures().mark(arena.level, pos, null, team);
            squads.base(team, GlobalPos.of(arena.level.dimension(), pos.offset(side * 10 - 5, 0, 3)));
            for (int i = 0; i < 8; i++) {
                squads.join(arena.nemesis(arena.outside(side * 60 - 30, 4 + i * 2), GEAR).rival(), team);
            }
        }
        arena.check(Match.start(squads, new Match.Rules(Match.Mode.TREASURE, 0, 0, true, Group.ALL, "", false), null) == null, "The game does not start");
        profile(helper, "16 in a treasure game", () -> { });
    }

    /** He is always somewhere else, high up, so all of them look for a way all the time. */
    @GameTest(template = Arena.TEMPLATE, batch = "profile_3", timeoutTicks = WARM_UP + TICKS + 100)
    public static void sixteenHuntersOnTheirWay(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.loadAround(arena.outside(0, 0), 7);
        Vec3[] towers = new Vec3[4];
        for (int i = 0; i < towers.length; i++) {
            BlockPos foot = BlockPos.containing(arena.outside(i % 2 * 100 - 50, i / 2 * 100 - 50));
            BlockPos.betweenClosed(foot, foot.above(11)).forEach(pos -> arena.level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState()));
            towers[i] = Vec3.atBottomCenterOf(foot.above(12));
        }
        ServerPlayer player = arena.player(2, 2, GameType.SURVIVAL);
        Arena.toughen(player);
        for (int i = 0; i < 16; i++) {
            arena.nemesis(arena.outside(i % 4 * 3 - 6, i / 4 * 3 - 6), GEAR);
        }
        int[] clock = {0};
        profile(helper, "16 hunters on their way", () -> arena.move(player, towers[clock[0]++ / 300 % towers.length]));
    }
}
