package com.projectnemesis.brain;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.sense.Surveyor;
import com.projectnemesis.hunt.Hunter;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.item.SplashPotionItem;
import net.minecraft.world.item.ThrowablePotionItem;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * What he does with the special things in his backpack: potions that make him stronger, potions to throw, and ender pearls.
 * The network knows nothing about them, so these are fixed rules, the same ones every player knows. Nothing of this is learned.
 */
final class Tricks {
    private enum Kind {
        /** Takes some time, so nobody should be close. */
        DRINK,
        /** A potion that helps him, thrown at his own feet. */
        SPLASH,
        /** A potion that harms somebody else. */
        THROW,
        PEARL
    }

    /**
     * How something flies that is thrown.
     *
     * @param raised so many degrees higher than he looks
     */
    private record Flight(double speed, double gravity, float raised) {
    }

    private record Aim(float yaw, float pitch) {
    }

    private static final Flight POTION = new Flight(0.5, 0.05, 20.0F);
    private static final Flight PEARL = new Flight(1.5, 0.03, 0.0F);
    private static final double DRAG = 0.99;

    /** Everybody within four blocks gets something from a potion that breaks, he himself as well. */
    private static final double SPLASH_RADIUS = 4.2;
    private static final double POTION_RANGE = 8.5;
    private static final double NEAREST_PEARL = 16.0;
    private static final double FARTHEST_PEARL = 44.0;
    /** A pearl hurts the one who throws it. */
    private static final float PEARL_DAMAGE = 5.0F;
    private static final int LONGEST_TRY = 50;

    private final NemesisPlayer body;
    /** Places in his inventory with something special, looked up again when something has changed. */
    private final List<Integer> things = new ArrayList<>();
    private int seen = -1;
    private int lookedAt = -100;

    @Nullable
    private Kind doing;
    private int began;
    private boolean started;
    private int pauseUntil;
    private double distanceBefore;
    private int measuredAt;
    /** He goes after somebody but does not get any closer. */
    private boolean tooSlow;

    Tricks(NemesisPlayer body) {
        this.body = body;
    }

    /**
     * @param enemy whom he fights or goes after
     * @param close he is in the middle of a fight
     * @param free  nothing more important keeps his hands busy
     * @return true while he is busy with it
     */
    boolean tick(@Nullable LivingEntity enemy, boolean close, boolean free) {
        int now = this.body.tickCount;
        if (now % 5 == 0) {
            this.body.hands().backpack().holdTotem();
        }
        this.measure(enemy);
        if (this.doing != null) {
            if (free && enemy != null && enemy.isAlive() && enemy.level() == this.body.level() && now - this.began < LONGEST_TRY) {
                return this.carryOn(enemy);
            }
            this.stop(20);
            return false;
        }
        // He may be eating or drawing his bow
        boolean busy = !free || this.body.isUsingItem() && this.body.getUsedItemHand() == InteractionHand.MAIN_HAND;
        if (busy || enemy == null || now < this.pauseUntil || now % 3 != 0 || !enemy.isAlive() || enemy.level() != this.body.level() || !this.hasSomething()) {
            return false;
        }
        return this.begin(enemy, close) && this.carryOn(enemy);
    }

    private void measure(@Nullable LivingEntity enemy) {
        if (enemy == null) {
            this.tooSlow = false;
            this.measuredAt = this.body.tickCount;
            this.distanceBefore = 0.0;
        } else if (this.body.tickCount - this.measuredAt >= 20) {
            double distance = this.body.distanceTo(enemy);
            this.tooSlow = distance > this.distanceBefore - 2.0 && this.distanceBefore > 0.0;
            this.distanceBefore = distance;
            this.measuredAt = this.body.tickCount;
        }
    }

