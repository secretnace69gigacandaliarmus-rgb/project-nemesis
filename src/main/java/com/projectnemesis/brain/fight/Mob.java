package com.projectnemesis.brain.fight;

import java.util.Random;

/**
 * A mob in an imagined fight. It behaves the way its {@link Traits} say: runs at him, shoots, leaps, explodes, flies or
 * slams the ground. Any mob or boss, also from other mods, is imagined with this one class.
 */
public final class Mob extends Fighter {
    public final Traits traits = new Traits();
    private int meleeTimer;
    private int shotTimer;
    private int areaTimer;
    private int windup;
    private int areaWindup;
    private float fuse;
    private int side = 1;
    private int sideTimer;
    private int retreat;
    private boolean bumped;
    /**
     * Real monsters are not as regular as their numbers. They look for their way only a few times per second, rest for a moment
     * after a blow, and some are dazed by a shield or throw whoever holds it. Nobody can measure all of this, so it differs from
     * fight to fight, and he learns something that works either way.
     */
    private boolean irregular;
    private int pathTimer;
    private double goalX;
    private double goalZ;
    private int rest;
    private float daze;
    private float fling;
    private int pause;
    /** Whom it goes for, and whether that one has hit it. */
    int victim = -1;
    boolean provoked;

    public Mob(int index) {
        super(index);
    }

    public void start(Traits traits, double x, double y, double z, Random random) {
        this.traits.set(traits);
        FighterState s = this.state;
        s.set(new FighterState());
        s.x = x;
        s.y = y + traits.flight;
        s.z = z;
        s.width = traits.width;
        s.height = traits.height;
        s.eye = traits.height * 0.85F;
        s.health = s.maxHealth = traits.maxHealth;
        s.onGround = traits.flight <= 0.0F;
        s.yaw = random.nextFloat() * 360.0F;
        this.kit.set(new Kit());
        this.kit.armor = traits.armor;
        this.kit.swordDamage = Math.max(0.0F, traits.meleeDamage);
        this.kit.swordSpeed = 20.0F / Math.max(1.0F, traits.meleeInterval);
        this.velX = this.velY = this.velZ = 0.0;
        this.lost = this.gained = 0.0F;
        this.immune = 0;
        this.lastHurt = 0.0F;
        this.meleeTimer = 0;
        this.shotTimer = random.nextInt(20) + 5;
        this.areaTimer = random.nextInt(60) + 20;
        this.windup = 0;
        this.areaWindup = 0;
        this.fuse = 0.0F;
        this.sideTimer = 0;
        this.retreat = 0;
        this.bumped = false;
        this.victim = -1;
        this.provoked = false;
        this.irregular = false;
        this.pause = 0;
    }

    /** Gives it the habits of a real one. */
    public void unpredictable(Random random) {
        this.irregular = this.traits.flight <= 0.0F;
        this.pathTimer = 0;
        this.rest = random.nextInt(3) == 0 ? 0 : random.nextInt(16);
        this.daze = random.nextBoolean() ? random.nextFloat() * 0.6F : 0.0F;
        // Whoever hits hard also throws those who hold up a shield, so he has to get back into the fight again and again
        this.fling = this.traits.meleeKnockback > 0.6F ? random.nextFloat() * 0.8F : random.nextInt(4) == 0 ? 0.2F : 0.0F;
    }

    @Override
    public void push(double strength, double x, double z, boolean first) {
        this.pushBy(strength * (1.0 - Math.min(1.0F, this.traits.knockbackResistance)), x, z, 0.5);
    }

