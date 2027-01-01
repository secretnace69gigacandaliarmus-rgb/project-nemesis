package com.projectnemesis.hunt;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.sense.Surveyor;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * Whoever runs around a tree is never caught by somebody who only runs after him, because both are equally fast. And two
 * Nemesis who do that to each other would go on forever. So he remembers where the other one has run, and if that is a circle
 * around something he waits for him, or turns back and meets him on the other side.
 */
public final class Chase {
    private static final double CLOSE = 12.0;
    /** One place every few ticks. */
    private static final int STEP = 5;
    private static final int PLACES = 25;
    /** So many of the last places have to be a circle. Around a house it takes longer than around a tree. */
    private static final int[] LOOKS = {9, 13, 18, 24};
    private static final double LONG_ENOUGH = 10.5;
    /** Whoever gets less far away than this share of the way he has run is running in circles. */
    private static final double CIRCLE = 0.5;
    private static final int LONGEST_TRICK = 20 * 3;

    private final NemesisPlayer player;
    private final Navigator navigator;
    /** Where the other one was, the newest place first. */
    private final Vec3[] places = new Vec3[PLACES];
    private int known;
    private int who;
    /** The middle of his circle. */
    private Vec3 middle = Vec3.ZERO;
    /** As long as this lasts he does not simply run after him. */
    private int until;
    /** Where he wants to meet him, null if he waits where he is. */
    @Nullable
    private BlockPos meeting;

    Chase(NemesisPlayer player, Navigator navigator) {
        this.player = player;
        this.navigator = navigator;
    }

    /** Called every tick, whether he runs after somebody or fights with him. */
    public void watch(@Nullable LivingEntity other) {
        if (other == null || other.getId() != this.who || this.player.distanceTo(other) > CLOSE || this.navigator.isWorking()) {
            this.known = 0;
            this.until = 0;
            this.who = other == null ? 0 : other.getId();
        }
        if (other != null && this.player.tickCount % STEP == 0) {
            System.arraycopy(this.places, 0, this.places, 1, PLACES - 1);
            this.places[0] = other.position();
            this.known = Math.min(PLACES, this.known + 1);
        }
    }

    /**
     * Whether he runs around something all the time. Somebody who dances around him in an open field does not count: that is an ordinary
     * fight, and whoever stops in the middle of it loses.
     */
    public boolean circles() {
        for (int look : LOOKS) {
            if (look >= this.known) {
                return false;
            }
            double way = 0.0;
            Vec3 sum = this.places[0];
            for (int i = 1; i <= look; i++) {
                way += this.places[i].subtract(this.places[i - 1]).horizontalDistance();
                sum = sum.add(this.places[i]);
            }
            if (way > LONG_ENOUGH && this.places[look].subtract(this.places[0]).horizontalDistance() < way * CIRCLE) {
                this.middle = sum.scale(1.0 / (look + 1));
                double radius = 0.0;
                for (int i = 0; i <= look; i++) {
                    radius += this.places[i].subtract(this.middle).horizontalDistance() / (look + 1);
                }
                if (this.standsInTheWay(radius)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A wall, a hole or the like is between him and the other side of the circle, so he cannot simply cut the corner. */
    private boolean standsInTheWay(double radius) {
        Vec3 from = this.player.position();
        Vec3 way = this.middle.subtract(from).multiply(1.0, 0.0, 1.0);
        double distance = way.length();
        // Around him nobody runs for long
        return distance > 1.5 && new Surveyor(this.player.level()).runsFree(from, from.add(way.scale(1.0 + radius / distance))) < distance + radius - 1.0;
    }

    /** Thinks of something. Returns how long it takes at most, in ticks. */
    public int outwit(LivingEntity other) {
        int ticks = LONGEST_TRICK / 2 + this.player.getRandom().nextInt(LONGEST_TRICK / 2);
        this.until = this.player.tickCount + ticks;
        this.meeting = this.player.getRandom().nextInt(3) == 0 ? null : this.meetingPoint(other);
        return ticks;
    }

    /** If he turns back and the other one runs on, they meet halfway on the other side. */
    @Nullable
    private BlockPos meetingPoint(LivingEntity other) {
        Vec3 mine = this.player.position().subtract(this.middle);
        Vec3 his = other.position().subtract(this.middle);
        Vec3 runs = this.places[0].subtract(this.places[2]);
        double direction = Math.signum(his.x * runs.z - his.z * runs.x);
        double me = Mth.atan2(mine.z, mine.x);
        double between = direction * (me - Mth.atan2(his.z, his.x));
        between -= Math.floor(between / (2.0 * Math.PI)) * 2.0 * Math.PI;
        if (direction == 0.0 || between < Math.PI * 0.6) {
            // He is coming already
            return null;
        }
        double angle = me - direction * between * 0.5;
        double radius = (mine.horizontalDistance() + his.horizontalDistance()) * 0.5;
        return BlockPos.containing(this.middle.x + Math.cos(angle) * radius, this.player.getY() + Surveyor.EDGE, this.middle.z + Math.sin(angle) * radius);
    }

    /** He has got him. */
    void over() {
        this.until = 0;
    }

    /** @return true if he does something else than running after him */
    boolean act(LivingEntity other) {
        if (this.player.tickCount >= this.until || other.getId() != this.who) {
            return false;
        }
        if (this.meeting != null && !Hunter.cell(this.player).closerThan(this.meeting, 1.5)) {
            this.navigator.goTo(this.meeting, 1.0, true, false);
            return true;
        }
        this.meeting = null;
        this.navigator.stop();
        this.player.legs().stand();
        this.player.legs().look(other.getEyePosition(), 30.0F);
        return true;
    }
}
