package com.projectnemesis.rival;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/** Places where players have gone into another dimension. */
public final class PortalMemory {
    private static final int LIMIT = 64;

    /** A way from one dimension to another. */
    public record Portal(ResourceKey<Level> from, BlockPos pos, ResourceKey<Level> to) {
    }

    private final List<Portal> portals = new ArrayList<>();

    public void add(ResourceKey<Level> from, BlockPos pos, ResourceKey<Level> to) {
        this.portals.removeIf(p -> p.from == from && p.to == to && p.pos.distSqr(pos) < 100.0);
        this.portals.add(new Portal(from, pos.immutable(), to));
        this.trim();
    }

    public void trim() {
        while (this.portals.size() > LIMIT) {
            this.portals.remove(0);
        }
    }

    @Nullable
    public Portal nearest(ResourceKey<Level> from, ResourceKey<Level> to, BlockPos near, double maxDistance) {
        Portal best = null;
        double bestDistance = maxDistance * maxDistance;
        for (Portal portal : this.portals) {
            double distance = portal.pos.distSqr(near);
            if (portal.from == from && portal.to == to && distance < bestDistance) {
                best = portal;
                bestDistance = distance;
            }
        }
        return best;
    }

    ListTag save() {
        ListTag list = new ListTag();
        for (Portal portal : this.portals) {
            CompoundTag tag = new CompoundTag();
            tag.putString("From", portal.from.location().toString());
            tag.putString("To", portal.to.location().toString());
            tag.putLong("Pos", portal.pos.asLong());
            list.add(tag);
        }
        return list;
    }

    void load(ListTag list) {
        this.portals.clear();
        for (Tag entry : list) {
            CompoundTag tag = (CompoundTag) entry;
            ResourceLocation from = ResourceLocation.tryParse(tag.getString("From"));
            ResourceLocation to = ResourceLocation.tryParse(tag.getString("To"));
            if (from != null && to != null) {
                this.portals.add(new Portal(ResourceKey.create(Registries.DIMENSION, from), BlockPos.of(tag.getLong("Pos")),
                        ResourceKey.create(Registries.DIMENSION, to)));
            }
        }
        this.trim();
    }
}
