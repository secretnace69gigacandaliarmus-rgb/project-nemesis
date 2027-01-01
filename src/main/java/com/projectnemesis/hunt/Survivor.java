package com.projectnemesis.hunt;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.sense.Surveyor;
import com.projectnemesis.squad.Mission;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How to stay alive. It knows no danger by name. Monsters are judged by their strength, everything else by what it does:
 * places where something has hurt him, strange things that move without being alive (a tornado, a wave, a machine of another
 * mod), rising water. From that it decides whether to stand and fight, where to run, or to hide in the ground.
 */
public final class Survivor {
    private static final int THINK_TICKS = 10;
    private static final int DIRECTIONS = 16;
    private static final int[] DISTANCES = {9, 18, 30};
    private static final double SEES_STRANGE = 140.0;
    private static final int HARM_LASTS = 20 * 25;
    /** So long he remembers who was after him, also if they cannot see him at the moment. */
    private static final int PURSUIT_LASTS = 100;
    /** Whoever runs faster than this, in blocks per tick, will catch him sooner or later. */
    private static final double OUTRUN_SPEED = 0.23;
    /** From here on it is worth running. */
    private static final double ALARM = 1.0;
    /** Something huge does harm so far to both sides of its way, and so far ahead of its middle. */
    private static final double HUGE_LANE = 140.0;
    private static final double HUGE_REACH = 60.0;
    /** Blocks per tick on uneven ground. */
    private static final double RUNNING = 0.24;
    /** Whatever is slower than this never catches him. */
    private static final double SLOW = 0.22;
    /** If something huge is this close, he has to decide whether he can still get out of its way. */
    private static final double DECIDE_TICKS = 500.0;
    private static final double LAST_CHANCE_TICKS = 260.0;
    /** Nobody stays in a hole forever because of something that does not go away. */
    private static final int MAX_HIDING = 20 * 150;
    /** After this time without any harm he gets used to it. */
    private static final int HARMLESS_AFTER = 20 * 180;

    /** @param fire he was burning. Then it hurts wherever he goes. */
    private record Harm(Vec3 where, int until, boolean fire) {
    }

    /**
     * Something that is neither alive nor a thing everybody knows.
     *
     * @param huge it moves through everything, or is as large as a house. Such things do harm far around them.
     */
    private record Strange(int id, Vec3 where, Vec3 speed, boolean huge) {
        private boolean falls() {
            return this.speed.y < -0.15;
        }
    }

    /** Positions of strange things a moment ago, to see where they are going. Shared, because looking through a whole world takes time. */
    private static final Map<ResourceKey<Level>, Sighting> SIGHTINGS = new HashMap<>();

    private static final class Sighting {
        private int time = -1000;
        private Map<Integer, Vec3> before = new HashMap<>();
        private List<Strange> now = List.of();
    }

    /** Somebody who is after him or his friends. */
    private static final class Pursuer {
        private int until;
        private Vec3 seenAt;
        private int seenTime;

        private Pursuer(Mob mob, int now) {
            this.seenAt = mob.position();
            this.seenTime = now;
        }

        /** Blocks per tick on the way to him, 0 if he did something else. */
        private double speed(Mob mob, Vec3 goal, int now) {
            int since = now - this.seenTime;
            if (since < 5) {
                return 0.0;
            }
            Vec3 way = mob.position().subtract(this.seenAt).multiply(1.0, 0.0, 1.0);
            Vec3 wish = goal.subtract(this.seenAt).multiply(1.0, 0.0, 1.0);
            double length = way.length();
            boolean runs = mob.hurtTime == 0 && length > 0.1 && way.dot(wish) > 0.7 * length * wish.length();
            this.seenAt = mob.position();
            this.seenTime = now;
            // Faster than this is only somebody who was pushed or teleported
            return runs && length / since < 0.6 ? length / since : 0.0;
        }
    }

