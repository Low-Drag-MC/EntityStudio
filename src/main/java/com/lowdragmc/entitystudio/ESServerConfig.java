package com.lowdragmc.entitystudio;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server settings — how much of the machine the world's own work may use.
 *
 * <p>A {@code SERVER} config, so it lives in the world's {@code serverconfig/} and a dedicated server's
 * admin owns it.
 */
public final class ESServerConfig {

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.IntValue NAVIGATION_THREADS;
    private static final ModConfigSpec.BooleanValue NAVIGATION_EVERYWHERE;
    private static final ModConfigSpec.IntValue NAVIGATION_BUDGET_MICROS;
    private static final ModConfigSpec.BooleanValue NAVIGATION_REGION_GRAPH;

    private static final int DEFAULT_BUDGET_MICROS = 2000;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment("Navigation (doc 50)").push("navigation");
        NAVIGATION_THREADS = builder
                .comment("Worker threads for building navigation data and finding paths.",
                        "-1 picks for this machine: on a dedicated server cores minus two, at most six; in"
                                + " singleplayer, which shares the machine with the game drawing it, half of that,"
                                + " at most three; none with two cores or fewer, in which case the work runs on the"
                                + " server thread within the budget below.",
                        "0 always runs it on the server thread.")
                .defineInRange("workerThreads", -1, -1, 64);
        NAVIGATION_EVERYWHERE = builder
                .comment("Build navigation data for every loaded chunk, not only around navigation invokers.",
                        "Paths are then ready anywhere at once, at the cost of building where nobody needs one.")
                .define("buildEverywhere", false);
        NAVIGATION_BUDGET_MICROS = builder
                .comment("Server-thread time per tick, in microseconds, for copying sections to build and,"
                        + " without worker threads, for building them.")
                .defineInRange("serverThreadBudgetMicros", DEFAULT_BUDGET_MICROS, 100, 50_000);
        NAVIGATION_REGION_GRAPH = builder
                .comment("Ask the region graph before searching cell by cell: a goal it shows out of reach is answered"
                                + " at once instead of after the whole node budget.",
                        "Off, every search goes cell by cell — what to try if a reachable goal is ever said to be"
                                + " unreachable.")
                .define("useRegionGraph", true);
        builder.pop();
        SPEC = builder.build();
    }

    private ESServerConfig() {
    }

    /** The configured worker count; −1 is "pick for this machine". */
    public static int navigationThreads() {
        try {
            return NAVIGATION_THREADS.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            // not loaded yet (a test, a client): pick
            return -1;
        }
    }

    public static boolean navigationEverywhere() {
        try {
            return NAVIGATION_EVERYWHERE.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return false;
        }
    }

    /** Whether searches ask the region graph first (doc 50 §5.12). */
    public static boolean navigationRegionGraph() {
        try {
            return NAVIGATION_REGION_GRAPH.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return true;
        }
    }

    public static long navigationBudgetNanos() {
        int micros = DEFAULT_BUDGET_MICROS;
        try {
            micros = NAVIGATION_BUDGET_MICROS.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            // the default is the same number the file would have said
        }
        return micros * 1_000L;
    }
}
