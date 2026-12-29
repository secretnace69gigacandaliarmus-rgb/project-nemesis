package com.projectnemesis.brain.fight;

import java.util.Random;

/**
 * A fight that only takes place in his head. It follows the combat rules of the real game, so what he learns here works
 * there. One side is always himself, the other is a player or up to six mobs.
 */
public final class Fight {
    public static final int MAX_MOBS = 6;
    private static final int MAX_ARROWS = 24;

    public final Random random;
    public Ground ground = Ground.flat();
    public final Body me = new Body();
    public final Body rival = new Body();
    public boolean duel = true;
    public final Mob[] mobs = new Mob[MAX_MOBS];
    public int mobCount;

    /** How he sees each enemy. In a duel only the first one is used. */
    private final Watcher[] views = new Watcher[MAX_MOBS];
    public final Watcher rivalView = new Watcher();
    /** Reads the actions of the rival from the outside, the same way it happens with real players. */
    public final ActionReader rivalActions = new ActionReader();
    private final Surroundings myGround = new Surroundings();
    private final Surroundings rivalGround = new Surroundings();
    private int target;
    private final Choice previous = new Choice();
    private final Traits known = new Traits();

    private final Arrow[] arrows = new Arrow[MAX_ARROWS];
    private int nextArrow;

    public int time;
    public int limit = 1200;
    public boolean over;
    public boolean won;
    public boolean lost;
    /** Above 1 he cares more about dealing damage, below 1 more about avoiding it. */
    public float courage = 1.0F;

    // Totals, for statistics
    public float dealt;
    public float taken;

    public Fight(long seed) {
        this.random = new Random(seed);
        this.rival.human = true;
        for (int i = 0; i < MAX_MOBS; i++) {
            this.mobs[i] = new Mob();
            this.views[i] = new Watcher();
        }
        for (int i = 0; i < MAX_ARROWS; i++) {
            this.arrows[i] = new Arrow();
        }
    }

    // ------------------------------------------------------------------ Start

    /** Puts him somewhere and clears everything. Afterwards the enemies are added, then {@link #begin()}. */
    public void prepare(Ground ground, boolean duel) {
        this.ground = ground;
        this.duel = duel;
        this.mobCount = 0;
        this.time = 0;
        this.over = this.won = this.lost = false;
        this.dealt = this.taken = 0.0F;
        this.target = 0;
        this.previous.set(Move.STAND, 0, Hand.NOTHING);
        for (Arrow arrow : this.arrows) {
            arrow.alive = false;
        }
        double[] spot = this.spot(this.random.nextInt(Ground.SIZE) + 0.5, this.random.nextInt(Ground.SIZE) + 0.5, 0.3);
        this.me.start(spot[0], spot[1], spot[2], this.random.nextFloat() * 360.0F - 180.0F, this.random);
    }

    /** The nearest place without a pit or lava. */
    private double[] spot(double x, double z, double half) {
        for (int i = 0; i < 80; i++) {
            double px = x + (this.random.nextDouble() - 0.5) * i * 0.3;
            double pz = z + (this.random.nextDouble() - 0.5) * i * 0.3;
            int h = this.ground.spawnHeight(px, pz, half);
            int bx = (int) Math.floor(px);
            int bz = (int) Math.floor(pz);
            if (h > -5 && this.ground.height(bx, bz) == h && !this.ground.lava(bx, bz) && !this.ground.wet(bx, bz)) {
                return new double[]{px, h, pz};
            }
        }
        return new double[]{x, this.ground.spawnHeight(x, z, half), z};
    }

    private double[] spotAt(double distance, double half) {
        double angle = this.random.nextDouble() * Math.PI * 2.0;
        return this.spot(this.me.state.x + Math.cos(angle) * distance, this.me.state.z + Math.sin(angle) * distance, half);
    }

    public void startRival(double distance) {
        double[] spot = this.spotAt(distance, 0.3);
        this.rival.start(spot[0], spot[1], spot[2], this.random.nextFloat() * 360.0F - 180.0F, this.random);
    }

