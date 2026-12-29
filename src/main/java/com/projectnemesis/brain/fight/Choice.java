package com.projectnemesis.brain.fight;

/** One decision: where to walk, whether to jump, what to do with the hands. */
public final class Choice {
    public int move;
    public int jump;
    public int hand;

    public void set(int move, int jump, int hand) {
        this.move = move;
        this.jump = jump;
        this.hand = hand;
    }

    public void set(Choice other) {
        this.set(other.move, other.jump, other.hand);
    }
}