    void tick(Fight fight, Body target, Random random) {
        FighterState s = this.state;
        Traits t = this.traits;
        FighterState foe = target.state;
        double oldX = s.x;
        double oldY = s.y;
        double oldZ = s.z;
        double dx = foe.x - s.x;
        double dz = foe.z - s.z;
        double distance = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
        double fx = dx / distance;
        double fz = dz / distance;
        double gap = distance - (s.width + foe.width) * 0.5;
        boolean level = foe.y < s.y + s.height + 0.6 && foe.y + foe.height > s.y - 0.6;
        boolean sight = fight.ground.sight(s.x, s.y + s.eye, s.z, foe.x, foe.y + foe.eye, foe.z);
        s.swung = false;
        boolean pausing = this.pause > 0;
        this.pause--;
        if (!pausing) {
            s.yaw = Rules.yawTo(dx, dz);
            s.pitch = this.irregular ? Rules.pitchTo(dx, foe.y + foe.eye - s.y - s.eye, dz) : 0.0F;
        }
        this.meleeTimer--;
        this.shotTimer--;
        this.areaTimer--;
        this.retreat--;

        double want = pausing ? 0.0 : t.speed;
        if (this.irregular && t.keepDistance <= 0.0F) {
            // Goes where he was when it last looked
            if (--this.pathTimer <= 0) {
                this.pathTimer = 4 + random.nextInt(7);
                this.goalX = foe.x;
                this.goalZ = foe.z;
            }
            double gx = this.goalX - s.x;
            double gz = this.goalZ - s.z;
            double way = Math.sqrt(gx * gx + gz * gz);
            if (way > 0.5) {
                fx = gx / way;
                fz = gz / way;
            } else {
                want = 0.0;
            }
        }
        double turn = 0.0;
        boolean charging = false;

        if (t.blastPower > 0.0F) {
            if (gap < 2.4 && sight || this.fuse > 0.0F && gap < 6.0) {
                this.fuse++;
                charging = true;
                want = 0.0;
                if (this.fuse >= t.blastFuse) {
                    fight.explode(this, s.x, s.y, s.z, t.blastPower);
                    s.health = 0.0F;
                    return;
                }
            } else {
                this.fuse = Math.max(0.0F, this.fuse - 1.0F);
            }
        }

        if (t.areaDamage > 0.0F) {
            if (this.areaWindup > 0) {
                charging = true;
                want = 0.0;
                if (--this.areaWindup == 0) {
                    for (int i = 0; i < fight.bodyCount; i++) {
                        this.slam(fight, fight.bodies[i]);
                    }
                    s.swung = true;
                    this.areaTimer = (int) (t.areaInterval * (0.8F + random.nextFloat() * 0.4F));
                }
            } else if (this.areaTimer <= 0 && gap < t.areaRadius * 0.9) {
                this.areaWindup = Math.max(1, (int) t.areaWindup);
            }
        }

        if (t.shotDamage > 0.0F) {
            if (this.shotTimer <= 0 && sight && distance < t.shotRange && this.areaWindup == 0) {
                this.shoot(fight, foe, distance, random);
                this.shotTimer = (int) (t.shotInterval * (0.8F + random.nextFloat() * 0.4F));
            }
            if (t.keepDistance > 0.0F && sight && distance < t.keepDistance) {
                if (--this.sideTimer <= 0) {
                    this.side = random.nextBoolean() ? 1 : -1;
                    this.sideTimer = 20 + random.nextInt(30);
                }
                turn = distance < t.keepDistance * 0.4 ? 2.5 * this.side : 1.57 * this.side;
                want *= 0.6;
            }
        }

        if (t.meleeDamage > 0.0F) {
            float reach = Math.max(0.1F, t.meleeReach);
            if (this.windup > 0) {
                charging = true;
                want *= 0.3;
                if (--this.windup == 0) {
                    if (gap <= reach * 1.25F && level) {
                        this.hit(fight, target, dx / distance, dz / distance, random);
                    }
                    s.swung = true;
                    this.meleeTimer = (int) t.meleeInterval;
                    this.retreat = t.flight > 0.0F ? 25 : 0;
                }
            } else if (this.meleeTimer <= 0 && !pausing && gap <= reach && level && sight) {
                if (t.meleeWindup > 0.5F) {
                    this.windup = Math.max(1, Math.round(t.meleeWindup));
                } else {
                    this.hit(fight, target, dx / distance, dz / distance, random);
                    s.swung = true;
                    this.meleeTimer = (int) t.meleeInterval;
                    this.retreat = t.flight > 0.0F ? 25 : 0;
                }
            }
            if (gap < reach * 0.6 && t.keepDistance <= 0.0F) {
                want *= 0.3;
            }
        }
        // In the real world nobody can tell that a shock wave is coming, only an explosion announces itself
        charging &= !this.irregular || t.blastPower > 0.0F;
        s.using = charging ? FighterState.CHARGING : FighterState.NOTHING;
        s.useTicks = charging ? s.useTicks + 1 : 0;

        double wx = fx * Math.cos(turn) + fz * Math.sin(turn);
        double wz = fz * Math.cos(turn) - fx * Math.sin(turn);
        if (t.flight > 0.0F) {
            boolean dive = t.meleeDamage > 0.0F && this.retreat <= 0;
            double floor = fight.ground.height((int) Math.floor(s.x), (int) Math.floor(s.z));
            double wantY = dive ? foe.y + 0.6 : Math.max(floor < -4 ? foe.y : floor, foe.y) + t.flight;
            if (this.retreat > 0) {
                wx = -wx;
                wz = -wz;
            }
            this.velX += (wx * want - this.velX) * 0.16;
            this.velZ += (wz * want - this.velZ) * 0.16;
            this.velY += (Math.max(-want * 1.2, Math.min(want * 1.2, (wantY - s.y) * 0.15)) - this.velY) * 0.2;
            fight.ground.move(s.x, s.y, s.z, Math.min(3.0F, s.width), this.velX, this.velY, this.velZ, 1.2);
            s.onGround = false;
        } else {
            boolean ground = s.onGround;
            double depth = fight.ground.depth(s.x, s.y, s.z);
            if (depth > 0.0) {
                want *= 0.45;
                this.velY = Math.min(0.12, this.velY + 0.1);
                ground = true;
                s.fallen = 0.0F;
            }
            if (t.leap > 0.0F && ground && distance > 2.0 && distance < 5.5 && random.nextInt(18) == 0) {
                this.velX = this.velX * 0.2 + fx * t.leap;
                this.velZ = this.velZ * 0.2 + fz * t.leap;
                this.velY = 0.4;
            } else if (ground && this.bumped) {
                this.velY = Rules.JUMP;
            }
            double push = ground ? want * (1.0 - Rules.GROUND_FRICTION) : 0.02;
            this.velX += wx * push;
            this.velZ += wz * push;
            fight.ground.move(s.x, s.y, s.z, Math.min(3.0F, s.width), this.velX, this.velY, this.velZ, s.width > 1.5F ? 1.2 : 0.0);
            this.bumped = fight.ground.hitX || fight.ground.hitZ;
            s.onGround = fight.ground.hitFloor;
            if (s.onGround) {
                if (s.fallen > 3.0F) {
                    this.hurt((float) Math.ceil(s.fallen - 3.0F), s.x, s.z, false, true);
                }
                s.fallen = 0.0F;
                this.velY = 0.0;
            } else if (fight.ground.y < oldY) {
                s.fallen += (float) (oldY - fight.ground.y);
            }
            this.velY = (this.velY - Rules.GRAVITY) * Rules.AIR_DRAG;
            double friction = ground ? Rules.GROUND_FRICTION : Rules.AIR_FRICTION;
            this.velX *= friction;
            this.velZ *= friction;
        }
        s.x = fight.ground.x;
        s.y = fight.ground.y;
        s.z = fight.ground.z;
        s.vx = s.x - oldX;
        s.vy = s.y - oldY;
        s.vz = s.z - oldZ;
        int bx = (int) Math.floor(s.x);
        int bz = (int) Math.floor(s.z);
        if (t.flight <= 0.0F && (fight.ground.lava(bx, bz) && s.y < fight.ground.height(bx, bz) + 0.9)) {
            this.hurt(4.0F, s.x, s.z, false, true);
        }
        if (s.y < Ground.PIT + 0.5) {
            s.health = 0.0F;
        }
    }