    public Mob addMob(Traits traits, double distance) {
        Mob mob = this.mobs[this.mobCount++];
        double[] spot = this.spotAt(distance + traits.width * 0.5, Math.min(1.5, traits.width * 0.5));
        mob.start(traits, spot[0], spot[1], spot[2], this.random);
        return mob;
    }

    public void begin(int myDelay, int rivalDelay) {
        for (int i = 0; i < MAX_MOBS; i++) {
            this.views[i].delay = myDelay;
        }
        this.rivalView.delay = rivalDelay;
        if (this.duel) {
            this.views[0].reset(this.me.state, this.rival.state);
            this.rivalView.reset(this.rival.state, this.me.state);
        } else {
            for (int i = 0; i < this.mobCount; i++) {
                this.views[i].reset(this.me.state, this.mobs[i].state);
            }
        }
        this.chooseTarget();
    }

    // ------------------------------------------------------------------ What he sees

    public Fighter targetFighter() {
        return this.duel ? this.rival : this.mobs[this.target];
    }

    private void chooseTarget() {
        if (this.duel) {
            return;
        }
        int best = -1;
        double bestScore = 1.0E9;
        for (int i = 0; i < this.mobCount; i++) {
            Mob mob = this.mobs[i];
            if (mob.dead()) {
                continue;
            }
            double dx = mob.state.x - this.me.state.x;
            double dz = mob.state.z - this.me.state.z;
            double score = Math.sqrt(dx * dx + dz * dz) - (i == this.target ? 1.5 : 0.0);
            if (score < bestScore) {
                bestScore = score;
                best = i;
            }
        }
        if (best >= 0) {
            this.target = best;
        }
    }

    /** What he knows right now. {@code knowledge} may be null, then he knows everything about the opponent. */
    public void situation(Situation out, Traits knowledge) {
        Fighter foe = this.targetFighter();
        Watcher view = this.views[this.duel ? 0 : this.target];
        if (this.duel) {
            this.known.describePlayer(this.rival.kit, this.rival.state.maxHealth);
        } else {
            this.known.set(knowledge != null ? knowledge : this.mobs[this.target].traits);
        }
        view.look(out, this.me.state, this.me.kit, foe.kit, this.known, false);
        this.surround(out, this.me, foe, view, this.myGround);
        out.courage = this.courage;
        this.finish(out, this.me, view);
    }

    /** The same from the side of the player he fights. */
    public void rivalSituation(Situation out) {
        this.known.describePlayer(this.me.kit, this.me.state.maxHealth);
        this.rivalView.look(out, this.rival.state, this.rival.kit, this.me.kit, this.known, true);
        this.surround(out, this.rival, this.me, this.rivalView, this.rivalGround);
        out.courage = 1.0F;
        this.finish(out, this.rival, this.rivalView);
    }

    private void finish(Situation out, Body body, Watcher view) {
        out.lastMove = body.choice.move;
        out.lastJump = body.choice.jump;
        out.lastHand = body.choice.hand;
        out.turnSpeed = body.aim.speed;
        out.jitter = body.aim.jitter;
        boolean shooting = body.choice.hand == Hand.DRAW || body.choice.hand == Hand.SHOOT;
        body.aim.target(body.state, view.seen(), body.lead(view.delay, shooting), body.kit, shooting);
        out.aimYaw = Rules.wrapDegrees(body.aim.yaw - body.state.yaw);
        out.aimPitch = body.aim.pitch - body.state.pitch;
        out.findOptions();
    }

