package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Match;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import com.projectnemesis.squad.Treasure;
import com.projectnemesis.squad.Treasures;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/** Treasures and the games with rules, points and a winner. */
@GameTestHolder(ProjectNemesis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MatchTests {
    private static final ItemStack SWORD = new ItemStack(Items.IRON_SWORD);

    private MatchTests() {
    }

    /** A chest with five diamonds. */
    private static Treasure chest(Arena arena, int x, int z, Squad owner) {
        BlockPos pos = new BlockPos(x, Arena.FLOOR, z);
        arena.helper.setBlock(pos, Blocks.CHEST);
        BlockPos real = arena.helper.absolutePos(pos);
        ((Container) arena.level.getBlockEntity(real)).setItem(4, new ItemStack(Items.DIAMOND, 5));
        Treasures treasures = SquadTests.squads(arena).treasures();
        arena.check(treasures.objection(arena.level, real) == null, "A chest cannot be a treasure");
        return treasures.mark(arena.level, real, null, owner);
    }

    /** Whether the treasure stands at its place with everything that was in it. */
    private static boolean complete(Arena arena, Treasure treasure) {
        return treasure.state() == Treasure.State.HOME && arena.level.getBlockState(treasure.home().pos()).is(Blocks.CHEST)
                && arena.level.getBlockEntity(treasure.home().pos()) instanceof Container inside && inside.countItem(Items.DIAMOND) == 5;
    }

    private static GlobalPos place(Arena arena, int x, int z) {
        return GlobalPos.of(arena.level.dimension(), arena.helper.absolutePos(new BlockPos(x, Arena.FLOOR, z)));
    }

    private static int displays(Arena arena) {
        return arena.level.getEntitiesOfClass(Display.BlockDisplay.class, new AABB(arena.at(12, 12), arena.at(12, 12)).inflate(120.0)).size();
    }

    // ------------------------------------------------------------------ Treasures

    @GameTest(template = Arena.TEMPLATE, batch = "steals", timeoutTicks = 1500)
    public static void stealsATreasureAndBringsItHome(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(2, 2, GameType.CREATIVE);
        NemesisPlayer thief = arena.nemesis(6, 6, SWORD);
        Squads squads = SquadTests.squads(arena);
        Squad team = squads.create();
        squads.join(thief.rival(), team);
        squads.base(team, place(arena, 4, 18));
        Treasure treasure = chest(arena, 19, 12, null);
        BlockPos before = treasure.home().pos();
        squads.command(Group.ALL, Order.about(Duty.STEAL, treasure.id(), "Chest"));
        boolean[] seen = {false, false};
        helper.onEachTick(() -> {
            if (treasure.state() == Treasure.State.CARRIED) {
                seen[0] |= thief.getUUID().equals(treasure.carrier()) && thief.isCurrentlyGlowing();
                seen[1] |= displays(arena) == 1 && thief.isVehicle();
            }
        });
        helper.succeedWhen(() -> {
            arena.check(!treasure.home().pos().equals(before), "It still stands where it was, " + treasure.state() + ", " + SquadTests.state(thief));
            arena.check(seen[0] && seen[1], "Nobody can see who has it");
            arena.check(complete(arena, treasure), "It has not arrived complete: " + treasure.state());
            arena.check(treasure.home().pos().closerThan(team.base().pos(), 3.0), "It was not brought to the base, but to " + treasure.home().pos());
            arena.check(treasure.squad() == team.id(), "It does not belong to the thieves");
            arena.check(arena.level.getBlockState(before).isAir(), "There are two of them now");
            arena.check(arena.itemsAround(Vec3.atCenterOf(before)).isEmpty(), "The chest has lost its diamonds on the ground");
            arena.check(displays(arena) == 0 && !thief.isVehicle(), "Something still floats above him");
        });
    }

    /** Without a team there is no base, so he has to get away far enough. */
    @GameTest(template = Arena.TEMPLATE, batch = "steals_alone", timeoutTicks = 2000)
    public static void runsAwayWithATreasure(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.TREASURE_DISTANCE.set(30);
        arena.player(2, 2, GameType.CREATIVE);
        NemesisPlayer thief = arena.nemesis(arena.outside(-8, 0), SWORD);
        BlockPos pos = BlockPos.containing(arena.outside(0, 0));
        arena.level.setBlockAndUpdate(pos, Blocks.GOLD_BLOCK.defaultBlockState());
        Squads squads = SquadTests.squads(arena);
        Treasure treasure = squads.treasures().mark(arena.level, pos, null, null);
        squads.command(Group.ALL, Order.of(Duty.STEAL));
        helper.succeedWhen(() -> {
            arena.check(treasure.state() == Treasure.State.HOME && !treasure.home().pos().equals(pos), "He has not got away with it, " + treasure.state() + ", " + SquadTests.state(thief)
                    + ", " + Math.round(thief.position().distanceTo(Vec3.atCenterOf(pos))) + " blocks away");
            arena.check(!treasure.home().pos().closerThan(pos, 28.0), "That was not far enough");
            arena.check(arena.level.getBlockState(pos).isAir() && arena.level.getBlockState(treasure.home().pos()).is(Blocks.GOLD_BLOCK), "The block is somewhere else");
            // Now it is his. He does not steal it again.
            arena.level.setBlockAndUpdate(treasure.home().pos(), Blocks.AIR.defaultBlockState());
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "protects", timeoutTicks = 2400)
    public static void guardsKeepThievesAway(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(600);
        arena.player(2, 2, GameType.CREATIVE);
        Squads squads = SquadTests.squads(arena);
        Squad guards = squads.create();
        Squad thieves = squads.create();
        List<NemesisPlayer> good = List.of(arena.nemesis(16, 10, Duels.IRON), arena.nemesis(16, 14, Duels.IRON));
        NemesisPlayer thief = arena.nemesis(4, 12, SWORD);
        good.forEach(body -> squads.join(body.rival(), guards));
        squads.join(thief.rival(), thieves);
        squads.base(thieves, place(arena, 3, 12));
        Treasure treasure = chest(arena, 18, 12, guards);
        squads.command(Group.of(guards), Order.of(Duty.PROTECT));
        squads.command(Group.of(thieves), Order.of(Duty.STEAL));
        helper.succeedWhen(() -> {
            arena.check(!thief.isAlive(), "The thief is still alive, " + SquadTests.state(thief) + ", " + good.stream().map(SquadTests::state).toList());
            arena.check(complete(arena, treasure), "The treasure is not where it belongs: " + treasure.state());
            arena.check(good.stream().anyMatch(LivingEntity::isAlive), "He has killed the guards");
        });
    }

    /** Guards break nothing, also not the roof they stand on. If there is no other way down they jump, even if it hurts a little. */
    @GameTest(template = Arena.TEMPLATE, batch = "down_from_a_roof", timeoutTicks = 500)
    public static void aGuardJumpsDownFromARoof(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(2, 2, GameType.CREATIVE);
        Squads squads = SquadTests.squads(arena);
        Squad guards = squads.create();
        int roof = Arena.FLOOR + 6;
        arena.fill(Blocks.STONE_BRICKS, 5, Arena.FLOOR, 5, 9, roof - 1, 9);
        NemesisPlayer guard = arena.nemesis(arena.at(7.5, roof, 7.5), SWORD, new ItemStack(Items.IRON_PICKAXE));
        squads.join(guard.rival(), guards);
        chest(arena, 18, 12, guards);
        squads.command(Group.of(guards), Order.of(Duty.PROTECT));
        helper.succeedWhen(() -> {
            arena.check(guard.onGround() && guard.getY() < arena.at(0, Arena.FLOOR, 0).y + 1.0, "He is still up there, " + SquadTests.state(guard) + " at " + guard.position().subtract(arena.at(0, 0)));
            arena.check(guard.isAlive() && guard.getHealth() > 14.0F, "It has hurt him too much, " + SquadTests.state(guard));
            for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(5, Arena.FLOOR, 5), new BlockPos(9, roof - 1, 9))) {
                arena.check(helper.getBlockState(pos).is(Blocks.STONE_BRICKS), "He has broken the house");
            }
        });
    }

    /** The thief dies on his way. Then the treasure lies on the ground until somebody touches it. */
    @GameTest(template = Arena.TEMPLATE, batch = "comes_back", timeoutTicks = 2400)
    public static void aDroppedTreasureIsBroughtBack(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(600);
        arena.player(2, 2, GameType.CREATIVE);
        Squads squads = SquadTests.squads(arena);
        Squad guards = squads.create();
        NemesisPlayer guard = arena.nemesis(20, 20, SWORD);
        NemesisPlayer thief = arena.nemesis(14, 6, SWORD);
        squads.join(guard.rival(), guards);
        Treasure treasure = chest(arena, 12, 6, guards);
        // The thief would get rid of him first
        squads.wake(Group.of(guards), false);
        squads.command(Group.of(guards), Order.of(Duty.PROTECT));
        squads.command(Group.of(thief.rival()), Order.of(Duty.STEAL));
        int[] lay = {0};
        Vec3[] where = {null};
        helper.onEachTick(() -> {
            if (treasure.state() == Treasure.State.CARRIED && thief.isAlive() && thief.tickCount > 65) {
                thief.hurt(arena.level.damageSources().genericKill(), 1000.0F);
            }
            if (treasure.lies() != null) {
                where[0] = Vec3.atLowerCornerOf(treasure.lies().pos()).subtract(arena.at(0, 0));
            }
            if (treasure.state() == Treasure.State.DROPPED && ++lay[0] == 30) {
                arena.check(displays(arena) == 1, "Nobody can see where it lies");
                squads.wake(Group.of(guards), true);
            }
        });
        helper.succeedWhen(() -> {
            arena.check(lay[0] > 30, "It never lay on the ground, " + treasure.state() + ", " + SquadTests.state(thief));
            arena.check(complete(arena, treasure), "It is not back, " + treasure.state() + ", " + SquadTests.state(guard));
            arena.check(lay[0] < 500, "It came back by itself, nobody has fetched it, " + SquadTests.state(guard) + " at " + guard.position().subtract(arena.at(0, 0)) + ", it lay at "
                    + where[0]);
            arena.check(displays(arena) == 0, "Something still lies there");
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "treasure_rules")
    public static void aTreasureCannotGetLost(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(10, 10, GameType.SURVIVAL);
        ServerPlayer creator = arena.player(4, 4, GameType.CREATIVE);
        Squads squads = SquadTests.squads(arena);
        Treasure treasure = chest(arena, 12, 10, null);
        BlockPos pos = treasure.home().pos();
        arena.level.explode(null, pos.getX() + 1.5, pos.getY() + 0.5, pos.getZ() + 0.5, 6.0F, Level.ExplosionInteraction.TNT);
        arena.check(complete(arena, treasure), "An explosion has destroyed it");
        player.setHealth(20.0F);
        // Whoever breaks it has it in his hands afterwards
        player.gameMode.destroyBlock(pos);
        arena.check(treasure.state() == Treasure.State.CARRIED && player.getUUID().equals(treasure.carrier()), "Breaking it does not take it: " + treasure.state());
        arena.check(arena.level.getBlockState(pos).isAir() && arena.itemsAround(Vec3.atCenterOf(pos)).stream().noneMatch(item -> item.getItem().is(Items.DIAMOND)), "The diamonds fell out");
        // He leaves the game with it
        arena.server().getPlayerList().remove(player);
        helper.runAfterDelay(3, () -> {
            arena.check(complete(arena, treasure), "It has disappeared together with the player: " + treasure.state());
            arena.check(squads.treasures().objection(arena.level, pos.below(60)) != null, "Thin air can be a treasure");
            creator.gameMode.destroyBlock(pos);
            arena.check(squads.treasures().all().isEmpty() && arena.level.getBlockState(pos).isAir(), "In creative mode it is still a treasure");
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ Games

    private static void start(Arena arena, Match.Rules rules) {
        Component problem = Match.start(SquadTests.squads(arena), rules, null);
        arena.check(problem == null, "The game does not start: " + (problem == null ? "" : problem.getString()));
    }

    /** Dead ones come back until one team has enough points. Then everybody does what he did before. */
    @GameTest(template = Arena.TEMPLATE, batch = "game_teams", timeoutTicks = 8000)
    public static void aTeamGameHasAWinner(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer watcher = arena.player(12, 2, GameType.CREATIVE);
        for (int i = 0; i < 4; i++) {
            arena.nemesis(i < 2 ? 4 : 20, 8 + i % 2 * 8, Duels.IRON);
        }
        Squads squads = SquadTests.squads(arena);
        squads.command(Group.ALL, Order.about(Duty.GUARD, watcher));
        start(arena, new Match.Rules(Match.Mode.TEAMS, 5, 3, true, Group.ALL, "", false));
        Match match = squads.match();
        arena.check(match != null && squads.all().size() == 2, "Nobody has made two teams");
        squads.base(squads.all().get(0), place(arena, 4, 12));
        squads.base(squads.all().get(1), place(arena, 20, 12));
        List<Vec3> before = new ArrayList<>();
        int[] deaths = {0};
        int[] back = {0};
        boolean[] dead = new boolean[4];
        helper.runAfterDelay(40, () -> {
            arena.check(!match.started(), "There is no countdown");
            Rivals.get(arena.server()).bodies().forEach(body -> before.add(body.position()));
            arena.check(Rivals.get(arena.server()).bodies().stream().noneMatch(body -> body.nemesisBrain().isFighting()), "Somebody has started too early");
        });
        helper.onEachTick(() -> {
            var rivals = Rivals.get(arena.server()).all();
            for (int i = 0; i < 4; i++) {
                NemesisPlayer body = Rivals.get(arena.server()).body(rivals.get(i));
                boolean now = body == null || !body.isAlive();
                deaths[0] += now && !dead[i] ? 1 : 0;
                back[0] += !now && dead[i] ? 1 : 0;
                dead[i] = now;
            }
        });
        helper.succeedWhen(() -> {
            arena.check(squads.match() == null, "It is not over yet, " + deaths[0] + " deaths, " + back[0] + " came back, "
                    + Rivals.get(arena.server()).bodies().stream().map(SquadTests::state).toList());
            arena.check(deaths[0] >= 3 && back[0] >= 1, "Only " + deaths[0] + " deaths, and " + back[0] + " came back");
            arena.check(Rivals.get(arena.server()).all().stream().allMatch(rival -> squads.orderOf(rival).isAbout(watcher.getUUID())), "They have forgotten what they did before");
            ProjectNemesis.LOGGER.info("[Measured] Team game over after {} ticks with {} deaths, {} came back", helper.getTick(), deaths[0], back[0]);
        });
    }

    /** Both teams have a treasure of their own and want that of the others. */
    @GameTest(template = Arena.TEMPLATE, batch = "game_treasure", timeoutTicks = 9000)
    public static void aTreasureGameHasAWinner(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(12, 2, GameType.CREATIVE);
        for (int i = 0; i < 6; i++) {
            arena.nemesis(i % 2 == 0 ? 4 : 20, 8 + i, Duels.IRON);
        }
        Squads squads = SquadTests.squads(arena);
        List<Squad> teams = squads.split(2);
        squads.base(teams.get(0), place(arena, 3, 12));
        squads.base(teams.get(1), place(arena, 20, 12));
        Treasure left = chest(arena, 3, 4, teams.get(0));
        Treasure right = chest(arena, 20, 20, teams.get(1));
        start(arena, new Match.Rules(Match.Mode.TREASURE, 6, 1, true, Group.ALL, "", false));
        boolean[] taken = {false};
        helper.onEachTick(() -> taken[0] |= left.state() == Treasure.State.CARRIED || right.state() == Treasure.State.CARRIED);
        helper.succeedWhen(() -> {
            arena.check(squads.match() == null, "It is not over yet, " + left.state() + ", " + right.state() + ", " + Rivals.get(arena.server()).bodies().stream().map(SquadTests::state).toList());
            arena.check(taken[0], "Nobody has ever touched a treasure");
            arena.check(complete(arena, left) && complete(arena, right), "After the game a treasure is missing: " + left.state() + ", " + right.state());
            arena.check(left.squad() == teams.get(0).id() && right.squad() == teams.get(1).id(), "In a game nobody keeps what he has stolen");
            ProjectNemesis.LOGGER.info("[Measured] Treasure game over after {} ticks", helper.getTick());
        });
    }

    /** One treasure that belongs to nobody: the first team watches over it, the others want it. */
    @GameTest(template = Arena.TEMPLATE, batch = "game_one_treasure", timeoutTicks = 400)
    public static void withOneTreasureTheFirstTeamGuardsIt(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer friend = arena.player(12, 2, GameType.SURVIVAL);
        NemesisPlayer a = arena.nemesis(6, 6, SWORD);
        NemesisPlayer b = arena.nemesis(18, 18, SWORD);
        Squads squads = SquadTests.squads(arena);
        List<Squad> teams = squads.split(2);
        squads.join(friend, teams.get(0));
        Treasure treasure = chest(arena, 12, 12, null);
        start(arena, new Match.Rules(Match.Mode.TREASURE, 5, 3, true, Group.ALL, "", false));
        helper.runAfterDelay(140, () -> {
            arena.check(squads.orderOf(a.rival()).duty() == Duty.PROTECT && squads.orderOf(b.rival()).duty() == Duty.STEAL, "Wrong orders: " + squads.orderOf(a.rival()) + ", " + squads.orderOf(b.rival()));
            arena.check(squads.treasures().protects(friend, treasure), "The player in the first team is no guard");
            squads.stopMatch();
            arena.check(squads.orderOf(a.rival()).duty() == Duty.HUNT && !squads.treasures().protects(friend, treasure), "The game still has an effect");
            helper.succeed();
        });
    }

    /** Waves of monsters. Together they should last a while. */
    @GameTest(template = Arena.TEMPLATE, batch = "game_survival", timeoutTicks = 6000)
    public static void theySurviveWavesOfMonstersForAWhile(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer watcher = arena.player(12, 12, GameType.SPECTATOR);
        arena.move(watcher, arena.outside(0, 0).add(0.0, 12.0, 0.0));
        List<NemesisPlayer> all = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            all.add(arena.nemesis(arena.outside(i * 3 - 3, 0), Duels.IRON));
        }
        arena.level.setDayTime(18000);
        Squads squads = SquadTests.squads(arena);
        start(arena, new Match.Rules(Match.Mode.SURVIVAL, 2, 0, false, Group.ALL, "monsters", false));
        int[] most = {0};
        int[] lasted = {0};
        List<Mob> seen = new ArrayList<>();
        helper.onEachTick(() -> {
            if (squads.match() != null) {
                List<Mob> now = arena.level.getEntitiesOfClass(Mob.class, new AABB(arena.outside(0, 0), arena.outside(0, 0)).inflate(90.0, 60.0, 90.0));
                most[0] = Math.max(most[0], now.size());
                now.stream().filter(mob -> !seen.contains(mob)).forEach(seen::add);
                lasted[0] += all.stream().anyMatch(LivingEntity::isAlive) ? 1 : 0;
            }
        });
        helper.succeedWhen(() -> {
            arena.check(squads.match() == null, "It is not over yet, " + seen.size() + " monsters so far, " + all.stream().map(SquadTests::state).toList());
            arena.check(seen.size() >= 6, "Only " + seen.size() + " monsters came");
            arena.check(lasted[0] > 20 * 45, "All of them were dead after " + lasted[0] / 20 + " seconds");
            arena.check(seen.stream().allMatch(mob -> mob.isRemoved() || !mob.isAlive()), "Monsters of the game are still there");
            ProjectNemesis.LOGGER.info("[Measured] Survival: {} monsters came, at most {} at once, somebody was alive for {} seconds, at the end {}", seen.size(), most[0], lasted[0] / 20,
                    all.stream().filter(LivingEntity::isAlive).map(SquadTests::state).toList());
        });
    }

    /** One of them becomes a giant. All the others stand together against him, whatever team they belong to, and so does a player. */
    @GameTest(template = Arena.TEMPLATE, batch = "game_boss", timeoutTicks = 6000)
    public static void everybodyFightsAgainstTheBoss(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer hero = arena.player(3, 3, GameType.SURVIVAL);
        Arena.toughen(hero);
        NemesisPlayer boss = arena.nemesis(12, 19, new ItemStack(Items.IRON_SWORD));
        List<NemesisPlayer> others = List.of(arena.nemesis(6, 5, Duels.IRON), arena.nemesis(12, 5, Duels.IRON), arena.nemesis(18, 5, Duels.IRON));
        Squads squads = SquadTests.squads(arena);
        Squad red = squads.create();
        // One of them is in the same team as the boss. In this game that does not count.
        squads.join(boss.rival(), red);
        squads.join(others.get(0).rival(), red);
        start(arena, new Match.Rules(Match.Mode.BOSS, 5, 0, false, Group.of(boss.rival()), "", false));
        Match match = squads.match();
        arena.check(boss.rival().id().equals(match.boss()) && boss.getMaxHealth() > 150.0F && boss.getBbHeight() > 3.0F && boss.getHealth() == boss.getMaxHealth(),
                "He is no giant: " + boss.getMaxHealth() + ", " + boss.getBbHeight());
        arena.check(boss.rival().ownPhysique().isNormal(), "He would stay a giant");
        SquadTests.Damage damage = new SquadTests.Damage();
        boolean[] together = {false};
        helper.onEachTick(() -> {
            if (squads.match() != null && match.started()) {
                together[0] |= others.stream().filter(body -> body.nemesisBrain().target() == boss).count() >= 2;
                arena.check(boss.nemesisBrain().target() == null || others.contains(boss.nemesisBrain().target()) || boss.nemesisBrain().target() == hero, "He fights against somebody else");
            }
        });
        helper.succeedWhen(() -> {
            arena.check(squads.match() == null, "It is not over yet: " + SquadTests.state(boss) + ", " + others.stream().map(SquadTests::state).toList());
            arena.check(together[0], "They have not fought against him together");
            for (NemesisPlayer body : others) {
                arena.check(others.stream().allMatch(other -> damage.by(body, other) == 0.0F), "They have hurt each other");
            }
            arena.check(damage.by(others.get(0), boss) > 0.0F, "The one from his own team has spared him");
            arena.check(damage.by(boss, hero) == 0.0F, "He has attacked a player who does not take part");
            arena.check(!boss.isAlive() || boss.getMaxHealth() == 20.0F && boss.getBbHeight() == 1.8F, "He is still a giant");
            arena.check(!boss.isAlive() || others.stream().noneMatch(LivingEntity::isAlive), "Nobody has won");
            ProjectNemesis.LOGGER.info("[Measured] Boss fight over after {} seconds, the boss {}", helper.getTick() / 20, boss.isAlive() ? "has won" : "has lost");
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "game_problems")
    public static void aGameThatMakesNoSenseIsRefused(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        Squads squads = SquadTests.squads(arena);
        arena.check(Match.start(squads, Match.Rules.DEFAULT, null) != null, "A game without anybody");
        arena.nemesis(6, 6);
        arena.check(Match.start(squads, Match.Rules.DEFAULT, null) != null, "One of them cannot fight against himself");
        arena.check(Match.start(squads, new Match.Rules(Match.Mode.TREASURE, 5, 1, true, Group.ALL, "", false), null) != null, "There is no treasure");
        arena.check(Match.start(squads, new Match.Rules(Match.Mode.SURVIVAL, 5, 0, false, Group.ALL, "no_such_mod:no_such_mob", false), null) != null, "There is no such mob");
        arena.check(squads.match() == null, "Something has started");
        start(arena, new Match.Rules(Match.Mode.SURVIVAL, 5, 0, false, Group.ALL, "minecraft:zombie", false));
        Mob late = arena.spawn(EntityType.ZOMBIE, 12, 12);
        arena.check(squads.mayBeThere(late), "An ordinary zombie may not stay");
        late.addTag("projectnemesis_wave");
        arena.check(squads.mayBeThere(late), "It belongs to this game");
        squads.stopMatch();
        arena.check(late.isRemoved() && !squads.mayBeThere(late), "A monster of a game stays after its end");
        helper.succeed();
    }
}
