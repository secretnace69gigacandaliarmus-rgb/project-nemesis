package com.projectnemesis.brain.fight;

import java.util.Random;

/** The body of a player in an imagined fight. It moves, hits, blocks, eats and shoots by the rules of the real game. */
public final class Body extends Fighter {
    public final Aim aim = new Aim();
    public final Steering steering = new Steering();
    public final Choice choice = new Choice();

    private int sinceSwing;
    private int jumpDelay;
    private float saturation;
    private float exhaustion;
    private int foodTimer;
    private float healLeft;
    private float healRate;
    private int burn;
    private boolean bumped;
    private boolean loaded;
    /** Sits at a screen: he sees others a little late and hits where he sees them. */
    public boolean human;
    /** Set when an axe has just knocked the shield away. */
    public boolean shieldBroken;
    /** Full hits, for statistics. */
    public int hits;

    public void start(double x, double y, double z, float yaw, Random random) {
        FighterState s = this.state;
        s.set(new FighterState());
        s.x = x;
        s.y = y;
        s.z = z;
        s.yaw = yaw;
        s.food = 20.0F;
        this.velX = this.velZ = 0.0;
        this.velY = 0.0;
        this.lost = this.gained = 0.0F;
        this.immune = 0;
        this.lastHurt = 0.0F;
        this.sinceSwing = 40;
        this.jumpDelay = 0;
        this.saturation = 5.0F + random.nextFloat() * 12.0F;
        this.exhaustion = 0.0F;
        this.foodTimer = 0;
        this.healLeft = 0.0F;
        this.burn = 0;
        this.bumped = false;
        this.loaded = false;
        this.shieldBroken = false;
        this.hits = 0;
        this.choice.set(Move.STAND, 0, Hand.NOTHING);
    }

    @Override
    public void push(double strength, double x, double z, boolean first) {
        // The server tells a player his new speed after a hit, so the first push replaces what he had
        this.pushBy(strength, x, z, first ? 0.0 : 0.5);
    }

    public boolean blocks(double fromX, double fromZ) {
        if (this.state.using != FighterState.BLOCKING || this.state.useTicks < Rules.SHIELD_WARMUP) {
            return false;
        }
        double yaw = Math.toRadians(this.state.yaw);
        double dx = fromX - this.state.x;
        double dz = fromZ - this.state.z;
        return -Math.sin(yaw) * dx + Math.cos(yaw) * dz > 0.0;
    }

    /** A hit by a weapon, a mob or an arrow. A raised shield stops all of it. */
    public boolean attacked(float damage, double fromX, double fromZ, boolean axe, boolean burns) {
        if (this.blocks(fromX, fromZ)) {
            if (axe) {
                this.state.shieldLock = Rules.SHIELD_LOCK;
                this.state.using = FighterState.NOTHING;
                this.state.useTicks = 0;
                this.shieldBroken = true;
            }
            return false;
        }
        boolean hurt = this.hurt(damage, fromX, fromZ, true, false);
        if (hurt) {
            this.exhaustion += 0.1F;
            if (burns) {
                this.burn = Math.max(this.burn, 80);
            }
        }
        return hurt;
    }

    private void hold(int item) {
        if (this.state.held != item) {
            this.state.held = item;
            this.sinceSwing = 0;
            this.state.using = FighterState.NOTHING;
            this.state.useTicks = 0;
        }
    }

    private void stopUsing() {
        if (this.state.using == FighterState.DRAWING) {
            // Letting go would shoot, so he switches to another item instead
            this.hold(FighterState.SWORD);
        }
        this.state.using = FighterState.NOTHING;
        this.state.useTicks = 0;
    }

    public float recharge(float ahead) {
        return Math.min(1.0F, (this.sinceSwing + ahead) / this.kit.rechargeTicks(this.state.held));
    }

    /** How many ticks he has to look ahead to hit. A human aims at what he sees, which is late anyway. */
    int lead(int delay, boolean shooting) {
        return this.human && !shooting ? Math.max(0, delay - Rules.SEEN_DELAY) : delay;
    }

