package com.projectnemesis.brain.dream;

import com.projectnemesis.brain.fight.Body;
import com.projectnemesis.brain.fight.Choice;
import com.projectnemesis.brain.fight.Fight;
import com.projectnemesis.brain.fight.Hand;
import com.projectnemesis.brain.fight.Human;
import com.projectnemesis.brain.fight.Move;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.fight.Situation;
import com.projectnemesis.brain.fight.Traits;

import java.util.Random;

/**
 * Many imagined fights side by side, so the network can think about all of them at once. In every fight one or more
 * fighters learn, each of them has a row of his own in the arrays.
 */
public final class Dojo {
    /** Nobody can see how steady the hand of a player is, so everybody counts as average. */
    private static final float SEEN_TURN_SPEED = 32.0F;
    private static final float SEEN_JITTER = 2.5F;

    /** One of the fights and who takes part in it. */
    public static final class Slot {
        public final Fight fight;
        /** Those who follow a script, at the same place as their body in the fight. */
        public final Human[] humans = new Human[Fight.MAX_BODIES];
        /** The opponent in a duel. */
        public final Human human;
        /** The opponent in a duel is moved by a network, for example the copy of a real player, instead of a script. */
        public boolean network;
        /**
         * The opponent is a copy made from what could be seen from the outside. It gets to see its own last actions the same
         * way, otherwise it would find itself in situations it has never learned about.
         */
        public boolean copied;
        /** The opponent is weaker than the real one. */
        public boolean easy;
        /** What the opponent did in the last step, as far as it could be seen. */
        public final Choice seen = new Choice();
        /** What he knows about the mob, null for everything. */
        public Traits knowledge;
        /** Free for the one who sets up the fights. */
        public int tag;
        /** What each fighter who learns knows at the moment, himself first. */
        public final Situation[] views;
        public final Situation mine;
        public final Situation theirs = new Situation();
        /** The bodies of those who learn. Without teams only his own. */
        private final int[] learning;
        private int learners = 1;

        Slot(long seed, int learners) {
            this.fight = new Fight(seed);
            for (int i = 0; i < this.humans.length; i++) {
                this.humans[i] = new Human();
            }
            this.human = this.humans[1];
            this.views = new Situation[learners];
            for (int i = 0; i < learners; i++) {
                this.views[i] = new Situation();
            }
            this.mine = this.views[0];
            this.learning = new int[learners];
        }

        /** Only he learns in the next fight. */
        public void alone() {
            this.learners = 1;
            this.learning[0] = 0;
        }

        /** One more who learns, as long as there is room for him. */
        public boolean learns(Body body) {
            if (this.learners == this.learning.length) {
                return false;
            }
            this.learning[this.learners++] = body.index;
            return true;
        }

        private boolean isLearning(int body) {
            for (int i = 0; i < this.learners; i++) {
                if (this.learning[i] == body) {
                    return true;
                }
            }
            return false;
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
    /** Fighters who can learn in one fight, and all of them together. */
    public final int perFight;
    public final int rows;
    /** Rows that belong to somebody who is alive. */
    public final boolean[] active;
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
        this(size, 1, seed, partner);
    }

    public Dojo(int size, int perFight, long seed, Partner partner) {
        this.random = new Random(seed);
        this.partner = partner;
        this.perFight = perFight;
        this.rows = size * perFight;
        this.slots = new Slot[size];
        this.active = new boolean[this.rows];
        this.view = new float[this.rows * Senses.SIZE];
        this.moves = new int[this.rows];
        this.jumps = new int[this.rows];
        this.hands = new int[this.rows];
        this.rivalView = new float[size * Senses.SIZE];
        this.rivals = new int[size];
        for (int i = 0; i < size; i++) {
            this.slots[i] = new Slot(this.random.nextLong(), perFight);
            this.next(this.slots[i]);
        }
    }

    private void next(Slot slot) {
        slot.alone();
        slot.seen.set(Move.STAND, 0, Hand.NOTHING);
        this.partner.prepare(slot, this.random);
    }

    public Dojo judge(Judge judge) {
        this.judge = judge;
        return this;
    }

    /** Whom a row belongs to, null if nobody uses it in the current fight. */
    public Body body(int row) {
        Slot slot = this.slots[row / this.perFight];
        int which = row % this.perFight;
        return which < slot.learners ? slot.fight.bodies[slot.learning[which]] : null;
    }

    /** What each of those who learn sees. */
    public void observe() {
        for (int row = 0; row < this.rows; row++) {
            Body body = this.body(row);
            this.active[row] = body != null && !body.dead();
            if (!this.active[row]) {
                java.util.Arrays.fill(this.view, row * Senses.SIZE, (row + 1) * Senses.SIZE, 0.0F);
                this.moves[row] = this.jumps[row] = this.hands[row] = 1;
                continue;
            }
            Slot slot = this.slots[row / this.perFight];
            Situation situation = slot.views[row % this.perFight];
            slot.fight.situation(body, situation, slot.knowledge);
            Senses.write(situation, this.view, row * Senses.SIZE);
            this.moves[row] = situation.moves;
            this.jumps[row] = situation.jumps;
            this.hands[row] = situation.hands;
        }
    }

    /**
     * What those who do not learn see. Scripted ones decide at once, the opponents in duels can wait in
     * {@link #rivalView} for their network.
     */
    public void observeRivals() {
        this.rivalCount = 0;
        for (int i = 0; i < this.slots.length; i++) {
            Slot slot = this.slots[i];
            Fight fight = slot.fight;
            for (int j = 1; j < fight.bodyCount; j++) {
                Body body = fight.bodies[j];
                if (body.dead() || slot.isLearning(j)) {
                    continue;
                }
                fight.situation(body, slot.theirs, null);
                if (fight.duel && slot.network) {
                    if (slot.copied) {
                        asSeen(slot.theirs, slot.seen);
                    }
                    Senses.write(slot.theirs, this.rivalView, this.rivalCount * Senses.SIZE);
                    this.rivals[this.rivalCount++] = i;
                } else {
                    slot.humans[j].decide(slot.theirs, body.choice);
                }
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
            slot.fight.advance();
            if (slot.fight.duel) {
                slot.fight.rivalActions.read(slot.fight.rival.state, slot.fight.me.state, slot.seen);
            }
            for (int row = i * this.perFight; row < (i + 1) * this.perFight; row++) {
                rewards[at + row] = this.active[row] ? this.body(row).reward : 0.0F;
                over[at + row] = !this.active[row] || slot.fight.over || this.body(row).dead();
            }
        }
        for (Slot slot : this.slots) {
            if (slot.fight.over) {
                this.judge.finished(slot);
                this.next(slot);
            }
        }
    }
}
