package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Teams and orders: fighting each other, one target for all, bodyguards, hunting friends, and being switched off. */
@GameTestHolder(ProjectNemesis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SquadTests {
    private static final ItemStack SWORD = new ItemStack(Items.IRON_SWORD);

    private SquadTests() {
    }

    /** Writes down who has hurt whom. */
    static final class Damage {
        private final Map<UUID, Map<UUID, Float>> done = new HashMap<>();

        Damage() {
            Arena.listen(LivingDamageEvent.class, event -> {
                Entity attacker = event.getSource().getEntity();
                if (attacker != null && attacker != event.getEntity() && event.getAmount() > 0.0F) {
                    this.done.computeIfAbsent(attacker.getUUID(), id -> new HashMap<>()).merge(event.getEntity().getUUID(), event.getAmount(), Float::sum);
                }
            });
        }

        float by(Entity attacker, Entity victim) {
            return this.done.getOrDefault(attacker.getUUID(), Map.of()).getOrDefault(victim.getUUID(), 0.0F);
        }
    }

    static Squads squads(Arena arena) {
        return Squads.get(arena.server());
    }

    static String state(NemesisPlayer body) {
        LivingEntity prey = body.nemesisBrain().prey();
        return body.getGameProfile().getName() + " " + body.nemesisBrain().hunter().activity() + (prey == null ? "" : " after " + prey.getName().getString() + " at "
                + Math.round(prey.distanceTo(body) * 10.0F) / 10.0F) + " health " + Math.round(body.getHealth());
    }

    // ------------------------------------------------------------------ Against each other

    /** The player who has set this up is in creative mode and watches. */
    @GameTest(template = Arena.TEMPLATE, batch = "team_battle", timeoutTicks = 3000)
    public static void twoTeamsFightEachOtherWhileThePlayerWatches(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(600);
        ServerPlayer creator = arena.player(12, 2, GameType.CREATIVE);
        ServerPlayer watcher = arena.player(12, 3, GameType.SPECTATOR);
        List<NemesisPlayer> all = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            all.add(arena.nemesis(i % 2 == 0 ? 4 : 20, 8 + i * 3, Duels.IRON));
        }
        Squads squads = squads(arena);
        List<Squad> teams = squads.split(2);
        squads.command(Group.ALL, Order.of(Duty.BATTLE));
        arena.check(teams.size() == 2 && all.get(0).rival().squad() != all.get(1).rival().squad() && all.get(0).rival().squad() == all.get(2).rival().squad(), "Wrong teams");
        Damage damage = new Damage();
        int[] ticks = {0};
        helper.onEachTick(() -> ticks[0]++);
        helper.runAfterDelay(5, () -> {
            PlayerTeam shown = arena.server().getScoreboard().getPlayersTeam(all.get(0).getScoreboardName());
            arena.check(shown != null && shown.getColor() == teams.get(0).color() && !shown.isAllowFriendlyFire(), "Nobody can see his team");
            arena.check(all.get(0).isAlliedTo(all.get(2)) && !all.get(0).isAlliedTo(all.get(1)), "Friends and enemies are mixed up");
        });
        helper.succeedWhen(() -> {
            Set<Integer> left = new HashSet<>();
            all.stream().filter(LivingEntity::isAlive).forEach(body -> left.add(body.rival().squad()));
            arena.check(left.size() == 1, "They are still fighting: " + all.stream().map(SquadTests::state).toList());
            for (NemesisPlayer a : all) {
                for (NemesisPlayer b : all) {
                    arena.check(a == b || a.rival().squad() != b.rival().squad() || damage.by(a, b) == 0.0F, "Friends have hurt each other");
                }
                arena.check(damage.by(a, creator) == 0.0F && damage.by(a, watcher) == 0.0F, "The players who watch were hurt");
            }
            ProjectNemesis.LOGGER.info("[Measured] Team battle decided after {} seconds, left: {}", ticks[0] / 20, all.stream().filter(LivingEntity::isAlive).map(SquadTests::state).toList());
        });
    }

    /** Whoever has no team fights for himself. */
    @GameTest(template = Arena.TEMPLATE, batch = "free_for_all", timeoutTicks = 3000)
    public static void withoutTeamsEverybodyFightsForHimself(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(600);
        arena.player(2, 2, GameType.CREATIVE);
        List<NemesisPlayer> all = List.of(arena.nemesis(6, 6, Duels.IRON), arena.nemesis(18, 6, Duels.IRON), arena.nemesis(12, 18, Duels.IRON));
        squads(arena).command(Group.ALL, Order.of(Duty.BATTLE));
        int[] after = {0};
        helper.succeedWhen(() -> {
            List<NemesisPlayer> alive = all.stream().filter(LivingEntity::isAlive).toList();
            arena.check(alive.size() == 1, "They are still fighting: " + all.stream().map(SquadTests::state).toList());
            arena.check(++after[0] > 60, "Now he should calm down");
            arena.check(alive.get(0).nemesisBrain().prey() == null && !alive.get(0).nemesisBrain().isFighting(), "He still fights against " + alive.get(0).nemesisBrain().prey());
        });
    }

    // ------------------------------------------------------------------ Together

    @GameTest(template = Arena.TEMPLATE, batch = "one_target", timeoutTicks = 3000)
    public static void allOfThemFightOneMobTogether(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(2, 2, GameType.CREATIVE);
        List<NemesisPlayer> all = List.of(arena.nemesis(4, 6, Duels.IRON), arena.nemesis(4, 12, Duels.IRON), arena.nemesis(4, 18, Duels.IRON));
        IronGolem golem = arena.spawn(EntityType.IRON_GOLEM, 19, 12);
        Squads squads = squads(arena);
        squads.command(Group.ALL, Order.of(Duty.REST));
        squads.command(Group.ALL, Order.about(Duty.ATTACK, golem));
        Damage damage = new Damage();
        int[] together = {0};
        int[] ticks = {0};
        helper.onEachTick(() -> {
            ticks[0]++;
            together[0] = Math.max(together[0], (int) all.stream().filter(body -> body.nemesisBrain().isFighting() && body.nemesisBrain().target() == golem).count());
        });
        helper.succeedWhen(() -> {
            arena.check(!golem.isAlive(), "It is still alive with " + golem.getHealth() + ": " + all.stream().map(SquadTests::state).toList());
            arena.check(together[0] == 3, "Only " + together[0] + " of them fought at the same time");
            // Within half a second after a hit the next one does no damage, so not every blow of theirs counts
            arena.check(all.stream().filter(body -> damage.by(body, golem) > 0.0F).count() >= 2, "Only one of them did any damage");
            for (NemesisPlayer body : all) {
                arena.check(body.hands().swings() >= 2, state(body) + " has not helped");
                all.forEach(other -> arena.check(damage.by(body, other) == 0.0F, "Friends have hurt each other"));
            }
            arena.check(squads.standing().duty() == Duty.REST, "They do not go on with what they did before: " + squads.standing());
            ProjectNemesis.LOGGER.info("[Measured] Three of them beat an iron golem in {} seconds, damage {}: {}", ticks[0] / 20, all.stream().map(body -> damage.by(body, golem)).toList(),
                    all.stream().map(SquadTests::state).toList());
        });
    }

    // ------------------------------------------------------------------ Bodyguards

    @GameTest(template = Arena.TEMPLATE, batch = "guards_mobs", timeoutTicks = 2000)
    public static void bodyguardsKeepMonstersAway(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(12, 12, GameType.SURVIVAL);
        List<NemesisPlayer> guards = List.of(arena.nemesis(11, 9, Duels.IRON), arena.nemesis(13, 15, Duels.IRON));
        squads(arena).command(Group.ALL, Order.about(Duty.GUARD, player));
        Damage damage = new Damage();
        List<Zombie> zombies = new ArrayList<>();
        // Whoever has just joined cannot be hurt for three seconds
        helper.runAfterDelay(70, () -> {
            for (int i = 0; i < 4; i++) {
                Zombie zombie = arena.spawn(EntityType.ZOMBIE, i % 2 == 0 ? 2 : 22, i < 2 ? 2 : 22);
                zombie.setBaby(false);
                zombie.setTarget(player);
                zombies.add(zombie);
            }
        });
        helper.succeedWhen(() -> {
            arena.check(zombies.size() == 4 && zombies.stream().noneMatch(LivingEntity::isAlive), "There are still zombies: " + guards.stream().map(SquadTests::state).toList());
            arena.check(player.isAlive() && player.getHealth() >= 10.0F, "The player has only " + player.getHealth() + " health left");
            guards.forEach(guard -> arena.check(damage.by(guard, player) == 0.0F, "A bodyguard has hurt the one he guards"));
            ProjectNemesis.LOGGER.info("[Measured] Two bodyguards against four zombies: the player still has {} health", player.getHealth());
        });
    }

    /** Without the order all of them would hunt the player. */
    @GameTest(template = Arena.TEMPLATE, batch = "guards_hunter", timeoutTicks = 2400)
    public static void bodyguardsFightANemesisWhoHuntsTheirPlayer(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(600);
        ServerPlayer player = arena.player(14, 12, GameType.SURVIVAL);
        Arena.toughen(player);
        NemesisPlayer guard = arena.nemesis(16, 14, Duels.IRON);
        NemesisPlayer second = arena.nemesis(16, 10, Duels.IRON);
        NemesisPlayer hunter = arena.nemesis(3, 12, Duels.IRON);
        Squads squads = squads(arena);
        squads.command(Group.of(guard.rival()), Order.about(Duty.GUARD, player));
        squads.command(Group.of(second.rival()), Order.about(Duty.GUARD, player));
        Damage damage = new Damage();
        helper.succeedWhen(() -> {
            arena.check(!hunter.isAlive(), "The hunter is still alive: " + state(hunter) + ", " + state(guard) + ", " + state(second));
            arena.check(damage.by(guard, hunter) > 0.0F && damage.by(second, hunter) > 0.0F, "Not both of them have helped");
            arena.check(damage.by(guard, player) + damage.by(second, player) + damage.by(guard, second) + damage.by(second, guard) == 0.0F, "They have hurt the wrong ones");
        });
    }

    /** Whoever is a guest does not break the walls of a house, even if he has a pickaxe and wants to get in. */
    @GameTest(template = Arena.TEMPLATE, batch = "guards_polite", timeoutTicks = 700)
    public static void bodyguardsDoNotBreakIntoTheHouse(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.fill(Blocks.OAK_PLANKS, 9, Arena.FLOOR, 9, 15, Arena.FLOOR + 3, 15);
        arena.fill(Blocks.AIR, 10, Arena.FLOOR, 10, 14, Arena.FLOOR + 2, 14);
        ServerPlayer player = arena.player(12, 12, GameType.CREATIVE);
        NemesisPlayer guard = arena.nemesis(4, 12, SWORD, new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.IRON_AXE), new ItemStack(Items.COBBLESTONE, 64));
        NemesisPlayer idler = arena.nemesis(12, 20, SWORD, new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.IRON_AXE), new ItemStack(Items.COBBLESTONE, 64));
        squads(arena).command(Group.of(guard.rival()), Order.about(Duty.GUARD, player));
        helper.runAfterDelay(600, () -> {
            for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(9, Arena.FLOOR, 9), new BlockPos(15, Arena.FLOOR + 3, 15))) {
                boolean inside = pos.getX() > 9 && pos.getX() < 15 && pos.getZ() > 9 && pos.getZ() < 15 && pos.getY() < Arena.FLOOR + 3;
                arena.check(inside || helper.getBlockState(pos).is(Blocks.OAK_PLANKS), "There is a hole in the wall at " + pos.toShortString() + ", " + state(guard) + ", " + state(idler));
            }
            arena.check(guard.distanceTo(player) < 14.0F, "He has run away, distance " + guard.distanceTo(player));
            helper.succeed();
        });
    }

    /** Somebody on a village path is a little lower than a whole block, so for the game he stands inside of it. */
    @GameTest(template = Arena.TEMPLATE, batch = "guards_paths", timeoutTicks = 1500)
    public static void bodyguardsWalkOverPathsWithoutDamage(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        net.minecraft.world.level.block.Block[] low = {Blocks.DIRT_PATH, Blocks.SOUL_SAND, Blocks.MUD, Blocks.DIRT_PATH};
        for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(1, Arena.FLOOR - 1, 1), new BlockPos(22, Arena.FLOOR - 1, 22))) {
            helper.setBlock(pos, low[Math.floorMod(pos.getX() / 3 + pos.getZ() / 4, low.length)]);
        }
        // One step up on the way, also made of it
        arena.fill(Blocks.DIRT_PATH, 11, Arena.FLOOR, 1, 13, Arena.FLOOR, 22);
        ServerPlayer player = arena.player(3.5, 3.5, GameType.CREATIVE);
        NemesisPlayer guard = arena.nemesis(5.5, 5.5, SWORD, new ItemStack(Items.IRON_SHOVEL), new ItemStack(Items.COBBLESTONE, 32));
        squads(arena).command(Group.ALL, Order.about(Duty.GUARD, player));
        NemesisConfig.GUARDS_CATCH_UP.set(false);
        double[][] places = {{20.5, 20.5}, {3.5, 20.5}, {20.5, 3.5}};
        int[] reached = {0};
        helper.runAfterDelay(80, () -> arena.move(player, arena.at(places[0][0], Arena.FLOOR - 0.0625, places[0][1])));
        helper.onEachTick(() -> {
            if (helper.getTick() > 90 && reached[0] < places.length && guard.distanceTo(player) < 6.5F) {
                reached[0]++;
                ProjectNemesis.LOGGER.info("[Measured] Over the paths to place {} at tick {}", reached[0], helper.getTick());
                if (reached[0] < places.length) {
                    arena.move(player, arena.at(places[reached[0]][0], Arena.FLOOR - 0.0625, places[reached[0]][1]));
                }
            }
        });
        helper.succeedWhen(() -> {
            arena.check(reached[0] == places.length, "He does not follow, " + reached[0] + " places reached, " + state(guard) + ", distance " + guard.distanceTo(player));
            for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(1, Arena.FLOOR - 1, 1), new BlockPos(22, Arena.FLOOR - 1, 22))) {
                boolean covered = pos.getX() >= 11 && pos.getX() <= 13;
                arena.check(covered || helper.getBlockState(pos).is(low[Math.floorMod(pos.getX() / 3 + pos.getZ() / 4, low.length)]), "He has broken the ground at " + pos.toShortString());
                arena.check(!covered || helper.getBlockState(pos.above()).is(Blocks.DIRT_PATH), "He has broken the step at " + pos.toShortString());
            }
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "guards_follow", timeoutTicks = 2400)
    public static void bodyguardsStayWithTheirPlayer(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(0, 0, GameType.CREATIVE);
        arena.move(player, arena.outside(0, 0));
        NemesisPlayer guard = arena.nemesis(arena.outside(-3, 0), SWORD);
        squads(arena).command(Group.ALL, Order.about(Duty.GUARD, player));
        double[] farthest = {0.0};
        int[] ticks = {0};
        helper.onEachTick(() -> {
            int tick = ticks[0]++;
            if (tick >= 60 && tick < 460) {
                // A walk of 80 blocks at normal speed
                Vec3 spot = arena.outside((tick - 60) * 0.2, 0);
                player.setDeltaMovement(0.2, 0.0, 0.0);
                arena.move(player, spot);
                farthest[0] = Math.max(farthest[0], tick > 160 ? guard.distanceTo(player) : 0.0);
            } else if (tick == 700) {
                arena.check(guard.distanceTo(player) < 8.0F, "He was left behind, " + state(guard) + ", distance " + guard.distanceTo(player));
                arena.check(farthest[0] < 14.0, "He was " + farthest[0] + " blocks away during the walk");
                // Now a journey that nobody can follow on foot
                arena.move(player, arena.outside(400, 0));
            }
        });
        helper.succeedWhen(() -> {
            arena.check(ticks[0] > 720 && guard.distanceTo(player) < 9.0F, "He has not caught up, distance " + guard.distanceTo(player));
            ProjectNemesis.LOGGER.info("[Measured] The bodyguard was at most {} blocks behind, and caught up after a teleport within {} ticks", farthest[0], ticks[0] - 700);
        });
    }

    // ------------------------------------------------------------------ Players

    /** Version 1.0 only followed players in creative mode and did nothing else. */
    @GameTest(template = Arena.TEMPLATE, batch = "ignores_creative", timeoutTicks = 400)
    public static void doesNotRunAfterPlayersInCreativeOrSpectatorMode(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer creator = arena.player(20, 4, GameType.CREATIVE);
        ServerPlayer watcher = arena.player(20, 20, GameType.SPECTATOR);
        NemesisPlayer nemesis = arena.nemesis(5, 12, SWORD);
        helper.onEachTick(() -> {
            arena.check(nemesis.nemesisBrain().prey() == null, "He goes after " + nemesis.nemesisBrain().prey());
            arena.check(!nemesis.nemesisBrain().isFighting() && nemesis.hands().swings() == 0, "He fights");
        });
        helper.runAfterDelay(300, () -> {
            arena.check(creator.getHealth() == 20.0F && watcher.getHealth() == 20.0F, "Somebody was hurt");
            helper.succeed();
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "hunts_friends", timeoutTicks = 2400)
    public static void huntsTheFriendsOfThePlayerAsWell(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer host = arena.player(12, 2, GameType.CREATIVE);
        ServerPlayer first = arena.player(18, 8, GameType.SURVIVAL);
        ServerPlayer second = arena.player(18, 18, GameType.SURVIVAL);
        List<NemesisPlayer> all = List.of(arena.nemesis(4, 8, SWORD), arena.nemesis(4, 18, SWORD));
        helper.succeedWhen(() -> {
            arena.check(first.isDeadOrDying() && second.isDeadOrDying(), "Not everybody was hunted: " + first.getHealth() + " and " + second.getHealth() + ", "
                    + all.stream().map(SquadTests::state).toList());
            arena.check(host.getHealth() == 20.0F, "The host in creative mode was hurt");
            arena.check(all.stream().allMatch(LivingEntity::isAlive), "They fought each other");
        });
    }

    /** A friend of the player joins a team and is spared by it, but not by the others. */
    @GameTest(template = Arena.TEMPLATE, batch = "players_in_teams", timeoutTicks = 2400)
    public static void playersCanBelongToATeam(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer friend = arena.player(12, 12, GameType.SURVIVAL);
        Arena.toughen(friend);
        PlayerTeam before = arena.server().getScoreboard().addPlayerTeam("before");
        arena.server().getScoreboard().addPlayerToTeam(friend.getScoreboardName(), before);
        NemesisPlayer mate = arena.nemesis(9, 12, Duels.IRON);
        NemesisPlayer enemy = arena.nemesis(20, 12, Duels.IRON);
        Squads squads = squads(arena);
        Squad ours = squads.create();
        Squad theirs = squads.create();
        squads.join(friend, ours);
        squads.join(mate.rival(), ours);
        squads.join(enemy.rival(), theirs);
        squads.command(Group.ALL, Order.of(Duty.BATTLE));
        Damage damage = new Damage();
        float[] health = {0.0F};
        helper.runAfterDelay(70, () -> {
            health[0] = mate.getHealth();
            friend.attack(mate);
        });
        helper.runAfterDelay(72, () -> arena.check(damage.by(friend, mate) == 0.0F, "He can hurt his own team"));
        helper.succeedWhen(() -> {
            arena.check(damage.by(enemy, friend) > 0.0F || !enemy.isAlive(), "The other team leaves him alone");
            arena.check(damage.by(mate, enemy) > 0.0F, "His own team does nothing");
            arena.check(damage.by(mate, friend) == 0.0F, "His own team has hurt him");
            squads.remove(ours);
            squads.remove(theirs);
            arena.check(arena.server().getScoreboard().getPlayersTeam(friend.getScoreboardName()) == before, "He is not back in the team he was in before");
            arena.server().getScoreboard().removePlayerTeam(before);
        });
    }

    // ------------------------------------------------------------------ On and off

    @GameTest(template = Arena.TEMPLATE, batch = "off_and_on", timeoutTicks = 900)
    public static void canBeSwitchedOffAndOnAgain(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(18, 12, GameType.SURVIVAL);
        Arena.toughen(player);
        NemesisPlayer nemesis = arena.nemesis(6, 12, SWORD);
        Vec3[] place = {null};
        Mob[] zombie = {null};
        Damage damage = new Damage();
        // Whoever has just joined cannot be hurt for three seconds
        helper.startSequence().thenIdle(3).thenExecute(() -> {
            arena.command("nemesis off");
            place[0] = nemesis.position();
        }).thenIdle(30).thenExecute(() -> {
            place[0] = nemesis.position();
            zombie[0] = arena.spawn(EntityType.ZOMBIE, 8, 12);
        }).thenIdle(100).thenExecute(() -> {
            arena.check(nemesis.position().distanceTo(place[0]) < 0.3, "He moves although he is off");
            arena.check(Rivals.get(arena.server()).body(nemesis.rival()) == nemesis, "He is gone");
            arena.check(nemesis.nemesisBrain().hunter().activity() == Hunter.Activity.OFF, "He is " + nemesis.nemesisBrain().hunter().activity());
            arena.check(!nemesis.hurt(arena.level.damageSources().playerAttack(player), 5.0F) && nemesis.getHealth() == 20.0F, "He can be hurt although he is off");
            arena.check(zombie[0].getTarget() != nemesis, "A zombie attacks somebody who is switched off");
            arena.check(damage.by(nemesis, player) == 0.0F, "He has hurt the player");
            arena.check(!nemesis.getDisplayName().getString().equals(nemesis.rival().name()), "Nobody can see that he is off");
            zombie[0].discard();
            arena.command("nemesis on");
        }).thenWaitUntil(() -> {
            arena.check(damage.by(nemesis, player) > 0.0F, "He does not hunt again, " + state(nemesis));
            arena.check(nemesis.getDisplayName().getString().equals(nemesis.rival().name()), "His name still says that he is off");
        }).thenSucceed();
    }

    /** One of them, a whole team, and those who come later. */
    @GameTest(template = Arena.TEMPLATE, batch = "off_groups")
    public static void groupsCanBeSwitchedOff(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(2, 2, GameType.CREATIVE);
        Squads squads = squads(arena);
        Rival a = arena.nemesis(6, 6).rival();
        Rival b = arena.nemesis(6, 12).rival();
        Rival c = arena.nemesis(6, 18).rival();
        Squad team = squads.create();
        squads.join(b, team);
        squads.wake(Group.of(a), false);
        arena.check(!squads.awake(a) && squads.awake(b) && squads.awake(c), "Not only the first one is off");
        squads.wake(Group.of(team), false);
        arena.check(!squads.awake(a) && !squads.awake(b) && squads.awake(c), "The team is not off");
        squads.wake(Group.of(a), true);
        arena.check(squads.awake(a) && !squads.awake(b), "The first one is not on again");
        squads.wake(Group.ALL, false);
        Rival late = arena.nemesis(12, 12).rival();
        arena.check(!squads.awake(a) && !squads.awake(late), "Somebody is still on");
        squads.wake(Group.of(late), true);
        arena.check(squads.awake(late) && !squads.awake(a) && !squads.awake(b) && !squads.awake(c), "Not only the last one is on again");
        squads.wake(Group.ALL, true);
        arena.check(squads.awake(a) && squads.awake(b) && squads.awake(c) && squads.awake(late), "Not everybody is on again");
        helper.succeed();
    }

    // ------------------------------------------------------------------ Surviving without a game

    /** Lava comes closer row by row. Nothing tells him that lava is dangerous except his own eyes. */
    @GameTest(template = Arena.TEMPLATE, batch = "flees_from_lava", timeoutTicks = 900)
    public static void runsFromAFloodOfLava(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        Vec3 corner = arena.outside(-20, -20);
        ServerPlayer watcher = arena.player(12, 12, GameType.SPECTATOR);
        arena.move(watcher, arena.outside(10, 0).add(0, 10, 0));
        NemesisPlayer nemesis = arena.nemesis(arena.outside(0, 0), SWORD);
        squads(arena).command(Group.ALL, Order.of(Duty.SURVIVE));
        BlockPos start = BlockPos.containing(corner);
        int[] row = {0};
        helper.onEachTick(() -> {
            if (row[0] < 26 && helper.getTick() % 12 == 0) {
                int x = row[0]++;
                BlockPos.betweenClosed(start.offset(x, -1, 0), start.offset(x, -1, 40))
                        .forEach(pos -> arena.level.setBlock(pos, Blocks.LAVA.defaultBlockState(), 2));
            }
            arena.check(!nemesis.isInLava() && nemesis.isAlive(), "The lava has got him at " + nemesis.position().subtract(corner) + " when it was at " + row[0] + ", " + state(nemesis));
        });
        helper.runAfterDelay(500, () -> {
            double ahead = nemesis.getX() - (start.getX() + row[0]);
            ProjectNemesis.LOGGER.info("[Measured] He is {} blocks ahead of the lava, {}", ahead, state(nemesis));
            arena.check(ahead > 1.0 || Math.abs(nemesis.getZ() - (start.getZ() + 20)) > 21.0, "He stands in the middle of it");
            helper.succeed();
        });
    }

    /** All of them want to go through the same door at the same moment. */
    @GameTest(template = Arena.TEMPLATE, batch = "crowd_at_a_door", timeoutTicks = 400)
    public static void severalOfThemGetThroughADoor(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer ward = arena.player(20, 12, GameType.SURVIVAL);
        arena.fill(Blocks.STONE_BRICKS, 12, Arena.FLOOR, 1, 12, Arena.FLOOR + 4, 22);
        arena.fill(Blocks.AIR, 12, Arena.FLOOR, 12, 12, Arena.FLOOR + 1, 12);
        List<NemesisPlayer> guards = new ArrayList<>();
        // Two of them stand side by side in front of it, so that each of them pushes the other one against the frame
        guards.add(arena.nemesis(11.7, 12.22, SWORD));
        guards.add(arena.nemesis(11.7, 12.78, SWORD));
        guards.add(arena.nemesis(8, 11.5, SWORD));
        guards.add(arena.nemesis(8, 13.5, SWORD));
        squads(arena).command(Group.ALL, Order.about(Duty.GUARD, ward));
        helper.succeedWhen(() -> {
            long through = guards.stream().filter(body -> body.getX() > arena.at(13, 0, 0).x).count();
            arena.check(through == guards.size(), "Only " + through + " of them got through, " + guards.stream().map(SquadTests::state).toList());
            ProjectNemesis.LOGGER.info("[Measured] Four of them have gone through a door after {} ticks", helper.getTick());
        });
    }

    /** Too many for him alone, so he has to run. */
    @GameTest(template = Arena.TEMPLATE, batch = "flees_from_mobs", timeoutTicks = 900)
    public static void runsFromMonstersThatAreTooStrong(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(12, 12, GameType.SPECTATOR);
        arena.loadAround(arena.outside(0, 0), 9);
        NemesisPlayer nemesis = arena.nemesis(arena.outside(0, 0), SWORD, new ItemStack(Items.COOKED_BEEF, 16));
        squads(arena).command(Group.ALL, Order.of(Duty.SURVIVE));
        List<Mob> mobs = new ArrayList<>();
        helper.runAfterDelay(65, () -> {
            for (int i = 0; i < 9; i++) {
                Mob mob = arena.spawn(EntityType.VINDICATOR, 12, 12);
                Vec3 place = arena.outside(-14, i * 2 - 8);
                mob.moveTo(place.x, place.y, place.z, 0.0F, 0.0F);
                mob.setTarget(nemesis);
                mobs.add(mob);
            }
        });
        boolean[] fled = {false};
        helper.onEachTick(() -> fled[0] |= nemesis.nemesisBrain().hunter().activity() == Hunter.Activity.FLEEING);
        helper.runAfterDelay(500, () -> {
            double closest = mobs.stream().filter(LivingEntity::isAlive).mapToDouble(mob -> mob.distanceTo(nemesis)).min().orElse(99.0);
            ProjectNemesis.LOGGER.info("[Measured] After 22 seconds against nine vindicators: {}, closest {} blocks, {} dead", state(nemesis), closest,
                    mobs.stream().filter(mob -> !mob.isAlive()).count());
            arena.check(fled[0], "He never thought of running");
            arena.check(nemesis.isAlive(), "They have killed him");
            helper.succeed();
        });
    }

    /** Keeps the land on the way of a wave loaded. */
    private static void keepLoaded(Arena arena, Vec3 from, Vec3 to, boolean loaded) {
        Vec3 way = to.subtract(from);
        for (int i = 0; i <= 40; i++) {
            BlockPos pos = BlockPos.containing(from.add(way.scale(i / 40.0)));
            arena.level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, loaded);
        }
    }

    /** It is far too wide to run away from it. */
    @GameTest(template = Arena.TEMPLATE, batch = "hides_from_wave", timeoutTicks = 2400)
    public static void hidesInTheGroundFromAWave(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        Vec3 middle = arena.outside(0, 0);
        BlockPos base = BlockPos.containing(middle);
        // The ground of the test world is only three blocks deep, so he gets a hill
        BlockPos.betweenClosed(base.offset(-9, 0, -9), base.offset(9, 11, 9)).forEach(pos -> arena.level.setBlock(pos, Blocks.DIRT.defaultBlockState(), 2));
        arena.player(12, 12, GameType.SPECTATOR);
        Vec3 top = middle.add(0.0, 12.0, 0.0);
        NemesisPlayer nemesis = arena.nemesis(top, SWORD, new ItemStack(Items.IRON_SHOVEL), new ItemStack(Items.COBBLESTONE, 16));
        squads(arena).command(Group.ALL, Order.of(Duty.SURVIVE));
        Vec3 from = top.add(-150.0, 0.0, 0.0);
        Vec3 to = top.add(150.0, 0.0, 0.0);
        keepLoaded(arena, from, to, true);
        TestWave[] wave = {null};
        int[] log = {0, 0, 0};
        helper.onEachTick(() -> {
            if (helper.getTick() == 70) {
                wave[0] = TestWave.start(arena.level, from, new Vec3(0.4, 0.0, 0.0));
            }
            if (wave[0] == null || wave[0].isRemoved()) {
                return;
            }
            wave[0].roll();
            Hunter.Activity activity = nemesis.nemesisBrain().hunter().activity();
            if (activity == Hunter.Activity.HIDING && log[0] == 0) {
                log[0] = (int) helper.getTick();
                ProjectNemesis.LOGGER.info("[Measured] He begins to dig when the wave is {} blocks away", wave[0].ahead(nemesis.position()));
            }
            BlockPos lid = nemesis.blockPosition().above(2);
            if (log[1] == 0 && nemesis.getY() < top.y - 4.5 && !arena.level.getBlockState(lid).isAir()) {
                log[1] = (int) helper.getTick();
                ProjectNemesis.LOGGER.info("[Measured] The hole is closed after {} ticks, the wave is {} blocks away", log[1] - log[0], wave[0].ahead(nemesis.position()));
            }
            arena.check(nemesis.isAlive(), "It has got him, " + state(nemesis));
            if (wave[0].ahead(top) < -140.0) {
                wave[0].discard();
                log[2] = (int) helper.getTick();
                arena.check(log[0] > 0, "He never thought of hiding, " + state(nemesis));
                arena.check(log[1] > 0, "He did not close the hole, " + state(nemesis));
                arena.check(nemesis.getHealth() > 15.0F, "It has hurt him, " + state(nemesis));
            }
        });
        helper.succeedWhen(() -> {
            arena.check(log[2] > 0, "It is not over yet");
            // Perhaps he digs through the side of the hill, that is a good way out as well
            int surface = arena.level.getHeight(Heightmap.Types.MOTION_BLOCKING, nemesis.getBlockX(), nemesis.getBlockZ());
            arena.check(nemesis.getY() > surface - 0.6 && nemesis.nemesisBrain().hunter().activity() != Hunter.Activity.HIDING, "He does not come out, " + state(nemesis) + " at " + (nemesis.getY() - top.y));
            ProjectNemesis.LOGGER.info("[Measured] He is out again {} ticks after it was over", helper.getTick() - log[2]);
            keepLoaded(arena, from, to, false);
        });
    }

    /** Some holes are not deep enough. He notices that, and uses the time down there to get healthy again. */
    @GameTest(template = Arena.TEMPLATE, batch = "hides_deeper", timeoutTicks = 1500)
    public static void digsDeeperAndHealsIfSomethingReachesHim(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        Vec3 middle = arena.outside(0, 0);
        BlockPos base = BlockPos.containing(middle);
        BlockPos.betweenClosed(base.offset(-9, 0, -9), base.offset(9, 19, 9)).forEach(pos -> arena.level.setBlock(pos, Blocks.DIRT.defaultBlockState(), 2));
        arena.player(12, 12, GameType.SPECTATOR);
        Vec3 top = middle.add(0.0, 20.0, 0.0);
        NemesisPlayer nemesis = arena.nemesis(top, SWORD, new ItemStack(Items.IRON_SHOVEL), new ItemStack(Items.COBBLESTONE, 16), new ItemStack(Items.GOLDEN_APPLE, 2));
        squads(arena).command(Group.ALL, Order.of(Duty.SURVIVE));
        Vec3 from = top.add(-150.0, 0.0, 0.0);
        Vec3 to = top.add(150.0, 0.0, 0.0);
        keepLoaded(arena, from, to, true);
        TestWave[] wave = {null};
        double[] hit = {0.0, 0.0};
        helper.onEachTick(() -> {
            if (helper.getTick() == 70) {
                wave[0] = TestWave.start(arena.level, from, new Vec3(0.4, 0.0, 0.0));
            }
            if (wave[0] == null || wave[0].isRemoved()) {
                return;
            }
            wave[0].roll();
            if (hit[0] == 0.0 && nemesis.getY() < top.y - 4.5 && nemesis.onGround() && !arena.level.getBlockState(nemesis.blockPosition().above(2)).isAir()) {
                hit[0] = nemesis.getY();
                hit[1] = helper.getTick();
                nemesis.hurt(arena.level.damageSources().explosion(null, null), 12.0F);
            }
            arena.check(wave[0].ahead(top) > -140.0, "It is over and he is still at " + (nemesis.getY() - top.y) + ", hit at " + (hit[0] - top.y) + ", " + state(nemesis));
        });
        helper.succeedWhen(() -> {
            arena.check(hit[0] != 0.0, "He has not hidden yet, " + state(nemesis));
            arena.check(nemesis.getY() < hit[0] - 3.5 && nemesis.onGround() && !arena.level.getBlockState(nemesis.blockPosition().above(2)).isAir(),
                    "He is not any deeper, " + (nemesis.getY() - hit[0]) + ", " + state(nemesis));
            arena.check(nemesis.getHealth() > 14.0F, "He does not heal himself, " + state(nemesis));
            ProjectNemesis.LOGGER.info("[Measured] {} ticks after the blow he is {} blocks deeper and has {} health", helper.getTick() - (long) hit[1], hit[0] - nemesis.getY(), nemesis.getHealth());
            wave[0].discard();
            keepLoaded(arena, from, to, false);
        });
    }

    /** Close to the edge of its way he runs instead. */
    @GameTest(template = Arena.TEMPLATE, batch = "runs_from_wave", timeoutTicks = 1500)
    public static void runsOutOfTheWayOfAWave(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        Vec3 middle = arena.outside(0, 0);
        ServerPlayer watcher = arena.player(12, 12, GameType.SPECTATOR);
        arena.move(watcher, middle.add(0.0, 20.0, 0.0));
        NemesisPlayer nemesis = arena.nemesis(middle, SWORD, new ItemStack(Items.IRON_SHOVEL), new ItemStack(Items.COBBLESTONE, 16));
        squads(arena).command(Group.ALL, Order.of(Duty.SURVIVE));
        Vec3 from = middle.add(-170.0, 0.0, 85.0);
        Vec3 to = from.add(330.0, 0.0, 0.0);
        arena.loadAround(middle, 6);
        keepLoaded(arena, from, to, true);
        TestWave[] wave = {null};
        boolean[] hid = {false};
        helper.onEachTick(() -> {
            if (helper.getTick() == 70) {
                wave[0] = TestWave.start(arena.level, from, new Vec3(0.3, 0.0, 0.0));
            }
            if (wave[0] == null || wave[0].isRemoved()) {
                return;
            }
            wave[0].roll();
            hid[0] |= nemesis.nemesisBrain().hunter().activity() == Hunter.Activity.HIDING;
            if (helper.getTick() % 40 == 0) {
                ProjectNemesis.LOGGER.info("[Measured] The wave is {} blocks away, he is {} aside, {}", Math.round(wave[0].ahead(nemesis.position())), Math.round(wave[0].aside(nemesis.position())),
                        state(nemesis));
            }
            arena.check(nemesis.isAlive(), "It has got him, " + state(nemesis));
            if (wave[0].ahead(nemesis.position()) < -40.0) {
                double aside = wave[0].aside(nemesis.position());
                wave[0].discard();
                keepLoaded(arena, from, to, false);
                ProjectNemesis.LOGGER.info("[Measured] The wave has passed {} blocks beside him, health {}", aside, nemesis.getHealth());
                arena.check(!hid[0], "He has dug himself in although he could have run");
                arena.check(aside > TestWave.LANE && nemesis.getHealth() == 20.0F, "He did not get out of its way, " + aside + " aside, " + state(nemesis));
                helper.succeed();
            }
        });
    }

    /** Whoever breaks nothing still gets out of a grave. */
    @GameTest(template = Arena.TEMPLATE, batch = "locked_in", timeoutTicks = 2400)
    public static void digsHimselfOutOfAGrave(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(20, 20, GameType.CREATIVE);
        arena.fill(Blocks.DIRT, 4, Arena.FLOOR, 4, 10, Arena.FLOOR + 6, 10);
        arena.fill(Blocks.AIR, 7, Arena.FLOOR + 3, 7, 7, Arena.FLOOR + 4, 7);
        NemesisPlayer nemesis = arena.nemesis(arena.at(7.5, Arena.FLOOR + 3, 7.5), SWORD, new ItemStack(Items.IRON_SHOVEL), new ItemStack(Items.COBBLESTONE, 16));
        squads(arena).command(Group.ALL, Order.of(Duty.REST));
        Vec3 grave = nemesis.position();
        helper.succeedWhen(() -> {
            arena.check(nemesis.position().distanceTo(grave) > 3.0, "He is still in there, " + state(nemesis));
            ProjectNemesis.LOGGER.info("[Measured] Out of the grave after {} ticks", helper.getTick());
        });
    }

    // ------------------------------------------------------------------ Saving

    @GameTest(template = Arena.TEMPLATE, batch = "saves_teams")
    public static void teamsAndOrdersSurviveARestart(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(2, 2, GameType.CREATIVE);
        NemesisPlayer nemesis = arena.nemesis(12, 12);
        Squads squads = squads(arena);
        Squad team = squads.create();
        squads.rename(team, "The Tall Ones");
        squads.base(team, GlobalPos.of(arena.level.dimension(), new BlockPos(1, 2, 3)));
        squads.join(player, team);
        squads.join(nemesis.rival(), team);
        squads.command(Group.of(team), Order.about(Duty.GUARD, player));
        squads.command(Group.of(nemesis.rival()), Order.of(Duty.SURVIVE));
        squads.wake(Group.of(nemesis.rival()), false);
        helper.setBlock(new BlockPos(20, Arena.FLOOR, 20), Blocks.GOLD_BLOCK);
        squads.treasures().mark(arena.level, helper.absolutePos(new BlockPos(20, Arena.FLOOR, 20)), player, team);
        var saved = squads.save();
        Squads loaded = new Squads(arena.server(), Rivals.get(arena.server()));
        loaded.load(saved);
        arena.check(loaded.save().equals(saved), "Something has changed: " + saved + " -> " + loaded.save());
        arena.check(loaded.all().size() == 1 && loaded.treasures().all().size() == 1, "Something is missing");
        arena.check(loaded.all().get(0).order().isAbout(player.getUUID()) && loaded.all().get(0).players().containsKey(player.getUUID()), "Wrong order or members");
        helper.succeed();
    }

    /** What version 1.0 has written, with somebody who was set on a mob. */
    @GameTest(template = Arena.TEMPLATE, batch = "old_world")
    public static void worldsOfVersionOneStillWork(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        UUID id = UUID.randomUUID();
        UUID mob = UUID.randomUUID();
        var tag = new net.minecraft.nbt.CompoundTag();
        tag.putInt("DataVersion", 1);
        var list = new net.minecraft.nbt.ListTag();
        var entry = new net.minecraft.nbt.CompoundTag();
        entry.putUUID("Id", id);
        entry.put("Appearance", new com.projectnemesis.customization.Appearance("Varok", "#FF5555", true, "", com.projectnemesis.customization.Appearance.Arms.AUTO).save());
        entry.putString("Personality", "HUNTER");
        entry.putString("State", "PRESENT");
        entry.putUUID("MobPrey", mob);
        entry.putInt("Deaths", 3);
        list.add(entry);
        tag.put("Rivals", list);
        tag.putBoolean("EverAppeared", true);
        Rivals old = Rivals.load(arena.server(), tag);
        Rival rival = old.byId(id);
        arena.check(rival != null && rival.name().equals("Varok") && rival.deaths() == 3, "He was lost");
        arena.check(old.squads().awake(rival) && old.squads().all().isEmpty(), "He is switched off or in a team");
        arena.check(old.squads().orderOf(rival).duty() == Duty.ATTACK && old.squads().orderOf(rival).isAbout(mob) && old.squads().orderOf(rival).next().duty() == Duty.HUNT,
                "He has forgotten what he had to do: " + old.squads().orderOf(rival));
        helper.succeed();
    }

    /** Even far away from everything he comes when he is called. */
    @GameTest(template = Arena.TEMPLATE, batch = "called")
    public static void comesWhenHeIsCalled(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(4, 4, GameType.CREATIVE);
        Rivals rivals = Rivals.get(arena.server());
        NemesisPlayer nemesis = arena.nemesis(20, 20, SWORD);
        arena.check(rivals.call(nemesis.rival(), arena.level, arena.at(8, 8)) == nemesis && nemesis.position().distanceTo(arena.at(8, 8)) < 1.0, "He did not come");
        rivals.dismiss(nemesis.rival());
        NemesisPlayer again = rivals.call(nemesis.rival(), arena.level, arena.at(10, 10));
        arena.check(again != null && again.rival() == nemesis.rival() && again.getInventory().countItem(Items.IRON_SWORD) == 1, "He did not come back");
        helper.succeed();
    }

    /** Places for real players are not taken away by anybody else. */
    @GameTest(template = Arena.TEMPLATE, batch = "makes_room")
    public static void nobodyFindsTheServerFullBecauseOfThem(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.player(4, 4, GameType.CREATIVE);
        helper.runAfterDelay(3, () -> {
            int before = arena.server().getPlayerList().getMaxPlayers();
            arena.nemesis(12, 12);
            arena.nemesis(14, 12);
            helper.runAfterDelay(3, () -> {
                arena.check(arena.server().getPlayerList().getMaxPlayers() == before + 2, "There are " + arena.server().getPlayerList().getMaxPlayers() + " places, before " + before);
                helper.succeed();
            });
        });
    }

    /** Somebody who plays like a human against somebody who is guarded. The guards have to be better than nothing. */
    @GameTest(template = Arena.TEMPLATE, batch = "guards_player", timeoutTicks = 3000)
    public static void bodyguardsFightPlayersWhoAttack(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = arena.player(16, 12, GameType.SURVIVAL);
        Arena.toughen(player);
        List<NemesisPlayer> guards = List.of(arena.nemesis(17, 10, Duels.IRON), arena.nemesis(17, 14, Duels.IRON));
        squads(arena).command(Group.ALL, Order.about(Duty.GUARD, player));
        Style style = new Style();
        Puppet attacker = arena.puppet(4, 12, style, Duels.IRON);
        helper.runAfterDelay(80, () -> {
            arena.move(attacker, arena.at(14.5, 12));
            attacker.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, SWORD.copy());
            attacker.attack(player);
        });
        helper.succeedWhen(() -> {
            arena.check(helper.getTick() > 85 && attacker.isDeadOrDying(), "The attacker has got away with it, " + guards.stream().map(SquadTests::state).toList());
            arena.check(guards.stream().allMatch(LivingEntity::isAlive), "A guard has died");
        });
    }
}