    /** Looks and uses the hands. {@code foe} is where he believes the opponent to be. */
    void act(Fight fight, Fighter target, Watcher watcher, Surroundings around, Random random) {
        FighterState s = this.state;
        FighterState foe = watcher.seen();
        boolean shooting = this.choice.hand == Hand.DRAW || this.choice.hand == Hand.SHOOT;
        this.aim.target(s, foe, this.lead(watcher.delay, shooting), this.kit, shooting);
        boolean canSprint = s.food > 6.0F && s.using == FighterState.NOTHING;
        this.steering.steer(this.choice.move, this.aim.yaw, this.aim.pitch, s.yaw, around, canSprint);
        this.aim.turn(s, this.steering.lookYaw, this.steering.lookPitch, random);

        s.swung = false;
        switch (this.choice.hand) {
            case Hand.STRIKE, Hand.AXE -> {
                this.stopUsing();
                this.hold(this.choice.hand == Hand.AXE && this.kit.hasAxe() ? FighterState.AXE : FighterState.SWORD);
                this.strike(fight, target, watcher, random);
            }
            case Hand.SHIELD -> {
                if (s.held == FighterState.BOW || s.held == FighterState.OTHER) {
                    this.hold(FighterState.SWORD);
                }
                if (this.kit.shield && s.shieldLock == 0) {
                    if (s.using != FighterState.BLOCKING) {
                        s.using = FighterState.BLOCKING;
                        s.useTicks = 0;
                    } else {
                        s.useTicks++;
                    }
                }
            }
            case Hand.DRAW -> {
                this.hold(FighterState.BOW);
                if (this.kit.canShoot()) {
                    if (s.using != FighterState.DRAWING) {
                        s.using = FighterState.DRAWING;
                        s.useTicks = this.loaded ? this.kit.drawTicks : 0;
                    } else {
                        s.useTicks = Math.min(s.useTicks + 1, 60);
                        this.loaded = this.kit.keepsCharge && s.useTicks >= this.kit.drawTicks;
                    }
                }
            }
            case Hand.SHOOT -> {
                if (s.using == FighterState.DRAWING && this.kit.canShoot() && (!this.kit.keepsCharge || s.useTicks >= this.kit.drawTicks)) {
                    float power = Math.min(1.0F, s.useTicks / (float) this.kit.drawTicks);
                    power = this.kit.keepsCharge ? 1.0F : (power * power + 2.0F * power) / 3.0F;
                    if (power >= 0.1F) {
                        fight.shoot(this, s.x, s.y + s.eye - 0.1, s.z, s.yaw, s.pitch, this.kit.shotSpeed * power,
                                this.kit.shotDamage * power, 0.05F, 1.0F);
                        this.kit.arrows--;
                    }
                    this.loaded = false;
                }
                s.using = FighterState.NOTHING;
                s.useTicks = 0;
            }
            case Hand.HEAL -> {
                if (this.kit.heals > 0) {
                    this.hold(FighterState.OTHER);
                    if (s.using != FighterState.HEALING) {
                        s.using = FighterState.HEALING;
                        s.useTicks = 0;
                    } else if (++s.useTicks >= this.kit.healTicks) {
                        s.using = FighterState.NOTHING;
                        s.useTicks = 0;
                        this.kit.heals--;
                        this.healLeft = this.kit.healHealth;
                        this.healRate = this.kit.healHealth / Math.max(1, this.kit.healDuration);
                        float more = Math.max(0.0F, this.kit.healAbsorption - s.absorption);
                        s.absorption += more;
                        this.gained += more;
                    }
                }
            }
            default -> this.stopUsing();
        }
    }

