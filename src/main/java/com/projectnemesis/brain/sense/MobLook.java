package com.projectnemesis.brain.sense;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.Backpack;
import com.projectnemesis.brain.fight.Traits;
import com.projectnemesis.compat.MobHints;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.Tags;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The first impression of a mob: what the game can tell about any living being, from whatever mod. What cannot be read
 * stays unknown until he has seen it.
 */
public final class MobLook {
    /** Looking for a boss bar needs reflection, so every class is looked at only once. */
    private static final Map<Class<?>, Boolean> BOSS_BARS = new ConcurrentHashMap<>();

    private MobLook() {
    }

    public static String key(EntityType<?> type) {
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(type);
        return id == null ? "unknown:" + type.getDescriptionId() : id.toString();
    }

    /** An attribute value, or {@link Traits#UNKNOWN} if this mob does not have the attribute at all. */
    private static float attribute(LivingEntity mob, Attribute attribute) {
        AttributeInstance instance = mob.getAttribute(attribute);
        if (instance == null) {
            return Traits.UNKNOWN;
        }
        double value = instance.getValue();
        return Double.isFinite(value) ? (float) value : Traits.UNKNOWN;
    }

    public static Traits firstImpression(LivingEntity mob) {
        Traits t = new Traits();
        try {
            read(mob, t);
            ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(mob.getType());
            if (id != null) {
                MobHints.apply(id, mob, t);
            }
        } catch (RuntimeException e) {
            // A mob of another mod may do anything. Then he starts with what he has got so far.
            ProjectNemesis.LOGGER.warn("Could not read everything about {}: {}", key(mob.getType()), e.toString());
        }
        return t;
    }

    private static void read(LivingEntity mob, Traits t) {
        t.width = mob.getBbWidth();
        t.height = mob.getBbHeight();
        t.maxHealth = Math.max(1.0F, mob.getMaxHealth());
        t.armor = mob.getArmorValue();
        t.knockbackResistance = Math.max(0.0F, attribute(mob, Attributes.KNOCKBACK_RESISTANCE));
        float speed = attribute(mob, Attributes.MOVEMENT_SPEED);
        // Mobs accelerate with the square of this value, 0.23 is a zombie with 0.115 blocks per tick
        t.speed = speed < 0.0F ? 0.13F : Math.min(0.45F, 2.17F * speed * speed);
        boolean flies = mob instanceof FlyingMob || mob instanceof FlyingAnimal || mob.isNoGravity()
                || mob instanceof Mob walker && walker.getMoveControl() instanceof FlyingMoveControl;
        if (flies) {
            t.flight = 3.0F;
            float flying = attribute(mob, Attributes.FLYING_SPEED);
            t.speed = flying > 0.0F ? Math.min(0.45F, flying * 0.45F) : 0.2F;
        }

        float damage = attribute(mob, Attributes.ATTACK_DAMAGE);
        if (damage >= 0.0F) {
            ItemStack weapon = mob.getMainHandItem();
            // The attribute already contains the weapon he holds, only the enchantments are missing
            t.meleeDamage = damage + (weapon.isEmpty() ? 0.0F
                    : (float) (Backpack.damage(weapon) - Backpack.attribute(weapon, Attributes.ATTACK_DAMAGE, EquipmentSlot.MAINHAND, 1.0)));
            t.meleeReach = Math.max(0.6F, t.width * 1.4F - 0.05F);
            t.meleeInterval = 20.0F;
        }
        t.meleeKnockback = Math.max(0.0F, attribute(mob, Attributes.ATTACK_KNOCKBACK));
        if (mob instanceof RangedAttackMob) {
            t.shotDamage = Traits.UNKNOWN;
            t.shotSpeed = 1.6F;
            t.shotInterval = 35.0F;
            t.shotRange = 15.0F;
            t.shotDrop = 0.05F;
            t.keepDistance = 7.0F;
        }
        if (mob instanceof Creeper) {
            t.blastPower = 3.0F;
            t.blastFuse = 30.0F;
            t.meleeDamage = Traits.UNKNOWN;
        }
        if (mob instanceof Spider) {
            t.leap = 0.4F;
        }
        if (mob instanceof Slime) {
            t.leap = 0.35F;
            t.meleeInterval = 12.0F;
            t.meleeReach = 0.3F;
        }
        t.boss = isBoss(mob, t);
    }

    /** Several signs together, because every mod builds its bosses differently. */
    private static boolean isBoss(LivingEntity mob, Traits t) {
        if (mob.getType().is(Tags.EntityTypes.BOSSES)) {
            return true;
        }
        int signs = 0;
        signs += t.maxHealth >= 80.0F ? 1 : 0;
        signs += t.maxHealth >= 200.0F ? 1 : 0;
        signs += t.meleeDamage >= 12.0F ? 1 : 0;
        signs += t.width >= 1.9F && t.height >= 2.5F ? 1 : 0;
        signs += t.knockbackResistance >= 0.9F ? 1 : 0;
        signs += mob.canChangeDimensions() ? 0 : 1;
        signs += hasBossBar(mob.getClass()) ? 2 : 0;
        return signs >= 3;
    }

    private static boolean hasBossBar(Class<?> type) {
        return BOSS_BARS.computeIfAbsent(type, start -> {
            for (Class<?> c = start; c != null && c != Mob.class && c != LivingEntity.class; c = c.getSuperclass()) {
                try {
                    for (Field field : c.getDeclaredFields()) {
                        if (ServerBossEvent.class.isAssignableFrom(field.getType())) {
                            return true;
                        }
                    }
                } catch (LinkageError | RuntimeException e) {
                    return false;
                }
            }
            return false;
        });
    }
}
