package com.projectnemesis.hunt;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.Backpack;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.NemesisBrain;
import com.projectnemesis.brain.plan.Approach;
import com.projectnemesis.brain.sense.Surveyor;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.squad.Mission;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Rabbit;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;

/**
 * Everything between two fights: he goes after his prey wherever it is, eats, picks up useful things, and decides from
 * which side he comes. He always knows where his prey is. Without a prey he goes to his post, see {@link Mission}, or takes
 * a walk.
 */
public final class Hunter {
    private static final double SNEAK_DISTANCE = 14.0;
    private static final double SNIPE_DISTANCE = 22.0;
    private static final double STALK_DISTANCE = 34.0;
    private static final int MAX_STALK_TICKS = 20 * 40;
    /** Longer than this nobody tries to get to something that lies around. */
    private static final int COLLECT_TICKS = 20 * 10;

    /** What he is doing, for the brain page and the commands. */
    public enum Activity {
        WAITING, HUNTING, SNEAKING, SNIPING, STALKING, EATING, COLLECTING, HUNTING_FOOD, TO_PORTAL, FIGHTING,
        STROLLING, GUARDING, PROTECTING, STEALING, CARRYING, SURVIVING, FLEEING,
        /** Waits for the others of his team. */
        GATHERING,
        ESCORTING,
        /** On the way to where a thief will be. */
        INTERCEPTING,
        /** Gets back what belongs to his team. */
        RETURNING,
        /** Follows a way that somebody has drawn for him. */
        ON_ROUTE,
        /** In a hole in the ground, see {@link Shelter}. */
        HIDING,
        /** Switched off. */
        OFF
    }

    /** This far he walks around while there is nothing to do. */
    private static final int STROLL = 10;
    /** Ticks without any movement after which he tries something else. */
    private static final int STEP_ASIDE = 160;
    private static final int DIG_OUT = 400;
    private static final int HELPLESS = 700;

    private final NemesisPlayer player;
    private final NemesisBrain brain;
    private final Navigator navigator;
    private final Traveler traveler;
    private final Chase chase;
    private Activity activity = Activity.WAITING;
    @Nullable
    private ItemEntity wanted;
    private int wantedSince;
    /** Things he could not get to, by their number in the world. */
    private final Set<Integer> outOfReach = new HashSet<>();
    @Nullable
    private Animal meal;
    private int stalked;
    @Nullable
    private BlockPos strollTo;
    private int strollAgain;
    private float gaze;
    /** Where he was a second ago, and for how long he has wanted to get somewhere without moving at all. */
    private Vec3 restedAt = Vec3.ZERO;
    private int stuck;
    /** A few steps to the side, because something does not work. */
    @Nullable
    private BlockPos aside;
    private int asideUntil;

    public Hunter(NemesisPlayer player, NemesisBrain brain) {
        this.player = player;
        this.brain = brain;
        this.navigator = new Navigator(player);
        this.traveler = new Traveler(player, this.navigator);
        this.chase = new Chase(player, this.navigator);
    }

    public Activity activity() {
        return this.activity;
    }

    public void fighting() {
        this.activity = Activity.FIGHTING;
        this.stalked = 0;
        this.chase.over();
    }

    public Navigator navigator() {
        return this.navigator;
    }

    public Chase chase() {
        return this.chase;
    }

    /** For how many ticks he has wanted to get somewhere without moving at all. */
    public int stuck() {
        return this.stuck;
    }

    /** Switched off: nothing moves anymore. */
    public void sleep() {
        this.activity = Activity.OFF;
        this.navigator.stop();
    }

    /**
     * One tick without a fight.
     *
     * @param prey whom he goes after, null if there is nobody
     * @param calm no enemy is close
     */
    public void tick(Mission mission, @Nullable LivingEntity prey, Approach approach, boolean calm) {
        if (this.aside != null && this.player.tickCount < this.asideUntil && !cell(this.player).closerThan(this.aside, 1.5)) {
            this.navigator.walkTo(this.aside, 1.0, true);
        } else {
            this.aside = null;
            this.act(mission, prey, approach, calm);
        }
        this.watch();
    }

    /** Somebody who wants to get somewhere but does not move for a long time helps himself, whatever the reason is. */
    private void watch() {
        if (this.player.tickCount % 20 != 0) {
            return;
        }
        boolean tries = this.navigator.isAsked() && !this.navigator.isWorking();
        boolean still = this.player.position().distanceToSqr(this.restedAt) < 0.5;
        this.restedAt = this.player.position();
        this.stuck = tries && still ? this.stuck + 20 : 0;
        if (this.stuck == 0) {
            return;
        }
        if (this.stuck % STEP_ASIDE == 0) {
            this.navigator.startOver();
            this.aside = Spots.near(this.player.serverLevel(), cell(this.player), 4.0, this.player.getRandom());
            this.asideUntil = this.player.tickCount + 60;
        }
        if (this.stuck == DIG_OUT) {
            // Not even that has helped
            this.navigator.digOut();
        }
        if (this.stuck >= HELPLESS) {
            this.stuck = 0;
            BlockPos here = cell(this.player);
            Spots.around(this.player.serverLevel(), here, 5.0).stream().filter(spot -> !spot.equals(here)).findFirst().ifPresent(spot -> {
                Vec3 place = Spots.footing(this.player.level(), spot);
                ProjectNemesis.LOGGER.debug("{} was stuck at {}", this.player.getGameProfile().getName(), this.player.position());
                this.player.teleportTo(this.player.serverLevel(), place.x, place.y, place.z, this.player.getYRot(), this.player.getXRot());
            });
        }
    }

