package com.projectnemesis.brain;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.sense.Surveyor;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.hunt.Hunter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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

    /** @param ticks so long it takes to get there */
    private record Aim(float yaw, float pitch, int ticks) {
    }

    private static final Flight POTION = new Flight(0.5, 0.05, 20.0F);
    private static final Flight PEARL = new Flight(1.5, 0.03, 0.0F);
    private static final double DRAG = 0.99;

    /** Everybody within four blocks gets something from a potion that breaks, he himself as well. */
    private static final double SPLASH_RADIUS = 4.2;
    /** From here on he takes a potion into his hand and runs until he is close enough to throw it. */
    private static final double POTION_RANGE = 14.0;
    /** What only works for a moment may break closer to him, because he gets much less of it than whoever is hit. */
    private static final double NEAREST_BLAST = 2.8;
    /** Armor does not help against it. So for somebody with a lot of it, it is worth more than any sword. */
    private static final double NEAREST_WITH_ARMOR = 2.0;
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
    /** Where the other one was a tick ago, and how fast he moves. */
    private Vec3 seenAt = Vec3.ZERO;
    private Vec3 speed = Vec3.ZERO;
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
        if (enemy != null) {
            Vec3 step = enemy.position().subtract(this.seenAt).multiply(1.0, 0.0, 1.0);
            // Somebody else, or he has been teleported
            this.speed = step.lengthSqr() > 1.5 ? Vec3.ZERO : this.speed.scale(0.7).add(step.scale(0.3));
            this.seenAt = enemy.position();
        }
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
                    worth = sees && close && distance > this.nearest(stack, enemy) && distance < POTION_RANGE && !this.body.isUnderWater() && !this.friendIsNear(enemy) ? harm + 2.0 : 0.0;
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
        if (best == null || best == Kind.PEARL && this.aimAt(enemy, PEARL) == null) {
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

    /** How far away somebody has to be, so that it is worth it. */
    private double nearest(ItemStack stack, LivingEntity enemy) {
        boolean hurtsMe = false;
        for (MobEffectInstance effect : PotionUtils.getMobEffects(stack)) {
            if (!effect.getEffect().isInstantenous()) {
                return SPLASH_RADIUS;
            }
            hurtsMe |= effect.getEffect() == MobEffects.HARM;
        }
        if (!hurtsMe) {
            // Healing that burns the undead does him good
            return 1.0;
        }
        return this.body.getHealth() < 9.0F ? SPLASH_RADIUS : enemy.getArmorValue() >= 10 ? NEAREST_WITH_ARMOR : NEAREST_BLAST;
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
        if (this.doing == Kind.THROW) {
            // Towards him, until he is close enough
            this.body.legs().walk((float) (Mth.atan2(enemy.getZ() - this.body.getZ(), enemy.getX() - this.body.getX()) * Mth.RAD_TO_DEG) - 90.0F,
                    this.body.isInWater() || this.body.horizontalCollision && this.body.onGround(), true, false);
        } else {
            this.body.legs().press(0, 0, this.body.isInWater(), false, false);
        }
        switch (this.doing) {
            case DRINK -> {
                if (!this.body.isUsingItem() && this.started || this.body.distanceTo(enemy) < 4.0) {
                    this.stop(30);
                    return false;
                }
                this.body.legs().look(enemy.getEyePosition(), 15.0F);
                this.body.hands().use(this.body.getInventory().selected);
                this.body.rival().opened();
                this.started = true;
            }
            case SPLASH -> {
                this.body.hands().use(this.body.getInventory().selected);
                this.body.rival().opened();
                this.stop(8);
            }
            case THROW, PEARL -> {
                Aim aim = this.aimAt(enemy, this.doing == Kind.PEARL ? PEARL : POTION);
                double distance = this.body.distanceTo(enemy);
                if (this.doing == Kind.THROW ? distance < this.nearest(held, enemy) - 0.8 || distance > POTION_RANGE + 2.0 || this.friendIsNear(enemy) : aim == null) {
                    this.stop(20);
                    return false;
                }
                if (aim == null) {
                    this.body.legs().look(enemy.getEyePosition(), 30.0F);
                    return true;
                }
                float off = Math.abs(Mth.wrapDegrees(aim.yaw - this.body.getYRot())) + Math.abs(aim.pitch - this.body.getXRot());
                if (off < 3.0F && this.body.tickCount - this.began > 1) {
                    if (NemesisConfig.DEBUG.get()) {
                        ProjectNemesis.LOGGER.info("{} throws {} at {}, {} blocks away, moving {}: {}", this.body.getGameProfile().getName(), held, enemy.getName().getString(), distance,
                                this.speed, aim);
                    }
                    this.body.hands().throwHeld();
                    // From now on he does not get new things on the way anymore
                    this.body.rival().opened();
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
        if (way.horizontalDistance() < 0.5) {
            return null;
        }
        if (flight == PEARL) {
            if (way.y > 3.0) {
                // It also brings him there if it hits somebody, and up there that is easier than to hit the floor
                Vec3 middle = enemy.position().add(0.0, enemy.getBbHeight() * 0.5, 0.0);
                Aim straight = this.checked(from, this.solve(from, middle, flight), flight, middle, true);
                return straight != null ? straight : this.checked(from, this.solve(from, to.add(0.0, 1.0, 0.0), flight), flight, to, false);
            }
            // Beside him, not in his arms
            to = to.subtract(way.multiply(1.0, 0.0, 1.0).normalize().scale(1.5));
            return this.checked(from, this.solve(from, to, flight), flight, to, false);
        }
        // By the time it gets there he will be somewhere else, if he goes on like this
        Aim aim = null;
        Vec3 there = to;
        for (int round = 0; round < 3; round++) {
            aim = this.solve(from, there, flight);
            if (aim == null) {
                return null;
            }
            there = to.add(this.speed.scale(Math.min(aim.ticks, 14) * 0.8));
        }
        return this.checked(from, aim, flight, there, true);
    }

    @Nullable
    private Aim checked(Vec3 from, @Nullable Aim aim, Flight flight, Vec3 to, boolean body) {
        return aim != null && this.lands(from, aim, flight, to, body) ? aim : null;
    }

    /** How fast something moves that leaves his hand: forward and up. His own speed comes on top. */
    private Vec3 launch(float yaw, float pitch, Flight flight) {
        double flat = Math.cos(pitch * Mth.DEG_TO_RAD);
        double up = -Math.sin((pitch - flight.raised) * Mth.DEG_TO_RAD);
        double length = Math.sqrt(flat * flat + up * up);
        Vec3 own = this.body.getDeltaMovement();
        double push = own.multiply(1.0, 0.0, 1.0).dot(Vec3.directionFromRotation(0.0F, yaw));
        return new Vec3(flat / length * flight.speed + push, up / length * flight.speed + (this.body.onGround() ? 0.0 : own.y), 0.0);
    }

    /** Tries one angle after the other, from below, until it is high enough when it gets there. */
    @Nullable
    private Aim solve(Vec3 from, Vec3 to, Flight flight) {
        Vec3 way = to.subtract(from);
        double distance = way.horizontalDistance();
        float yaw = (float) (Mth.atan2(way.z, way.x) * Mth.RAD_TO_DEG) - 90.0F;
        for (float pitch = 60.0F; pitch > -50.0F; pitch -= 0.5F) {
            Vec3 speed = this.launch(yaw, pitch, flight);
            double vx = speed.x;
            double vy = speed.y;
            double x = 0.0;
            double y = 0.0;
            for (int ticks = 1; ticks < 160 && vx > 0.005; ticks++) {
                if (x + vx >= distance) {
                    if (y + vy * (distance - x) / vx >= way.y) {
                        return new Aim(yaw, pitch, ticks);
                    }
                    break;
                }
                x += vx;
                y += vy;
                vx *= DRAG;
                vy = vy * DRAG - flight.gravity;
            }
        }
        return null;
    }

    /**
     * Whether nothing is in the way, and the place where it lands is a good one.
     *
     * @param body somebody stands there, so it does not get any further
     */
    private boolean lands(Vec3 from, Aim aim, Flight flight, Vec3 to, boolean body) {
        Vec3 speed = this.launch(aim.yaw, aim.pitch, flight);
        Vec3 direction = Vec3.directionFromRotation(0.0F, aim.yaw);
        Vec3 at = from;
        double flat = speed.x;
        double up = speed.y;
        for (int i = 0; i < 160 && at.y > to.y - 24.0; i++) {
            Vec3 next = at.add(direction.x * flat, up, direction.z * flat);
            BlockHitResult hit = this.body.level().clip(new ClipContext(at, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this.body));
            Vec3 end = hit.getType() == HitResult.Type.MISS ? next : hit.getLocation();
            if (body && distance(to, at, end) < 0.6) {
                return true;
            }
            if (hit.getType() != HitResult.Type.MISS) {
                // Whoever lands at the side of a tower falls down again
                return end.distanceTo(to) < 2.5 && (flight != PEARL || hit.getDirection() == Direction.UP && this.isSafe(hit));
            }
            at = next;
            flat *= DRAG;
            up = up * DRAG - flight.gravity;
        }
        return false;
    }

    /** How close a line comes to a point. */
    private static double distance(Vec3 point, Vec3 from, Vec3 to) {
        Vec3 way = to.subtract(from);
        double share = way.lengthSqr() < 1.0E-6 ? 0.0 : Mth.clamp(point.subtract(from).dot(way) / way.lengthSqr(), 0.0, 1.0);
        return from.add(way.scale(share)).distanceTo(point);
    }

    private boolean isSafe(BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        return !Surveyor.hurts(this.body.level().getBlockState(pos)) && !Surveyor.hurts(this.body.level().getBlockState(pos.relative(hit.getDirection())));
    }
}
