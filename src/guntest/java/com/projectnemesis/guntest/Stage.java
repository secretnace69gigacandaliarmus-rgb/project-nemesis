package com.projectnemesis.guntest;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Loadout;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Squads;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/** Plays one scene after the other on a real server, writes the results into a file and stops the server. */
abstract class Stage {
    static final Logger LOGGER = LogManager.getLogger("GunTest");

    /** One situation. It is over as soon as {@link #look} has a result, or after the time limit. */
    abstract static class Scene {
        final String name;
        final int limit;
        int clock;

        Scene(String name, int seconds) {
            this.name = name;
            this.limit = seconds * 20;
        }

        abstract void begin();

        /** @return the result, or null while it goes on */
        abstract String look();
    }

    private final String file;
    final List<Supplier<Scene>> scenes = new ArrayList<>();
    private final List<String> results = new ArrayList<>();
    Scene scene;
    private int next;
    private int pause = 100;
    MinecraftServer server;
    ServerLevel level;
    Rivals rivals;
    Squads squads;

    Stage(String file) {
        this.file = file;
        MinecraftForge.EVENT_BUS.addListener(this::onTick);
    }

    /** Fills the list of scenes. */
    abstract void script();

    /** Every tick while a scene is running. */
    abstract void watch();

    abstract String everybody();

    void result(boolean ok, String text) {
        this.results.add((ok ? "OK      " : "FAILED  ") + text);
        LOGGER.info(this.results.get(this.results.size() - 1));
    }

    static void note(String text, Object... args) {
        LOGGER.info("[Measured] " + String.format(Locale.ROOT, text, args));
    }

    private void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || this.next < 0) {
            return;
        }
        this.server = event.getServer();
        this.level = this.server.overworld();
        this.rivals = Rivals.get(this.server);
        this.squads = this.rivals.squads();
        if (this.pause-- > 0) {
            return;
        }
        if (this.scenes.isEmpty()) {
            this.script();
        }
        try {
            this.play();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("Scene {}", this.scene == null ? "?" : this.scene.name, e);
            this.result(false, (this.scene == null ? "?" : this.scene.name) + ": " + e);
            this.scene = null;
        }
    }

    private void play() {
        if (this.scene == null) {
            this.clear();
            if (this.next == this.scenes.size()) {
                this.next = -1;
                this.finish();
                return;
            }
            this.scene = this.scenes.get(this.next++).get();
            LOGGER.info("Scene {}", this.scene.name);
            this.scene.begin();
            return;
        }
        this.watch();
        String result = this.scene.look();
        if (result != null || ++this.scene.clock > this.scene.limit) {
            if (result == null) {
                this.result(false, this.scene.name + ": nothing after " + this.scene.limit / 20 + " seconds, " + this.everybody());
            }
            this.scene = null;
            this.pause = 20;
        }
    }

    void clear() {
        List.copyOf(this.rivals.all()).forEach(this.rivals::forget);
        List.copyOf(this.squads.all()).forEach(this.squads::remove);
        this.squads.command(Group.ALL, Order.of(Duty.REST));
        this.squads.wake(Group.ALL, true);
        this.squads.equip(Group.ALL, Loadout.OWN, null);
        List<Entity> old = new ArrayList<>();
        this.level.getAllEntities().forEach(entity -> {
            if (!(entity instanceof Player)) {
                old.add(entity);
            }
        });
        old.forEach(Entity::discard);
    }

    private void finish() {
        try {
            Files.write(Path.of(this.file), this.results);
        } catch (IOException e) {
            LOGGER.error("Could not write the results", e);
        }
        this.server.halt(false);
    }

    // ------------------------------------------------------------------ What scenes need

    Vec3 ground(double x, double z) {
        BlockPos column = BlockPos.containing(x, 0.0, z);
        this.level.getChunkAt(column);
        return new Vec3(x, this.level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, column).getY(), z);
    }

    NemesisPlayer summon(double x, double z) {
        return this.rivals.summon(this.level, this.ground(x, z), null);
    }

    <T extends Mob> T spawn(EntityType<T> type, double x, double z) {
        T mob = type.create(this.level);
        Vec3 place = this.ground(x, z);
        mob.moveTo(place.x, place.y, place.z, 0.0F, 0.0F);
        mob.setPersistenceRequired();
        this.level.addFreshEntity(mob);
        return mob;
    }
}