    private final NemesisPlayer body;
    private final Mission mission;
    private final List<Harm> harms = new ArrayList<>();
    private List<Mob> attackers = List.of();
    private final Map<Mob, Pursuer> pursuers = new HashMap<>();
    /** The fastest he has seen each kind of them run. */
    private final Map<EntityType<?>, Double> pace = new HashMap<>();
    private boolean brave = true;
    private boolean cornered;
    @Nullable
    private Vec3 watched;
    @Nullable
    private BlockPos refuge;
    private int keepUntil;
    @Nullable
    private Shelter shelter;
    private int hiddenAt;
    private int calmSince;
    private int noShelterBefore;
    /** Strange things that have been there for a long time and did nothing, and since when he knows the others. */
    private final Set<Integer> harmless = new HashSet<>();
    private final Map<Integer, Integer> known = new HashMap<>();
    private int lastHarm = -10_000;
    private int thoughtAt = -1000;
    /** Height of the water or lava at certain places when he last looked. */
    private final Map<Long, Integer> levels = new HashMap<>();
    private int floodLevel;
    private int flooding;
    /** When he was last hit from behind, and until when he does not run because it is of no use. */
    private int hitWhileRunning = -1000;
    private int standUntil;

    public Survivor(NemesisPlayer body, Mission mission) {
        this.body = body;
        this.mission = mission;
    }

    /** He is strong enough to fight, alone or together with the others. */
    public boolean brave() {
        return this.brave;
    }

    /** Where he runs, null if he is fine where he is. */
    @Nullable
    public BlockPos refuge() {
        return this.refuge;
    }

    public List<Mob> attackers() {
        return this.attackers;
    }

    /** He would like to run, but has to fight, or it is the better idea for the moment. */
    public boolean cornered() {
        return this.cornered;
    }

    /** Something huge that is still around, so he keeps an eye on it instead of taking a walk. Null if there is nothing. */
    @Nullable
    public Vec3 watches() {
        return this.watched;
    }

    /** The hole he hides in or comes out of, null if there is none. */
    @Nullable
    public Shelter shelter() {
        return this.shelter;
    }

    /** Remembers where something has hurt him that is no creature. */
    public void hurtBy(DamageSource source) {
        int now = this.body.tickCount;
        if (source.getEntity() instanceof LivingEntity) {
            if (this.refuge != null && !this.brave && source.getEntity().distanceToSqr(this.body) < 5.0 * 5.0) {
                if (now - this.hitWhileRunning < 80) {
                    this.standUntil = now + 100;
                    this.thoughtAt = -1000;
                }
                this.hitWhileRunning = now;
            }
            return;
        }
        if (source.is(DamageTypeTags.IS_FALL) || source.is(DamageTypes.STARVE) || source.is(DamageTypes.MAGIC) || source.is(DamageTypes.WITHER)) {
            // Has nothing to do with the place
            return;
        }
        boolean inside = source.is(DamageTypeTags.IS_DROWNING) || source.is(DamageTypeTags.IS_FIRE) && !source.is(DamageTypes.ON_FIRE) || source.is(DamageTypeTags.IS_FREEZING)
                || source.is(DamageTypes.IN_WALL);
        if (this.shelter != null && this.shelter.reached(this.body)) {
            if (inside) {
                // Water, lava or sand has come in. Everything else would be worse outside.
                this.shelter = null;
                this.noShelterBefore = now + 20 * 40;
            } else if (!source.is(DamageTypes.ON_FIRE)) {
                // Not deep enough
                Shelter deeper = this.shelter.deeper(this.body);
                this.shelter = deeper == null ? this.shelter : deeper;
            }
        }
        this.lastHarm = now;
        if (this.harms.size() < 40) {
            Vec3 where = source.getSourcePosition() != null ? source.getSourcePosition() : this.body.position();
            this.harms.add(new Harm(where, now + HARM_LASTS, source.is(DamageTypeTags.IS_FIRE)));
        }
        this.thoughtAt = -1000;
    }

    /** He has another order now. */
    public void stop() {
        this.shelter = null;
        this.refuge = null;
        this.pursuers.clear();
        this.known.clear();
        this.harmless.clear();
    }

