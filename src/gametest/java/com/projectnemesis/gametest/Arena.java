package com.projectnemesis.gametest;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.mojang.authlib.GameProfile;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.rival.StarterGear;
import com.projectnemesis.squad.GearChoice;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Squads;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * One test, alone in a walled arena of 24 x 24 blocks. Every test runs in a batch of its own, so nobody sees the
 * players or monsters of another test. All positions are relative to the arena, 1 to 22 is inside the wall.
 */
final class Arena {
    static final String TEMPLATE = "arena";
    /** Height at which one stands on the floor. */
    static final int FLOOR = 2;

    private static final List<Object> LISTENERS = new ArrayList<>();
    private static final List<ChunkPos> LOADED = new ArrayList<>();
    private static int playerCount;
    private static boolean detached;

    final GameTestHelper helper;
    final ServerLevel level;

    private Arena(GameTestHelper helper) {
        this.helper = helper;
        this.level = helper.getLevel();
    }

    /** Clears whatever a failed test may have left behind and sets the same conditions for everyone. */
    static Arena enter(GameTestHelper helper) {
        Arena arena = new Arena(helper);
        LISTENERS.forEach(MinecraftForge.EVENT_BUS::unregister);
        LISTENERS.clear();
        LOADED.forEach(pos -> arena.level.setChunkForced(pos.x, pos.z, false));
        LOADED.clear();
        settingsInMemory();
        MinecraftServer server = arena.level.getServer();
        Rivals rivals = Rivals.get(server);
        Squads squads = rivals.squads();
        squads.stopMatch();
        List.copyOf(squads.treasures().all()).forEach(squads.treasures()::unmark);
        List.copyOf(squads.all()).forEach(squads::remove);
        squads.command(Group.ALL, Order.HUNT);
        squads.equip(Group.ALL, GearChoice.OWN);
        squads.wake(Group.ALL, true);
        List.copyOf(rivals.all()).forEach(rivals::forget);
        List.copyOf(server.getPlayerList().getPlayers()).forEach(server.getPlayerList()::remove);
        List<Entity> leftovers = new ArrayList<>();
        arena.level.getAllEntities().forEach(entity -> {
            if (entity instanceof Mob || entity instanceof ItemEntity) {
                leftovers.add(entity);
            }
        });
        leftovers.forEach(Entity::discard);
        server.setDifficulty(Difficulty.NORMAL, true);
        // As in every normal world. The test server starts without it.
        server.setPvpAllowed(true);
        server.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        arena.level.setDayTime(6000);
        NemesisConfig.DIFFICULTY.set(NemesisConfig.Difficulty.NORMAL);
        NemesisConfig.LEARNING.set(false);
        NemesisConfig.DEBUG.set(false);
        NemesisConfig.HUNTING.set(true);
        NemesisConfig.DIGGING.set(true);
        NemesisConfig.BUILDING.set(true);
        NemesisConfig.CHAT.set(false);
        NemesisConfig.PEACE_AFTER_WIN.set(0);
        NemesisConfig.MIN_RETURN.set(60);
        NemesisConfig.MAX_RETURN.set(600);
        NemesisConfig.RETURN_DISTANCE.set(120);
        NemesisConfig.TOOL_FOR_EVERYONE.set(false);
        NemesisConfig.TREASURE_DISTANCE.set(60);
        NemesisConfig.DREAM_CPU_SHARE.set(1.0);
        return arena;
    }

    /**
     * Every change of a setting is written to its file, and another thread reads the file again a moment later. With several
     * changes in a row it sometimes reads an old one, so the tests go without a file.
     */
    static void settingsInMemory() {
        if (!detached) {
            detached = true;
            NemesisConfig.SPEC.setConfig(CommentedConfig.inMemory());
        }
    }

    /**
     * Loads the land around a place, and keeps it loaded until the next test begins. The tests run many times faster than a
     * real game, so somebody who runs far would otherwise wait for the world all the time.
     */
    void loadAround(Vec3 middle, int chunks) {
        ChunkPos center = new ChunkPos(BlockPos.containing(middle));
        ChunkPos.rangeClosed(center, chunks).forEach(pos -> {
            this.level.getChunk(pos.x, pos.z);
            if (this.level.setChunkForced(pos.x, pos.z, true)) {
                LOADED.add(pos);
            }
        });
    }

