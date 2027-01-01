package com.projectnemesis.squad;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * A way somebody has drawn for one Nemesis. It comes before his order: he goes from point to point, and only fights whoever
 * gets in his way.
 *
 * @param points the places, one after the other
 * @param end    what happens at the last one
 * @param runs   otherwise he takes his time
 */
public record Route(ResourceKey<Level> dimension, List<BlockPos> points, End end, boolean runs) {
    public static final int MOST = 64;

    public enum End {
        /** Goes on with what he did before. */
        CARRY_ON,
        /** Stays at the last place. */
        STAY,
        /** Begins again with the first one. */
        LOOP;

        public String key() {
            return "route.projectnemesis." + this.name().toLowerCase(Locale.ROOT);
        }

        public static End byName(String name) {
            for (End end : values()) {
                if (end.name().equalsIgnoreCase(name)) {
                    return end;
                }
            }
            return CARRY_ON;
        }
    }

    public Route {
        points = List.copyOf(points.subList(0, Math.min(MOST, points.size())));
    }

    /** These points and one more. */
    public Route with(BlockPos point) {
        List<BlockPos> more = new ArrayList<>(this.points);
        more.add(point.immutable());
        return new Route(this.dimension, more, this.end, this.runs);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Dimension", this.dimension.location().toString());
        tag.putLongArray("Points", this.points.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putString("End", this.end.name());
        tag.putBoolean("Runs", this.runs);
        return tag;
    }

    public static Route load(CompoundTag tag) {
        ResourceLocation id = ResourceLocation.tryParse(tag.getString("Dimension"));
        List<BlockPos> points = Arrays.stream(tag.getLongArray("Points")).limit(MOST).mapToObj(BlockPos::of).toList();
        return new Route(id == null ? Level.OVERWORLD : ResourceKey.create(Registries.DIMENSION, id), points, End.byName(tag.getString("End")), tag.getBoolean("Runs"));
    }
}
