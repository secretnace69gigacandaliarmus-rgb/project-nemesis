package com.projectnemesis.brain.dream;

import com.projectnemesis.brain.fight.Choice;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.fight.Situation;
import com.projectnemesis.brain.net.Half;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/**
 * What a player did in which situation, seen through the eyes of that player. When the space is used up, the oldest
 * moments are forgotten, so the picture stays up to date when somebody changes his style.
 */
public final class Records {
    private static final int S = Senses.SIZE;
    private static final int ACT = 4;

    public final int capacity;
    private final short[] views;
    /** Options as bits: moves, jumps and hands, then the choice. */
    private final int[] acts;
    private int size;
    private int next;
    /** Everything ever seen, also what is forgotten by now. */
    private long total;

    public Records(int capacity) {
        this.capacity = capacity;
        this.views = new short[capacity * S];
        this.acts = new int[capacity * ACT];
    }

    public int size() {
        return this.size;
    }

    public long total() {
        return this.total;
    }

    public void add(Situation situation, Choice choice, float[] scratch) {
        Senses.write(situation, scratch, 0);
        this.add(scratch, 0, situation.moves, situation.jumps, situation.hands, choice.move, choice.jump, choice.hand);
    }

    public void add(float[] view, int at, int moves, int jumps, int hands, int move, int jump, int hand) {
        int row = this.next;
        for (int i = 0; i < S; i++) {
            this.views[row * S + i] = Half.fromFloat(view[at + i]);
        }
        this.acts[row * ACT] = moves | jumps << 16;
        this.acts[row * ACT + 1] = hands;
        this.acts[row * ACT + 2] = move | jump << 8 | hand << 16;
        this.next = (row + 1) % this.capacity;
        this.size = Math.min(this.capacity, this.size + 1);
        this.total++;
    }

    public void view(int row, float[] out, int at) {
        for (int i = 0; i < S; i++) {
            out[at + i] = Half.toFloat(this.views[row * S + i]);
        }
    }

    public int moves(int row) {
        return this.acts[row * ACT] & 0xFFFF;
    }

    public int jumps(int row) {
        return this.acts[row * ACT] >>> 16;
    }

    public int hands(int row) {
        return this.acts[row * ACT + 1];
    }

    public int move(int row) {
        return this.acts[row * ACT + 2] & 0xFF;
    }

    public int jump(int row) {
        return this.acts[row * ACT + 2] >>> 8 & 0xFF;
    }

    public int hand(int row) {
        return this.acts[row * ACT + 2] >>> 16 & 0xFF;
    }

    /** A copy that another thread can read while this one keeps growing. */
    public Records copy() {
        Records copy = new Records(this.capacity);
        System.arraycopy(this.views, 0, copy.views, 0, this.size * S);
        System.arraycopy(this.acts, 0, copy.acts, 0, this.size * ACT);
        copy.size = this.size;
        copy.next = this.next;
        copy.total = this.total;
        return copy;
    }

    public void write(DataOutput out) throws IOException {
        out.writeInt(S);
        out.writeInt(this.size);
        out.writeLong(this.total);
        int first = this.size < this.capacity ? 0 : this.next;
        byte[] bytes = new byte[S * 2 + 12];
        for (int i = 0; i < this.size; i++) {
            int row = (first + i) % this.capacity;
            int at = 0;
            for (int j = 0; j < S; j++) {
                short value = this.views[row * S + j];
                bytes[at++] = (byte) (value >> 8);
                bytes[at++] = (byte) value;
            }
            for (int j = 0; j < 3; j++) {
                int value = this.acts[row * ACT + j];
                bytes[at++] = (byte) (value >> 24);
                bytes[at++] = (byte) (value >> 16);
                bytes[at++] = (byte) (value >> 8);
                bytes[at++] = (byte) value;
            }
            out.write(bytes);
        }
    }

    /** Reads saved moments, also those of version 1.0. If there are more than fit, the newest ones stay. */
    public static Records read(DataInput in, int capacity) throws IOException {
        int width = in.readInt();
        int size = in.readInt();
        long total = in.readLong();
        boolean old = width == Senses.OLD_SIZE;
        if (width != S && !old || size < 0 || size > 1_000_000) {
            throw new IOException("unexpected layout: " + width + " x " + size);
        }
        Records records = new Records(capacity);
        byte[] bytes = new byte[width * 2 + 12];
        for (int i = 0; i < size; i++) {
            in.readFully(bytes);
            int row = records.next;
            for (int j = 0; j < S; j++) {
                int from = old ? Senses.before(j) : j;
                records.views[row * S + j] = from < 0 ? 0 : (short) (bytes[from * 2] << 8 | bytes[from * 2 + 1] & 0xFF);
            }
            int at = width * 2;
            for (int j = 0; j < 3; j++) {
                records.acts[row * ACT + j] = (bytes[at] & 0xFF) << 24 | (bytes[at + 1] & 0xFF) << 16 | (bytes[at + 2] & 0xFF) << 8 | bytes[at + 3] & 0xFF;
                at += 4;
            }
            records.next = (row + 1) % capacity;
            records.size = Math.min(capacity, records.size + 1);
        }
        records.total = total;
        return records;
    }
}