    private void act(Mission mission, @Nullable LivingEntity prey, Approach approach, boolean calm) {
        if (this.player.tickCount % 20 == 0 && calm) {
            this.player.hands().backpack().dress();
        }
        if (calm && !this.navigator.isWorking() && !mission.runs() && this.eat()) {
            return;
        }
        if (calm && mission.mayWander() && (this.collect() || this.findFood())) {
            return;
        }
        this.showWeapon();
        if (prey != null && !mission.runs()) {
            if (prey.level() == this.player.level()) {
                this.traveler.arrived();
                this.approach(prey, approach);
                return;
            }
            if (NemesisConfig.OTHER_DIMENSIONS.get()) {
                this.activity = Activity.TO_PORTAL;
                this.traveler.follow((ServerLevel) prey.level(), prey.blockPosition());
                return;
            }
        }
        Mission.Post post = mission.post();
        if (post != null) {
            this.hold(post);
        } else {
            this.stroll(mission.home());
        }
    }

    /** Goes to his post and stays there. */
    private void hold(Mission.Post post) {
        if (post.level() != this.player.level()) {
            this.activity = Activity.TO_PORTAL;
            this.traveler.follow(post.level(), post.pos());
            return;
        }
        this.traveler.arrived();
        this.activity = post.activity();
        Vec3 goal = Vec3.atBottomCenterOf(post.pos());
        double dx = goal.x - this.player.getX();
        double dz = goal.z - this.player.getZ();
        double height = post.activity() == Activity.HIDING ? 0.6 : Math.max(2.5, post.radius());
        boolean there = dx * dx + dz * dz <= post.radius() * post.radius() && Math.abs(goal.y - this.player.getY()) < height;
        if (!there) {
            double radius = Math.max(0.4, post.radius() * 0.8);
            if (breaksThings(post.activity())) {
                this.navigator.goTo(post.pos(), radius, post.hurry(), false);
            } else {
                this.navigator.walkTo(post.pos(), radius, post.hurry());
            }
            return;
        }
        this.navigator.stop();
        this.player.legs().stand();
        if (this.player.isInWater()) {
            this.player.legs().press(0, 0, true, false, false);
        }
        if (post.activity() == Activity.HIDING) {
            boolean closing = this.player.tickCount % 10 == 0 && !Shelter.close(this.player);
            if (!closing && !(Shelter.isClosed(this.player) && this.recover())) {
                this.lookAround();
            }
        } else if (post.activity() == Activity.STEALING && post.look() != null && post.radius() <= 2.0) {
            this.player.legs().look(post.look(), 20.0F);
            if (this.player.tickCount % 6 == 0) {
                this.player.swing(InteractionHand.MAIN_HAND);
            }
        } else if (post.look() != null && this.player.tickCount / 80 % 3 != 0) {
            this.player.legs().look(post.look(), 6.0F);
        } else {
            this.lookAround();
        }
    }

    /** Thieves and refugees come through walls if they have to. Bodyguards and guests do not. */
    private static boolean breaksThings(Activity activity) {
        return switch (activity) {
            case STEALING, CARRYING, COLLECTING, RETURNING, ESCORTING, INTERCEPTING, FLEEING, HIDING -> true;
            default -> false;
        };
    }

    private void lookAround() {
        if (this.player.tickCount % 50 == 0) {
            this.gaze = this.player.getYRot() + (this.player.getRandom().nextFloat() - 0.5F) * 180.0F;
        }
        this.player.legs().turn(this.gaze, 0.0F, 6.0F);
    }

    /** Walks around a little, stops, looks around. Like somebody who waits for something to happen. */
    private void stroll(@Nullable BlockPos home) {
        this.traveler.arrived();
        BlockPos here = cell(this.player);
        if (this.strollTo != null && (this.navigator.failures() > 1 || here.closerThan(this.strollTo, 1.8))) {
            this.strollTo = null;
            this.strollAgain = 60 + this.player.getRandom().nextInt(140);
        }
        if (this.strollTo == null && --this.strollAgain <= 0) {
            BlockPos center = home == null ? here : home;
            boolean lost = !here.closerThan(center, STROLL * 2.0);
            BlockPos spot = lost ? center : Spots.near(this.player.serverLevel(), center, 2.0 + this.player.getRandom().nextInt(STROLL), this.player.getRandom());
            if (spot != null && spot.closerThan(here, 1.8)) {
                // There is hardly any room here, perhaps he is locked in. So he wants to get out, and finds out whether there is a way.
                spot = surface(this.player.level(), center.offset(this.player.getRandom().nextInt(STROLL * 2 + 1) - STROLL, 0, this.player.getRandom().nextInt(STROLL * 2 + 1) - STROLL));
            }
            this.strollTo = spot;
            this.strollAgain = spot != null ? 0 : 60;
            this.navigator.startOver();
        }
        if (this.strollTo == null) {
            this.idle();
            this.lookAround();
            return;
        }
        this.activity = Activity.STROLLING;
        this.navigator.walkTo(this.strollTo, 1.5, false);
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
    }

