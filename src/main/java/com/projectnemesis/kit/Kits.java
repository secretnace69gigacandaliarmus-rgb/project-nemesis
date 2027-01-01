package com.projectnemesis.kit;

import com.projectnemesis.ProjectNemesis;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * All starter kits. They belong to the installation and not to a world, so a kit that was made once can be used in every
 * world. Each of them is a small file in {@code config/projectnemesis/kits}.
 */
public final class Kits {
    public static final int MOST = 64;
    private static final String ENDING = ".nbt";
    @Nullable
    private static Kits instance;

    private final Path folder;
    /** By name, without looking at upper and lower case. */
    private final Map<String, GearKit> kits = new TreeMap<>();

    Kits(Path folder) {
        this.folder = folder;
    }

    public static synchronized Kits get() {
        if (instance == null) {
            instance = new Kits(FMLPaths.CONFIGDIR.get().resolve(ProjectNemesis.MOD_ID).resolve("kits"));
            instance.read();
        }
        return instance;
    }

    /** Reads the files again, for example when a server starts. Somebody may have copied new ones into the folder. */
    public synchronized void read() {
        this.kits.clear();
        if (!Files.isDirectory(this.folder)) {
            ExampleKits.all().forEach(this::put);
            return;
        }
        try (Stream<Path> files = Files.list(this.folder)) {
            files.filter(file -> file.getFileName().toString().endsWith(ENDING)).sorted().limit(MOST).forEach(file -> {
                try {
                    GearKit kit = GearKit.load(NbtIo.readCompressed(file.toFile()));
                    if (!kit.name().isEmpty()) {
                        this.kits.put(key(kit.name()), kit);
                    }
                } catch (IOException | RuntimeException e) {
                    ProjectNemesis.LOGGER.error("Skipping the damaged starter kit {}", file, e);
                }
            });
        } catch (IOException e) {
            ProjectNemesis.LOGGER.error("Could not read the starter kits in {}", this.folder, e);
        }
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public Collection<GearKit> all() {
        return Collections.unmodifiableCollection(this.kits.values());
    }

    @Nullable
    public GearKit byName(String name) {
        return this.kits.get(key(name));
    }

    /** What is in this kit, null if there is no such kit. */
    @Nullable
    public ListTag items(String name) {
        GearKit kit = this.byName(name);
        return kit == null ? null : kit.items();
    }

    /** A name that is still free: "Archer", "Archer 2" and so on. */
    public String freeName(String wanted) {
        String base = GearKit.clean(wanted);
        String name = base;
        for (int i = 2; this.byName(name) != null; i++) {
            String number = " " + i;
            name = base.substring(0, Math.min(base.length(), GearKit.MAX_NAME - number.length())) + number;
        }
        return name;
    }

    /** @return false if there are too many of them already */
    public synchronized boolean put(GearKit kit) {
        if (kit.name().isEmpty() || this.byName(kit.name()) == null && this.kits.size() >= MOST) {
            return false;
        }
        this.kits.put(key(kit.name()), kit);
        try {
            Files.createDirectories(this.folder);
            Path file = this.file(kit.name());
            Path draft = file.resolveSibling(file.getFileName() + ".tmp");
            NbtIo.writeCompressed(kit.save(), draft.toFile());
            Files.move(draft, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            ProjectNemesis.LOGGER.error("Could not save the starter kit {}", kit.name(), e);
        }
        return true;
    }

    public synchronized void remove(String name) {
        if (this.kits.remove(key(name)) != null) {
            try {
                Files.deleteIfExists(this.file(name));
            } catch (IOException e) {
                ProjectNemesis.LOGGER.error("Could not delete the starter kit {}", name, e);
            }
        }
    }

    /** Readable for humans, and still different for every name, whatever characters it consists of. */
    private Path file(String name) {
        String plain = key(name).replaceAll("[^a-z0-9]+", "_");
        String exact = HexFormat.of().toHexDigits(java.util.Arrays.hashCode(key(name).getBytes(StandardCharsets.UTF_8)));
        return this.folder.resolve(plain + "-" + exact + ENDING);
    }
}
