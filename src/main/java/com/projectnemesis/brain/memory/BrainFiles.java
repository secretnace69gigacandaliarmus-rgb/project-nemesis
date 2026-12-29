package com.projectnemesis.brain.memory;

import com.projectnemesis.ProjectNemesis;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

import javax.annotation.Nullable;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * The folder of one Nemesis inside the world folder. Every file is written next to the old one first and replaces it only
 * when it is complete, so a crash in the middle leaves the old one intact. Every file ends with a checksum, and a damaged
 * file is put aside instead of stopping the game.
 */
public final class BrainFiles {
    private static final int MAGIC = 0x4E454D46;

    private final Path folder;
    /** Work in the background, in the order in which it was given. Otherwise an old state could overwrite a new one. */
    private CompletableFuture<Void> queue = CompletableFuture.completedFuture(null);
    private volatile boolean erased;

    public BrainFiles(Path folder) {
        this.folder = folder;
    }

    /** Writes the content of a file. */
    public interface Writer {
        void write(DataOutputStream out) throws IOException;
    }

    /** Reads the content of a file. */
    public interface Reader<T> {
        T read(DataInputStream in) throws IOException;
    }

    public void inBackground(Runnable work) {
        this.queue = this.queue.thenRunAsync(work, Util.ioPool());
    }

    /** Whether everything given to {@link #inBackground} is done. */
    public boolean idle() {
        return this.queue.isDone();
    }

    /** Waits until everything given to {@link #inBackground} is done. */
    public void finish() {
        this.queue.join();
    }

    /** Deletes the whole folder. Afterwards nothing is written anymore. */
    public void erase() {
        this.erased = true;
        this.inBackground(this::deleteEverything);
    }

    private synchronized void deleteEverything() {
        deleteFolder(this.folder);
    }

    private static void deleteFolder(Path folder) {
        if (!Files.isDirectory(folder)) {
            return;
        }
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(file);
            }
        } catch (IOException e) {
            ProjectNemesis.LOGGER.warn("Could not delete {}: {}", folder, e.toString());
        }
    }

    public synchronized void write(String name, Writer content) {
        if (this.erased) {
            return;
        }
        Path file = this.folder.resolve(name);
        Path temporary = this.folder.resolve(name + ".new");
        try {
            Files.createDirectories(file.getParent());
            CRC32 sum = new CRC32();
            Deflater quick = new Deflater(Deflater.BEST_SPEED);
            try (DataOutputStream raw = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temporary)))) {
                raw.writeInt(MAGIC);
                DeflaterOutputStream packed = new DeflaterOutputStream(raw, quick, 1 << 14);
                CheckedOutputStream checked = new CheckedOutputStream(packed, sum);
                DataOutputStream out = new DataOutputStream(new BufferedOutputStream(checked, 1 << 14));
                content.write(out);
                out.flush();
                DataOutputStream end = new DataOutputStream(packed);
                end.writeLong(sum.getValue());
                packed.finish();
            } finally {
                quick.end();
            }
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            ProjectNemesis.LOGGER.error("Could not save {}", file, e);
        }
    }

    /** @return null if the file does not exist or is damaged */
    @Nullable
    public synchronized <T> T read(String name, Reader<T> content) {
        Path file = this.folder.resolve(name);
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try (DataInputStream raw = new DataInputStream(new BufferedInputStream(Files.newInputStream(file), 1 << 16))) {
            if (raw.readInt() != MAGIC) {
                throw new IOException("not a file of this mod");
            }
            CheckedInputStream checked = new CheckedInputStream(new InflaterInputStream(raw), new CRC32());
            // No buffer here, it would read beyond the content and spoil the checksum
            DataInputStream in = new DataInputStream(checked);
            T result = content.read(in);
            long sum = checked.getChecksum().getValue();
            if (in.readLong() != sum) {
                throw new IOException("the checksum does not match");
            }
            return result;
        } catch (IOException | RuntimeException e) {
            ProjectNemesis.LOGGER.error("Could not read {}, continuing without it: {}", file, e.toString());
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".damaged"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                ProjectNemesis.LOGGER.warn("Could not put the damaged file aside");
            }
            return null;
        }
    }

    public synchronized void delete(String name) {
        try {
            Files.deleteIfExists(this.folder.resolve(name));
        } catch (IOException e) {
            ProjectNemesis.LOGGER.warn("Could not delete {}: {}", name, e.toString());
        }
    }

    /** Deletes a folder inside of his own one, with everything in it. */
    public synchronized void deleteAll(String folder) {
        deleteFolder(this.folder.resolve(folder));
    }

    public void writeTag(String name, CompoundTag tag) {
        this.write(name, out -> NbtIo.write(tag, out));
    }

    @Nullable
    public CompoundTag readTag(String name) {
        return this.read(name, NbtIo::read);
    }
}