    private void strike(Fight fight, Fighter target, Watcher watcher, Random random) {
        FighterState s = this.state;
        FighterState foe = target.state;
        boolean player = target instanceof Body;
        FighterState shown = this.human ? watcher.seen(Rules.SEEN_DELAY) : foe;
        if (target.dead() || !this.human && !watcher.fairReach(s, foe, player)) {
            return;
        }
        double hit = Rules.ray(s.x, s.y + s.eye, s.z, s.yaw, s.pitch, shown.x, shown.y, shown.z, foe.width, foe.height);
        if (hit < 0.0 || hit > Rules.REACH || !fight.ground.sight(s.x, s.y + s.eye, s.z, foe.x, foe.y + foe.height * 0.6, foe.z)) {
            return;
        }
        float charged = this.recharge(0.5F);
        boolean strong = charged > 0.9F;
        boolean sprinting = s.sprinting;
        boolean critical = strong && s.fallen > 0.0F && !s.onGround && !s.inWater && !sprinting;
        float damage = this.kit.weaponDamage(s.held) * Rules.chargedShare(charged) * (critical ? 1.5F : 1.0F);
        this.sinceSwing = 0;
        s.swung = true;
        this.exhaustion += 0.1F;
        boolean axe = s.held == FighterState.AXE;
        boolean hurt = target instanceof Body body
                ? body.attacked(damage, s.x, s.z, axe, this.kit.burns)
                : target.hurt(damage, s.x, s.z, true, false);
        if (hurt) {
            this.hits++;
            float knock = this.kit.knockback + (sprinting && strong ? 1.0F : 0.0F);
            if (knock > 0.0F) {
                double yaw = Math.toRadians(s.yaw);
                target.push(knock * 0.5, Math.sin(yaw), -Math.cos(yaw), false);
                this.velX *= 0.6;
                this.velZ *= 0.6;
                s.sprinting = false;
            }
        }
    }

