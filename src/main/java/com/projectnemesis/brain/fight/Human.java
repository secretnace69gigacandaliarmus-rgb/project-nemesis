package com.projectnemesis.brain.fight;

import java.util.Random;

/** An imagined human player who fights in a certain {@link Style}. */
public final class Human {
    public Style style = new Style();
    private Random random = new Random();
    private int side = 1;
    private int sideLeft;
    private int guardLeft;
    private int fleeLeft;
    private int pauseLeft;
    private int leaveLeft;
    private boolean shoots;
    private int thinkAgain;
    private boolean wantsJump;
    private int lastSwings;

    public void start(Style style, Random random) {
        this.style = style;
        this.random = random;
        this.side = random.nextBoolean() ? 1 : -1;
        this.sideLeft = 0;
        this.guardLeft = 0;
        this.fleeLeft = 0;
        this.pauseLeft = 0;
        this.leaveLeft = 0;
        this.shoots = false;
        this.thinkAgain = 0;
        this.wantsJump = false;
        this.lastSwings = 0;
    }

    public void decide(Situation s, Choice out) {
        Style style = this.style;
        FighterState me = s.me;
        int step = Rules.DECISION_TICKS;
        if (--this.thinkAgain <= 0) {
            this.thinkAgain = 10;
            this.shoots = this.random.nextFloat() < style.shootWill;
            this.wantsJump = this.random.nextFloat() < style.jump;
        }
        this.sideLeft -= step;
        if (this.sideLeft <= 0) {
            this.sideLeft = style.strafeTicks / 2 + this.random.nextInt(style.strafeTicks + 1);
            this.side = this.random.nextFloat() < style.strafe ? (this.random.nextBoolean() ? 1 : -1) : 0;
        }
        if (style.unaware && me.health >= me.maxHealth - 1.0F) {
            // Walks around and does something else until the first hit
            out.set(this.allowed(s, this.sideLeft > 10 ? Move.LEFT : Move.STAND), 0, Hand.NOTHING);
            return;
        }
        if (this.pauseLeft > 0) {
            this.pauseLeft -= step;
            out.set(Move.STAND, 0, Hand.NOTHING);
            return;
        }
        if (this.random.nextFloat() < style.distraction) {
            this.pauseLeft = 10 + this.random.nextInt(50);
        }

        float health = me.health / me.maxHealth;
        double gap = s.seenGap;
        boolean axe = s.kit.hasAxe() && (style.axeFan || s.foe.using == FighterState.BLOCKING && style.axeAgainstShield > 0.5F);
        int weapon = axe ? Hand.AXE : Hand.STRIKE;

        // Healing: finish what he started, otherwise get some distance first
        boolean heals = s.canDo(Hand.HEAL) && (me.using == FighterState.HEALING || health < style.healHealth && (gap > 4.0 || health < 0.25F));
        if (heals) {
            out.set(this.allowed(s, gap < 6.0 ? Move.FLEE : Move.STAND), 0, Hand.HEAL);
            return;
        }
        if (health < style.fleeHealth && this.fleeLeft <= 0) {
            this.fleeLeft = 40 + this.random.nextInt(60);
        }
        if (this.fleeLeft > 0) {
            this.fleeLeft -= step;
            if (gap < 10.0) {
                out.set(this.allowed(s, Move.FLEE), this.random.nextInt(3) == 0 ? 1 : 0, Hand.NOTHING);
                return;
            }
        }

        if (s.kit.canFire(me.loaded)) {
            this.gunfight(s, out, gap);
            return;
        }

        // Shooting
        if (s.kit.canShoot() && s.around.sight && (gap > style.shootDistance && this.shoots || me.using == FighterState.DRAWING && gap > 3.0)) {
            boolean full = me.using == FighterState.DRAWING && me.useTicks >= s.kit.drawTicks;
            boolean calm = Math.abs(s.aimYaw) < 6.0F;
            out.set(this.allowed(s, this.sideways(gap < style.shootDistance ? 3 : 2)), 0,
                    full && calm && s.canDo(Hand.SHOOT) ? Hand.SHOOT : s.canDo(Hand.DRAW) ? Hand.DRAW : Hand.SHOOT);
            return;
        }

        boolean ready = me.recharge >= style.patience;
        if (this.leaveLeft > 0) {
            this.leaveLeft -= step;
            out.set(this.allowed(s, this.sideways(3)), 0, s.canDo(Hand.SHIELD) && this.random.nextFloat() < style.block ? Hand.SHIELD : Hand.NOTHING);
            return;
        }

        // Guard
        boolean danger = s.foeGap < 4.2 && s.foeRecharge > 0.7F && s.foeAngle < 60.0F || s.around.projectile;
        if (this.guardLeft > 0) {
            this.guardLeft -= step;
        } else if (s.canDo(Hand.SHIELD) && danger && !ready && this.random.nextFloat() < style.block) {
            this.guardLeft = style.blockTicks;
        }
        if (s.canDo(Hand.SHIELD) && (this.guardLeft > 0 || style.turtle && !(ready && gap < 3.1))) {
            out.set(this.allowed(s, gap > style.waitDistance ? this.sideways(1) : this.sideways(2)), 0, Hand.SHIELD);
            return;
        }

        if (gap > 5.0) {
            boolean runs = this.random.nextFloat() < style.sprint;
            out.set(this.allowed(s, runs ? Move.SPRINT : Move.FORWARD), runs && this.wantsJump && gap > 7.0 ? 1 : 0, Hand.NOTHING);
            return;
        }
        if (ready) {
            // Go for the hit
            int move = gap > 2.6 ? this.side == 0 ? Move.SPRINT : this.side > 0 ? Move.SPRINT_LEFT : Move.SPRINT_RIGHT
                    : gap < 1.2 ? this.sideways(2) : this.sideways(1);
            boolean jump = this.wantsJump && gap < 3.6 && s.canJump();
            boolean waitForFall = this.wantsJump && !me.onGround && me.fallen <= 0.0F && gap < 3.0;
            if (this.wantsJump && move == Move.SPRINT) {
                move = Move.FORWARD;
            }
            out.set(this.allowed(s, move), jump ? 1 : 0, waitForFall ? Hand.NOTHING : weapon);
            if (gap <= Rules.REACH && this.random.nextFloat() < style.hitAndRun * 0.5F) {
                this.leaveLeft = 12 + this.random.nextInt(16);
            }
            return;
        }
        int move = gap < style.waitDistance - 0.4 ? this.sideways(3) : gap > style.waitDistance + 0.6 ? this.sideways(1) : this.sideways(2);
        out.set(this.allowed(s, move), 0, Hand.NOTHING);
    }