    public void update() {
        int now = this.body.tickCount;
        if (now - this.thoughtAt < THINK_TICKS) {
            return;
        }
        this.thoughtAt = now;
        this.harms.removeIf(harm -> harm.until < now);
        ServerLevel level = this.body.serverLevel();
        level.getEntitiesOfClass(Mob.class, this.body.getBoundingBox().inflate(28.0, 12.0, 28.0), mob -> mob.isAlive() && mob.getTarget() != null
                && (mob.getTarget() == this.body || this.mission.friends().contains(mob.getTarget()))).forEach(mob -> this.pursuers.computeIfAbsent(mob, m -> new Pursuer(m, now)).until = now + PURSUIT_LASTS);
        this.pursuers.entrySet().removeIf(entry -> entry.getValue().until < now || !entry.getKey().isAlive() || entry.getKey().level() != level
                || entry.getKey().distanceToSqr(this.body) > 34.0 * 34.0);
        this.pace.replaceAll((type, speed) -> speed * 0.998);
        this.pursuers.forEach((mob, pursuer) -> this.pace.merge(mob.getType(), pursuer.speed(mob, this.body.position(), now), Math::max));
        this.attackers = this.pursuers.keySet().stream().filter(this.body::canFight).toList();
        this.brave = this.feelsStrong();
        List<Strange> strange = strangeThings(level).stream().filter(thing -> !this.harmless.contains(thing.id)
                && thing.where.distanceToSqr(this.body.position()) < SEES_STRANGE * SEES_STRANGE * (thing.huge ? 2.0 : 1.0)).toList();
        this.watched = strange.stream().filter(Strange::huge).map(Strange::where).min(Comparator.comparingDouble(this.body::distanceToSqr)).orElse(null);
        if (this.known.size() > 1000) {
            // It has been hailing for a while
            this.known.clear();
        }
        for (Strange thing : strange) {
            if (now - this.known.computeIfAbsent(thing.id, id -> now) > HARMLESS_AFTER && now - this.lastHarm > HARMLESS_AFTER / 3) {
                this.harmless.add(thing.id);
            }
        }
        this.watchWater(level);
        this.cornered = false;
        if (this.shelter != null) {
            this.hide(level, strange, now);
            return;
        }
        BlockPos here = Hunter.cell(this.body);
        double danger = this.danger(level, here, strange);
        boolean nowhereSafe = this.falling(strange) || this.hurtEverywhere(now);
        if (now >= this.noShelterBefore && (danger >= ALARM && this.cannotEscape(strange) || nowhereSafe)) {
            boolean craters = strange.stream().anyMatch(this::crashesDown);
            this.shelter = Shelter.below(this.body, Math.max(craters ? 400.0 : 200.0, this.timeLeft(strange)), craters);
            if (this.shelter != null) {
                this.refuge = null;
                this.hiddenAt = now;
                this.calmSince = now;
                return;
            }
        }
        BlockPos water = this.body.isOnFire() && !this.body.isInWaterRainOrBubble() ? this.closestWater(level, here) : null;
        if (water != null) {
            this.refuge = water;
            this.keepUntil = now + 40;
            return;
        }
        if (!this.brave && this.turnsAround(now)) {
            this.refuge = null;
            this.cornered = true;
            return;
        }
        // He looks for the next place before he stands still at this one
        if (this.refuge != null && (danger < ALARM * 0.5 || now > this.keepUntil || here.closerThan(this.refuge, danger < ALARM ? 2.5 : 6.0))) {
            this.refuge = null;
        }
        if (this.refuge == null && danger >= ALARM) {
            this.refuge = this.choose(level, here, danger, strange);
            this.keepUntil = now + 80;
            this.cornered = this.refuge == null && !this.brave;
        }
    }

    /** Stays in his hole until nothing dangerous is left above it. */
    private void hide(ServerLevel level, List<Strange> strange, int now) {
        if (this.shelter.isOver() && this.shelter.left(this.body)) {
            this.shelter = null;
            return;
        }
        if (this.danger(level, this.shelter.top(), strange) >= ALARM * 0.5 || this.falling(strange)) {
            this.calmSince = now;
        }
        if (now - this.hiddenAt > MAX_HIDING) {
            strange.forEach(thing -> this.harmless.add(thing.id));
            this.hiddenAt = now;
        }
        this.shelter.over(now - this.calmSince > 60);
    }

