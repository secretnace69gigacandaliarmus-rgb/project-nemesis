package com.projectnemesis.hunt;

import com.projectnemesis.body.Backpack;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.NemesisBrain;
import com.projectnemesis.brain.plan.Approach;
import com.projectnemesis.brain.sense.Surveyor;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.rival.Rivals;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Rabbit;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Comparator;

/**
 * Everything between two fights: he goes after his prey wherever it is, eats, picks up useful things, and decides from
 * which side he comes. He always knows where his prey is.
 */
public final class Hunter {
    private static final double SNEAK_DISTANCE = 14.0;
    private static final double SNIPE_DISTANCE = 22.0;
    private static final double STALK_DISTANCE = 34.0;
    private static final int MAX_STALK_TICKS = 20 * 40;

    /** What he is doing, for the brain page and the commands. */
    public enum Activity { WAITING, HUNTING, SNEAKING, SNIPING, STALKING, WATCHING, EATING, COLLECTING, HUNTING_FOOD, TO_PORTAL, FIGHTING }

    private final NemesisPlayer player;
    private final NemesisBrain brain;
    private final Navigator navigator;
    private final Traveler traveler;
    private Activity activity = Activity.WAITING;
    @Nullable
    private ItemEntity wanted;
    @Nullable
    private Animal meal;
    private int stalked;

    public Hunter(NemesisPlayer player, NemesisBrain brain) {
        this.player = player;
        this.brain = brain;
        this.navigator = new Navigator(player);
        this.traveler = new Traveler(player, this.navigator);
    }

    public Activity activity() {
        return this.activity;
    }

    public void fighting() {
        this.activity = Activity.FIGHTING;
        this.stalked = 0;
    }

    public Navigator navigator() {
        return this.navigator;
    }

    /** One tick without a fight. {@code calm} means that no enemy is close. */
    public void tick(@Nullable LivingEntity prey, Approach approach, boolean calm) {
        if (this.player.tickCount % 20 == 0 && calm) {
            this.player.hands().backpack().dress();
        }
        if (calm && !this.navigator.isWorking() && this.eat()) {
            return;
        }
        if (calm && this.collect()) {
            return;
        }
        if (calm && this.findFood()) {
            return;
        }
        this.showWeapon();
        if (prey == null) {
            this.idle();
            return;
        }
        if (prey.level() != this.player.level()) {
            if (NemesisConfig.OTHER_DIMENSIONS.get()) {
                this.activity = Activity.TO_PORTAL;
                this.traveler.follow((ServerLevel) prey.level(), prey);
            } else {
                this.idle();
            }
            return;
        }
        this.traveler.arrived();
        this.approach(prey, approach);
    }

    /** Walks around with his weapon in the hand, like everybody who expects trouble. */
    private void showWeapon() {
        if (this.player.tickCount % 10 == 0 && !this.navigator.isWorking() && !this.player.isUsingItem()) {
            int sword = this.player.hands().backpack().sword();
            if (sword != Backpack.NONE) {
                this.player.hands().hold(sword);
            }
        }
    }

    private void idle() {
        this.activity = Activity.WAITING;
        this.navigator.stop();
        this.player.legs().stand();
        if (this.player.isInWater()) {
            this.player.legs().press(0, 0, true, false, false);
        }
        this.player.legs().turn(this.player.getYRot() + (this.player.tickCount / 60 % 2 == 0 ? 2.0F : -2.0F), 0.0F, 5.0F);
    }

    // ------------------------------------------------------------------ Getting there

    private void approach(LivingEntity prey, Approach approach) {
        double distance = this.player.distanceTo(prey);
        boolean harmless = !this.player.canFight(prey);
        if (harmless) {
            // Nobody can hurt a player in creative mode. He comes close, stands there and watches.
            this.activity = Activity.WATCHING;
            if (distance < 7.0 && Surveyor.sees(this.player, prey)) {
                this.navigator.stop();
                this.player.legs().stand();
                this.player.legs().look(prey.getEyePosition(), 15.0F);
            } else {
                this.navigator.goTo(ground(prey), 4.0, distance > 12.0, false);
            }
            return;
        }
        switch (approach) {
            case AMBUSH -> {
                if (distance < SNEAK_DISTANCE && !this.noticedBy(prey)) {
                    this.activity = Activity.SNEAKING;
                    this.navigator.goTo(behind(prey), 1.0, false, true);
                    return;
                }
            }
            case SNIPE -> {
                if (distance < SNIPE_DISTANCE && Surveyor.sees(this.player, prey) && this.player.hands().backpack().bow() != Backpack.NONE) {
                    this.activity = Activity.SNIPING;
                    this.navigator.stop();
                    this.brain.shootFrom(prey);
                    return;
                }
            }
            case STALK -> {
                if (this.stalked < MAX_STALK_TICKS && distance < STALK_DISTANCE + 8.0 && !this.goodMoment(prey)) {
                    this.stalk(prey, distance);
                    return;
                }
            }
            default -> {
            }
        }
        this.activity = Activity.HUNTING;
        // If he is that close and still not fighting, there is a wall in between
        this.navigator.goTo(ground(prey), distance < 3.0 ? 0.4 : 1.5, true, false);
    }

    /** Whether the other one looks in his direction and could see him. */
    public boolean noticedBy(LivingEntity prey) {
        Vec3 way = this.player.getEyePosition().subtract(prey.getEyePosition()).normalize();
        return prey.getLookAngle().dot(way) > 0.55 && Surveyor.sees(prey, this.player);
    }