    private void gunfight(Situation s, Choice out, double gap) {
        Style style = this.style;
        FighterState me = s.me;
        Gun gun = s.kit.gun;
        boolean reloading = me.using == FighterState.RELOADING;
        boolean sight = s.around.sight;
        boolean needs = s.canDo(Hand.RELOAD) && (me.loaded == 0 || !sight && me.loaded < gun.magazine * style.reloadEarly);
        if (reloading || needs) {
            boolean hides = s.canMove(Move.COVER) && this.thinkAgain % 10 < style.coverWill * 10.0F;
            out.set(this.allowed(s, hides ? Move.COVER : gap < 6.0 ? this.sideways(3) : this.sideways(2)), 0, Hand.RELOAD);
            return;
        }
        if (gap < 2.6 && s.kit.swordDamage > 5.0F && me.recharge > 0.9F && this.random.nextFloat() < style.push * 0.3F) {
            out.set(this.allowed(s, Move.SPRINT), 0, Hand.STRIKE);
            return;
        }
        boolean wounded = me.health < me.maxHealth * 0.35F && s.canMove(Move.COVER) && this.thinkAgain % 10 < style.coverWill * 8.0F;
        if (wounded && sight) {
            out.set(this.allowed(s, Move.COVER), 0, s.canDo(Hand.HIP) ? Hand.HIP : Hand.NOTHING);
            return;
        }
        double wish = Math.min(style.gunDistance, gun.range);
        boolean push = this.random.nextFloat() < style.push && (s.foe.using == FighterState.RELOADING || s.foe.health < 6.0F);
        if (!sight) {
            // Goes looking for him with the gun in the hands
            boolean runs = gap > 10.0 && this.random.nextFloat() < style.sprint;
            out.set(this.allowed(s, runs ? Move.SPRINT : this.sideways(1)), 0, runs ? Hand.NOTHING : Hand.DRAW);
            return;
        }
        int move = gap > wish + 4.0 || push ? this.sideways(1) : gap < wish * 0.4 && !push ? this.sideways(3)
                : this.random.nextFloat() < style.gunStrafe ? this.sideways(2) : Move.STAND;
        boolean hip = gap < style.hipDistance;
        boolean jump = this.wantsJump && gap < 12.0 && s.canJump() && this.random.nextInt(8) == 0;
        out.set(this.allowed(s, move), jump ? 1 : 0, hip ? Hand.HIP : Hand.SHOOT);
    }

    /** Forward (1), beside (2) or back (3), combined with the side he is moving to at the moment. */
    private int sideways(int row) {
        if (this.side == 0) {
            return row == 1 ? Move.FORWARD : row == 2 ? Move.STAND : Move.BACK;
        }
        boolean left = this.side > 0;
        return switch (row) {
            case 1 -> left ? Move.FORWARD_LEFT : Move.FORWARD_RIGHT;
            case 2 -> left ? Move.LEFT : Move.RIGHT;
            default -> left ? Move.BACK_LEFT : Move.BACK_RIGHT;
        };
    }

    private int allowed(Situation s, int move) {
        if (s.canMove(move)) {
            return move;
        }
        this.side = -this.side;
        for (int other : new int[]{Move.LEFT, Move.RIGHT, Move.FORWARD, Move.BACK}) {
            if (s.canMove(other)) {
                return other;
            }
        }
        return Move.STAND;
    }
}
