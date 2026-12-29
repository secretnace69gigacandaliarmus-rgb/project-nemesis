package com.projectnemesis.brain.fight;

/**
 * Works out from the outside which keys somebody pressed in the last decision step. The server never receives the keys of
 * a player, only where he is and what he does with his hands.
 */
public final class ActionReader {
    private boolean swung;
    private boolean jumped;
    private boolean shot;
    private boolean fired;
    private int lastUsing;
    private boolean lastGround = true;
    private int lastHeld;

    /** Once per tick. */
    public void tick(FighterState s) {
        this.swung |= s.swung;
        // Going up right after standing on the ground is a jump, a hit pushes him up as well but he is invulnerable then
        this.jumped |= this.lastGround && !s.onGround && s.vy > 0.1 && s.invulnerable == 0;
        this.shot |= this.lastUsing == FighterState.DRAWING && s.using != FighterState.DRAWING && s.held == this.lastHeld;
        this.fired |= s.fired;
        this.lastUsing = s.using;
        this.lastGround = s.onGround;
        this.lastHeld = s.held;
    }

    /** Writes what he did since the last call. The movement is seen from the line to his opponent. */
    public void read(FighterState s, FighterState opponent, Choice out) {
        double speed = Math.sqrt(s.vx * s.vx + s.vz * s.vz);
        int move = Move.STAND;
        if (speed > (s.slowed() ? 0.015 : 0.06)) {
            float direction = Rules.yawTo(s.vx, s.vz);
            float towards = Rules.yawTo(opponent.x - s.x, opponent.z - s.z);
            int octant = Math.round(-Rules.wrapDegrees(direction - towards) / 45.0F) & 7;
            move = Move.of(octant, s.sprinting);
        }
        int hand = Hand.NOTHING;
        if (this.fired) {
            hand = s.sights > 0.0F || s.using == FighterState.AIMING ? Hand.SHOOT : Hand.HIP;
        } else if (this.swung) {
            hand = s.held == FighterState.AXE ? Hand.AXE : Hand.STRIKE;
        } else if (s.using == FighterState.RELOADING) {
            hand = Hand.RELOAD;
        } else if (s.using == FighterState.AIMING) {
            hand = Hand.DRAW;
        } else if (this.shot) {
            hand = Hand.SHOOT;
        } else if (s.using == FighterState.BLOCKING) {
            hand = Hand.SHIELD;
        } else if (s.using == FighterState.DRAWING) {
            hand = Hand.DRAW;
        } else if (s.using == FighterState.HEALING) {
            hand = Hand.HEAL;
        }
        out.set(move, this.jumped ? 1 : 0, hand);
        this.swung = false;
        this.jumped = false;
        this.shot = false;
        this.fired = false;
    }
}