    private boolean goodMoment(LivingEntity prey) {
        boolean wounded = prey.getHealth() < prey.getMaxHealth() * 0.65F;
        boolean busy = prey.getLastHurtByMob() != null && prey.getLastHurtByMob() != this.player && prey.tickCount - prey.getLastHurtByMobTimestamp() < 100
                || prey.isSleeping() || prey.isUsingItem() || prey instanceof ServerPlayer other && other.containerMenu != other.inventoryMenu;
        return wounded || busy;
    }

    private void stalk(LivingEntity prey, double distance) {
        this.activity = Activity.STALKING;
        this.stalked++;
        if (distance < STALK_DISTANCE - 10.0 && this.noticedBy(prey)) {
            // Steps back out of sight
            Vec3 away = this.player.position().subtract(prey.position()).multiply(1.0, 0.0, 1.0).normalize().scale(14.0);
            this.navigator.goTo(surface(BlockPos.containing(this.player.position().add(away))), 3.0, true, false);
        } else if (distance > STALK_DISTANCE) {
            this.navigator.goTo(ground(prey), STALK_DISTANCE - 6.0, true, false);
        } else {
            this.navigator.stop();
            this.player.legs().press(0, 0, false, false, true);
            this.player.legs().look(prey.getEyePosition(), 12.0F);
        }
    }

    private BlockPos behind(LivingEntity prey) {
        Vec3 back = prey.getLookAngle().multiply(1.0, 0.0, 1.0);
        Vec3 spot = back.lengthSqr() < 1.0E-3 ? prey.position() : prey.position().subtract(back.normalize().scale(2.0));
        BlockPos pos = BlockPos.containing(spot);
        return this.player.distanceTo(prey) < 4.0 ? ground(prey) : pos;
    }

    /** The place below someone, also if he is in the air. */
    static BlockPos ground(LivingEntity entity) {
        BlockPos pos = entity.blockPosition();
        if (entity.onGround() || entity.isInWater()) {
            return pos;
        }
        for (int i = 0; i < 12; i++) {
            BlockPos below = pos.below(i + 1);
            if (!entity.level().isLoaded(below) || !entity.level().getBlockState(below).getCollisionShape(entity.level(), below).isEmpty()) {
                return pos.below(i);
            }
        }
        return pos;
    }

    private BlockPos surface(BlockPos pos) {
        return this.player.level().isLoaded(pos) ? this.player.level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos) : pos;
    }

    // ------------------------------------------------------------------ Looking after himself

    private boolean eat() {
        int food = this.player.getFoodData().getFoodLevel();
        boolean wounded = this.player.getHealth() < this.player.getMaxHealth();
        int slot = this.player.hands().backpack().food();
        boolean hungry = food <= 14 || wounded && food < 20;
        if (slot == Backpack.NONE || !hungry && this.activity != Activity.EATING || food >= 20) {
            if (this.activity == Activity.EATING) {
                this.player.hands().stopUsing();
                this.activity = Activity.WAITING;
            }
            return false;
        }
        this.activity = Activity.EATING;
        this.navigator.stop();
        this.player.legs().stand();
        this.player.hands().use(slot);
        return true;
    }

    /** Picks up things nearby that are better than what he has. */
    private boolean collect() {
        if (this.player.tickCount % 15 == 0) {
            this.wanted = this.player.level().getEntitiesOfClass(ItemEntity.class, this.player.getBoundingBox().inflate(9.0, 4.0, 9.0),
                            item -> item.isAlive() && item.onGround() && this.player.hands().backpack().wants(item.getItem())).stream()
                    .min(Comparator.comparingDouble(this.player::distanceToSqr)).orElse(null);
        }
        if (this.wanted == null || !this.wanted.isAlive() || this.navigator.failures() > 2) {
            this.wanted = null;
            return false;
        }
        this.activity = Activity.COLLECTING;
        this.navigator.goTo(this.wanted.blockPosition(), 0.5, true, false);
        return true;
    }

    /** Without anything to eat he hunts animals, like every player at the beginning. */
    private boolean findFood() {
        if (this.player.getFoodData().getFoodLevel() > 8 || this.player.hands().backpack().food() != Backpack.NONE) {
            this.meal = null;
            return false;
        }
        if (this.player.tickCount % 40 == 0 && (this.meal == null || !this.meal.isAlive())) {
            this.meal = this.player.level().getEntitiesOfClass(Animal.class, this.player.getBoundingBox().inflate(28.0, 8.0, 28.0),
                            animal -> !animal.isBaby() && (animal instanceof Cow || animal instanceof Pig || animal instanceof Sheep
                                    || animal instanceof Chicken || animal instanceof Rabbit)).stream()
                    .min(Comparator.comparingDouble(this.player::distanceToSqr)).orElse(null);
        }
        if (this.meal == null || !this.meal.isAlive()) {
            return false;
        }
        this.activity = Activity.HUNTING_FOOD;
        double distance = this.player.getEyePosition().distanceTo(this.meal.getBoundingBox().getCenter());
        if (distance < 3.2) {
            this.brain.swingAt(this.meal);
        } else {
            this.navigator.goTo(this.meal.blockPosition(), 1.2, true, false);
        }
        return true;
    }

    public void close() {
        this.navigator.stop();
        Rivals.get(this.player.server).portals().trim();
    }

    /** Direction from him to somebody, for commands. */
    public static String heading(Vec3 from, Vec3 to) {
        String[] names = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
        double yaw = Mth.atan2(to.z - from.z, to.x - from.x) * Mth.RAD_TO_DEG - 90.0;
        return names[Math.floorMod(Math.round((float) yaw / 45.0F), 8)];
    }
}
