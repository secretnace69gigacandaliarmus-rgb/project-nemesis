package com.projectnemesis.brain;

import com.projectnemesis.brain.dream.Policy;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.net.Cortex;
import com.projectnemesis.brain.net.Region;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;

/**
 * What he can do before he meets anyone. It was trained in many thousands of imagined fights before the mod was
 * released, and it is part of the mod file. Everything he learns later is built on top of it and saved with the world.
 */
public final class Instinct {
    public static final String RESOURCE = "/data/projectnemesis/brain/instinct.bin";
    private static final int MAGIC = 0x4E454D42;
    private static final int VERSION = 2;

    private static volatile Instinct loaded;

    /** Understands situations. Shared by all regions and never changed in the game. */
    public final Cortex cortex;
    /** Fights with players, sword against sword or with bows. */
    public final Region player;
    /** Fights with players in which somebody has a gun. */
    public final Region gun;
    /** Fights with mobs and bosses, with any weapon. */
    public final Region mob;
    /** What an average human does, the starting point for copies of real players. */
    public final Region human;

    public Instinct(Cortex cortex, Region player, Region gun, Region mob, Region human) {
        this.cortex = cortex;
        this.player = player;
        this.gun = gun;
        this.mob = mob;
        this.human = human;
    }

    public static Instinct get() {
        Instinct instinct = loaded;
        if (instinct == null) {
            synchronized (Instinct.class) {
                instinct = loaded;
                if (instinct == null) {
                    try (InputStream in = Instinct.class.getResourceAsStream(RESOURCE)) {
                        if (in == null) {
                            throw new IOException(RESOURCE + " is missing from the mod file");
                        }
                        instinct = read(in);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    loaded = instinct;
                }
            }
        }
        return instinct;
    }

    /** All numbers of the network together. */
    public int size() {
        return this.cortex.size() + this.player.size() + this.gun.size() + this.mob.size() + this.human.size();
    }

    public static Region emptyRegion() {
        return new Region(Cortex.WIDTH, Policy.SIZE);
    }

    public void write(OutputStream stream) throws IOException {
        CheckedOutputStream checked = new CheckedOutputStream(stream, new CRC32());
        DataOutputStream out = new DataOutputStream(checked);
        out.writeInt(MAGIC);
        out.writeInt(VERSION);
        out.writeInt(Senses.SIZE);
        out.writeInt(Policy.SIZE);
        this.cortex.write(out);
        this.player.write(out);
        this.gun.write(out);
        this.mob.write(out);
        this.human.write(out);
        long sum = checked.getChecksum().getValue();
        out.writeLong(sum);
        out.flush();
    }

    public static Instinct read(InputStream stream) throws IOException {
        CheckedInputStream checked = new CheckedInputStream(new BufferedInputStream(stream, 1 << 16), new CRC32());
        DataInputStream in = new DataInputStream(checked);
        if (in.readInt() != MAGIC || in.readInt() != VERSION) {
            throw new IOException("This is not a brain file of this version");
        }
        if (in.readInt() != Senses.SIZE || in.readInt() != Policy.SIZE) {
            throw new IOException("The brain file has other senses or actions than this version of the mod");
        }
        Instinct instinct = new Instinct(new Cortex(Senses.SIZE), emptyRegion(), emptyRegion(), emptyRegion(), emptyRegion());
        instinct.cortex.read(in);
        instinct.player.read(in);
        instinct.gun.read(in);
        instinct.mob.read(in);
        instinct.human.read(in);
        long sum = checked.getChecksum().getValue();
        if (in.readLong() != sum) {
            throw new IOException("The brain file is damaged");
        }
        return instinct;
    }
}