    /** One tick of walking, jumping and falling. */
    void walk(Ground ground) {
        FighterState s = this.state;
        double oldX = s.x;
        double oldY = s.y;
        double oldZ = s.z;
        if (this.jumpDelay > 0) {
            this.jumpDelay--;
        }
        if (Math.abs(this.velX) < 0.003) {
            this.velX = 0.0;
        }
        if (Math.abs(this.velY) < 0.003) {
            this.velY = 0.0;
        }
        if (Math.abs(this.velZ) < 0.003) {
            this.velZ = 0.0;
        }
        s.sprinting = this.steering.sprint && s.using == FighterState.NOTHING;
        double yaw = Math.toRadians(s.yaw);
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);
        double depth = ground.depth(s.x, s.y, s.z);
        s.inWater = depth > 0.0;
        // Reflexes: jump up a block that is in the way, and swim instead of drowning
        boolean jump = this.choice.jump == 1 || this.bumped && (this.steering.forward != 0 || this.steering.left != 0) || s.inWater;
        if (jump && s.inWater && (!s.onGround || depth > 0.4)) {
            this.velY += 0.04;
        } else if (jump) {
            if (s.onGround && this.jumpDelay == 0) {
                this.velY = Rules.JUMP;
                if (s.sprinting) {
                    this.velX -= sin * 0.2;
                    this.velZ += cos * 0.2;
                }
                this.jumpDelay = 10;
                this.exhaustion += s.sprinting ? 0.2F : 0.05F;
            }
        } else {
            this.jumpDelay = 0;
        }
        double forward = this.steering.forward * 0.98;
        double left = this.steering.left * 0.98;
        if (s.using != FighterState.NOTHING) {
            forward *= Rules.USING_FACTOR;
            left *= Rules.USING_FACTOR;
        }
        double length = forward * forward + left * left;
        if (length > 1.0) {
            length = Math.sqrt(length);
            forward /= length;
            left /= length;
        }
        if (s.inWater) {
            s.sprinting = false;
            this.swim(ground, forward, left, sin, cos, oldX, oldY, oldZ);
            return;
        }
        double speed = s.onGround ? Rules.WALK * this.kit.speed * (s.sprinting ? Rules.SPRINT_FACTOR : 1.0) : s.sprinting ? 0.026 : 0.02;
        double friction = s.onGround ? Rules.GROUND_FRICTION : Rules.AIR_FRICTION;
        this.velX += (left * cos - forward * sin) * speed;
        this.velZ += (forward * cos + left * sin) * speed;
        ground.move(s.x, s.y, s.z, s.width, this.velX, this.velY, this.velZ, 0.0);
        s.x = ground.x;
        s.y = ground.y;
        s.z = ground.z;
        this.bumped = ground.hitX || ground.hitZ;
        if (ground.hitX) {
            this.velX = 0.0;
        }
        if (ground.hitZ) {
            this.velZ = 0.0;
        }
        s.vx = s.x - oldX;
        s.vy = s.y - oldY;
        s.vz = s.z - oldZ;
        s.onGround = ground.hitFloor;
        if (ground.hitFloor) {
            if (s.fallen > 3.0F) {
                this.hurt((float) Math.ceil(s.fallen - 3.0F), s.x, s.z, false, true);
            }
            s.fallen = 0.0F;
            this.velY = 0.0;
        } else if (s.vy < 0.0) {
            s.fallen -= (float) s.vy;
        }
        this.velY = (this.velY - Rules.GRAVITY) * Rules.AIR_DRAG;
        this.velX *= friction;
        this.velZ *= friction;
        if (s.sprinting && s.onGround) {
            this.exhaustion += (float) (0.1 * Math.sqrt(s.vx * s.vx + s.vz * s.vz));
        }
        int bx = (int) Math.floor(s.x);
        int bz = (int) Math.floor(s.z);
        if (ground.lava(bx, bz) && s.y < ground.height(bx, bz) + 0.9) {
            this.hurt(4.0F, s.x, s.z, false, true);
            this.burn = 200;
            this.velX *= 0.6;
            this.velZ *= 0.6;
        }
        if (s.y < Ground.PIT + 0.5) {
            s.health = 0.0F;
        }
    }

    private void swim(Ground ground, double forward, double left, double sin, double cos, double oldX, double oldY, double oldZ) {
        FighterState s = this.state;
        this.velX += (left * cos - forward * sin) * 0.02;
        this.velZ += (forward * cos + left * sin) * 0.02;
        ground.move(s.x, s.y, s.z, s.width, this.velX, this.velY, this.velZ, 0.0);
        s.x = ground.x;
        s.y = ground.y;
        s.z = ground.z;
        this.bumped = ground.hitX || ground.hitZ;
        s.vx = s.x - oldX;
        s.vy = s.y - oldY;
        s.vz = s.z - oldZ;
        s.onGround = ground.hitFloor;
        s.fallen = 0.0F;
        this.velX = ground.hitX ? 0.0 : this.velX * 0.8;
        this.velZ = ground.hitZ ? 0.0 : this.velZ * 0.8;
        this.velY = (ground.hitFloor ? 0.0 : this.velY * 0.8) - Rules.GRAVITY / 16.0;
        if (this.bumped) {
            // Climbing out
            this.velY = 0.3;
        }
    }

    /** Everything that runs down or grows back by itself. */
    void age() {
        FighterState s = this.state;
        this.sinceSwing++;
        s.recharge = this.recharge(0.0F);
        if (this.immune > 0) {
            this.immune--;
        }
        s.invulnerable = Math.max(0, this.immune - 10);
        if (s.shieldLock > 0) {
            s.shieldLock--;
        }
        if (this.healLeft > 0.0F) {
            float part = Math.min(this.healLeft, this.healRate);
            this.healLeft -= part;
            this.heal(part);
        }
        s.burning = this.burn > 0;
        if (this.burn > 0 && --this.burn % 20 == 0) {
            this.hurt(1.0F, s.x, s.z, false, true);
        }
        while (this.exhaustion > 4.0F) {
            this.exhaustion -= 4.0F;
            if (this.saturation > 0.0F) {
                this.saturation = Math.max(0.0F, this.saturation - 1.0F);
            } else {
                s.food = Math.max(0.0F, s.food - 1.0F);
            }
        }
        if (s.health < s.maxHealth && s.food >= 20.0F && this.saturation > 0.0F) {
            if (++this.foodTimer >= 10) {
                float part = Math.min(this.saturation, 6.0F);
                this.heal(part / 6.0F);
                this.exhaustion += part;
                this.foodTimer = 0;
            }
        } else if (s.health < s.maxHealth && s.food >= 18.0F) {
            if (++this.foodTimer >= 80) {
                this.heal(1.0F);
                this.exhaustion += 6.0F;
                this.foodTimer = 0;
            }
        } else {
            this.foodTimer = 0;
        }
    }
}
