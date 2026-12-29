package com.projectnemesis.brain.fight;

/** Translates a situation into the numbers that go into the network. Most of them end up between -1 and 1. */
public final class Senses {
    public static final int SIZE;
    /** Version 1.0 had 234 senses, the last six were empty. There were 13 moves and 7 things to do with the hands. */
    public static final int OLD_SIZE = 234;
    private static final int OLD_MOVES = 205;
    private static final int OLD_JUMP = OLD_MOVES + 13;
    private static final int OLD_REST = OLD_JUMP + 1 + 7;

    static {
        float[] probe = new float[1024];
        SIZE = write(new Situation(), probe, 0);
    }

    private Senses() {
    }

    /** Where version 1.0 kept a sense, -1 if it did not have it. So what was recorded back then stays useful. */
    public static int before(int sense) {
        int jump = OLD_MOVES + Move.COUNT;
        int rest = jump + 1 + Hand.COUNT;
        if (sense < OLD_JUMP) {
            return sense;
        }
        if (sense >= jump && sense <= jump + 7) {
            return sense - jump + OLD_JUMP;
        }
        return sense == rest || sense == rest + 1 ? sense - rest + OLD_REST : -1;
    }

    /** @return how many numbers were written */
    public static int write(Situation s, float[] out, int at) {
        Pen pen = new Pen(out, at);
        self(s, pen);
        opponent(s, pen);
        traits(s, pen);
        surroundings(s, pen);
        for (float habit : s.habits.values) {
            pen.put(habit);
        }
        for (float past : s.history) {
            pen.put(past);
        }
        pen.put(s.courage - 1.0F);
        pen.put(s.delay / 6.0F);
        pen.choice(s.lastMove, Move.COUNT);
        pen.put(s.lastJump);
        pen.choice(s.lastHand, Hand.COUNT);
        pen.put(s.turnSpeed / 30.0F - 1.0F);
        pen.put(s.jitter / 4.0F);
        guns(s, pen);
        hiding(s, pen);
        company(s, pen);
        // Room for senses that are added later, so an older brain still fits
        pen.skip(6);
        return pen.at - at;
    }

    private static void self(Situation s, Pen pen) {
        FighterState me = s.me;
        Kit kit = s.kit;
        pen.put(me.health / 20.0F);
        pen.put(me.health / me.maxHealth);
        pen.put(me.absorption / 8.0F);
        pen.put(me.food / 20.0F);
        pen.put(kit.armor / 20.0F);
        pen.put(kit.toughness / 12.0F);
        pen.put(kit.protection / 20.0F);
        pen.flag(me.onGround);
        pen.flag(me.inWater);
        pen.put(s.myForward / 0.3);
        pen.put(s.myLeft / 0.3);
        pen.put(s.myUp / 0.4);
        pen.flag(me.sprinting);
        pen.flag(!me.onGround && me.fallen > 0.0F);
        pen.put(me.recharge);
        pen.put(kit.rechargeTicks(me.held) / 25.0F);
        pen.choice(me.held, 4);
        pen.put(kit.swordDamage / 10.0F);
        pen.put(kit.swordSpeed / 4.0F);
        pen.put(kit.axeDamage / 10.0F);
        pen.put(kit.hasAxe() ? kit.axeSpeed / 2.0F : 0.0F);
        pen.put(kit.knockback / 2.0F);
        pen.flag(kit.shield);
        pen.put(me.shieldLock / 100.0F);
        pen.choice(me.using, 4);
        pen.put(me.using == FighterState.NOTHING ? 0.0F : me.useTicks / 32.0F);
        pen.put(me.using == FighterState.DRAWING ? Math.min(1.0F, me.useTicks / (float) kit.drawTicks) : 0.0F);
        pen.flag(kit.canShoot());
        pen.put(Math.min(kit.arrows, 16) / 16.0F);
        pen.put(kit.shotDamage / 10.0F);
        pen.flag(kit.keepsCharge);
        pen.flag(kit.heals > 0);
        pen.put(Math.min(kit.heals, 4) / 4.0F);
        pen.put((kit.healHealth + kit.healAbsorption) / 20.0F);
        pen.put(kit.healTicks / 32.0F);
        pen.put(me.invulnerable / 10.0F);
        pen.flag(me.burning);
        pen.put(kit.speed - 1.0F);
        pen.put(s.aimYaw / 30.0F);
        pen.put(s.aimPitch / 30.0F);
    }