    private boolean hasSomething() {
        Inventory inventory = this.body.getInventory();
        if (this.seen != inventory.getTimesChanged() || this.body.tickCount - this.lookedAt > 20) {
            this.seen = inventory.getTimesChanged();
            this.lookedAt = this.body.tickCount;
            this.things.clear();
            for (int slot = 0; slot < inventory.items.size(); slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (stack.getItem() instanceof PotionItem || stack.getItem() instanceof EnderpearlItem) {
                    this.things.add(slot);
                }
            }
        }
        return !this.things.isEmpty();
    }

    // ------------------------------------------------------------------ What makes sense right now

    private boolean begin(LivingEntity enemy, boolean close) {
        double distance = this.body.distanceTo(enemy);
        boolean sees = distance < FARTHEST_PEARL && Surveyor.sees(this.body, enemy);
        Kind best = null;
        int slot = -1;
        double bestWorth = 1.0;
        for (int i : this.things) {
            ItemStack stack = this.body.getInventory().getItem(i);
            Kind kind = null;
            double worth = 0.0;
            if (stack.getItem() instanceof EnderpearlItem) {
                kind = Kind.PEARL;
                worth = sees && this.needsPearl(enemy, distance) ? 2.0 : 0.0;
            } else if (stack.getItem() instanceof ThrowablePotionItem) {
                double harm = this.harm(stack, enemy);
                if (harm > 0.0) {
                    kind = Kind.THROW;
                    worth = sees && distance > SPLASH_RADIUS && distance < POTION_RANGE && !this.body.isUnderWater() && !this.friendIsNear(enemy) ? harm + 2.0 : 0.0;
                } else if (stack.getItem() instanceof SplashPotionItem) {
                    kind = Kind.SPLASH;
                    worth = distance < 16.0 && distance > SPLASH_RADIUS ? this.help(stack, enemy) : 0.0;
                }
            } else if (stack.getItem() instanceof PotionItem) {
                kind = Kind.DRINK;
                worth = distance < 48.0 && distance > (sees ? 9.0 : 6.0) && !close ? this.help(stack, enemy) : 0.0;
            }
            if (kind != null && worth > bestWorth && !this.body.getCooldowns().isOnCooldown(stack.getItem())) {
                best = kind;
                bestWorth = worth;
                slot = i;
            }
        }
        if (best == null || best == Kind.PEARL && this.aimAt(enemy, PEARL) == null || best == Kind.THROW && this.aimAt(enemy, POTION) == null) {
            if (best != null) {
                // Something is in the way. It takes a moment until that changes.
                this.pauseUntil = this.body.tickCount + 15;
            }
            return false;
        }
        this.doing = best;
        this.began = this.body.tickCount;
        this.started = false;
        this.body.hands().stopUsing();
        this.body.hands().hold(slot);
        return true;
    }

    /** What drinking this is worth, 0 if it has side effects or he feels it already. Healing is a matter for the network. */
    private double help(ItemStack stack, LivingEntity enemy) {
        double sum = 0.0;
        for (MobEffectInstance effect : PotionUtils.getMobEffects(stack)) {
            if (!effect.getEffect().isBeneficial()) {
                return 0.0;
            }
            MobEffectInstance active = this.body.getEffect(effect.getEffect());
            if (active == null || active.getDuration() < 60 || active.getAmplifier() < effect.getAmplifier()) {
                sum += this.help(effect.getEffect(), enemy);
            }
        }
        return sum;
    }