    private void surround(Situation out, Body body, Fighter foe, Watcher view, Surroundings around) {
        FighterState s = body.state;
        FighterState seen = view.seen();
        double dx = seen.x - s.x;
        double dz = seen.z - s.z;
        double length = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
        this.ground.look(s.x, s.y, s.z, dx / length, dz / length, around);
        this.ground.lookBehind(seen.x, seen.y, seen.z, dx / length, dz / length, around);
        around.sight = this.ground.sight(s.x, s.y + s.eye, s.z, seen.x, seen.y + seen.height * 0.7, seen.z);

        around.projectile = false;
        double soonest = 30.0;
        for (Arrow arrow : this.arrows) {
            if (!arrow.alive || arrow.owner == body || arrow.stuck) {
                continue;
            }
            double px = s.x - arrow.x;
            double pz = s.z - arrow.z;
            double speed = Math.sqrt(arrow.vx * arrow.vx + arrow.vz * arrow.vz);
            double closing = (px * arrow.vx + pz * arrow.vz) / Math.max(0.05, speed);
            if (closing <= 0.0) {
                continue;
            }
            double eta = closing / Math.max(0.05, speed);
            double miss = Math.abs(px * arrow.vz - pz * arrow.vx) / Math.max(0.05, speed);
            if (miss < 4.0 && eta < soonest) {
                soonest = eta;
                around.projectile = true;
                around.shotX = arrow.x;
                around.shotY = arrow.y;
                around.shotZ = arrow.z;
                around.shotVx = arrow.vx;
                around.shotVy = arrow.vy;
                around.shotVz = arrow.vz;
            }
        }

        around.others = 0;
        around.othersClose = 0;
        around.friends = 0;
        if (!this.duel && body == this.me) {
            double nearest = 1.0E9;
            for (int i = 0; i < this.mobCount; i++) {
                Mob mob = this.mobs[i];
                if (i == this.target || mob.dead()) {
                    continue;
                }
                double ox = mob.state.x - s.x;
                double oz = mob.state.z - s.z;
                double range = ox * ox + oz * oz;
                if (range > 256.0) {
                    continue;
                }
                around.others++;
                if (range < 16.0) {
                    around.othersClose++;
                }
                if (range < nearest) {
                    nearest = range;
                    around.otherX = mob.state.x;
                    around.otherZ = mob.state.z;
                    around.otherDamage = Math.max(mob.traits.meleeDamage, mob.traits.shotDamage);
                    around.otherShoots = mob.traits.shotDamage > 0.0F;
                }
            }
        }
        out.around.set(around);
    }

    // ------------------------------------------------------------------ Time passes

    /** Carries out both choices for one decision step and returns the reward for him. */
    public float advance() {
        float effort = this.effort();
        this.me.lost = this.me.gained = 0.0F;
        this.rival.lost = this.rival.gained = 0.0F;
        for (int i = 0; i < this.mobCount; i++) {
            this.mobs[i].lost = this.mobs[i].gained = 0.0F;
        }
        for (int i = 0; i < Rules.DECISION_TICKS && !this.over; i++) {
            this.tick();
        }
        float reward = -0.0015F * this.courage - effort;
        if (this.duel) {
            this.dealt += this.rival.lost;
            reward += this.courage * ((this.rival.lost - this.rival.gained) / 20.0F - this.reluctance());
            if (this.over && !this.won && !this.lost) {
                // A hunter does not let anybody get away
                reward -= 0.5F * this.courage;
            }
        } else {
            float left = 0.0F;
            for (int i = 0; i < this.mobCount; i++) {
                Mob mob = this.mobs[i];
                this.dealt += mob.lost;
                reward += this.courage * (mob.lost - mob.gained) / Math.max(10.0F, Math.min(60.0F, mob.traits.maxHealth));
                left += mob.dead() ? 0.0F : mob.state.health / mob.state.maxHealth / this.mobCount;
            }
            if (this.over && !this.won && !this.lost) {
                // Running away until the time is over is not a way to beat a boss
                reward -= this.courage * (0.4F + 0.8F * left);
            }
        }
        this.taken += this.me.lost;
        reward -= (this.me.lost - this.me.gained) / 20.0F;
        if (this.won) {
            reward += 1.0F;
        }
        if (this.lost) {
            reward -= 1.0F;
        }
        return reward;
    }

    /**
     * He is the hunter, so staying away from a player costs him something, except while he shoots or while he is badly wounded.
     * Without this he learns to be careful above all, runs away whenever he can and nobody has any fun.
     */
    private float reluctance() {
        FighterState s = this.me.state;
        double dx = this.rival.state.x - s.x;
        double dz = this.rival.state.z - s.z;
        double far = Math.max(0.0, Math.min(1.0, (Math.sqrt(dx * dx + dz * dz) - 3.5) / 6.0));
        boolean excused = s.using == FighterState.DRAWING || s.using == FighterState.HEALING || s.health < s.maxHealth * 0.4F;
        return 0.0015F + (excused ? 0.001F : 0.005F) * (float) far;
    }

