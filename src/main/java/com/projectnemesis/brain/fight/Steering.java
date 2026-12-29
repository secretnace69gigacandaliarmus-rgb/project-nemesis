package com.projectnemesis.brain.fight;

/** Turns a decision into the keys a player would press, for the direction he is looking in at the moment. */
public final class Steering {
    private static final int[] FORWARD_KEY = {1, 1, 0, -1, -1, -1, 0, 1};
    private static final int[] LEFT_KEY = {0, 1, 1, 1, 0, -1, -1, -1};

    public int forward;
    public int left;
    public boolean sprint;
    public float lookYaw;
    public float lookPitch;

    /** @param foeYaw the direction to the opponent, {@code yaw} the direction he looks in */
    public void steer(int move, float foeYaw, float foePitch, float yaw, Surroundings around, boolean canSprint) {
        if (move == Move.STAND || move == Move.COVER && around.coverOctant < 0) {
            this.forward = 0;
            this.left = 0;
            this.sprint = false;
            this.lookYaw = foeYaw;
            this.lookPitch = foePitch;
            return;
        }
        int octant = move == Move.FLEE ? escape(around) : move == Move.COVER ? around.coverOctant : Move.octant(move);
        float direction = foeYaw - 45.0F * octant;
        if (move == Move.FLEE || move == Move.COVER && canSprint && around.cover > 2.0F) {
            this.lookYaw = direction;
            this.lookPitch = 5.0F;
        } else {
            this.lookYaw = foeYaw;
            this.lookPitch = foePitch;
        }
        int key = Math.round(-Rules.wrapDegrees(direction - yaw) / 45.0F) & 7;
        this.forward = FORWARD_KEY[key];
        this.left = LEFT_KEY[key];
        this.sprint = canSprint && Move.sprints(move) && this.forward > 0;
    }

    /** The best direction to run away: away from the opponent, but not into a wall or a pit. */
    public static int escape(Surroundings around) {
        int best = 4;
        float bestScore = -100.0F;
        for (int turn = 0; turn <= 2; turn++) {
            for (int side = -1; side <= 1; side += 2) {
                int octant = 4 + turn * side & 7;
                float score = Math.min(around.clear[octant], around.drop[octant] - 1.0F) - 1.6F * turn;
                if (score > bestScore) {
                    bestScore = score;
                    best = octant;
                }
            }
        }
        return best;
    }
}
