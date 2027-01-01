package com.projectnemesis.rival;

import com.projectnemesis.body.NemesisPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.common.ForgeMod;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * What is different about his body than about that of any other player. Without changes he is exactly as large, fast and strong
 * as a real player, and that is how he comes into the world.
 *
 * @param health   the most he can have, 20 for a player
 * @param size     1 for a player. A large one also reaches further and steps over whole blocks
 * @param speed    1 for a player
 * @param strength how much more damage he does, 1 for a player
 * @param immortal he can be hurt, but the last half heart nobody can take from him
 */
public record Physique(float health, float size, float speed, float strength, boolean immortal) {
    public static final Physique NORMAL = new Physique(20.0F, 1.0F, 1.0F, 1.0F, false);
    public static final float MOST_HEALTH = 1000.0F;
    public static final float SMALLEST = 0.3F;
    public static final float LARGEST = 4.0F;
    public static final float SLOWEST = 0.3F;
    public static final float FASTEST = 2.5F;
    public static final float STRONGEST = 10.0F;

    private static final UUID SPEED = UUID.fromString("5b9a3b0e-6d0f-4a53-9c57-3f2b6f9f0a11");
    private static final UUID REACH = UUID.fromString("0e6a7a51-2a0c-4f0e-8f5e-6b1f0c6d2b12");

    /** Nobody is smaller, larger or faster than the game can handle, whatever a client or a file says. */
    public Physique {
        health = clamp(health, 1.0F, MOST_HEALTH, 20.0F);
        size = clamp(size, SMALLEST, LARGEST, 1.0F);
        speed = clamp(speed, SLOWEST, FASTEST, 1.0F);
        strength = clamp(strength, 0.0F, STRONGEST, 1.0F);
    }

    private static float clamp(float value, float least, float most, float usual) {
        return Float.isFinite(value) ? Mth.clamp(value, least, most) : usual;
    }

    public boolean isNormal() {
        return this.equals(NORMAL);
    }

    /** How much further than others he reaches, in blocks. His eyes are higher up, so he has to. */
    public double extraReach() {
        return this.size > 1.0F ? 3.0 * (this.size - 1.0F) : 0.0;
    }

    /** Gives his body these values. If he can have more or less health than before, he keeps the same share of it. */
    public void apply(NemesisPlayer body) {
        float share = body.getHealth() / Math.max(1.0F, body.getMaxHealth());
        AttributeInstance most = body.getAttribute(Attributes.MAX_HEALTH);
        if (most != null && most.getBaseValue() != this.health) {
            most.setBaseValue(this.health);
            if (body.isAlive()) {
                body.setHealth(Math.max(1.0F, body.getMaxHealth() * share));
            }
        }
        change(body, Attributes.MOVEMENT_SPEED, SPEED, this.speed - 1.0, AttributeModifier.Operation.MULTIPLY_TOTAL);
        change(body, ForgeMod.ENTITY_REACH.get(), REACH, this.extraReach(), AttributeModifier.Operation.ADDITION);
        change(body, ForgeMod.BLOCK_REACH.get(), REACH, this.extraReach(), AttributeModifier.Operation.ADDITION);
        body.setMaxUpStep(0.6F * Math.max(1.0F, this.size));
        body.refreshDimensions();
    }

    private static void change(NemesisPlayer body, Attribute attribute, UUID id, double amount, AttributeModifier.Operation operation) {
        AttributeInstance instance = body.getAttribute(attribute);
        if (instance != null) {
            instance.removeModifier(id);
            if (Math.abs(amount) > 1.0E-4) {
                instance.addPermanentModifier(new AttributeModifier(id, "Nemesis", amount, operation));
            }
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("Health", this.health);
        tag.putFloat("Size", this.size);
        tag.putFloat("Speed", this.speed);
        tag.putFloat("Strength", this.strength);
        tag.putBoolean("Immortal", this.immortal);
        return tag;
    }

    public static Physique load(@Nullable CompoundTag tag) {
        return tag == null || tag.isEmpty() ? NORMAL : new Physique(tag.getFloat("Health"), tag.getFloat("Size"), tag.getFloat("Speed"), tag.getFloat("Strength"), tag.getBoolean("Immortal"));
    }
}