    /** The attack that hits everybody around it. */
    private void slam(Fight fight, Body target) {
        FighterState s = this.state;
        FighterState foe = target.state;
        Traits t = this.traits;
        double dx = foe.x - s.x;
        double dz = foe.z - s.z;
        double distance = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
        boolean wide = t.areaRadius > 7.0F;
        if (target.dead() || distance - (s.width + foe.width) * 0.5 > t.areaRadius
                || !(wide ? fight.ground.sight(s.x, s.y + s.eye, s.z, foe.x, foe.y + foe.eye, foe.z) : Math.abs(foe.y - s.y) < 2.5)) {
            return;
        }
        float before = target.lost;
        if (wide) {
            target.hurt(t.areaDamage, s.x, s.z, true, true);
        } else {
            target.attacked(t.areaDamage, s.x, s.z, false, false);
            target.push(0.6, -dx / distance, -dz / distance, false);
        }
        fight.credit(this, target, target.lost - before);
    }

    private void hit(Fight fight, Body target, double fx, double fz, Random random) {
        float before = target.lost;
        boolean hurt = target.attacked(this.traits.meleeDamage, this.state.x, this.state.z, false, false);
        fight.credit(this, target, target.lost - before);
        if (hurt && this.traits.meleeKnockback > 0.0F) {
            target.push(this.traits.meleeKnockback * 0.5, -fx, -fz, false);
        }
        boolean blocked = !hurt && target.blocks(this.state.x, this.state.z);
        if (blocked) {
            this.push(0.5, fx, fz, false);
        }
        if (this.irregular) {
            this.pause = this.rest == 0 ? 0 : random.nextInt(this.rest + 1);
            if (blocked && random.nextFloat() < this.daze) {
                this.pause = 20 + random.nextInt(50);
            } else if (blocked && random.nextFloat() < this.fling) {
                target.push(Math.max(0.8, this.traits.meleeKnockback) * (0.5 + random.nextDouble() * 0.6), -fx, -fz, false);
            }
        }
    }

    private void shoot(Fight fight, FighterState foe, double distance, Random random) {
        Traits t = this.traits;
        FighterState s = this.state;
        double flight = distance / Math.max(0.2F, t.shotSpeed);
        double eye = s.y + s.eye;
        double dy = foe.y + foe.height * 0.5 + 0.5 * t.shotDrop * flight * flight - eye;
        float yaw = Rules.yawTo(foe.x - s.x, foe.z - s.z);
        float pitch = Rules.pitchTo(foe.x - s.x, dy, foe.z - s.z);
        fight.shoot(this, s.x, eye, s.z, yaw + (float) random.nextGaussian() * 2.0F, pitch + (float) random.nextGaussian() * 2.0F,
                t.shotSpeed, t.shotDamage, t.shotDrop, 1.0F);
        s.swung = true;
    }

    void age() {
        if (this.immune > 0) {
            this.immune--;
        }
        this.state.invulnerable = Math.max(0, this.immune - 10);
    }
}
