package com.projectnemesis.gametest;

import com.mojang.authlib.GameProfile;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.rival.StarterGear;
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
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * One test, alone in a walled arena of 24 x 24 blocks. Every test runs in a batch of its own, so nobody sees the
 * players or monsters of another test. All positions are relative to the arena, 1 to 22 is inside the wall.
 */
final class Arena {
    static final String TEMPLATE = "arena";
    /** Height at which one stands on the floor. */
    static final int FLOOR = 2;

    private static int playerCount;

    final GameTestHelper helper;
    final ServerLevel level;

    private Arena(GameTestHelper helper) {
        this.helper = helper;
        this.level = helper.getLevel();
    }

    /** Clears whatever a failed test may have left behind and sets the same conditions for everyone. */
    static Arena enter(GameTestHelper helper) {
        Arena arena = new Arena(helper);
        MinecraftServer server = arena.level.getServer();
        Rivals rivals = Rivals.get(server);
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
        NemesisConfig.HUNTING.set(true);
        NemesisConfig.DIGGING.set(true);
        NemesisConfig.BUILDING.set(true);
        NemesisConfig.CHAT.set(false);
        NemesisConfig.PEACE_AFTER_WIN.set(0);
        NemesisConfig.DREAM_CPU_SHARE.set(1.0);
        return arena;
    }

    MinecraftServer server() {
        return this.level.getServer();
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
        return new Vec3(spot.x, this.level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, column).getY(), spot.z);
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
        StarterGear.give(body, body.rival(), null);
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

    List<ItemEntity> itemsAround(Vec3 place) {
        return this.level.getEntitiesOfClass(ItemEntity.class, new AABB(place, place).inflate(6.0));
    }

    void check(boolean condition, String failure) {
        this.helper.assertTrue(condition, failure);
    }
}