    private double help(MobEffect effect, LivingEntity enemy) {
        if (effect == MobEffects.DAMAGE_BOOST || effect == MobEffects.DAMAGE_RESISTANCE) {
            return 4.0;
        }
        if (effect == MobEffects.MOVEMENT_SPEED || effect == MobEffects.HEALTH_BOOST || effect == MobEffects.ABSORPTION) {
            return 3.0;
        }
        if (effect == MobEffects.FIRE_RESISTANCE) {
            return this.body.isOnFire() ? 5.0 : enemy.fireImmune() ? 2.5 : 0.0;
        }
        if (effect == MobEffects.WATER_BREATHING) {
            return this.body.isUnderWater() ? 5.0 : 0.0;
        }
        ResourceLocation id = ForgeRegistries.MOB_EFFECTS.getKey(effect);
        // Nobody knows what the effects of other mods do, but what helps does no harm
        return id == null || id.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE) ? 0.0 : 1.5;
    }

    /** How much somebody suffers when this breaks beside him. Below zero if it would help him. */
    private double harm(ItemStack stack, LivingEntity enemy) {
        boolean undead = enemy.getMobType() == MobType.UNDEAD;
        double sum = 0.0;
        for (MobEffectInstance effect : PotionUtils.getMobEffects(stack)) {
            MobEffect kind = effect.getEffect();
            double level = effect.getAmplifier() + 1.0;
            if (kind == MobEffects.HARM || kind == MobEffects.HEAL) {
                sum += (kind == MobEffects.HARM) != undead ? 3.0 * level : -5.0 * level;
            } else if (kind.isBeneficial()) {
                sum -= 2.0;
            } else if (kind.getCategory() == MobEffectCategory.HARMFUL && !enemy.hasEffect(kind) && enemy.canBeAffected(effect)) {
                sum += 2.0;
            }
        }
        return sum;
    }

    private boolean friendIsNear(LivingEntity enemy) {
        for (LivingEntity friend : this.body.nemesisBrain().mission().friends()) {
            if (friend.distanceToSqr(enemy) < 4.5 * 4.5) {
                return true;
            }
        }
        return false;
    }

    /** Somebody stands so high up that it would take a tower, or runs away faster than he can follow. */
    private boolean needsPearl(LivingEntity enemy, double distance) {
        if (this.body.getHealth() + this.body.getAbsorptionAmount() < PEARL_DAMAGE * 2.2F || this.body.isPassenger()) {
            return false;
        }
        double up = enemy.getY() - this.body.getY();
        boolean high = up > 3.5 && enemy.onGround();
        boolean helpless = this.body.nemesisBrain().hunter().navigator().failures() > 1;
        return distance < FARTHEST_PEARL && (high || distance > 6.0 && helpless || distance > NEAREST_PEARL && this.tooSlow);
    }

    // ------------------------------------------------------------------ Doing it

    private boolean carryOn(LivingEntity enemy) {
        ItemStack held = this.body.getMainHandItem();
        boolean potion = held.getItem() instanceof PotionItem;
        if (this.doing == Kind.PEARL ? !(held.getItem() instanceof EnderpearlItem) : !potion) {
            // Drunk or thrown, or somebody has taken it away from him
            this.stop(this.started ? 8 : 40);
            return false;
        }
        this.body.legs().press(0, 0, this.body.isInWater(), false, false);
        switch (this.doing) {
            case DRINK -> {
                if (!this.body.isUsingItem() && this.started || this.body.distanceTo(enemy) < 4.0) {
                    this.stop(30);
                    return false;
                }
                this.body.legs().look(enemy.getEyePosition(), 15.0F);
                this.body.hands().use(this.body.getInventory().selected);
                this.started = true;
            }
            case SPLASH -> {
                this.body.hands().use(this.body.getInventory().selected);
                this.stop(8);
            }
            case THROW, PEARL -> {
                Aim aim = this.aimAt(enemy, this.doing == Kind.PEARL ? PEARL : POTION);
                if (aim == null) {
                    this.stop(20);
                    return false;
                }
                float off = Math.abs(Mth.wrapDegrees(aim.yaw - this.body.getYRot())) + Math.abs(aim.pitch - this.body.getXRot());
                if (off < 3.0F && this.body.tickCount - this.began > 1) {
                    this.body.hands().throwHeld();
                    this.stop(this.doing == Kind.PEARL ? 60 : 24);
                } else {
                    this.body.legs().turn(aim.yaw, aim.pitch, 40.0F);
                }
            }
        }
        return true;
    }

    private void stop(int pause) {
        if (this.doing == Kind.DRINK) {
            this.body.hands().stopUsing();
        }
        this.doing = null;
        this.seen = -1;
        this.pauseUntil = this.body.tickCount + pause;
    }

    // ------------------------------------------------------------------ Aiming

    /** In which direction he has to throw, null if it would not get there. */
    @Nullable
    private Aim aimAt(LivingEntity enemy, Flight flight) {
        Vec3 from = this.body.getEyePosition().subtract(0.0, 0.1, 0.0);
        Vec3 to = flight == POTION ? enemy.position().add(0.0, enemy.getBbHeight() * 0.4, 0.0) : Vec3.atBottomCenterOf(Hunter.ground(enemy));
        Vec3 way = to.subtract(from);
        double flat = way.horizontalDistance();
        if (flat < 0.5) {
            return null;
        }
        if (flight == PEARL && Math.abs(way.y) < 3.0) {
            // Beside him, not in his arms
            to = to.subtract(way.x / flat * 1.5, 0.0, way.z / flat * 1.5);
            flat -= 1.5;
        }
        float yaw = (float) (Mth.atan2(way.z, way.x) * Mth.RAD_TO_DEG) - 90.0F;
        double up = to.y - from.y;
        // First the short way, and if something is in between, high over it
        for (float pitch = 60.0F; pitch > -50.0F; pitch -= 1.0F) {
            if (height(flat, pitch, flight) >= up) {
                if (this.lands(from, yaw, pitch, flight, to)) {
                    return new Aim(yaw, pitch);
                }
                break;
            }
        }
        for (float pitch = -85.0F; pitch < -40.0F; pitch += 1.0F) {
            if (height(flat, pitch, flight) >= up) {
                return this.lands(from, yaw, pitch, flight, to) ? new Aim(yaw, pitch) : null;
            }
        }
        return null;
    }

    private static Vec3 launch(float pitch, Flight flight) {
        double flat = Math.cos(pitch * Mth.DEG_TO_RAD);
        double up = -Math.sin((pitch - flight.raised) * Mth.DEG_TO_RAD);
        double length = Math.sqrt(flat * flat + up * up);
        return new Vec3(flat / length * flight.speed, up / length * flight.speed, 0.0);
    }

    /** How high above its start something is after this distance, far below everything if it never gets there. */
    private static double height(double distance, float pitch, Flight flight) {
        Vec3 speed = launch(pitch, flight);
        double vx = speed.x;
        double vy = speed.y;
        double x = 0.0;
        double y = 0.0;
        for (int i = 0; i < 160 && vx > 0.005; i++) {
            if (x + vx >= distance) {
                return y + vy * (distance - x) / vx;
            }
            x += vx;
            y += vy;
            vx *= DRAG;
            vy = vy * DRAG - flight.gravity;
        }
        return -1.0E6;
    }

    /** Whether nothing is in the way, and the place where it lands is a good one. */
    private boolean lands(Vec3 from, float yaw, float pitch, Flight flight, Vec3 to) {
        Vec3 speed = launch(pitch, flight);
        Vec3 direction = Vec3.directionFromRotation(0.0F, yaw);
        Vec3 at = from;
        double flat = speed.x;
        double up = speed.y;
        for (int i = 0; i < 160 && at.y > to.y - 24.0; i++) {
            Vec3 next = at.add(direction.x * flat, up, direction.z * flat);
            BlockHitResult hit = this.body.level().clip(new ClipContext(at, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this.body));
            if (hit.getType() != HitResult.Type.MISS) {
                return hit.getLocation().distanceTo(to) < 2.5 && (flight != PEARL || this.isSafe(hit));
            }
            if (flight == POTION && next.distanceToSqr(to) < 1.0) {
                // It breaks at his body
                return true;
            }
            at = next;
            flat *= DRAG;
            up = up * DRAG - flight.gravity;
        }
        return false;
    }

    private boolean isSafe(BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        return !Surveyor.hurts(this.body.level().getBlockState(pos)) && !Surveyor.hurts(this.body.level().getBlockState(pos.relative(hit.getDirection())));
    }
}
