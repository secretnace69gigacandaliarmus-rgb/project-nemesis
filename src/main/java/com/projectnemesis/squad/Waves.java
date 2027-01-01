package com.projectnemesis.squad;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.rival.Rivals;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Mobs that come in waves, every one larger than the one before. Works with the mobs of every mod. */
final class Waves {
    static final String MONSTERS = "monsters";
    private static final List<EntityType<? extends Mob>> MIXTURE = List.of(EntityType.ZOMBIE, EntityType.ZOMBIE, EntityType.SKELETON, EntityType.SPIDER,
            EntityType.HUSK, EntityType.STRAY, EntityType.CREEPER);
    private static final int MOST = 45;
    /** The next wave comes at the latest after this time. */
    private static final int PAUSE = 20 * 60;
    private static final int DISTANCE = 26;
    /** With this a monster is recognized that was in land that has been unloaded in the meantime. */
    private static final String MARK = "projectnemesis_wave";

    private final String kind;
    private final List<Mob> mobs = new ArrayList<>();
    private int number;
    private int size;
    private int since = PAUSE;

    Waves(String kind) {
        this.kind = kind;
    }

    @Nullable
    private static EntityType<?> type(String kind) {
        ResourceLocation id = ResourceLocation.tryParse(kind);
        return id == null || !ForgeRegistries.ENTITY_TYPES.containsKey(id) ? null : ForgeRegistries.ENTITY_TYPES.getValue(id);
    }

    static boolean exists(String kind) {
        return kind.equals(MONSTERS) || type(kind) != null;
    }

    int number() {
        return this.number;
    }

    void died(LivingEntity victim) {
        this.mobs.remove(victim);
    }

    void tick(List<LivingEntity> survivors) {
        this.since++;
        if (survivors.isEmpty() || this.since % 20 != 0) {
            return;
        }
        this.mobs.removeIf(mob -> mob.isRemoved() || !mob.isAlive());
        for (Mob mob : this.mobs) {
            // They come from everywhere, so they have to know where to go
            if (mob.getTarget() == null || !mob.getTarget().isAlive()) {
                survivors.stream().filter(survivor -> survivor.level() == mob.level()).min(Comparator.comparingDouble(mob::distanceToSqr)).ifPresent(mob::setTarget);
            }
        }
        boolean beaten = this.mobs.size() * 4 <= this.size && this.since > 100;
        if (beaten || this.since >= PAUSE) {
            this.next(survivors);
        }
    }

    private void next(List<LivingEntity> survivors) {
        this.number++;
        this.since = 0;
        int count = Math.min(MOST - this.mobs.size(), (int) Math.round((2.0 + this.number * 1.5) * Math.max(1.0, Math.sqrt(survivors.size()))));
        for (int i = 0; i < count; i++) {
            LivingEntity near = survivors.get(i % survivors.size());
            if (near.level() instanceof ServerLevel level) {
                this.spawn(level, near);
            }
        }
        this.size = this.mobs.size();
    }

    private void spawn(ServerLevel level, LivingEntity near) {
        RandomSource random = level.getRandom();
        EntityType<?> type = this.kind.equals(MONSTERS) ? MIXTURE.get(random.nextInt(MIXTURE.size())) : type(this.kind);
        if (type == null) {
            return;
        }
        try {
            Entity entity = type.create(level);
            if (!(entity instanceof Mob mob)) {
                if (entity != null) {
                    entity.discard();
                }
                return;
            }
            BlockPos spot = Rivals.placeNear(level, near.blockPosition(), random, DISTANCE);
            mob.moveTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, random.nextFloat() * 360.0F, 0.0F);
            ForgeEventFactory.onFinalizeSpawn(mob, level, level.getCurrentDifficultyAt(spot), MobSpawnType.EVENT, null, null);
            if (mob.getMobType() == MobType.UNDEAD && mob.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) {
                // Otherwise they would burn during the day
                mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
                mob.setDropChance(EquipmentSlot.HEAD, 0.0F);
            }
            if (mob.getAttribute(Attributes.FOLLOW_RANGE) != null) {
                mob.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(Math.max(64.0, mob.getAttributeBaseValue(Attributes.FOLLOW_RANGE)));
            }
            if (level.addFreshEntity(mob)) {
                this.take(mob, near);
                // Some come riding, or somebody rides on them
                for (Entity rider : mob.getIndirectPassengers()) {
                    if (rider instanceof Mob other && (other.isAddedToWorld() || level.addFreshEntity(other))) {
                        this.take(other, near);
                    }
                }
                if (mob.getVehicle() instanceof Mob mount) {
                    this.take(mount, near);
                }
            }
        } catch (RuntimeException e) {
            // A mob of another mod may not like to be created like this
            ProjectNemesis.LOGGER.warn("Could not create a {} for the next wave: {}", this.kind, e.toString());
        }
    }

    private void take(Mob mob, LivingEntity near) {
        mob.setPersistenceRequired();
        mob.addTag(MARK);
        mob.setTarget(near);
        this.mobs.add(mob);
    }

    /** Whether somebody has come with a wave, perhaps in a game that is long over. */
    static boolean isFromAWave(Entity entity) {
        return entity instanceof Mob && entity.getTags().contains(MARK);
    }

    /** Its land was loaded again. */
    void comesBack(Mob mob) {
        this.mobs.add(mob);
    }

    void close() {
        this.mobs.forEach(Entity::discard);
        this.mobs.clear();
    }
}