    private static void opponent(Situation s, Pen pen) {
        FighterState foe = s.foe;
        Kit kit = s.foeKit;
        pen.put(s.distance / 8.0);
        pen.put(Math.log1p(s.distance) / 3.0);
        pen.put(s.up / 4.0);
        pen.put(s.gap / 3.0);
        pen.put(s.seenGap / 3.0);
        pen.put(s.foeGap / 3.0);
        pen.flag(s.inReach());
        pen.flag(s.foeGap <= Math.max(1.0F, s.traits.meleeReach));
        pen.put(s.foeForward / 0.3);
        pen.put(s.foeLeft / 0.3);
        pen.put(s.foeUp / 0.4);
        double angle = Math.toRadians(s.foeAngle);
        pen.put(Math.cos(angle));
        pen.put(Math.sin(angle));
        pen.put(foe.pitch / 90.0F);
        pen.put(foe.health / 20.0F);
        pen.put(foe.health / Math.max(1.0F, foe.maxHealth));
        pen.put(Math.log1p(foe.health) / 6.0);
        pen.put(foe.absorption / 8.0F);
        pen.put(kit.armor / 20.0F);
        pen.put(kit.toughness / 12.0F);
        pen.flag(foe.onGround);
        pen.flag(!foe.onGround && foe.fallen > 0.0F);
        pen.flag(foe.sprinting);
        pen.flag(foe.sneaking);
        pen.flag(foe.burning);
        pen.flag(foe.inWater);
        pen.choice(foe.held, 4);
        pen.put(kit.weaponDamage(foe.held) / 10.0F);
        pen.put(s.foeRecharge);
        pen.put(kit.rechargeTicks(foe.held) / 25.0F);
        pen.choice(foe.using, 5);
        pen.put(foe.using == FighterState.NOTHING ? 0.0F : foe.useTicks / 32.0F);
        pen.put(foe.using == FighterState.DRAWING ? Math.min(1.0F, foe.useTicks / (float) kit.drawTicks) : 0.0F);
        pen.flag(kit.shield);
        pen.put(s.foeShieldLock / 100.0F);
        pen.put(foe.invulnerable / 10.0F);
        pen.put(Math.min(s.sinceFoeSwing, 40) / 20.0F);
    }

    private static void traits(Situation s, Pen pen) {
        Traits t = s.traits;
        pen.flag(t.player);
        pen.flag(t.boss);
        pen.put(t.width / 2.0F);
        pen.put(t.height / 3.0F);
        pen.put(t.speed / 0.3F);
        pen.known(t.meleeDamage, t.meleeDamage < 0.0F ? 0.0F : Rules.taken(t.meleeDamage, s.kit) / 20.0F);
        pen.known(t.meleeReach, t.meleeReach / 3.0F);
        pen.known(t.meleeInterval, t.meleeInterval / 40.0F);
        pen.put(t.meleeWindup / 20.0F);
        pen.put(t.meleeKnockback / 2.0F);
        pen.known(t.shotDamage, t.shotDamage < 0.0F ? 0.0F : Rules.taken(t.shotDamage, s.kit) / 20.0F);
        pen.put(t.shotSpeed / 3.0F);
        pen.put(t.shotInterval / 60.0F);
        pen.put(t.shotRange / 20.0F);
        pen.put(t.keepDistance / 10.0F);
        pen.put(t.blastPower / 4.0F);
        pen.put(t.blastFuse / 30.0F);
        pen.known(t.areaDamage, t.areaDamage < 0.0F ? 0.0F : Rules.taken(t.areaDamage, s.kit) / 20.0F);
        pen.put(t.areaRadius / 6.0F);
        pen.put(t.areaInterval / 100.0F);
        pen.put(t.areaWindup / 30.0F);
        pen.put(t.leap / 0.5F);
        pen.put(t.flight / 5.0F);
        pen.put(t.knockbackResistance);
    }

