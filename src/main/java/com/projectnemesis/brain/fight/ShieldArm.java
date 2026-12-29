package com.projectnemesis.brain.fight;

/**
 * Nobody of his kind hides behind a shield all the time. Two of them who do would circle around each other forever, so his
 * arm gets tired as long as nothing hits the shield. The game does not ask for this, it is a rule of his own. The shield of a
 * human stays up as long as he likes.
 */
public final class ShieldArm {
    /** After this many ticks without a blow the shield has to come down. */
    private static final int TIRED = 30;
    /** It may go up again once the strain is this low. Resting is twice as fast as holding it up. */
    private static final int RESTED = 4;
    /** A blow that it has stopped shows that it was right to hold it up. */
    private static final int RELIEF = 14;

    private int strain;
    private boolean tired;

    public void reset() {
        this.strain = 0;
        this.tired = false;
    }

    /** Once per tick. */
    public void tick(boolean raised) {
        if (raised) {
            this.tired |= ++this.strain >= TIRED;
        } else {
            this.strain = Math.max(0, this.strain - 2);
            this.tired &= this.strain > RESTED;
        }
    }

    /** The shield has stopped something. */
    public void caught() {
        this.strain = Math.max(0, this.strain - RELIEF);
    }

    public boolean tired() {
        return this.tired;
    }
}
