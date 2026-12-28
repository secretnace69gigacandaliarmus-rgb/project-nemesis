package com.projectnemesis.gametest;

import com.mojang.authlib.GameProfile;
import com.projectnemesis.entity.NemesisEntity;
import com.projectnemesis.registry.ModEntities;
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
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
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
        List.copyOf(server.getPlayerList().getPlayers()).forEach(server.getPlayerList()::remove);
        List<Entity> leftovers = new ArrayList<>();
        arena.level.getAllEntities().forEach(entity -> {
            if (entity instanceof Monster || entity instanceof ItemEntity) {
                leftovers.add(entity);
            }
        });
        leftovers.forEach(Entity::discard);
        server.setDifficulty(Difficulty.NORMAL, true);
        server.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        arena.level.setDayTime(6000);
        return arena;
    }

    Vec3 at(double x, double z) {
        return Vec3.atLowerCornerOf(this.helper.absolutePos(BlockPos.ZERO)).add(x, FLOOR, z);
    }

    NemesisEntity nemesis(double x, double z) {
        return this.spawn(ModEntities.NEMESIS.get(), x, z);
    }

    <T extends Mob> T spawn(EntityType<T> type, double x, double z) {
        T mob = type.create(this.level);
        Vec3 position = this.at(x, z);
        mob.moveTo(position.x, position.y, position.z, 0.0F, 0.0F);
        mob.setPersistenceRequired();
        this.level.addFreshEntity(mob);
        return mob;
    }

    /** Stands still and has far more health than anything can take away. */
    <T extends Mob> T dummy(EntityType<T> type, double x, double z) {
        T mob = this.spawn(type, x, z);
        mob.setNoAi(true);
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000.0);
        mob.setHealth(1000.0F);
        return mob;
    }

    /** A player without a client. For the server he is a normal player who does not move. */
    ServerPlayer player(double x, double z, GameType mode) {
        MinecraftServer server = this.level.getServer();
        String name = "Tester" + playerCount++;
        ServerPlayer player = new ServerPlayer(server, this.level, new GameProfile(UUIDUtil.createOfflinePlayerUUID(name), name));
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player);
        player.setGameMode(mode);
        this.move(player, x, z);
        return player;
    }

    void move(ServerPlayer player, double x, double z) {
        Vec3 position = this.at(x, z);
        player.absMoveTo(position.x, position.y, position.z, 0.0F, 0.0F);
        player.setOnGround(true);
        this.level.getChunkSource().move(player);
    }

    /** A stone wall, four blocks high. */
    void wall(int fromX, int fromZ, int toX, int toZ) {
        for (BlockPos pos : BlockPos.betweenClosed(fromX, FLOOR, fromZ, toX, FLOOR + 3, toZ)) {
            this.helper.setBlock(pos, Blocks.STONE);
        }
    }

    List<ItemEntity> itemsAround(Entity entity) {
        return this.level.getEntitiesOfClass(ItemEntity.class, new AABB(entity.blockPosition()).inflate(5.0));
    }

    void check(boolean condition, String failure) {
        this.helper.assertTrue(condition, failure);
    }
}
