package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.director.Directors;
import com.projectnemesis.director.Sighting;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.kit.GearKit;
import com.projectnemesis.kit.Kits;
import com.projectnemesis.networking.AppearancePacket;
import com.projectnemesis.networking.DirectorPacket;
import com.projectnemesis.networking.DirectorStatePacket;
import com.projectnemesis.networking.WatchPacket;
import com.projectnemesis.rival.Physique;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Overview;
import com.projectnemesis.squad.Route;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/** The director mode: in and out, their point of view, and everything that can be changed in it. */
@GameTestHolder(ProjectNemesis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DirectorTests {
    private DirectorTests() {
    }

    /** The same way over the network as in the game. */
    private static void press(ServerPlayer player, DirectorPacket.Action action, Consumer<CompoundTag> fill) {
        CompoundTag tag = new CompoundTag();
        fill.accept(tag);
        send(new DirectorPacket(action, tag), DirectorPacket::encode, DirectorPacket::decode).carryOut(player);
    }

    private static <T> T send(T packet, BiConsumer<T, FriendlyByteBuf> encode, Function<FriendlyByteBuf, T> decode) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        encode.accept(packet, buffer);
        T arrived = decode.apply(buffer);
        int left = buffer.readableBytes();
        buffer.release();
        if (left > 0) {
            throw new IllegalStateException(left + " bytes too many in " + packet);
        }
        return arrived;
    }

    private static Consumer<CompoundTag> about(NemesisPlayer body) {
        return tag -> tag.putUUID("Nemesis", body.rival().id());
    }

    private static Directors directors(Arena arena) {
        return Rivals.get(arena.server()).directors();
    }

    /** What is left of him after the world was closed and opened again. */
    private static Rival saved(Arena arena, NemesisPlayer body) {
        return Rivals.load(arena.server(), Rivals.get(arena.server()).save(new CompoundTag())).byId(body.rival().id());
    }

    /** Something in the first place of an inventory, the way it is written into a kit. */
    private static ListTag inHand(ItemStack stack) {
        CompoundTag tag = stack.save(new CompoundTag());
        tag.putByte("Slot", (byte) 0);
        ListTag list = new ListTag();
        list.add(tag);
        return list;
    }

    private static ServerPlayer director(Arena arena, double x, double z) {
        ServerPlayer player = arena.player(x, z, GameType.CREATIVE);
        press(player, DirectorPacket.Action.TOGGLE, tag -> { });
        arena.check(directors(arena).directs(player) && player.isSpectator(), "He is not in director mode");
        return player;
    }

    // ------------------------------------------------------------------ In and out

    @GameTest(template = Arena.TEMPLATE, batch = "director_in_and_out", timeoutTicks = 200)
    public static void everybodyGetsBackWhatHeHad(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.TOOL_FOR_EVERYONE.set(false);
        Directors directors = directors(arena);
        ServerPlayer survivor = arena.player(6, 6, GameType.SURVIVAL);
        press(survivor, DirectorPacket.Action.TOGGLE, tag -> { });
        arena.check(!directors.directs(survivor) && !survivor.isSpectator(), "Somebody in survival mode can do it without any rights");

        // Now somebody in survival mode who may do it, like the owner of the server
        directors.enter(survivor);
        arena.check(survivor.isSpectator(), "He does not fly");
        survivor.teleportTo(arena.level, arena.at(18, 18).x, arena.at(0, 0).y + 9.0, arena.at(18, 18).z, 50.0F, 20.0F);
        press(survivor, DirectorPacket.Action.LEAVE, tag -> { });
        arena.check(survivor.gameMode.getGameModeForPlayer() == GameType.SURVIVAL && survivor.position().distanceTo(arena.at(6, 6)) < 0.5, "He is not where he was, or no survivor: " + survivor.position());
        arena.check(!directors.directs(survivor) && survivor.getPersistentData().getAllKeys().stream().noneMatch(key -> key.contains("director")), "Something is left behind");

        // Whoever can fly anyway stays where he is
        ServerPlayer builder = director(arena, 12, 12);
        Vec3 up = arena.at(16, 8, 16);
        builder.teleportTo(arena.level, up.x, up.y, up.z, 0.0F, 0.0F);
        press(builder, DirectorPacket.Action.TOGGLE, tag -> { });
        arena.check(builder.isCreative() && builder.getAbilities().flying && builder.position().distanceTo(up) < 0.1, "He has moved, or falls down: " + builder.position());

        // Leaves the game in between
        directors.enter(survivor);
        survivor.teleportTo(arena.level, up.x, up.y, up.z, 0.0F, 0.0F);
        CompoundTag crashed = survivor.getPersistentData().copy();
        arena.server().getPlayerList().remove(survivor);
        arena.check(survivor.gameMode.getGameModeForPlayer() == GameType.SURVIVAL && survivor.position().distanceTo(arena.at(6, 6)) < 0.5, "He would come back as a spectator");

        // The game has crashed in between: a spectator with an old note joins
        ServerPlayer back = arena.player(16, 6, GameType.SPECTATOR);
        back.getPersistentData().merge(crashed);
        directors.loggedIn(back);
        arena.check(back.gameMode.getGameModeForPlayer() == GameType.SURVIVAL && back.position().distanceTo(arena.at(6, 6)) < 0.5, "After a crash he is still a spectator");

        // Somebody gives him another game mode
        directors.enter(back);
        back.setGameMode(GameType.ADVENTURE);
        helper.runAfterDelay(3, () -> {
            arena.check(!directors.directs(back) && back.gameMode.getGameModeForPlayer() == GameType.ADVENTURE, "He is still a director");
            helper.succeed();
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "director_rights", timeoutTicks = 100)
    public static void aGuestCannotChangeAnything(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer guest = arena.player(12, 12, GameType.SURVIVAL);
        NemesisPlayer body = arena.nemesis(6, 6);
        Squads squads = SquadTests.squads(arena);
        BlockPos block = helper.absolutePos(new BlockPos(16, Arena.FLOOR - 1, 16));
        for (DirectorPacket.Action action : DirectorPacket.Action.values()) {
            press(guest, action, tag -> {
                tag.putUUID("Nemesis", body.rival().id());
                tag.putLong("Pos", block.asLong());
                tag.put("Physique", new Physique(500.0F, 3.0F, 2.0F, 5.0F, true).save());
                tag.put("Route", new Route(Level.OVERWORLD, List.of(block), Route.End.STAY, true).save());
                tag.putFloat("Health", 1.0F);
                tag.putString("Character", Personality.values()[1].name());
            });
        }
        arena.check(body.rival().physique().isNormal() && body.rival().route() == null && body.getHealth() == 20.0F && squads.treasures().all().isEmpty()
                && squads.rivals().all().size() == 1 && body.position().distanceTo(arena.at(6, 6)) < 0.5 && body.rival().personality() == Personality.BERSERKER, "A guest has changed something");
        helper.succeed();
    }

    /** Packets that make no sense, or come from a client that has been changed. */
    @GameTest(template = Arena.TEMPLATE, batch = "director_nonsense", timeoutTicks = 100)
    public static void nonsenseDoesNoHarm(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = director(arena, 12, 12);
        NemesisPlayer body = arena.nemesis(6, 6);
        for (DirectorPacket.Action action : DirectorPacket.Action.values()) {
            if (action == DirectorPacket.Action.TOGGLE || action == DirectorPacket.Action.LEAVE) {
                continue;
            }
            press(player, action, tag -> { });
            press(player, action, tag -> tag.putUUID("Nemesis", UUID.randomUUID()));
            press(player, action, tag -> {
                tag.putUUID("Nemesis", body.rival().id());
                tag.putLong("Pos", new BlockPos(20_000_000, 5000, 5).asLong());
                tag.putInt("Team", -7);
                tag.putString("Kit", "There is no such kit");
                tag.putInt("Step", -5000);
                CompoundTag physique = new CompoundTag();
                physique.putFloat("Health", Float.NaN);
                physique.putFloat("Size", 1.0E9F);
                physique.putFloat("Speed", Float.NEGATIVE_INFINITY);
                physique.putFloat("Strength", -3.0F);
                tag.put("Physique", physique);
                CompoundTag route = new CompoundTag();
                route.putString("Dimension", "Not A World!");
                route.putLongArray("Points", new long[]{new BlockPos(30_000_000, 3000, 0).asLong()});
                route.putString("End", "???");
                tag.put("Route", route);
                tag.putFloat("Health", Float.NaN);
                tag.putInt("Food", 100_000);
                tag.putString("Character", "nobody");
            });
        }
        Physique physique = body.rival().physique();
        arena.check(physique.health() == 20.0F && physique.size() == Physique.LARGEST && physique.speed() == 1.0F && physique.strength() == 0.0F, "Impossible values: " + physique);
        arena.check(Float.isFinite(body.getHealth()) && body.getHealth() > 0.0F && body.getFoodData().getFoodLevel() <= 20 && body.rival().route() == null,
                "Something is broken: health " + body.getHealth() + ", food " + body.getFoodData().getFoodLevel() + ", route " + body.rival().route());
        helper.runAfterDelay(40, () -> {
            arena.check(body.isAlive() && directors(arena).directs(player), "He is dead, or the mode is over");
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ Their point of view

    @GameTest(template = Arena.TEMPLATE, batch = "director_view", timeoutTicks = 600)
    public static void seesThroughHisEyes(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(1);
        NemesisConfig.MAX_RETURN.set(1);
        NemesisConfig.RETURN_DISTANCE.set(16);
        Directors directors = directors(arena);
        ServerPlayer player = director(arena, 12, 12);
        NemesisPlayer body = arena.nemesis(6, 6, Duels.IRON);
        Rival rival = body.rival();
        SquadTests.squads(arena).command(Group.ALL, Order.of(Duty.REST));
        press(player, DirectorPacket.Action.WATCH, about(body));
        helper.startSequence()
                .thenWaitUntil(() -> arena.check(player.getCamera() == body, "He does not see through his eyes"))
                .thenExecute(() -> {
                    WatchPacket packet = send(WatchPacket.of(body, new WatchPacket.Memory()), WatchPacket::encode, WatchPacket::decode);
                    arena.check(packet.health() == body.getHealth() && packet.most() == 20.0F && packet.belt() != null && packet.belt().size() == 10
                            && packet.belt().stream().anyMatch(stack -> stack.is(Items.IRON_SWORD)), "He does not see what he has: " + packet);
                    body.hurt(arena.level.damageSources().genericKill(), 10_000.0F);
                })
                .thenWaitUntil(() -> arena.check(SquadTests.squads(arena).rivals().body(rival) != body, "He is still here"))
                .thenExecute(() -> arena.check(rival.id().equals(directors.watching(player)) && player.isSpectator(), "The view has ended with his death"))
                .thenWaitUntil(() -> {
                    NemesisPlayer next = SquadTests.squads(arena).rivals().body(rival);
                    arena.check(next != null && next.isAlive() && player.getCamera() == next, "He does not see through the eyes of the one who has come back");
                })
                .thenIdle(5)
                // What the game does if somebody presses the key for sneaking
                .thenExecute(() -> player.setCamera(player))
                .thenIdle(3)
                .thenExecute(() -> {
                    arena.check(directors.watching(player) == null && player.getCamera() == player && directors.directs(player), "The key for sneaking does not bring him back to himself");
                    NemesisPlayer next = SquadTests.squads(arena).rivals().body(rival);
                    press(player, DirectorPacket.Action.FLY_TO, about(next));
                    double distance = player.getEyePosition().distanceTo(next.getEyePosition());
                    arena.check(distance > 4.0 && distance < 14.0 && player.getLookAngle().dot(next.getEyePosition().subtract(player.getEyePosition()).normalize()) > 0.97, "He does not look at him from " + distance);
                    press(player, DirectorPacket.Action.WATCH, about(next));
                })
                .thenIdle(3)
                .thenExecute(() -> press(player, DirectorPacket.Action.LEAVE, tag -> { }))
                .thenExecute(() -> arena.check(player.getCamera() == player && player.isCreative(), "His eyes are still somewhere else"))
                .thenSucceed();
    }

    /** He is in another dimension, and then he goes through a portal. Whoever looks through his eyes goes along. */
    @GameTest(template = Arena.TEMPLATE, batch = "director_portal", timeoutTicks = 600)
    public static void theViewGoesThroughThePortal(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerLevel nether = arena.server().getLevel(Level.NETHER);
        if (nether == null) {
            ProjectNemesis.LOGGER.warn("[Measured] This test world has no Nether");
            helper.succeed();
            return;
        }
        Directors directors = directors(arena);
        ServerPlayer player = director(arena, 12, 12);
        NemesisPlayer body = arena.nemesis(6, 6, Duels.IRON);
        Arena.toughen(body);
        SquadTests.squads(arena).command(Group.ALL, Order.of(Duty.REST));
        body.handleInsidePortal(body.blockPosition());
        body.setPortalCooldown();
        body.changeDimension(nether);
        arena.check(body.level() == nether && player.level() == arena.level, "He has not gone to the Nether");
        press(player, DirectorPacket.Action.WATCH, about(body));
        Runnable looks = () -> arena.check(player.getCamera() == body && player.level() == body.level() && body.rival().id().equals(directors.watching(player)),
                "He does not see through his eyes in " + body.level().dimension().location());
        helper.startSequence()
                .thenWaitUntil(looks)
                .thenIdle(15)
                .thenExecute(looks)
                .thenExecute(() -> body.teleportTo(arena.level, arena.at(6, 6).x, arena.at(6, 6).y, arena.at(6, 6).z, 0.0F, 0.0F))
                .thenExecute(() -> arena.check(body.level() == arena.level, "He has not come back"))
                .thenWaitUntil(looks)
                .thenIdle(15)
                .thenExecute(looks)
                .thenExecute(() -> press(player, DirectorPacket.Action.LEAVE, tag -> { }))
                .thenExecute(() -> arena.check(player.getCamera() == player && player.isCreative() && !directors.directs(player), "He does not get out of it"))
                .thenSucceed();
    }

    /** What the director sees of everybody arrives the same way at the client. */
    @GameTest(template = Arena.TEMPLATE, batch = "director_state", timeoutTicks = 400)
    public static void theDirectorSeesWhereTheyAreGoing(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.wall(11, 1, 11, 19);
        ServerPlayer player = director(arena, 12, 12);
        ServerPlayer prey = arena.player(18, 4, GameType.SURVIVAL);
        Arena.toughen(prey);
        NemesisPlayer body = arena.nemesis(4, 4);
        Squads squads = SquadTests.squads(arena);
        Squad team = squads.create();
        squads.join(body.rival(), team);
        BlockPos block = helper.absolutePos(new BlockPos(16, Arena.FLOOR, 18));
        arena.level.setBlockAndUpdate(block, Blocks.GOLD_BLOCK.defaultBlockState());
        press(player, DirectorPacket.Action.TREASURE, tag -> {
            tag.putLong("Pos", block.asLong());
            tag.putInt("Team", team.id());
        });
        BlockPos base = helper.absolutePos(new BlockPos(20, Arena.FLOOR, 20));
        press(player, DirectorPacket.Action.BASE, tag -> {
            tag.putLong("Pos", base.asLong());
            tag.putInt("Team", team.id());
        });
        squads.command(Group.ALL, Order.HUNT);
        helper.succeedWhen(() -> {
            DirectorStatePacket state = send(DirectorStatePacket.of(player, squads.rivals(), null), DirectorStatePacket::encode, DirectorStatePacket::decode);
            Sighting one = state.everybody().get(0);
            arena.check(state.active() && state.watching() == null && state.everybody().size() == 1 && one.id().equals(body.rival().id()) && one.here() && one.alive() && one.awake()
                    && one.place().distanceTo(body.position()) < 0.01, "Wrong state: " + state);
            arena.check(state.marks().size() == 2 && state.marks().stream().allMatch(mark -> mark.team() == team.id() && !mark.away())
                    && state.marks().stream().filter(mark -> mark.id() != null).count() == 1, "The treasure or the base is missing: " + state.marks());
            arena.check(one.goal() != null && one.path().size() >= 2 && one.target() != null && one.target().distanceTo(prey.position()) < 1.0, "Nobody knows where he is going: " + one);
            arena.check(Overview.write(player).getList("Nemesis", Tag.TAG_COMPOUND).size() == 1, "The panel has nothing about him: " + Overview.write(player).getAllKeys());
        });
    }

    // ------------------------------------------------------------------ Placing

    @GameTest(template = Arena.TEMPLATE, batch = "director_places", timeoutTicks = 200)
    public static void placesThemAndMovesThem(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        Kits.get().remove("Director kit");
        ServerPlayer player = director(arena, 12, 12);
        Squads squads = SquadTests.squads(arena);
        Squad red = squads.create();
        Kits.get().put(new GearKit("Director kit", inHand(new ItemStack(Items.GOLDEN_AXE))));
        // A slab lies there
        BlockPos slab = helper.absolutePos(new BlockPos(8, Arena.FLOOR, 8));
        arena.level.setBlockAndUpdate(slab, Blocks.STONE_SLAB.defaultBlockState());
        press(player, DirectorPacket.Action.PLACE, tag -> {
            tag.putLong("Pos", slab.asLong());
            tag.putInt("Team", red.id());
            tag.putString("Kit", "Director kit");
            tag.putBoolean("Asleep", true);
        });
        arena.check(squads.rivals().bodies().size() == 1, "Nobody is there");
        NemesisPlayer first = squads.rivals().bodies().get(0);
        arena.check(first.rival().squad() == red.id() && first.getInventory().countItem(Items.GOLDEN_AXE) == 1 && !squads.awake(first.rival()), "He has the wrong team or gear, or does not sleep");
        arena.check(Math.abs(first.getY() - slab.getY() - 0.5) < 0.1 && first.position().distanceTo(Vec3.atBottomCenterOf(slab)) < 0.8, "He does not stand on the slab: " + first.position());
        BlockPos other = helper.absolutePos(new BlockPos(16, Arena.FLOOR, 8));
        press(player, DirectorPacket.Action.PLACE, tag -> tag.putLong("Pos", other.asLong()));
        arena.check(squads.rivals().bodies().size() == 2, "The second one is missing");
        NemesisPlayer second = squads.rivals().bodies().stream().filter(body -> body != first).findFirst().orElseThrow();
        arena.check(second.rival().squad() == 0 && squads.awake(second.rival()), "The second one should be awake and have no team");

        BlockPos corner = helper.absolutePos(new BlockPos(20, Arena.FLOOR, 20));
        press(player, DirectorPacket.Action.PUT, tag -> {
            tag.putUUID("Nemesis", first.rival().id());
            tag.putLong("Pos", corner.asLong());
        });
        arena.check(first.position().distanceTo(Vec3.atBottomCenterOf(corner)) < 0.8, "He was not put there: " + first.position());

        // The same button makes it an ordinary block again
        BlockPos block = helper.absolutePos(new BlockPos(4, Arena.FLOOR, 18));
        arena.level.setBlockAndUpdate(block, Blocks.GOLD_BLOCK.defaultBlockState());
        for (int i = 1; i >= 0; i--) {
            press(player, DirectorPacket.Action.TREASURE, tag -> tag.putLong("Pos", block.asLong()));
            arena.check(squads.treasures().all().size() == i && arena.level.getBlockState(block).is(Blocks.GOLD_BLOCK), "Wrong number of treasures");
        }
        press(player, DirectorPacket.Action.CHARACTER, tag -> {
            tag.putUUID("Nemesis", second.rival().id());
            tag.putString("Character", Personality.values()[2].name());
        });
        arena.check(second.rival().personality() == Personality.values()[2], "His character has not changed");
        Kits.get().remove("Director kit");
        helper.succeed();
    }

    // ------------------------------------------------------------------ Paths

    private static void route(ServerPlayer player, NemesisPlayer body, Route route) {
        press(player, DirectorPacket.Action.ROUTE, tag -> {
            tag.putUUID("Nemesis", body.rival().id());
            if (route != null) {
                tag.put("Route", route.save());
            }
        });
    }

    private static List<BlockPos> points(GameTestHelper helper, int... coordinates) {
        List<BlockPos> points = new ArrayList<>();
        for (int i = 0; i < coordinates.length; i += 2) {
            points.add(helper.absolutePos(new BlockPos(coordinates[i], Arena.FLOOR, coordinates[i + 1])));
        }
        return points;
    }

    private static double away(NemesisPlayer body, BlockPos point) {
        return Vec3.atBottomCenterOf(point).distanceTo(body.position());
    }

    /** He goes around the wall the way somebody has drawn, past the player he would like to hunt, and only then after him. */
    @GameTest(template = Arena.TEMPLATE, batch = "director_path", timeoutTicks = 900)
    public static void aPathComesBeforeHisOrder(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = director(arena, 12, 12);
        ServerPlayer prey = arena.player(12, 12, GameType.SURVIVAL);
        Arena.toughen(prey);
        NemesisPlayer body = arena.nemesis(3, 3, new ItemStack(Items.IRON_SWORD));
        List<BlockPos> points = points(helper, 3, 20, 20, 20, 20, 3);
        route(player, body, new Route(arena.level.dimension(), points, Route.End.CARRY_ON, true));
        List<BlockPos> reached = new ArrayList<>();
        helper.onEachTick(() -> {
            if (reached.size() < points.size() && away(body, points.get(reached.size())) < 2.0) {
                reached.add(points.get(reached.size()));
            }
            arena.check(reached.size() == points.size() || prey.getHealth() == prey.getMaxHealth(), "He has attacked before he was at the end of his path, after " + reached.size() + " points");
        });
        helper.succeedWhen(() -> {
            arena.check(reached.size() == points.size(), "He has reached " + reached.size() + " points, " + body.nemesisBrain().hunter().activity());
            arena.check(body.rival().route() == null, "His path is still there");
            arena.check(prey.getHealth() < prey.getMaxHealth(), "He does not go on with his order");
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "director_path_ends", timeoutTicks = 1600)
    public static void staysAtTheEndOrWalksInCircles(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = director(arena, 12, 12);
        Arena.toughen(arena.player(12, 2, GameType.SURVIVAL));
        NemesisPlayer guard = arena.nemesis(3, 6);
        NemesisPlayer patrol = arena.nemesis(6, 14);
        SquadTests.squads(arena).command(Group.ALL, Order.of(Duty.REST));
        List<BlockPos> there = points(helper, 20, 6);
        List<BlockPos> circle = points(helper, 6, 14, 18, 14, 18, 20, 6, 20);
        route(player, guard, new Route(arena.level.dimension(), there, Route.End.STAY, true));
        route(player, patrol, new Route(arena.level.dimension(), circle, Route.End.LOOP, false));
        int[] rounds = {0};
        int[] step = {0};
        int[] stood = {0};
        double[] fastest = {0.0};
        Vec3[] before = {patrol.position()};
        helper.onEachTick(() -> {
            int now = patrol.rival().step();
            if (now < step[0]) {
                rounds[0]++;
            }
            step[0] = now;
            fastest[0] = Math.max(fastest[0], patrol.position().subtract(before[0]).horizontalDistance());
            before[0] = patrol.position();
            stood[0] = away(guard, there.get(0)) < 1.5 ? stood[0] + 1 : 0;
        });
        helper.succeedWhen(() -> {
            arena.check(stood[0] > 200, "He does not stay there: " + stood[0] + " ticks, " + away(guard, there.get(0)) + " away, " + guard.nemesisBrain().hunter().activity());
            arena.check(rounds[0] >= 2, "He has walked " + rounds[0] + " rounds, now to " + patrol.rival().step());
            arena.check(fastest[0] < 0.25, "He should take his time, but moves " + fastest[0] + " blocks per tick");
            arena.check(guard.nemesisBrain().hunter().activity() == Hunter.Activity.ON_ROUTE, "Nobody can see what he does: " + guard.nemesisBrain().hunter().activity());
            // Saved and loaded with the world
            Rival again = saved(arena, patrol);
            arena.check(patrol.rival().route().equals(again.route()) && again.step() == patrol.rival().step(), "His path is not saved");
            route(player, patrol, null);
            arena.check(patrol.rival().route() == null, "It cannot be deleted");
        });
    }

    // ------------------------------------------------------------------ His body

    @GameTest(template = Arena.TEMPLATE, batch = "director_body", timeoutTicks = 200)
    public static void hisBodyCanBeChanged(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer player = director(arena, 12, 12);
        NemesisPlayer body = arena.nemesis(6, 12);
        Rivals rivals = Rivals.get(arena.server());
        SquadTests.squads(arena).command(Group.ALL, Order.of(Duty.REST));
        double usual = body.getAttributeValue(Attributes.MOVEMENT_SPEED);
        body.setHealth(10.0F);
        Physique giant = new Physique(300.0F, 3.0F, 1.5F, 4.0F, true);
        press(player, DirectorPacket.Action.PHYSIQUE, tag -> {
            tag.putUUID("Nemesis", body.rival().id());
            tag.put("Physique", giant.save());
        });
        arena.check(body.getMaxHealth() == 300.0F && Math.abs(body.getHealth() - 150.0F) < 1.0F, "He has " + body.getHealth() + " of " + body.getMaxHealth());
        arena.check(Math.abs(body.getBbHeight() - 5.4F) < 0.01F && Math.abs(body.getBbWidth() - 1.8F) < 0.01F && Math.abs(body.getEyeHeight() - 4.86F) < 0.05F,
                "He is " + body.getBbWidth() + " x " + body.getBbHeight() + " with eyes at " + body.getEyeHeight());
        arena.check(Math.abs(body.getEntityReach() - 9.0) < 0.01 && Math.abs(body.getAttributeValue(Attributes.MOVEMENT_SPEED) - usual * 1.5) < 0.001,
                "He reaches " + body.getEntityReach());
        press(player, DirectorPacket.Action.VITALS, tag -> {
            tag.putUUID("Nemesis", body.rival().id());
            tag.putFloat("Health", 42.0F);
            tag.putInt("Food", 7);
        });
        arena.check(body.getHealth() == 42.0F && body.getFoodData().getFoodLevel() == 7, "His health or hunger has not changed");
        arena.check(saved(arena, body).physique().equals(giant), "It is not saved");
        AppearancePacket packet = send(new AppearancePacket(body.rival().id(), Appearance.DEFAULT, true, 3.0F), AppearancePacket::encode, AppearancePacket::decode);
        arena.check(packet.size() == 3.0F && packet.off(), "The clients do not know how large he is");

        // The last half heart nobody can take from him
        body.invulnerableTime = 0;
        helper.runAfterDelay(70, () -> {
            body.hurt(arena.level.damageSources().magic(), 10_000.0F);
            arena.check(body.isAlive() && body.getHealth() > 0.0F, "He is dead");
            rivals.shape(body.rival(), Physique.NORMAL);
            arena.check(body.getMaxHealth() == 20.0F && body.getBbHeight() == 1.8F && body.getEntityReach() == 3.0 && body.maxUpStep() == 0.6F, "He is not normal again");
            body.invulnerableTime = 0;
            body.hurt(arena.level.damageSources().magic(), 10_000.0F);
            arena.check(!body.isAlive(), "Now he should be dead");
            helper.succeed();
        });
    }

    /** One giant against three of the usual size. All of them have to cope with it. */
    @GameTest(template = Arena.TEMPLATE, batch = "director_giant", timeoutTicks = 1500)
    public static void aGiantFightsAgainstAll(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(600);
        director(arena, 12, 12);
        NemesisPlayer giant = arena.nemesis(12, 18, new ItemStack(Items.IRON_SWORD));
        Squads squads = SquadTests.squads(arena);
        Squad boss = squads.create();
        Squad heroes = squads.create();
        squads.join(giant.rival(), boss);
        List<NemesisPlayer> small = List.of(arena.nemesis(6, 5, Duels.IRON), arena.nemesis(12, 5, Duels.IRON), arena.nemesis(18, 5, Duels.IRON));
        small.forEach(body -> squads.join(body.rival(), heroes));
        squads.rivals().shape(giant.rival(), new Physique(200.0F, 2.5F, 1.1F, 1.5F, false));
        squads.command(Group.ALL, Order.of(Duty.BATTLE));
        SquadTests.Damage damage = new SquadTests.Damage();
        helper.succeedWhen(() -> {
            arena.check(!giant.isAlive() || small.stream().noneMatch(LivingEntity::isAlive), "They are still fighting: " + SquadTests.state(giant) + " " + small.stream().map(SquadTests::state).toList());
            float taken = 0.0F;
            float given = 0.0F;
            for (NemesisPlayer body : small) {
                taken += damage.by(body, giant);
                given += damage.by(giant, body);
            }
            ProjectNemesis.LOGGER.info("[Measured] Giant: did {} damage, took {}, {}", given, taken, giant.isAlive() ? "has won" : "has lost");
            arena.check(taken >= 20.0F && given >= 20.0F, "That was no real fight: the giant took " + taken + " and did " + given);
        });
    }

    /** Half as large and much faster. */
    @GameTest(template = Arena.TEMPLATE, batch = "director_dwarf", timeoutTicks = 900)
    public static void aSmallOneFindsHisWayToo(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        arena.wall(11, 1, 11, 19);
        director(arena, 12, 12);
        NemesisPlayer dwarf = arena.nemesis(4, 4, new ItemStack(Items.IRON_SWORD));
        SquadTests.squads(arena).rivals().shape(dwarf.rival(), new Physique(20.0F, 0.5F, 1.6F, 1.0F, false));
        Zombie zombie = arena.spawn(EntityType.ZOMBIE, 18, 4);
        SquadTests.squads(arena).command(Group.ALL, Order.about(Duty.ATTACK, zombie));
        helper.succeedWhen(() -> arena.check(!zombie.isAlive(), "The zombie is still alive with " + zombie.getHealth() + ", " + SquadTests.state(dwarf)));
    }
}