    // ------------------------------------------------------------------ Getting there

    private void approach(LivingEntity prey, Approach approach) {
        if (this.chase.act(prey)) {
            this.activity = Activity.HUNTING;
            return;
        }
        double distance = this.player.distanceTo(prey);
        switch (approach) {
            case AMBUSH -> {
                if (distance < SNEAK_DISTANCE && !this.noticedBy(prey)) {
                    this.activity = Activity.SNEAKING;
                    this.navigator.goTo(behind(prey), 1.0, false, true);
                    return;
                }
            }
            case SNIPE -> {
                if (distance < SNIPE_DISTANCE && Surveyor.sees(this.player, prey) && this.player.hands().backpack().bow() != Backpack.NONE
                        && this.player.hands().backpack().gun() == Backpack.NONE) {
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
            this.navigator.goTo(surface(this.player.level(), BlockPos.containing(this.player.position().add(away))), 3.0, true, false);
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

    /**
     * The block in which something stands or lies. Paths, fields and deep snow are a little lower than a whole block, so for the
     * game somebody on them is inside the ground. On a slab or a carpet it is the block with the slab or the carpet.
     */
    public static BlockPos cell(Entity entity) {
        return entity.onGround() && !entity.isInWater() ? BlockPos.containing(entity.getX(), entity.getY() + Surveyor.EDGE, entity.getZ()) : entity.blockPosition();
    }

    /** The place below someone, also if he is in the air. */
    public static BlockPos ground(LivingEntity entity) {
        BlockPos pos = cell(entity);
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

    /** Where somebody would stand at this place. Below a roof, for example in the Nether, it is the floor nearby. */
    public static BlockPos surface(Level level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return pos;
        }
        BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos);
        if (!level.dimensionType().hasCeiling() && top.getY() <= pos.getY() + 6) {
            return top;
        }
        for (int d = 0; d < 7; d++) {
            for (int side = -1; side <= 1; side += 2) {
                BlockPos spot = pos.above(d * side);
                if (level.getBlockState(spot).getCollisionShape(level, spot).isEmpty() && !level.getBlockState(spot.below()).getCollisionShape(level, spot.below()).isEmpty()) {
                    return spot;
                }
            }
        }
        return top;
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

    /** In his hole nobody disturbs him. So he heals himself and eats, and does not wait for the next blow. */
    private boolean recover() {
        if (this.player.isUsingItem()) {
            return true;
        }
        Backpack backpack = this.player.hands().backpack();
        float health = this.player.getHealth() / this.player.getMaxHealth();
        boolean bad = health < 0.6F && backpack.hasMedicine() && !this.player.hasEffect(MobEffects.REGENERATION);
        int slot = bad ? backpack.heal() : health < 1.0F && this.player.getFoodData().needsFood() ? backpack.food() : Backpack.NONE;
        if (slot == Backpack.NONE) {
            return false;
        }
        this.player.hands().use(slot);
        return true;
    }

    /** Picks up things nearby that are better than what he has. */
    private boolean collect() {
        if (this.player.tickCount % 15 == 0) {
            ItemEntity closest = this.player.level().getEntitiesOfClass(ItemEntity.class, this.player.getBoundingBox().inflate(9.0, 4.0, 9.0),
                            item -> item.isAlive() && item.onGround() && !this.outOfReach.contains(item.getId()) && this.player.hands().backpack().wants(item.getItem())).stream()
                    .min(Comparator.comparingDouble(this.player::distanceToSqr)).orElse(null);
            if (closest != this.wanted) {
                this.wanted = closest;
                this.wantedSince = this.player.tickCount;
            }
        }
        if (this.wanted == null || !this.wanted.isAlive()) {
            this.wanted = null;
            return false;
        }
        boolean inVain = this.activity == Activity.COLLECTING && this.navigator.failures() > 2 || this.player.tickCount - this.wantedSince > COLLECT_TICKS;
        if (inVain) {
            if (this.outOfReach.size() > 100) {
                this.outOfReach.clear();
            }
            this.outOfReach.add(this.wanted.getId());
            this.wanted = null;
            return false;
        }
        this.activity = Activity.COLLECTING;
        this.navigator.walkTo(cell(this.wanted), 0.5, true);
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
            this.navigator.goTo(cell(this.meal), 1.2, true, false);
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