    /** Whoever is burning jumps into the water, if there is any. */
    @Nullable
    private BlockPos closestWater(ServerLevel level, BlockPos here) {
        return BlockPos.findClosestMatch(here, 9, 3, pos -> level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4) && level.getFluidState(pos).is(FluidTags.WATER)).orElse(null);
    }

    // ------------------------------------------------------------------ Things nobody can fight

    /** Something large is coming down, or many small things after he has been hurt already: meteors, hail and the like. */
    private boolean falling(List<Strange> strange) {
        int small = 0;
        for (Strange thing : strange) {
            if (this.crashesDown(thing)) {
                return true;
            }
            small += thing.falls() && thing.where.subtract(this.body.position()).horizontalDistance() < 45.0 ? 1 : 0;
        }
        return small >= 2 && this.body.tickCount - this.lastHarm < 20 * 90;
    }

    private boolean crashesDown(Strange thing) {
        return thing.huge && thing.falls() && thing.where.subtract(this.body.position()).horizontalDistance() < 110.0;
    }

    /** He was hurt at several places in a short time, so running does not help. */
    private boolean hurtEverywhere(int now) {
        List<Harm> fresh = this.harms.stream().filter(harm -> !harm.fire && harm.until - HARM_LASTS > now - 200).toList();
        return fresh.size() >= 3 && fresh.stream().anyMatch(harm -> harm.where.distanceToSqr(fresh.get(0).where) > 6.0 * 6.0)
                && !this.body.isInWaterOrBubble() && !this.body.isInLava();
    }

    /** Ticks until something huge gets here if it goes on like this. */
    private double timeLeft(List<Strange> strange) {
        return strange.stream().filter(Strange::huge).mapToDouble(thing -> arrival(thing, this.body.position())).min().orElse(Double.MAX_VALUE);
    }

    private static double arrival(Strange thing, Vec3 place) {
        double speed = thing.speed.horizontalDistance();
        Vec3 way = place.subtract(thing.where);
        double ahead = speed < 0.03 ? -1.0 : (way.x * thing.speed.x + way.z * thing.speed.z) / speed;
        return ahead < 0.0 || aside(thing, place) > HUGE_LANE ? Double.MAX_VALUE : Math.max(0.0, ahead - HUGE_REACH) / speed;
    }

    private static double aside(Strange thing, Vec3 place) {
        Vec3 way = place.subtract(thing.where);
        return Math.abs(way.x * thing.speed.z - way.z * thing.speed.x) / Math.max(1.0E-3, thing.speed.horizontalDistance());
    }

    /** Whether something huge comes that will be here before he is out of its way. */
    private boolean cannotEscape(List<Strange> strange) {
        for (Strange thing : strange) {
            double time = thing.huge && thing.speed.horizontalDistance() > SLOW ? arrival(thing, this.body.position()) : Double.MAX_VALUE;
            double needed = (HUGE_LANE - aside(thing, this.body.position())) / RUNNING;
            if (time < DECIDE_TICKS && needed * (time < LAST_CHANCE_TICKS ? 1.6 : 1.15) > time) {
                return true;
            }
        }
        return false;
    }

    /** Compares both sides: health, armor and weapons against everything that comes at them. */
    private boolean feelsStrong() {
        if (this.attackers.isEmpty()) {
            return true;
        }
        double ours = this.ours(14.0);
        double theirs = this.theirs(18.0);
        boolean outruns = this.outruns();
        if (this.wounded() && outruns) {
            return theirs < 14.0 && ours > theirs * 2.0;
        }
        // Whoever has decided to stand his ground does not run at the first scratch. And if they are as fast as he is, running only
        // means to be hit from behind.
        return ours * (this.brave ? 1.5 : 1.0) * (outruns ? 1.0 : 2.4) > theirs;
    }

    /** Whether he is faster than most of those who are after him. */
    private boolean outruns() {
        long fast = this.attackers.stream().filter(mob -> this.pace.getOrDefault(mob.getType(), 0.0) > OUTRUN_SPEED).count();
        return fast * 2 < this.attackers.size();
    }

    private boolean wounded() {
        return this.body.getHealth() < this.body.getMaxHealth() * 0.35F;
    }

    /** He runs, but now he fights for a moment: the first of them is far ahead of the others, or they are as fast as he is. */
    private boolean turnsAround(int now) {
        boolean close = this.attackers.stream().anyMatch(mob -> mob.distanceToSqr(this.body) < 5.0 * 5.0);
        return close && (now < this.standUntil || !this.wounded() && this.ours(8.0) > this.theirs(8.0) * 1.1);
    }

    private double ours(double within) {
        double sum = strength(this.body);
        for (LivingEntity friend : this.mission.friends()) {
            sum += friend.distanceToSqr(this.body) < within * within ? strength(friend) : 0.0;
        }
        return sum;
    }

    private double theirs(double within) {
        double sum = 0.0;
        for (Mob mob : this.attackers) {
            if (mob.distanceToSqr(this.body) < within * within) {
                double damage = mob.getAttribute(Attributes.ATTACK_DAMAGE) == null ? 4.0 : mob.getAttributeValue(Attributes.ATTACK_DAMAGE);
                sum += Math.min(120.0, mob.getHealth() * 0.35 + damage * 2.5);
            }
        }
        return sum;
    }

    private static double strength(LivingEntity fighter) {
        double armor = Math.min(20.0, fighter.getArmorValue());
        double sword = fighter instanceof NemesisPlayer nemesis ? nemesis.hands().backpack().kit().swordDamage : 6.0;
        boolean shoots = fighter instanceof NemesisPlayer nemesis && nemesis.hands().backpack().shoots();
        return (fighter.getHealth() + fighter.getAbsorptionAmount()) / (1.0 - armor * 0.035) * (0.5 + sword * 0.08) * (shoots ? 1.4 : 1.0);
    }

    // ------------------------------------------------------------------ What is dangerous

    /** Things that move around without being alive. Ordinary items, arrows, boats and the like do not count. */
    private static List<Strange> strangeThings(ServerLevel level) {
        Sighting sighting = SIGHTINGS.computeIfAbsent(level.dimension(), key -> new Sighting());
        int time = level.getServer().getTickCount();
        int since = time - sighting.time;
        if (since >= 0 && since < THINK_TICKS) {
            return sighting.now;
        }
        Map<Integer, Vec3> places = new HashMap<>();
        List<Strange> found = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof PrimedTnt) {
                found.add(new Strange(entity.getId(), entity.position(), Vec3.ZERO, false));
                continue;
            }
            if (entity instanceof LivingEntity || entity instanceof ItemEntity || entity instanceof Projectile || entity instanceof FallingBlockEntity
                    || entity instanceof Boat || entity instanceof AbstractMinecart || entity instanceof HangingEntity || entity instanceof Display
                    || isVanilla(entity.getType())) {
                continue;
            }
            places.put(entity.getId(), entity.position());
            Vec3 before = sighting.before.get(entity.getId());
            if (before != null && since > 0 && since < 100) {
                Vec3 speed = entity.position().subtract(before).scale(1.0 / since);
                boolean huge = isHuge(entity);
                if (huge || speed.horizontalDistance() > 0.03 || speed.y < -0.15) {
                    found.add(new Strange(entity.getId(), entity.position(), speed, huge));
                }
            }
        }
        sighting.time = time;
        sighting.before = places;
        sighting.now = found;
        return found;
    }

    /** Large things of other mods are often only a point in the world. But they have no solid body and are always drawn. */
    private static boolean isHuge(Entity entity) {
        float size = Math.max(entity.getBbWidth(), entity.getBbHeight());
        return size >= 6.0F || size >= 1.5F && (entity.noPhysics || entity.noCulling);
    }

    private static boolean isVanilla(EntityType<?> type) {
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(type);
        return id != null && id.getNamespace().equals("minecraft");
    }

    /** Notices when water or lava rises, by looking at the same places again and again. A lake on a hill is no flood. */
    private void watchWater(ServerLevel level) {
        int rising = 0;
        int highest = Integer.MIN_VALUE;
        double ground = this.shelter != null ? this.shelter.top().getY() : this.body.getY();
        if (this.levels.size() > 300) {
            this.levels.clear();
        }
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 25; i++) {
            int x = ((Mth.floor(this.body.getX()) >> 3) + i % 5 - 2) * 8 + 4;
            int z = ((Mth.floor(this.body.getZ()) >> 3) + i / 5 - 2) * 8 + 4;
            if (!level.hasChunk(x >> 4, z >> 4)) {
                continue;
            }
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
            int height = level.getFluidState(cursor.set(x, top, z)).isEmpty() ? Integer.MIN_VALUE : top;
            Integer before = this.levels.put(BlockPos.asLong(x, 0, z), height);
            if (before != null && height > before && height > ground - 4.0) {
                rising++;
                highest = Math.max(highest, height);
            }
        }
        if (rising >= 2) {
            this.flooding = 200;
            this.floodLevel = highest;
        } else {
            this.flooding = Math.max(0, this.flooding - THINK_TICKS);
        }
    }

    /** How bad it would be to stand there. Below 1 there is nothing to worry about. */
    private double danger(ServerLevel level, BlockPos pos, List<Strange> strange) {
        Vec3 place = Vec3.atBottomCenterOf(pos);
        double sum = 0.0;
        for (Mob mob : this.attackers) {
            double away = Math.sqrt(mob.distanceToSqr(place));
            sum += (this.brave ? 0.05 : 1.2) / Math.max(0.3, away / 9.0);
        }
        for (Harm harm : this.harms) {
            double away = harm.where.distanceTo(place);
            sum += away < 12.0 ? 1.4 * (1.0 - away / 12.0) + 0.2 : 0.0;
        }
        for (Strange thing : strange) {
            sum += threat(thing, place);
        }
        if (this.flooding > 0) {
            sum += Mth.clamp(1.6 - (pos.getY() - this.floodLevel) * 0.15, 0.0, 4.0);
        }
        BlockState state = level.getBlockState(pos);
        if (Surveyor.hurts(state) || Surveyor.hurts(level.getBlockState(pos.below()))) {
            sum += 3.0;
        }
        sum += this.heat(level, pos);
        if (state.getFluidState().is(FluidTags.WATER) && !this.body.hasEffect(MobEffects.WATER_BREATHING)) {
            sum += 0.7;
        }
        return sum;
    }

    /** Lava, fire and the like in the surroundings. One spot far away is nothing, a whole wall of it is. */
    private double heat(ServerLevel level, BlockPos pos) {
        double sum = 0.0;
        for (int i = 0; i < 8; i++) {
            int away = distanceToFire(level, pos, Math.PI * 2.0 * i / 8.0);
            sum += away == 0 ? 0.0 : 1.6 / (away + 1.0);
        }
        return sum;
    }

    /** From where it comes. Nobody who runs along the edge of it gets away. */
    private static Vec3 directionOfFire(ServerLevel level, BlockPos pos) {
        Vec3 sum = Vec3.ZERO;
        for (int i = 0; i < DIRECTIONS; i++) {
            double angle = Math.PI * 2.0 * i / DIRECTIONS;
            int away = distanceToFire(level, pos, angle);
            sum = away == 0 ? sum : sum.add(Math.cos(angle) / away, 0.0, Math.sin(angle) / away);
        }
        return sum.lengthSqr() < 0.01 ? Vec3.ZERO : sum.normalize();
    }

    /** Blocks to the first lava, fire or the like in this direction, 0 if there is none nearby. */
    private static int distanceToFire(ServerLevel level, BlockPos pos, double angle) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int away = 2; away <= 6; away += 2) {
            cursor.set(pos.getX() + Mth.floor(Math.cos(angle) * away + 0.5), pos.getY(), pos.getZ() + Mth.floor(Math.sin(angle) * away + 0.5));
            if (!level.hasChunk(cursor.getX() >> 4, cursor.getZ() >> 4)) {
                return 0;
            }
            if (Surveyor.hurts(level.getBlockState(cursor)) || Surveyor.hurts(level.getBlockState(cursor.move(0, -1, 0)))) {
                return away;
            }
        }
        return 0;
    }

    /** Something strange is only a danger if it is close or comes this way. High ground helps against most of it. */
    private static double threat(Strange thing, Vec3 place) {
        Vec3 way = place.subtract(thing.where).multiply(1.0, 0.0, 1.0);
        double away = way.length();
        double speed = thing.speed.horizontalDistance();
        double around = thing.huge ? 45.0 : 14.0;
        double near = away < around ? 2.0 * (1.0 - away / around) + 0.6 : 0.0;
        if (speed < 0.03) {
            return near;
        }
        double ahead = (way.x * thing.speed.x + way.z * thing.speed.z) / speed;
        double aside = aside(thing, place);
        if (ahead < -4.0) {
            // A wave has a long back
            return thing.huge && ahead > -HUGE_LANE && aside < HUGE_LANE ? near + 0.8 : near;
        }
        // Half a minute from now it could be here
        double soon = Mth.clamp(1.5 - (thing.huge ? Math.max(0.0, ahead - HUGE_REACH) : ahead) / (speed * 600.0), 0.0, 1.5);
        double high = Mth.clamp((place.y - thing.where.y) / (thing.huge ? 60.0 : 30.0), -0.3, 1.0);
        double inside = Mth.clamp(1.0 - aside / (thing.huge ? HUGE_LANE : 90.0), 0.0, 1.0);
        if (thing.huge) {
            // It hits everything on its way equally hard. But the closer to the edge, the better are the chances to get out of it.
            inside = 0.5 * inside + 0.5 * Mth.clamp((HUGE_LANE - aside) / 45.0, 0.0, 1.0);
        }
        return near + 2.2 * soon * inside * (1.0 - 0.7 * high);
    }

    // ------------------------------------------------------------------ Where to go

    /** Alone each of them would be easy prey. */
    @Nullable
    private BlockPos whereFriendsRun() {
        for (LivingEntity friend : this.mission.friends()) {
            if (friend instanceof NemesisPlayer other && other.distanceToSqr(this.body) < 20.0 * 20.0) {
                BlockPos theirs = other.nemesisBrain().mission().survivor().refuge();
                if (theirs != null) {
                    return theirs;
                }
            }
        }
        return null;
    }

    @Nullable
    private BlockPos choose(ServerLevel level, BlockPos here, double danger, List<Strange> strange) {
        LivingEntity friend = this.mission.friends().stream().min(Comparator.comparingDouble(this.body::distanceToSqr)).orElse(null);
        Surveyor surveyor = new Surveyor(level);
        boolean open = !level.dimensionType().hasCeiling();
        boolean pressed = !this.brave && this.attackers.stream().anyMatch(mob -> mob.distanceToSqr(this.body) < 18.0 * 18.0);
        Vec3 running = this.body.getDeltaMovement().multiply(1.0, 0.0, 1.0);
        running = running.lengthSqr() < 0.01 ? Vec3.ZERO : running.normalize();
        BlockPos together = this.whereFriendsRun();
        Vec3 fire = directionOfFire(level, here);
        BlockPos best = null;
        double bestScore = danger - (strange.stream().anyMatch(Strange::huge) ? 0.1 : 0.35);
        double turn = this.body.getRandom().nextDouble();
        for (int distance : DISTANCES) {
            for (int i = 0; i < DIRECTIONS; i++) {
                double angle = Math.PI * 2.0 * (i + turn) / DIRECTIONS;
                int x = here.getX() + Mth.floor(Math.cos(angle) * distance);
                int z = here.getZ() + Mth.floor(Math.sin(angle) * distance);
                if (!level.hasChunk(x >> 4, z >> 4)) {
                    continue;
                }
                BlockPos spot = Hunter.surface(level, new BlockPos(x, here.getY(), z));
                if (spot.getY() - here.getY() > distance * 1.2 || here.getY() - spot.getY() > 12) {
                    continue;
                }
                Vec3 goal = Vec3.atBottomCenterOf(spot);
                // What counts is not only the place, but also what is waiting on the way
                BlockPos halfway = Hunter.surface(level, BlockPos.containing(this.body.position().lerp(goal, 0.4)));
                double score = 0.7 * this.danger(level, spot, strange) + 0.3 * this.danger(level, halfway, strange) + distance * 0.004;
                if (open) {
                    // Whoever has to climb over a wall or to dig is slow, and that is bad with somebody right behind him
                    double free = Math.min(1.0, surveyor.runsFree(this.body.position(), goal) / (distance - 1.0));
                    score += (pressed ? 0.4 * danger + 0.3 : 0.12) * (1.0 - free);
                }
                // Going zigzag is slow as well
                score -= 0.08 * danger * (Math.cos(angle) * running.x + Math.sin(angle) * running.z);
                score += 0.6 * (Math.cos(angle) * fire.x + Math.sin(angle) * fire.z);
                if (together != null) {
                    score += 0.2 * danger * Math.min(1.0, Math.sqrt(together.distSqr(spot)) / 30.0);
                }
                if (friend != null) {
                    score += Math.sqrt(friend.distanceToSqr(Vec3.atBottomCenterOf(spot))) * 0.006;
                }
                if (score < bestScore) {
                    bestScore = score;
                    best = spot;
                }
            }
        }
        return best;
    }
}
