package com.projectnemesis.brain.fight;

import java.util.Random;

/**
 * A fight that only takes place in his head. It follows the combat rules of the real game, so what he learns here works
 * there. Usually he is alone against a player or against up to six mobs. There can also be whole teams, against each other
 * or together against mobs.
 */
public final class Fight {
    public static final int MAX_BODIES = 8;
    public static final int MAX_MOBS = 6;
    private static final int MAX_SHOTS = 96;
    /** Nobody sees something coming that is faster than this, for example a bullet. */
    public static final double VISIBLE_SPEED = 6.0;
    /** The part of what his friends achieve or suffer that counts for him as well. */
    private static final float TEAM_SPIRIT = 0.3F;

    public final Random random;
    public Ground ground = Ground.flat();
    /** Everybody who fights like a player. The first one is himself, in a duel the second one is his opponent. */
    public final Body[] bodies = new Body[MAX_BODIES];
    public int bodyCount;
    public final Body me;
    public final Body rival;
    /** One against one, without mobs. */
    public boolean duel = true;
    public final Mob[] mobs = new Mob[MAX_MOBS];
    public int mobCount;

    /** Reads the actions of the rival from the outside, the same way it happens with real players. */
    public final ActionReader rivalActions = new ActionReader();

    private final Shot[] shots = new Shot[MAX_SHOTS];
    private int nextShot;
    private int flying;

    public int time;
    public int limit = 1200;
    public boolean over;
    /** Seen from his side. */
    public boolean won;
    public boolean lost;
    /** Above 1 he cares more about dealing damage, below 1 more about avoiding it. */
    public float courage = 1.0F;

    // Totals, for statistics
    public float dealt;
    public float taken;

    public Fight(long seed) {
        this.random = new Random(seed);
        for (int i = 0; i < MAX_BODIES; i++) {
            this.bodies[i] = new Body(i);
        }
        this.me = this.bodies[0];
        this.rival = this.bodies[1];
        for (int i = 0; i < MAX_MOBS; i++) {
            this.mobs[i] = new Mob(MAX_BODIES + i);
        }
        for (int i = 0; i < MAX_SHOTS; i++) {
            this.shots[i] = new Shot();
        }
    }

    // ------------------------------------------------------------------ Start

