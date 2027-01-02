package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Looks at what the server is doing about a thousand times per second and counts. So it shows where the time goes. */
final class Sampler {
    private static final String OURS = "com.projectnemesis.";
    private static final int LINES = 45;

    private final Thread watched;
    private final Thread watcher;
    private final Map<String, Integer> inside = new HashMap<>();
    private final Map<String, Integer> itself = new HashMap<>();
    private volatile boolean running = true;
    private int samples;

    private Sampler(Thread watched) {
        this.watched = watched;
        this.watcher = new Thread(this::run, "Sampler");
        this.watcher.setDaemon(true);
    }

    /** Watches the thread that calls this. */
    static Sampler start() {
        Sampler sampler = new Sampler(Thread.currentThread());
        sampler.watcher.start();
        return sampler;
    }

    private void run() {
        while (this.running) {
            StackTraceElement[] stack = this.watched.getStackTrace();
            this.count(stack);
            try {
                Thread.sleep(1L);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static String name(StackTraceElement frame) {
        String type = frame.getClassName();
        return type.substring(type.lastIndexOf('.') + 1) + "." + frame.getMethodName();
    }

    private void count(StackTraceElement[] stack) {
        if (stack.length == 0) {
            return;
        }
        this.samples++;
        Set<String> seen = new HashSet<>();
        boolean found = false;
        for (StackTraceElement frame : stack) {
            boolean ours = frame.getClassName().startsWith(OURS) && !frame.getClassName().contains("gametest");
            if (ours && !found) {
                found = true;
                this.itself.merge(name(frame) + " <- " + name(stack[0]), 1, Integer::sum);
            }
            if ((ours || frame.getClassName().startsWith("net.minecraft")) && seen.add(name(frame))) {
                this.inside.merge((ours ? "* " : "  ") + name(frame), 1, Integer::sum);
            }
        }
    }

    void stop(String title, int ticks, double millis) {
        this.running = false;
        try {
            this.watcher.join(1000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        ProjectNemesis.LOGGER.info(String.format(Locale.ROOT, "[Profile] %s: %.2f ms per tick, %d samples in %d ticks", title, millis / Math.max(1, ticks), this.samples, ticks));
        this.print("inside", this.inside, millis / Math.max(1, ticks));
        this.print("itself", this.itself, millis / Math.max(1, ticks));
    }

    private void print(String kind, Map<String, Integer> counts, double perTick) {
        counts.entrySet().stream().sorted(Comparator.comparingInt((Map.Entry<String, Integer> entry) -> -entry.getValue())).limit(LINES).forEach(entry ->
                ProjectNemesis.LOGGER.info(String.format(Locale.ROOT, "[Profile]   %s %5.1f %% %6.3f ms  %s", kind, entry.getValue() * 100.0 / this.samples,
                        entry.getValue() * perTick / this.samples, entry.getKey())));
    }
}
