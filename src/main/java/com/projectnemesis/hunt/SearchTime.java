package com.projectnemesis.hunt;

import com.projectnemesis.config.NemesisConfig;
import net.minecraft.server.MinecraftServer;

/**
 * Shares the time for path searches between all of them. A single one may think as fast as he can, twenty of them have to
 * be patient, and the game stays smooth. Only the server thread uses it.
 */
final class SearchTime {
    private static final long MOST = 1_300_000L;
    private static final long LEAST = 120_000L;

    private static int tick = -1;
    private static int searching;
    private static int searchedBefore = 1;

    private SearchTime() {
    }

    /** Nanoseconds one of them may use in this tick. */
    static long slice(MinecraftServer server) {
        if (server.getTickCount() != tick) {
            tick = server.getTickCount();
            searchedBefore = Math.max(1, searching);
            searching = 0;
        }
        searching++;
        long share = (long) (NemesisConfig.SEARCH_BUDGET.get() * 1_000_000.0 / searchedBefore);
        return Math.max(LEAST, Math.min(MOST, share));
    }
}