    private static void surroundings(Situation s, Pen pen) {
        Surroundings a = s.around;
        for (int i = 0; i < 8; i++) {
            pen.put(a.clear[i] / Surroundings.VIEW);
            pen.put(a.drop[i] / Surroundings.VIEW);
            pen.put(a.shore[i] / Surroundings.VIEW);
        }
        pen.put(a.foeWall / Surroundings.VIEW);
        pen.put(a.foeDrop / Surroundings.VIEW);
        pen.flag(a.sight);

        double dx = s.foe.x - s.me.x;
        double dz = s.foe.z - s.me.z;
        double length = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
        double fx = dx / length;
        double fz = dz / length;
        pen.flag(a.projectile);
        if (a.projectile) {
            double px = a.shotX - s.me.x;
            double pz = a.shotZ - s.me.z;
            double range = Math.sqrt(px * px + pz * pz);
            double speed = Math.max(0.05, Math.sqrt(a.shotVx * a.shotVx + a.shotVz * a.shotVz));
            pen.put((px * fx + pz * fz) / 10.0);
            pen.put((px * fz - pz * fx) / 10.0);
            pen.put((a.shotY - s.me.y - 0.9) / 3.0);
            pen.put((a.shotVx * fx + a.shotVz * fz) / 3.0);
            pen.put((a.shotVx * fz - a.shotVz * fx) / 3.0);
            // How far it will pass him, and when
            pen.put((px * a.shotVz - pz * a.shotVx) / speed / 3.0);
            pen.put(range / speed / 20.0);
        } else {
            pen.skip(7);
        }
        pen.put(Math.min(a.others, 8) / 4.0F);
        pen.put(Math.min(a.othersClose, 8) / 4.0F);
        if (a.others > 0) {
            double ox = a.otherX - s.me.x;
            double oz = a.otherZ - s.me.z;
            double range = Math.max(1.0E-3, Math.sqrt(ox * ox + oz * oz));
            pen.put(range / 8.0);
            pen.put((ox * fx + oz * fz) / range);
            pen.put((ox * fz - oz * fx) / range);
            pen.put(Rules.taken(Math.max(0.0F, a.otherDamage), s.kit) / 20.0F);
            pen.flag(a.otherShoots);
        } else {
            pen.skip(7);
        }
        pen.put(Math.min(a.friends, 4) / 3.0F);
    }

    /** His gun and that of the opponent: ready or not, and who would win if both kept shooting. */
    private static void guns(Situation s, Pen pen) {
        FighterState me = s.me;
        Gun gun = s.kit.gun;
        boolean mine = s.kit.canFire(me.loaded);
        pen.flag(mine);
        if (mine) {
            pen.flag(me.held == FighterState.GUN);
            pen.put(me.loaded / (float) Math.max(1, gun.magazine));
            pen.put(Math.log1p(me.loaded) / 4.0);
            pen.put(Math.min(1.0F, s.kit.bullets / (2.0F * Math.max(1, gun.magazine))));
            pen.flag(me.using == FighterState.RELOADING);
            pen.put(me.using == FighterState.RELOADING ? Math.max(0.0F, gun.reload - me.useTicks) / 40.0F : 0.0F);
            pen.put(gun.reload / 60.0F);
            pen.flag(me.using == FighterState.AIMING);
            pen.put(me.sights);
            pen.put(Math.max(0.0F, me.gunWait) / 10.0F);
            pen.put(Math.min(20, s.sighted) / 10.0F);
            float hip = gun.chance(gun.hip, Aim.shake(me, s.jitter) * 0.6F, s.distance, s.foe.width, s.foe.height);
            float aimed = gun.chance(gun.aimed, s.jitter * 0.27F, s.distance, s.foe.width, s.foe.height);
            float health = s.foe.health + s.foe.absorption;
            pen.put(hip);
            pen.put(aimed);
            pen.put(Math.log1p(gun.ticksToKill(hip, s.distance, s.foeKit, health)) / 5.0);
            pen.put(Math.log1p(gun.ticksToKill(aimed, s.distance, s.foeKit, health)) / 5.0);
            pen.put(gun.falloff(s.distance));
            pen.put(Math.log(Math.max(1.0F, gun.interval)) / 3.0);
            pen.put(gun.aimed / 4.0F);
            pen.put(gun.kick / 3.0F);
            pen.put(gun.blastRadius / 4.0F);
            pen.put(s.distance / Math.max(1.0F, gun.speed) / 2.0);
        } else {
            pen.skip(21);
        }

        FighterState foe = s.foe;
        Gun his = s.foeKit.gun;
        pen.flag(his.exists());
        if (his.exists()) {
            pen.flag(foe.held == FighterState.GUN);
            pen.put(s.foeLoaded / (float) Math.max(1, his.magazine));
            pen.flag(foe.using == FighterState.RELOADING);
            pen.put(foe.using == FighterState.RELOADING ? Math.max(0.0F, his.reload - foe.useTicks) / 40.0F : 0.0F);
            pen.flag(foe.using == FighterState.AIMING);
            pen.put(Math.min(40, s.sinceFoeShot) / 20.0F);
            pen.put(s.foeAim / 15.0F);
            float hip = his.chance(his.hip, 1.5F, s.distance, me.width, me.height);
            float aimed = his.chance(his.aimed, 1.0F, s.distance, me.width, me.height);
            float health = me.health + me.absorption;
            pen.put(Math.log1p(his.ticksToKill(hip, s.distance, s.kit, health)) / 5.0);
            pen.put(Math.log1p(his.ticksToKill(aimed, s.distance, s.kit, health)) / 5.0);
            pen.put(Math.log(Math.max(1.0F, his.interval)) / 3.0);
            pen.put(his.blastRadius / 4.0F);
        } else {
            pen.skip(11);
        }
    }

