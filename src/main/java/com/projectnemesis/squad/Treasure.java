package com.projectnemesis.squad;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * A block that somebody has declared valuable. It stands at its place until somebody takes it. Then it is carried around,
 * lies on the ground after its thief has died, and comes back home, with everything that was in it.
 */
public final class Treasure {
    public enum State { HOME, CARRIED, DROPPED }

    private final UUID id;
    /** Who has marked it. */
    @Nullable
    final UUID owner;
    /** The team it belongs to, 0 if it belongs to nobody. */
    int squad;
    /** Somebody without a team who has got away with it. From then on he watches over it. */
    @Nullable
    UUID keeper;
    GlobalPos home;
    final BlockState block;
    /** What the block contained, for example a chest. */
    @Nullable
    CompoundTag contents;
    State state = State.HOME;

    // On the way
    @Nullable
    UUID carrier;
    /** The team of the last thief, or 0 if he had none. Then only he himself may pick it up again. */
    int thiefSquad;
    @Nullable
    UUID thief;
    @Nullable
    GlobalPos lies;
    Vec3 spot = Vec3.ZERO;
    int lyingFor;
    /** How long thieves have worked on it without a longer break, in ticks. */
    int work;
    int workedAt;
    @Nullable
    UUID display;

    Treasure(UUID id, @Nullable UUID owner, GlobalPos home, BlockState block) {
        this.id = id;
        this.owner = owner;
        this.home = home;
        this.block = block;
    }

    public UUID id() {
        return this.id;
    }

    public GlobalPos home() {
        return this.home;
    }

    /** The team it belongs to, 0 if it belongs to nobody. */
    public int squad() {
        return this.squad;
    }

    public State state() {
        return this.state;
    }

    @Nullable
    public UUID carrier() {
        return this.carrier;
    }

    /** Where it lies on the ground, if it does. */
    @Nullable
    public GlobalPos lies() {
        return this.state == State.DROPPED ? this.lies : null;
    }

    public Component name() {
        return this.block.getBlock().getName();
    }

    public BlockState block() {
        return this.block;
    }

    /** From here on a thief who has no base of his own has got away with it. */
    boolean farFromHome(GlobalPos place, int distance) {
        if (place.dimension() != this.home.dimension()) {
            return true;
        }
        BlockPos a = place.pos();
        BlockPos b = this.home.pos();
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz >= (double) distance * distance;
    }

    // ------------------------------------------------------------------ Saving

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", this.id);
        if (this.owner != null) {
            tag.putUUID("Owner", this.owner);
        }
        tag.putInt("Team", this.squad);
        if (this.keeper != null) {
            tag.putUUID("Keeper", this.keeper);
        }
        GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, this.home).result().ifPresent(place -> tag.put("Home", place));
        tag.put("Block", NbtUtils.writeBlockState(this.block));
        if (this.contents != null) {
            tag.put("Contents", this.contents);
        }
        // Whoever carries it at the moment has lost it in the next session, it is back home then
        tag.putBoolean("Away", this.state != State.HOME);
        return tag;
    }

    /** Forge asks everybody to use its own registries, but only the one of the game can read block states. */
    @SuppressWarnings("deprecation")
    @Nullable
    static Treasure load(CompoundTag tag) {
        GlobalPos home = GlobalPos.CODEC.parse(NbtOps.INSTANCE, tag.get("Home")).result().orElse(null);
        BlockState block = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), tag.getCompound("Block"));
        if (home == null || block.isAir() || !tag.hasUUID("Id")) {
            return null;
        }
        Treasure treasure = new Treasure(tag.getUUID("Id"), tag.hasUUID("Owner") ? tag.getUUID("Owner") : null, home, block);
        treasure.squad = tag.getInt("Team");
        treasure.keeper = tag.hasUUID("Keeper") ? tag.getUUID("Keeper") : null;
        treasure.contents = tag.contains("Contents") ? tag.getCompound("Contents") : null;
        treasure.state = tag.getBoolean("Away") ? State.DROPPED : State.HOME;
        // Lying nowhere means that it goes home at once
        treasure.lyingFor = Integer.MAX_VALUE / 2;
        return treasure;
    }
}