    /** Changing his mind all the time costs a little. Without this he would twitch like no human does. */
    private float effort() {
        Choice now = this.me.choice;
        float cost = 0.0F;
        if (now.move != this.previous.move) {
            int a = Move.octant(now.move);
            int b = Move.octant(this.previous.move);
            int turn = a < 0 || b < 0 ? 2 : Math.min(a - b & 7, b - a & 7);
            cost += 0.0008F + 0.0007F * turn;
        }
        if (now.hand != this.previous.hand) {
            cost += 0.0005F;
        }
        if (now.jump == 1) {
            cost += 0.0005F;
        }
        this.previous.set(now);
        return cost;
    }

    private void tick() {
        this.time++;
        this.me.act(this, this.targetFighter(), this.views[this.duel ? 0 : this.target], this.myGround, this.random);
        if (this.duel) {
            this.rival.act(this, this.me, this.rivalView, this.rivalGround, this.random);
        }
        this.me.walk(this.ground);
        if (this.duel) {
            this.rival.walk(this.ground);
        } else {
            for (int i = 0; i < this.mobCount; i++) {
                if (!this.mobs[i].dead()) {
                    this.mobs[i].tick(this, this.me, this.random);
                }
            }
            this.keepApart();
        }
        for (Arrow arrow : this.arrows) {
            if (arrow.alive) {
                this.fly(arrow);
            }
        }
        this.me.age();
        if (this.duel) {
            this.rival.age();
            this.views[0].tick(this.me.state, this.rival.state);
            this.rivalView.tick(this.rival.state, this.me.state);
            this.rivalActions.tick(this.rival.state);
            if (this.rival.shieldBroken) {
                this.views[0].shieldBroken();
                this.rival.shieldBroken = false;
            }
            if (this.me.shieldBroken) {
                this.rivalView.shieldBroken();
                this.me.shieldBroken = false;
            }
            this.won = this.rival.dead();
        } else {
            boolean alive = false;
            for (int i = 0; i < this.mobCount; i++) {
                this.mobs[i].age();
                this.views[i].tick(this.me.state, this.mobs[i].state);
                alive |= !this.mobs[i].dead();
            }
            this.won = !alive;
            this.chooseTarget();
        }
        this.lost = this.me.dead();
        if (this.lost) {
            this.won = false;
        }
        this.over = this.won || this.lost || this.time >= this.limit;
    }

    /** Mobs do not stand inside each other. */
    private void keepApart() {
        for (int i = 0; i < this.mobCount; i++) {
            for (int j = i + 1; j < this.mobCount; j++) {
                FighterState a = this.mobs[i].state;
                FighterState b = this.mobs[j].state;
                double dx = b.x - a.x;
                double dz = b.z - a.z;
                double range = Math.sqrt(dx * dx + dz * dz);
                double free = (a.width + b.width) * 0.5;
                if (range < free && range > 1.0E-3) {
                    double push = 0.05;
                    this.mobs[i].velX -= dx / range * push;
                    this.mobs[i].velZ -= dz / range * push;
                    this.mobs[j].velX += dx / range * push;
                    this.mobs[j].velZ += dz / range * push;
                }
            }
        }
    }

    // ------------------------------------------------------------------ Arrows and explosions

    private static final class Arrow {
        private boolean alive;
        private boolean stuck;
        private Fighter owner;
        private double x;
        private double y;
        private double z;
        private double vx;
        private double vy;
        private double vz;
        private float speed;
        private float damage;
        private float drop;
        private int age;
    }

    void shoot(Fighter owner, double x, double y, double z, float yaw, float pitch, float speed, float damage, float drop, float spread) {
        Arrow arrow = this.arrows[this.nextArrow];
        this.nextArrow = (this.nextArrow + 1) % MAX_ARROWS;
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        double noise = 0.0075 * spread;
        double dx = -Math.sin(yawRad) * Math.cos(pitchRad) + this.random.nextGaussian() * noise;
        double dy = -Math.sin(pitchRad) + this.random.nextGaussian() * noise;
        double dz = Math.cos(yawRad) * Math.cos(pitchRad) + this.random.nextGaussian() * noise;
        arrow.alive = true;
        arrow.stuck = false;
        arrow.owner = owner;
        arrow.x = x;
        arrow.y = y;
        arrow.z = z;
        // An arrow takes the movement of the shooter along
        arrow.vx = dx * speed + owner.velX;
        arrow.vy = dy * speed + (owner.state.onGround ? 0.0 : owner.velY);
        arrow.vz = dz * speed + owner.velZ;
        arrow.speed = Math.max(0.1F, speed);
        arrow.damage = damage * (0.85F + this.random.nextFloat() * 0.3F);
        arrow.drop = drop;
        arrow.age = 0;
    }

