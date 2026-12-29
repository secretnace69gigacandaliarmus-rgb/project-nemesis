package com.projectnemesis.brain.dream;

import com.projectnemesis.brain.fight.Choice;
import com.projectnemesis.brain.fight.Fight;
import com.projectnemesis.brain.fight.Hand;
import com.projectnemesis.brain.fight.Human;
import com.projectnemesis.brain.fight.Move;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.fight.Situation;
import com.projectnemesis.brain.fight.Traits;

import java.util.Random;

/** Many imagined fights side by side, so the network can think about all of them at once. */
public final class Dojo {
    /** Nobody can see how steady the hand of a player is, so everybody counts as average. */
    private static final float SEEN_TURN_SPEED = 32.0F;
    private static final float SEEN_JITTER = 2.5F;

    /** One of the fights and who takes part in it. */
    public static final class Slot {
        public final Fight fight;
        public final Human human = new Human();
        /** The opponent is moved by a network, for example the copy of a real player, instead of a script. */
        public boolean network;
        /**
         * The opponent is a copy made from what could be seen from the outside. It gets to see its own last actions the same
         * way, otherwise it would find itself in situations it has never learned about.
         */
        public boolean copied;
        /** What the opponent did in the last step, as far as it could be seen. */
        public final Choice seen = new Choice();
        /** What he knows about the mob, null for everything. */
        public Traits knowledge;
        /** Free for the one who sets up the fights. */
        public int tag;
        public float score;
        public final Situation mine = new Situation();
        public final Situation theirs = new Situation();

        Slot(long seed) {
            this.fight = new Fight(seed);
        }
    }

    /** Sets up the next fight. */
    public interface Partner {
        void prepare(Slot slot, Random random);
    }

    /** Is told about every finished fight. */
    public interface Judge {
        void finished(Slot slot);
    }

    public final Slot[] slots;
    public final float[] view;
    public final int[] moves;
    public final int[] jumps;
    public final int[] hands;
    private final Partner partner;
    private final Random random;
    private Judge judge = slot -> { };

    // Opponents that are moved by a network
    public final float[] rivalView;
    public final int[] rivals;
    public int rivalCount;

    public Dojo(int size, long seed, Partner partner) {
        this.random = new Random(seed);
        this.partner = partner;
        this.slots = new Slot[size];
        this.view = new float[size * Senses.SIZE];
        this.rivalView = new float[size * Senses.SIZE];
        this.rivals = new int[size];
        this.moves = new int[size];
        this.jumps = new int[size];
        this.hands = new int[size];
        for (int i = 0; i < size; i++) {
            this.slots[i] = new Slot(this.random.nextLong());
            this.partner.prepare(this.slots[i], this.random);
        }
    }

    public Dojo judge(Judge judge) {
        this.judge = judge;
        return this;
    }

    /** What he sees in every fight. */
    public void observe() {
        for (int i = 0; i < this.slots.length; i++) {
            Slot slot = this.slots[i];
            slot.fight.situation(slot.mine, slot.knowledge);
            Senses.write(slot.mine, this.view, i * Senses.SIZE);
            this.moves[i] = slot.mine.moves;
            this.jumps[i] = slot.mine.jumps;
            this.hands[i] = slot.mine.hands;
        }
    }

    /** What the opponents see. Scripted ones decide at once, the others wait in {@link #rivalView} for their network. */
    public void observeRivals() {
        this.rivalCount = 0;
        for (int i = 0; i < this.slots.length; i++) {
            Slot slot = this.slots[i];
            if (!slot.fight.duel) {
                continue;
            }
            slot.fight.rivalSituation(slot.theirs);
            if (slot.network && slot.copied) {
                asSeen(slot.theirs, slot.seen);
            }
            if (slot.network) {
                Senses.write(slot.theirs, this.rivalView, this.rivalCount * Senses.SIZE);
                this.rivals[this.rivalCount++] = i;
            } else {
                slot.human.decide(slot.theirs, slot.fight.rival.choice);
            }
        }
    }

    /** Turns the view of an opponent into what somebody else can know about it. Real players are recorded like this. */
    public static void asSeen(Situation theirs, Choice seen) {
        theirs.lastMove = seen.move;
        theirs.lastJump = seen.jump;
        theirs.lastHand = seen.hand;
        theirs.turnSpeed = SEEN_TURN_SPEED;
        theirs.jitter = SEEN_JITTER;
        theirs.courage = 1.0F;
    }

    /** One decision step in every fight. Finished fights are replaced by new ones. */
    public void advance(float[] rewards, boolean[] over, int at) {
        for (int i = 0; i < this.slots.length; i++) {
            Slot slot = this.slots[i];
            float reward = slot.fight.advance();
            if (slot.fight.duel) {
                slot.fight.rivalActions.read(slot.fight.rival.state, slot.fight.me.state, slot.seen);
            }
            slot.score += reward;
            rewards[at + i] = reward;
            over[at + i] = slot.fight.over;
            if (slot.fight.over) {
                this.judge.finished(slot);
                slot.score = 0.0F;
                slot.seen.set(Move.STAND, 0, Hand.NOTHING);
                this.partner.prepare(slot, this.random);
            }
        }
    }
}