    /** Puts him somewhere and clears everything. Afterwards the others are added, then {@link #begin(int, int)}. */
    public void prepare(Ground ground, boolean duel) {
        this.ground = ground;
        this.duel = duel;
        this.mobCount = 0;
        this.bodyCount = 1;
        this.time = 0;
        this.over = this.won = this.lost = false;
        this.dealt = this.taken = 0.0F;
        this.flying = 0;
        for (Shot shot : this.shots) {
            shot.alive = false;
        }
        double[] spot = this.spot(this.random.nextInt(Ground.SIZE) + 0.5, this.random.nextInt(Ground.SIZE) + 0.5, 0.3);
        this.me.team = 0;
        this.me.human = false;
        this.me.tires = true;
        this.me.start(spot[0], spot[1], spot[2], this.random.nextFloat() * 360.0F - 180.0F, this.random);
        this.rival.human = true;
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

    private double[] spotAt(Fighter from, double distance, double half) {
        double angle = this.random.nextDouble() * Math.PI * 2.0;
        return this.spot(from.state.x + Math.cos(angle) * distance, from.state.z + Math.sin(angle) * distance, half);
    }

    public void startRival(double distance) {
        this.bodyCount = 1;
        Body rival = this.join(1, this.me, distance);
        rival.human = true;
        rival.tires = false;
    }

    /** One more who fights like a player, at this distance from somebody else. */
    public Body join(int team, Body near, double distance) {
        Body body = this.bodies[this.bodyCount++];
        double[] spot = this.spotAt(near, distance, 0.3);
        body.team = team;
        body.human = false;
        body.tires = true;
        body.start(spot[0], spot[1], spot[2], this.random.nextFloat() * 360.0F - 180.0F, this.random);
        return body;
    }

    public Mob addMob(Traits traits, double distance) {
        Mob mob = this.mobs[this.mobCount++];
        double[] spot = this.spotAt(this.me, distance + traits.width * 0.5, Math.min(1.5, traits.width * 0.5));
        mob.start(traits, spot[0], spot[1], spot[2], this.random);
        return mob;
    }

    /** Everybody else reacts as fast as he does, except his opponent in a duel. */
    public void begin(int myDelay, int rivalDelay) {
        for (int i = 0; i < this.bodyCount; i++) {
            this.bodies[i].delay = this.duel && i == 1 ? rivalDelay : myDelay;
        }
        this.begin();
    }

    /** The reaction time of each one is already set. */
    public void begin() {
        this.me.courage = this.courage;
        for (int i = 0; i < this.bodyCount; i++) {
            Body body = this.bodies[i];
            if (body.kit.gun.exists() && body.state.loaded == 0) {
                body.state.loaded = body.kit.gun.magazine;
            }
            for (int j = 0; j < MAX_BODIES + MAX_MOBS; j++) {
                if (this.enemies(body, j)) {
                    Watcher view = body.view(j);
                    view.delay = body.delay;
                    view.reset(body.state, this.fighter(j).state);
                }
            }
            body.target = -1;
        }
        for (int i = 0; i < this.bodyCount; i++) {
            this.chooseTarget(this.bodies[i]);
        }
        for (int i = 0; i < this.mobCount; i++) {
            this.mobs[i].victim = -1;
        }
    }

    // ------------------------------------------------------------------ Who is who

    /** Bodies come first, then mobs. */
    public Fighter fighter(int index) {
        return index < MAX_BODIES ? this.bodies[index] : this.mobs[index - MAX_BODIES];
    }

    private boolean present(int index) {
        return index < MAX_BODIES ? index < this.bodyCount : index - MAX_BODIES < this.mobCount;
    }

    /** Whether somebody takes part and is on the other side, dead or alive. */
    private boolean enemies(Body body, int index) {
        return this.present(index) && (index >= MAX_BODIES || this.bodies[index].team != body.team);
    }

    /** Whom somebody fights at the moment. Without any enemy left it is the last one. */
    public Fighter targetOf(Body body) {
        return this.fighter(Math.max(0, body.target));
    }

    private void chooseTarget(Body body) {
        if (this.duel) {
            body.target = 1 - body.index;
            return;
        }
        int best = -1;
        float bestScore = 0.0F;
        for (int i = 0; i < MAX_BODIES + MAX_MOBS; i++) {
            if (!this.enemies(body, i) || this.fighter(i).dead()) {
                continue;
            }
            Fighter other = this.fighter(i);
            double dx = other.state.x - body.state.x;
            double dz = other.state.z - body.state.z;
            boolean sees = this.mobCount > 0 || this.ground.sight(body.state.x, body.state.y + body.state.eye, body.state.z,
                    other.state.x, other.state.y + other.state.height * 0.7, other.state.z);
            float score = Focus.score(Math.sqrt(dx * dx + dz * dz), sees, body.hurtBy == i && this.time - body.hurtAt < 100,
                    other instanceof Mob mob ? Math.max(0.0F, mob.traits.meleeDamage) : other.kit.swordDamage,
                    other.state.health / Math.max(1.0F, other.state.maxHealth), body.target == i, this.friendsOn(body, i));
            if (best < 0 || score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        if (best >= 0) {
            body.target = best;
        }
    }

    /** How many of his friends fight the same opponent. */
    private int friendsOn(Body body, int target) {
        int count = 0;
        for (int i = 0; i < this.bodyCount; i++) {
            Body other = this.bodies[i];
            count += other != body && other.team == body.team && !other.dead() && other.target == target ? 1 : 0;
        }
        return count;
    }

    // ------------------------------------------------------------------ What they see

    /** What he knows right now. {@code knowledge} may be null, then he knows everything about the opponent. */
    public void situation(Situation out, Traits knowledge) {
        this.situation(this.me, out, knowledge);
    }

    /** The same from the side of the player he fights. */
    public void rivalSituation(Situation out) {
        this.situation(this.rival, out, null);
    }

    public void situation(Body body, Situation out, Traits knowledge) {
        Fighter foe = this.targetOf(body);
        Watcher view = body.view(Math.max(0, body.target));
        if (foe instanceof Mob mob) {
            body.known.set(knowledge != null ? knowledge : mob.traits);
        } else {
            body.known.describePlayer(foe.kit, foe.state.maxHealth);
        }
        view.look(out, body.state, body.kit, foe.kit, body.known, body.human);
        this.surround(out, body, foe, view);
        out.courage = body.courage;
        out.lastMove = body.choice.move;
        out.lastJump = body.choice.jump;
        out.lastHand = body.choice.hand;
        out.turnSpeed = body.aim.speed;
        out.jitter = body.aim.jitter;
        out.sighted = body.sighted;
        out.tired = body.tires && body.arm.tired();
        body.lookAt(view, foe instanceof Mob);
        out.aimYaw = Rules.wrapDegrees(body.aim.yaw - body.state.yaw);
        out.aimPitch = body.aim.pitch - body.state.pitch;
        out.findOptions();
    }

    private void surround(Situation out, Body body, Fighter foe, Watcher view) {
        FighterState s = body.state;
        FighterState seen = view.seen();
        Surroundings around = body.around;
        double dx = seen.x - s.x;
        double dz = seen.z - s.z;
        double length = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
        this.ground.look(s.x, s.y, s.z, dx / length, dz / length, around);
        this.ground.lookBehind(seen.x, seen.y, seen.z, dx / length, dz / length, around);
        around.sight = this.ground.sight(s.x, s.y + s.eye, s.z, seen.x, seen.y + seen.height * 0.7, seen.z);
        around.hides = body.kit.gun.exists() || foe.kit.gun.exists();
        if (around.hides) {
            this.ground.cover(s.x, s.y, s.z, dx / length, dz / length, seen.x, seen.y, seen.z, seen.eye, around);
        }

        around.projectile = false;
        double soonest = 30.0;
        for (int i = 0; this.flying > 0 && i < MAX_SHOTS; i++) {
            Shot shot = this.shots[i];
            if (!shot.alive || shot.bullet || shot.owner instanceof Body from && from.team == body.team) {
                continue;
            }
            double px = s.x - shot.x;
            double pz = s.z - shot.z;
            double speed = Math.sqrt(shot.vx * shot.vx + shot.vz * shot.vz);
            double closing = (px * shot.vx + pz * shot.vz) / Math.max(0.05, speed);
            if (closing <= 0.0) {
                continue;
            }
            double eta = closing / Math.max(0.05, speed);
            double miss = Math.abs(px * shot.vz - pz * shot.vx) / Math.max(0.05, speed);
            if (miss < 4.0 && eta < soonest) {
                soonest = eta;
                around.projectile = true;
                around.shotX = shot.x;
                around.shotY = shot.y;
                around.shotZ = shot.z;
                around.shotVx = shot.vx;
                around.shotVy = shot.vy;
                around.shotVz = shot.vz;
            }
        }
        this.company(body, foe, around);
        out.around.set(around);
    }

    /** The others: further enemies and friends. */
    private void company(Body body, Fighter foe, Surroundings around) {
        around.clearCompany();
        if (this.duel) {
            around.foeOnMe = true;
            around.huntedBy = 1;
            return;
        }
        FighterState s = body.state;
        for (int i = 0; i < MAX_BODIES + MAX_MOBS; i++) {
            if (!this.present(i) || i == body.index || this.fighter(i).dead()) {
                continue;
            }
            Fighter other = this.fighter(i);
            double range = Math.sqrt((other.state.x - s.x) * (other.state.x - s.x) + (other.state.z - s.z) * (other.state.z - s.z));
            if (this.enemies(body, i)) {
                boolean onMe = other instanceof Mob mob ? mob.victim == body.index : ((Body) other).target == body.index;
                around.huntedBy += onMe ? 1 : 0;
                around.theirHealth += Math.min(3.0F, other.state.health / 20.0F);
                if (other == foe) {
                    around.foeOnMe = onMe;
                    continue;
                }
                float damage = other instanceof Mob mob ? Math.max(mob.traits.meleeDamage, mob.traits.shotDamage)
                        : Math.max(other.kit.swordDamage, other.kit.gun.damage);
                boolean shoots = other instanceof Mob mob ? mob.traits.shotDamage > 0.0F : other.kit.gun.exists() || other.kit.canShoot();
                around.enemy(other.state.x, other.state.z, range, damage, shoots);
            } else {
                around.friend(other.state.x, other.state.z, range, other.state.health / other.state.maxHealth, ((Body) other).target == body.target);
                around.ourHealth += other.state.health / 20.0F;
            }
        }
        around.ourHealth += s.health / 20.0F;
        around.friendInLine = this.friendBetween(body, foe.state);
    }

    /** Whether one of his friends would catch the bullet. */
    boolean friendBetween(Body body, FighterState foe) {
        for (int i = 0; i < this.bodyCount; i++) {
            Body other = this.bodies[i];
            if (other != body && other.team == body.team && !other.dead()
                    && Focus.inLine(body.state.x, body.state.z, foe.x, foe.z, other.state.x, other.state.z)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ Time passes

    /** Carries out all choices for one decision step and returns the reward for him. Everybody else finds his own in his body. */
    public float advance() {
        for (int i = 0; i < this.bodyCount; i++) {
            Body body = this.bodies[i];
            body.wasDead = body.dead();
            body.effort = body.wasDead ? 0.0F : this.effort(body);
            body.lost = body.gained = body.did = 0.0F;
        }
        for (int i = 0; i < this.mobCount; i++) {
            this.mobs[i].lost = this.mobs[i].gained = 0.0F;
        }
        for (int i = 0; i < Rules.DECISION_TICKS && !this.over; i++) {
            this.tick();
        }
        float left = 0.0F;
        for (int i = 0; i < this.mobCount; i++) {
            Mob mob = this.mobs[i];
            this.dealt += mob.lost;
            left += mob.dead() ? 0.0F : mob.state.health / mob.state.maxHealth / this.mobCount;
        }
        if (this.duel) {
            this.dealt += this.rival.lost;
        } else if (this.mobCount == 0) {
            this.dealt += this.me.did * 20.0F;
        }
        this.taken += this.me.lost;
        for (int i = 0; i < this.bodyCount; i++) {
            this.bodies[i].reward = this.bodies[i].wasDead ? 0.0F : this.judge(this.bodies[i], left);
        }
        return this.me.reward;
    }

    /** What the last step was worth for one of them. */
    private float judge(Body body, float mobsLeft) {
        float reward = -0.0015F * body.courage - body.effort;
        boolean undecided = this.over && !body.dead() && this.enemyLeft(body);
        if (this.duel) {
            Body other = this.bodies[1 - body.index];
            reward += body.courage * ((other.lost - other.gained) / 20.0F - this.reluctance(body, other));
            if (undecided) {
                // A hunter does not let anybody get away
                reward -= 0.5F * body.courage;
            }
        } else if (this.mobCount > 0) {
            for (int i = 0; i < this.mobCount; i++) {
                Mob mob = this.mobs[i];
                float worth = Math.max(10.0F, Math.min(60.0F, mob.traits.maxHealth));
                float done = (mob.lost - mob.gained) / worth;
                // Alone everything that happens to them is his work
                reward += body.courage * (this.bodyCount == 1 ? done : done * TEAM_SPIRIT);
            }
            reward += this.bodyCount == 1 ? 0.0F : body.courage * body.did * (1.0F - TEAM_SPIRIT);
            if (undecided) {
                // Running away until the time is over is not a way to beat a boss
                reward -= body.courage * (0.4F + 0.8F * mobsLeft);
            }
        } else {
            float team = 0.0F;
            for (int i = 0; i < this.bodyCount; i++) {
                Body other = this.bodies[i];
                team += other != body && other.team == body.team ? other.did : 0.0F;
            }
            reward += body.courage * (body.did + team * TEAM_SPIRIT - this.reluctance(body, (Body) this.targetOf(body)));
            if (undecided) {
                reward -= 0.5F * body.courage;
            }
        }
        reward -= (body.lost - body.gained) / 20.0F;
        for (int i = 0; !this.duel && i < this.bodyCount; i++) {
            Body other = this.bodies[i];
            if (other != body && other.team == body.team) {
                reward -= (other.lost - other.gained) / 20.0F * TEAM_SPIRIT * 0.5F;
            }
        }
        if (body.dead()) {
            reward -= 1.0F;
        } else if (this.over && !undecided) {
            reward += 1.0F;
        }
        return reward;
    }

    private boolean enemyLeft(Body body) {
        for (int i = 0; i < MAX_BODIES + MAX_MOBS; i++) {
            if (this.enemies(body, i) && !this.fighter(i).dead()) {
                return true;
            }
        }
        return false;
    }

    /**
     * He is the hunter, so staying away from a player costs him something, except while he shoots or while he is badly wounded.
     * Without this he learns to be careful above all, runs away whenever he can and nobody has any fun. With a gun the
     * distance does not matter, but hiding does.
     */
    private float reluctance(Body body, Body other) {
        FighterState s = body.state;
        if (body.kit.canFire(s.loaded)) {
            boolean excused = s.using == FighterState.RELOADING || s.using == FighterState.HEALING || s.health < s.maxHealth * 0.4F;
            return 0.0015F + (body.sighted > 0 ? 0.0F : excused ? 0.001F : 0.004F);
        }
        double dx = other.state.x - s.x;
        double dz = other.state.z - s.z;
        double far = Math.max(0.0, Math.min(1.0, (Math.sqrt(dx * dx + dz * dz) - 3.5) / 6.0));
        boolean excused = s.using == FighterState.DRAWING || s.using == FighterState.HEALING || s.health < s.maxHealth * 0.4F;
        return 0.0015F + (excused ? 0.001F : 0.005F) * (float) far;
    }

    /** Changing his mind all the time costs a little. Without this he would twitch like no human does. */
    private float effort(Body body) {
        Choice now = body.choice;
        Choice previous = body.previous;
        float cost = 0.0F;
        if (now.move != previous.move) {
            int a = Move.octant(now.move);
            int b = Move.octant(previous.move);
            int turn = a < 0 || b < 0 ? 2 : Math.min(a - b & 7, b - a & 7);
            cost += 0.0008F + 0.0007F * turn;
        }
        if (now.hand != previous.hand) {
            cost += 0.0005F;
        }
        if (now.jump == 1) {
            cost += 0.0005F;
        }
        previous.set(now);
        return cost;
    }

    private void tick() {
        this.time++;
        for (int i = 0; i < this.bodyCount; i++) {
            Body body = this.bodies[i];
            if (!body.dead()) {
                body.act(this, this.targetOf(body), body.view(Math.max(0, body.target)), this.random);
            }
        }
        for (int i = 0; i < this.bodyCount; i++) {
            if (!this.bodies[i].dead()) {
                this.bodies[i].walk(this.ground);
            }
        }
        for (int i = 0; i < this.mobCount; i++) {
            Mob mob = this.mobs[i];
            if (!mob.dead()) {
                mob.tick(this, this.victimOf(mob), this.random);
            }
        }
        this.keepApart();
        for (int i = 0; this.flying > 0 && i < MAX_SHOTS; i++) {
            if (this.shots[i].alive) {
                this.fly(this.shots[i]);
            }
        }
        for (int i = 0; i < this.bodyCount; i++) {
            if (!this.bodies[i].dead()) {
                this.bodies[i].age();
            }
        }
        for (int i = 0; i < this.mobCount; i++) {
            this.mobs[i].age();
        }
        this.watch();
        this.finish();
        if (!this.duel && !this.over) {
            for (int i = 0; i < this.bodyCount; i++) {
                Body body = this.bodies[i];
                if (!body.dead() && ((this.time + i) % 4 == 0 || this.targetOf(body).dead())) {
                    this.chooseTarget(body);
                }
            }
        }
    }

    /** Everybody remembers what he has seen in this tick. */
    private void watch() {
        for (int i = 0; i < this.bodyCount; i++) {
            Body body = this.bodies[i];
            if (body.dead()) {
                continue;
            }
            for (int j = 0; j < MAX_BODIES + MAX_MOBS; j++) {
                if (this.enemies(body, j)) {
                    Watcher view = body.view(j);
                    view.tick(body.state, this.fighter(j).state);
                    if (this.fighter(j) instanceof Body other && other.shieldBroken) {
                        view.shieldBroken();
                    }
                }
            }
        }
        for (int i = 0; i < this.bodyCount; i++) {
            this.bodies[i].shieldBroken = false;
        }
        if (this.duel) {
            this.rivalActions.tick(this.rival.state);
        }
    }

    private void finish() {
        boolean friends = false;
        boolean foes = false;
        boolean several = false;
        int team = -1;
        for (int i = 0; i < this.bodyCount; i++) {
            Body body = this.bodies[i];
            if (body.dead()) {
                continue;
            }
            friends |= body.team == this.me.team;
            foes |= body.team != this.me.team;
            several |= team >= 0 && body.team != team;
            team = body.team;
        }
        boolean mobs = false;
        for (int i = 0; i < this.mobCount; i++) {
            mobs |= !this.mobs[i].dead();
        }
        this.lost = !friends;
        this.won = friends && !foes && !mobs;
        this.over = team < 0 || !several && !mobs || this.time >= this.limit;
    }

    private Body victimOf(Mob mob) {
        if (mob.victim >= 0 && !this.bodies[mob.victim].dead()) {
            return this.bodies[mob.victim];
        }
        int best = 0;
        double nearest = Double.MAX_VALUE;
        for (int i = 0; i < this.bodyCount; i++) {
            Body body = this.bodies[i];
            double dx = body.state.x - mob.state.x;
            double dz = body.state.z - mob.state.z;
            if (!body.dead() && dx * dx + dz * dz < nearest) {
                nearest = dx * dx + dz * dz;
                best = i;
            }
        }
        mob.victim = best;
        mob.provoked = false;
        return this.bodies[best];
    }

    /** Notes who has done the damage. */
    void credit(Fighter attacker, Fighter victim, float amount) {
        if (attacker == null || amount <= 0.0F) {
            return;
        }
        if (attacker instanceof Body body) {
            body.did += amount / (victim instanceof Mob mob ? Math.max(10.0F, Math.min(60.0F, mob.traits.maxHealth)) : 20.0F);
            if (victim instanceof Mob mob && mob.victim != body.index && (!mob.provoked || this.random.nextInt(20) == 0)) {
                // Most mobs go for whoever hits them first and then stay with him
                mob.victim = body.index;
                mob.provoked = true;
            }
        }
        if (victim instanceof Body hurt) {
            hurt.hurtBy = attacker instanceof Mob mob ? mob.index : ((Body) attacker).index;
            hurt.hurtAt = this.time;
        }
    }

    /** Mobs do not stand inside each other, and not inside of him. Whoever touches somebody is pushed away, like in the game. */
    private void keepApart() {
        for (int i = 0; i < this.mobCount; i++) {
            Mob mob = this.mobs[i];
            for (int j = 0; j < this.bodyCount && !mob.dead(); j++) {
                Body body = this.bodies[j];
                double dx = body.state.x - mob.state.x;
                double dz = body.state.z - mob.state.z;
                double free = (mob.state.width + body.state.width) * 0.5;
                double range = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
                boolean level = body.state.y < mob.state.y + mob.state.height && body.state.y + body.state.height > mob.state.y;
                if (level && !body.dead() && Math.abs(dx) < free && Math.abs(dz) < free) {
                    double push = 0.1 * Math.min(1.0, range);
                    body.velX += dx / range * push;
                    body.velZ += dz / range * push;
                    mob.velX -= dx / range * push;
                    mob.velZ -= dz / range * push;
                }
            }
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

    // ------------------------------------------------------------------ Arrows, bullets and explosions

    private static final class Shot {
        private boolean alive;
        private boolean bullet;
        private Fighter owner;
        private double x;
        private double y;
        private double z;
        private double vx;
        private double vy;
        private double vz;
        private double startX;
        private double startZ;
        private float speed;
        private float damage;
        private float drop;
        private double keep;
        private int age;
        /** Of a bullet. */
        private Gun gun;
    }

    private Shot launch(Fighter owner, double x, double y, double z, double dx, double dy, double dz, float speed) {
        Shot shot = this.shots[this.nextShot];
        this.nextShot = (this.nextShot + 1) % MAX_SHOTS;
        this.flying += shot.alive ? 0 : 1;
        shot.alive = true;
        shot.owner = owner;
        shot.x = shot.startX = x;
        shot.y = y;
        shot.z = shot.startZ = z;
        // A shot takes the movement of the shooter along
        shot.vx = dx * speed + owner.velX;
        shot.vy = dy * speed + (owner.state.onGround ? 0.0 : owner.velY);
        shot.vz = dz * speed + owner.velZ;
        shot.speed = Math.max(0.1F, speed);
        shot.age = 0;
        return shot;
    }

    void shoot(Fighter owner, double x, double y, double z, float yaw, float pitch, float speed, float damage, float drop, float spread) {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        double noise = 0.0075 * spread;
        Shot shot = this.launch(owner, x, y, z, -Math.sin(yawRad) * Math.cos(pitchRad) + this.random.nextGaussian() * noise,
                -Math.sin(pitchRad) + this.random.nextGaussian() * noise,
                Math.cos(yawRad) * Math.cos(pitchRad) + this.random.nextGaussian() * noise, speed);
        shot.bullet = false;
        shot.damage = damage * (0.85F + this.random.nextFloat() * 0.3F);
        shot.drop = drop;
        shot.keep = 0.99;
    }

    /** One pull of the trigger. */
    void fire(Body owner, Gun gun, float spread) {
        FighterState s = owner.state;
        double yaw = Math.toRadians(s.yaw);
        double pitch = Math.toRadians(s.pitch);
        double noise = 0.0172275 * spread;
        for (int i = 0; i < gun.pellets; i++) {
            Shot shot = this.launch(owner, s.x, s.y + s.eye, s.z,
                    -Math.sin(yaw) * Math.cos(pitch) + noise * (this.random.nextDouble() - this.random.nextDouble()),
                    -Math.sin(pitch) + noise * (this.random.nextDouble() - this.random.nextDouble()),
                    Math.cos(yaw) * Math.cos(pitch) + noise * (this.random.nextDouble() - this.random.nextDouble()), gun.speed);
            shot.bullet = true;
            shot.damage = gun.damage / gun.pellets;
            shot.drop = 0.15F;
            shot.keep = 0.98;
            shot.gun = gun;
        }
    }

    private void end(Shot shot) {
        shot.alive = false;
        this.flying--;
    }

    private void fly(Shot shot) {
        if (shot.age++ == 0 && shot.bullet) {
            // The game moves a new bullet for the first time in the next tick
            return;
        }
        if (shot.age > 80) {
            this.end(shot);
            return;
        }
        double length = Math.sqrt(shot.vx * shot.vx + shot.vy * shot.vy + shot.vz * shot.vz);
        double wall = this.ground.wall(shot.x, shot.y, shot.z, shot.vx, shot.vy, shot.vz, length);
        float yaw = Rules.yawTo(shot.vx, shot.vz);
        float pitch = Rules.pitchTo(shot.vx, shot.vy, shot.vz);
        Fighter first = null;
        double nearest = Math.min(length, wall);
        for (int i = 0; i < MAX_BODIES + MAX_MOBS; i++) {
            if (!this.present(i)) {
                continue;
            }
            Fighter other = this.fighter(i);
            if (other == shot.owner || other.dead() || shot.owner instanceof Mob && other instanceof Mob) {
                continue;
            }
            double hit = shot.bullet ? this.meets(shot, other, yaw, pitch) : Rules.ray(shot.x, shot.y, shot.z, yaw, pitch,
                    other.state.x, other.state.y - 0.3, other.state.z, other.state.width + 0.6, other.state.height + 0.6);
            if (hit >= 0.0 && hit <= nearest) {
                nearest = hit;
                first = other;
            }
        }
        if (first != null) {
            this.strike(shot, first, nearest, length);
            this.end(shot);
            return;
        }
        if (wall <= length) {
            if (shot.bullet && shot.gun.blast > 0.0F) {
                this.burst(shot, wall / length);
            }
            this.end(shot);
            return;
        }
        shot.x += shot.vx;
        shot.y += shot.vy;
        shot.z += shot.vz;
        shot.vx *= shot.keep;
        shot.vy = shot.vy * shot.keep - shot.drop;
        shot.vz *= shot.keep;
    }

    /**
     * Where a bullet meets somebody. Whoever shoots sees the others a little late, so the game checks against a place where
     * they have just been.
     */
    private double meets(Shot shot, Fighter other, float yaw, float pitch) {
        FighterState s = other.state;
        double late = Rules.bulletLag(other instanceof Mob);
        return Rules.ray(shot.x, shot.y, shot.z, yaw, pitch, s.x - s.vx * late, s.y - s.vy * late, s.z - s.vz * late,
                s.width + Math.max(Math.abs(s.vx), Math.abs(s.vz)), s.height);
    }

    private void strike(Shot shot, Fighter victim, double distance, double length) {
        if (shot.owner instanceof Body from && victim instanceof Body to && from.team == to.team) {
            // Friends stop it without being hurt
            return;
        }
        FighterState s = victim.state;
        double fromX = s.x - shot.vx * 5.0;
        double fromZ = s.z - shot.vz * 5.0;
        float before = victim.lost;
        if (!shot.bullet) {
            float damage = (float) (shot.damage * Math.min(1.0, length / shot.speed));
            if (victim instanceof Body body) {
                body.attacked(damage, fromX, fromZ, false, false);
            } else {
                victim.hurt(damage, fromX, fromZ, true, false);
            }
        } else {
            Gun gun = shot.gun;
            double t = distance / length;
            double x = shot.x + shot.vx * t;
            double y = shot.y + shot.vy * t;
            double z = shot.z + shot.vz * t;
            double far = Math.sqrt((x - shot.startX) * (x - shot.startX) + (z - shot.startZ) * (z - shot.startZ));
            float damage = shot.damage * gun.falloff(far);
            if (Math.abs(y - s.y - s.eye) < 0.25) {
                damage *= gun.head;
            }
            victim.shot(damage, gun.pierce, fromX, fromZ);
            if (gun.blast > 0.0F) {
                this.burst(shot, t);
            }
        }
        this.credit(shot.owner, victim, victim.lost - before);
    }

    /** The explosion of a rocket or a grenade. It does not care who has fired it. */
    private void burst(Shot shot, double share) {
        double x = shot.x + shot.vx * share * 0.98;
        double y = shot.y + shot.vy * share * 0.98;
        double z = shot.z + shot.vz * share * 0.98;
        for (int i = 0; i < MAX_BODIES + MAX_MOBS; i++) {
            if (!this.present(i) || this.fighter(i).dead()) {
                continue;
            }
            Fighter other = this.fighter(i);
            if (shot.owner instanceof Body from && other instanceof Body to && from != to && from.team == to.team) {
                continue;
            }
            double away = other.state.distanceFrom(x, y, z) / Math.max(0.5, shot.gun.blastRadius);
            if (away >= 1.0 || !this.ground.sight(x, y + 0.3, z, other.state.x, other.state.y + other.state.height * 0.6, other.state.z)) {
                continue;
            }
            float before = other.lost;
            other.shot(shot.gun.blast * (float) (1.0 - away), 0.0F, x, z);
            if (other != shot.owner) {
                this.credit(shot.owner, other, other.lost - before);
            }
        }
    }

    /** A mob explodes. */
    void explode(Mob mob, double x, double y, double z, float power) {
        for (int i = 0; i < this.bodyCount; i++) {
            Body body = this.bodies[i];
            FighterState s = body.state;
            double dx = s.x - x;
            double dy = s.y + s.eye - y;
            double dz = s.z - z;
            double share = Math.sqrt((s.x - x) * (s.x - x) + (s.y - y) * (s.y - y) + (s.z - z) * (s.z - z)) / (power * 2.0);
            if (share > 1.0 || body.dead()) {
                continue;
            }
            double exposure = this.ground.sight(x, y + 0.8, z, s.x, s.y + 1.2, s.z) ? 1.0 : 0.3;
            double impact = (1.0 - share) * exposure;
            float damage = (float) (int) ((impact * impact + impact) / 2.0 * 7.0 * power * 2.0 + 1.0);
            if (body.blocks(x, z)) {
                continue;
            }
            float before = body.lost;
            body.hurt(damage, x, z, false, false);
            this.credit(mob, body, body.lost - before);
            double length = Math.max(1.0E-3, Math.sqrt(dx * dx + dy * dy + dz * dz));
            body.velX += dx / length * impact;
            body.velY += dy / length * impact;
            body.velZ += dz / length * impact;
        }
    }
}