    private void fly(Arrow arrow) {
        if (++arrow.age > 80) {
            arrow.alive = false;
            return;
        }
        double length = Math.sqrt(arrow.vx * arrow.vx + arrow.vy * arrow.vy + arrow.vz * arrow.vz);
        float yaw = Rules.yawTo(arrow.vx, arrow.vz);
        float pitch = Rules.pitchTo(arrow.vx, arrow.vy, arrow.vz);
        if (this.duel) {
            this.strikeWith(arrow, arrow.owner == this.me ? this.rival : this.me, yaw, pitch, length);
        } else if (arrow.owner == this.me) {
            for (int i = 0; i < this.mobCount && arrow.alive; i++) {
                if (!this.mobs[i].dead()) {
                    this.strikeWith(arrow, this.mobs[i], yaw, pitch, length);
                }
            }
        } else {
            this.strikeWith(arrow, this.me, yaw, pitch, length);
        }
        if (!arrow.alive) {
            return;
        }
        int steps = Math.max(1, (int) Math.ceil(length / 0.5));
        for (int i = 1; i <= steps; i++) {
            double t = i / (double) steps;
            int bx = (int) Math.floor(arrow.x + arrow.vx * t);
            int bz = (int) Math.floor(arrow.z + arrow.vz * t);
            if (arrow.y + arrow.vy * t < this.ground.height(bx, bz)) {
                arrow.alive = false;
                return;
            }
        }
        arrow.x += arrow.vx;
        arrow.y += arrow.vy;
        arrow.z += arrow.vz;
        arrow.vx *= 0.99;
        arrow.vy = arrow.vy * 0.99 - arrow.drop;
        arrow.vz *= 0.99;
    }

    private void strikeWith(Arrow arrow, Fighter victim, float yaw, float pitch, double length) {
        FighterState s = victim.state;
        double hit = Rules.ray(arrow.x, arrow.y, arrow.z, yaw, pitch, s.x, s.y - 0.3, s.z, s.width + 0.6, s.height + 0.6);
        if (hit < 0.0 || hit > length) {
            return;
        }
        arrow.alive = false;
        double fromX = s.x - arrow.vx * 5.0;
        double fromZ = s.z - arrow.vz * 5.0;
        float damage = (float) (arrow.damage * Math.min(1.0, length / arrow.speed));
        if (victim instanceof Body body) {
            body.attacked(damage, fromX, fromZ, false, false);
        } else {
            victim.hurt(damage, fromX, fromZ, true, false);
        }
    }

    void explode(double x, double y, double z, float power) {
        FighterState s = this.me.state;
        double dx = s.x - x;
        double dy = s.y + s.eye - y;
        double dz = s.z - z;
        double share = Math.sqrt((s.x - x) * (s.x - x) + (s.y - y) * (s.y - y) + (s.z - z) * (s.z - z)) / (power * 2.0);
        if (share > 1.0) {
            return;
        }
        double exposure = this.ground.sight(x, y + 0.8, z, s.x, s.y + 1.2, s.z) ? 1.0 : 0.3;
        double impact = (1.0 - share) * exposure;
        float damage = (float) (int) ((impact * impact + impact) / 2.0 * 7.0 * power * 2.0 + 1.0);
        if (this.me.blocks(x, z)) {
            return;
        }
        this.me.hurt(damage, x, z, false, false);
        double length = Math.max(1.0E-3, Math.sqrt(dx * dx + dy * dy + dz * dz));
        this.me.velX += dx / length * impact;
        this.me.velY += dy / length * impact;
        this.me.velZ += dz / length * impact;
    }
}