    private static void hiding(Situation s, Pen pen) {
        Surroundings a = s.around;
        pen.flag(a.hides);
        pen.put(a.cover / Surroundings.VIEW);
        pen.towards(a.coverOctant);
        pen.put(a.peek / Surroundings.VIEW);
        pen.towards(a.peekOctant);
    }

    /** Friends and further enemies. */
    private static void company(Situation s, Pen pen) {
        Surroundings a = s.around;
        double dx = s.foe.x - s.me.x;
        double dz = s.foe.z - s.me.z;
        double length = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
        double fx = dx / length;
        double fz = dz / length;
        pen.flag(a.foeOnMe);
        pen.put(Math.min(4, a.huntedBy) / 2.0F);
        if (a.friends > 0) {
            pen.place(a.friendX - s.me.x, a.friendZ - s.me.z, fx, fz);
            pen.put(a.friendHealth);
            pen.put(Math.min(4, a.friendsOnFoe) / 2.0F);
            pen.flag(a.friendInLine);
        } else {
            pen.skip(6);
        }
        if (a.others > 1) {
            pen.flag(true);
            pen.place(a.secondX - s.me.x, a.secondZ - s.me.z, fx, fz);
        } else {
            pen.skip(4);
        }
        pen.put(Math.log((a.ourHealth + 0.5) / (a.theirHealth + 0.5)));
    }

    private static final class Pen {
        private final float[] out;
        private int at;

        private Pen(float[] out, int at) {
            this.out = out;
            this.at = at;
        }

        private void put(float value) {
            this.out[this.at++] = value > 3.0F ? 3.0F : value < -3.0F ? -3.0F : value;
        }

        private void put(double value) {
            this.put((float) value);
        }

        private void flag(boolean value) {
            this.out[this.at++] = value ? 1.0F : 0.0F;
        }

        private void choice(int value, int options) {
            for (int i = 0; i < options; i++) {
                this.out[this.at++] = i == value ? 1.0F : 0.0F;
            }
        }

        /** A value together with the information whether it is known at all. Unknown is not the same as zero. */
        private void known(float raw, float value) {
            this.flag(raw >= 0.0F);
            this.put(raw >= 0.0F ? value : 0.0F);
        }

        /** A direction in steps of 45 degrees, nothing if it is below zero. */
        private void towards(int octant) {
            this.put(octant < 0 ? 0.0 : Math.cos(octant * Math.PI / 4.0));
            this.put(octant < 0 ? 0.0 : Math.sin(octant * Math.PI / 4.0));
        }

        /** Where somebody is, seen along the line to the opponent. */
        private void place(double x, double z, double fx, double fz) {
            double range = Math.max(1.0E-3, Math.sqrt(x * x + z * z));
            this.put(range / 8.0);
            this.put((x * fx + z * fz) / range);
            this.put((x * fz - z * fx) / range);
        }

        private void skip(int values) {
            for (int i = 0; i < values; i++) {
                this.out[this.at++] = 0.0F;
            }
        }
    }
}