    /** Listens until the next test begins. */
    static <T extends Event> void listen(Class<T> type, Consumer<T> listener) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, type, listener);
        LISTENERS.add(listener);
    }

    MinecraftServer server() {
        return this.level.getServer();
    }

    /** Types a command into the console of the server. It has to work. */
    void command(String command) {
        this.check(this.server().getCommands().performPrefixedCommand(this.server().createCommandSourceStack().withPosition(this.at(12, 12)), command) > 0,
                "This command does not work: " + command);
    }

    Vec3 at(double x, double z) {
        return this.at(x, FLOOR, z);
    }

    Vec3 at(double x, double y, double z) {
        return Vec3.atLowerCornerOf(this.helper.absolutePos(BlockPos.ZERO)).add(x, y, z);
    }

    /** On the open land around the arena, where nobody has a wall in his back. */
    Vec3 outside(double x, double z) {
        Vec3 spot = this.at(12, 12).add(x, 0.0, z - 100.0);
        BlockPos column = BlockPos.containing(spot);
        this.level.getChunkAt(column);
        return new Vec3(spot.x, this.level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, column).getY(), spot.z);
    }

    /** The next place near these coordinates that is not in the water, looking further away in steps of this size. */
    BlockPos land(int x, int z, double step) {
        BlockPos pos = BlockPos.ZERO;
        for (int i = 0; i < 60; i++) {
            int px = x + (int) (Math.cos(i * 2.4) * i * step);
            int pz = z + (int) (Math.sin(i * 2.4) * i * step);
            this.level.getChunk(px >> 4, pz >> 4);
            pos = this.level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(px, 0, pz));
            if (this.level.getBlockState(pos.below()).getFluidState().isEmpty()) {
                return pos;
            }
        }
        return pos;
    }

    /** Joins with exactly these things: weapon first, then whatever else he should carry. Armor and shields are put on. */
    NemesisPlayer nemesis(double x, double z, ItemStack... gear) {
        return this.nemesis(this.at(x, z), gear);
    }

    NemesisPlayer nemesis(Vec3 place, ItemStack... gear) {
        NemesisPlayer body = Rivals.get(this.server()).summon(this.level, place, null);
        this.check(body != null, "Nobody came");
        // This character goes straight for his prey, so every test is the same
        body.rival().setPersonality(Personality.BERSERKER);
        this.equip(body, gear);
        return body;
    }

    void equip(NemesisPlayer body, ItemStack... gear) {
        body.getInventory().clearContent();
        fill(body, gear);
        body.rival().setGear(StarterGear.capture(body.getInventory()));
        // Now he gets it the same way as in the game, with the mark that lets it vanish when he dies
        body.getInventory().clearContent();
        StarterGear.give(body, body.rival(), null, true);
    }

    /** While he practices nothing happens in the world, so the test server may slow down to normal speed. */
    static void waitInRealTime() {
        try {
            // Not longer, otherwise he believes that the server is struggling and practices less
            Thread.sleep(30L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static void fill(ServerPlayer player, ItemStack... gear) {
        for (ItemStack stack : gear) {
            EquipmentSlot slot = net.minecraft.world.entity.LivingEntity.getEquipmentSlotForItem(stack);
            if (slot != EquipmentSlot.MAINHAND && player.getItemBySlot(slot).isEmpty()) {
                player.setItemSlot(slot, stack.copy());
            } else {
                player.getInventory().add(stack.copy());
            }
        }
    }

    Rival rival(NemesisPlayer body) {
        return body.rival();
    }

    Puppet puppet(double x, double z, Style style, ItemStack... gear) {
        Puppet puppet = Puppet.join(this.level, this.at(x, z), style);
        puppet.getInventory().clearContent();
        fill(puppet, gear);
        return puppet;
    }

    /** As full as somebody who has just come back from the dead. */
    static void feed(ServerPlayer player) {
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5.0F);
        player.getFoodData().setExhaustion(0.0F);
    }

    /** Has far more health than anybody can take away in one test. */
    static void toughen(ServerPlayer player) {
        player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000.0);
        player.setHealth(1000.0F);
    }

    <T extends Mob> T spawn(EntityType<T> type, double x, double z) {
        T mob = type.create(this.level);
        Vec3 position = this.at(x, z);
        mob.moveTo(position.x, position.y, position.z, 0.0F, 0.0F);
        mob.finalizeSpawn(this.level, this.level.getCurrentDifficultyAt(mob.blockPosition()), net.minecraft.world.entity.MobSpawnType.COMMAND, null, null);
        mob.setPersistenceRequired();
        this.level.addFreshEntity(mob);
        return mob;
    }

    /** A player without a client. For the server he is a normal player who does not move. */
    ServerPlayer player(double x, double z, GameType mode) {
        MinecraftServer server = this.server();
        String name = "Tester" + playerCount++;
        ServerPlayer player = new ServerPlayer(server, this.level, new GameProfile(UUIDUtil.createOfflinePlayerUUID(name), name));
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player);
        player.setGameMode(mode);
        this.move(player, this.at(x, z));
        return player;
    }

    void move(ServerPlayer player, Vec3 position) {
        player.absMoveTo(position.x, position.y, position.z, 0.0F, 0.0F);
        player.setOnGround(true);
        this.level.getChunkSource().move(player);
    }

    /** Fills a box with one kind of block. */
    void fill(Block block, int fromX, int fromY, int fromZ, int toX, int toY, int toZ) {
        // The other version of this method never ends if the corners are the wrong way around
        for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(fromX, fromY, fromZ), new BlockPos(toX, toY, toZ))) {
            this.helper.setBlock(pos, block);
        }
    }

    void wall(int fromX, int fromZ, int toX, int toZ) {
        this.fill(Blocks.STONE, fromX, FLOOR, fromZ, toX, FLOOR + 3, toZ);
    }

    /** Something lies on the floor. */
    ItemEntity drop(double x, double z, ItemStack stack) {
        Vec3 place = this.at(x, z);
        ItemEntity item = new ItemEntity(this.level, place.x, place.y, place.z, stack, 0.0, 0.0, 0.0);
        item.setUnlimitedLifetime();
        this.level.addFreshEntity(item);
        return item;
    }

    List<ItemEntity> itemsAround(Vec3 place) {
        return this.level.getEntitiesOfClass(ItemEntity.class, new AABB(place, place).inflate(6.0));
    }

    void check(boolean condition, String failure) {
        this.helper.assertTrue(condition, failure);
    }
}
