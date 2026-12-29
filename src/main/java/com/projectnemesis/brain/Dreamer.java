package com.projectnemesis.brain;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.brain.dream.Dream;
import com.projectnemesis.brain.dream.Mirror;
import com.projectnemesis.brain.dream.RealOpponent;
import com.projectnemesis.brain.dream.Reality;
import com.projectnemesis.brain.dream.Records;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.brain.fight.Traits;
import com.projectnemesis.brain.memory.Danger;
import com.projectnemesis.brain.net.Region;
import com.projectnemesis.config.NemesisConfig;
import net.minecraft.server.MinecraftServer;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Where the learning takes place: one background thread with the lowest priority, however many Nemesis there are. It only
 * gets copies and never touches the world. Results go back to the server thread.
 */
public final class Dreamer {
    private static final int SLICE = 1536 * 2;
    /** After so much work he takes a short break. */
    private static final long WORK_NANOS = 60_000_000L;

    /** Orders and results are handled on the server thread only. */
    private final MinecraftServer server;
    private final ExecutorService thread;
    private final Set<String> waiting = new HashSet<>();
    private volatile boolean stopped;
    private volatile Progress progress = Progress.NONE;
    /** Only for the thread that thinks. */
    private long workingSince;
    @Nullable
    private Reality comparing;
    private String about = "";

    /**
     * What the thread is busy with, for the brain page and the commands.
     *
     * @param before chance to win at the beginning, negative while he still compares his imagination with the real fights
     */
    public record Progress(String about, int fights, float before, float now) {
        public static final Progress NONE = new Progress("", 0, -1.0F, -1.0F);
    }

    /**
     * One opponent to think about.
     *
     * @param name    for messages
     * @param start   what he can do so far
     * @param moments of the player, null for mobs. The copy is improved with them first.
     * @param danger  damage he took for the damage he dealt in the latest real fights, {@link Danger#UNKNOWN} before the first one
     * @param met     number of these fights
     * @param toughness how much stronger than its numbers this mob was so far
     * @param calm    how strictly he follows his best ideas in real fights
     */
    public record Order(UUID nemesis, String key, String name, Region start, float turnSpeed, float jitter, int delay, float courage, Kit mine,
                        @Nullable Records moments, @Nullable Region mirror, @Nullable Kit theirs, @Nullable Style style,
                        @Nullable Traits traits, int group, float danger, int met, float toughness, float calm, int decisions) {
    }

    /** @param understanding share of what the player did that he would have guessed, null for mobs */
    public record Result(Region region, int fights, float before, float after, @Nullable Region mirror, @Nullable Float understanding, float toughness) {
        /** Otherwise he forgets this dream and stays as he was. */
        public boolean helped() {
            return this.after >= this.before - 0.04F;
        }

        /** His chance to win from now on. */
        public float chance() {
            return this.helped() ? this.after : this.before;
        }
    }

    public Dreamer(MinecraftServer server) {
        this.server = server;
        this.thread = Executors.newSingleThreadExecutor(task -> {
            Thread worker = new Thread(task, "Nemesis dreams");
            worker.setDaemon(true);
            worker.setPriority(Thread.MIN_PRIORITY);
            return worker;
        });
    }

    public Progress progress() {
        return this.progress;
    }

    public boolean busyWith(UUID nemesis) {
        return this.waiting.stream().anyMatch(id -> id.startsWith(nemesis.toString()));
    }

    /** @return false if he is already thinking about this opponent */
    public boolean dream(Order order, Consumer<Result> whenDone) {
        String id = order.nemesis + "/" + order.key;
        if (this.stopped || !this.waiting.add(id)) {
            return false;
        }
        this.thread.execute(() -> {
            Result result = null;
            try {
                if (!this.stopped) {
                    result = this.carryOut(order);
                }
            } catch (RuntimeException | OutOfMemoryError e) {
                ProjectNemesis.LOGGER.error("A dream about {} ended badly", order.name, e);
            }
            this.comparing = null;
            this.progress = Progress.NONE;
            Result finished = result;
            if (!this.stopped) {
                this.server.execute(() -> {
                    this.waiting.remove(id);
                    if (finished != null) {
                        whenDone.accept(finished);
                    }
                });
            }
        });
        return true;
    }

    @Nullable
    private Result carryOut(Order order) {
        this.workingSince = System.nanoTime();
        this.about = order.name;
        this.progress = new Progress(order.name, 0, -1.0F, -1.0F);
        Instinct instinct = Instinct.get();
        Random random = new Random();
        Region mirror = order.mirror;
        Float understanding = null;
        if (order.moments != null && order.moments.size() >= 80 && mirror != null) {
            Mirror copy = Mirror.learn(instinct.cortex, mirror, order.moments, random, this::awake);
            mirror = copy.region;
            understanding = copy.guessed;
        }
        RealOpponent opponent = order.traits != null
                ? RealOpponent.mob(order.mine, order.turnSpeed, order.jitter, order.delay, order.courage, order.traits, order.group, random.nextLong())
                : RealOpponent.player(order.mine, order.turnSpeed, order.jitter, order.delay, order.courage, order.theirs, order.style, mirror != null, random.nextLong());
        opponent.toughness(order.toughness);
        Reality reality = new Reality(instinct.cortex, order.start, mirror, instinct.player, opponent, order.calm, random, this::awake);
        if (order.danger != Danger.UNKNOWN) {
            this.comparing = reality;
            reality.match(order.danger, order.met);
            this.comparing = null;
        }
        Dream dream = new Dream(instinct.cortex, order.start, reality.copy(), instinct.player, opponent, random.nextLong());
        while (dream.decisions() < order.decisions && !this.awake()) {
            dream.run(dream.decisions() + SLICE, this::awake);
            this.progress = new Progress(order.name, reality.fights() + dream.fights(), dream.fights() < 60 ? -1.0F : dream.before(), dream.now());
        }
        if (this.stopped || dream.fights() < 20) {
            return null;
        }
        return new Result(dream.learned(), reality.fights() + dream.fights(), dream.before(), dream.now(), mirror, understanding, opponent.toughness());
    }

    /** Leaves room for the game: a fixed share, and more when the server is struggling. */
    private void rest(long worked) {
        double share = NemesisConfig.DREAM_CPU_SHARE.get();
        if (this.server.getAverageTickTime() > 40.0F) {
            share *= 0.3;
        }
        long pause = (long) (worked / 1.0E6 * (1.0 / Math.max(0.05, share) - 1.0));
        if (pause > 0) {
            try {
                Thread.sleep(Math.min(20_000L, pause));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** He asks this again and again while he thinks. Now and then it lets him pause, so the game has room to breathe. */
    private boolean awake() {
        long worked = System.nanoTime() - this.workingSince;
        if (worked > WORK_NANOS && !this.stopped) {
            if (this.comparing != null) {
                this.progress = new Progress(this.about, this.comparing.fights(), -1.0F, -1.0F);
            }
            this.rest(worked);
            this.workingSince = System.nanoTime();
        }
        return this.stopped;
    }

    public void stop() {
        this.stopped = true;
        this.thread.shutdownNow();
        this.waiting.clear();
    }
}
