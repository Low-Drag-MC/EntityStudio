package com.lowdragmc.entitystudio;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server settings — how much of the machine the world's own work may use (navigation, perception, physics), and a
 * few rules that work follows (what perception hears, who counts as allied).
 *
 * <p>A {@code SERVER} config, so it lives in the world's {@code serverconfig/} and a dedicated server's
 * admin owns it.
 */
public final class ESServerConfig {

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.IntValue NAVIGATION_THREADS;
    private static final ModConfigSpec.BooleanValue NAVIGATION_EVERYWHERE;
    private static final ModConfigSpec.BooleanValue NAVIGATION_BUILD_AHEAD;
    private static final ModConfigSpec.IntValue NAVIGATION_BUDGET_MICROS;
    private static final ModConfigSpec.BooleanValue NAVIGATION_REGION_GRAPH;
    private static final ModConfigSpec.BooleanValue PERCEPTION_FORGET_STALE;
    private static final ModConfigSpec.IntValue PERCEPTION_SIGHT_TRACES;
    private static final ModConfigSpec.IntValue PERCEPTION_SIGHT_BUDGET_MICROS;
    private static final ModConfigSpec.BooleanValue PERCEPTION_HEAR_GAME_EVENTS;
    private static final ModConfigSpec.BooleanValue PERCEPTION_REPORT_DAMAGE;
    private static final ModConfigSpec.BooleanValue PERCEPTION_VANILLA_ALLIES;
    private static final ModConfigSpec.IntValue MAX_MOVING_RAGDOLLS;
    private static final ModConfigSpec.BooleanValue PRELOAD_ON_SPAWN;
    private static final ModConfigSpec.BooleanValue WEAR_BUILT_IN_PLAYER;
    private static final ModConfigSpec.BooleanValue BUILDABLE_COLLIDERS;
    private static final ModConfigSpec.IntValue FAR_VISIBILITY_LIMIT;

    static final String[] PRELOAD_ON_SPAWN_COMMENT = {
        "When a prefab is first spawned, load in the background what it will only use later: the animations its",
        "abilities play, the effects their notifies spawn, the prefabs they spawn, its scripts. Its first use then does",
        "not stall. Off, each is loaded the moment it is first used."
    };

    /** Both sides' {@code maxMovingRagdolls}: each level holds its own, on each side. */
    static final int DEFAULT_MOVING_RAGDOLLS = 16;

    static final String[] MAX_MOVING_RAGDOLLS_COMMENT = {
        "How many ragdolls of one level may move at once; past it the ones that fell first are held where they lie",
        "until something pushes them, wakes them or stands them up. Resting ones are free and not counted, nor is a",
        "body with only an arm or the hair simulating. 0 is no limit. Each level counts its own, on each side."
    };

    /** As far as the component itself goes. */
    private static final int DEFAULT_FAR_VISIBILITY_LIMIT = 4096;

    private static final int DEFAULT_BUDGET_MICROS = 2000;
    private static final int DEFAULT_SIGHT_TRACES = 18;
    private static final int DEFAULT_SIGHT_BUDGET_MICROS = 1000;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment("Navigation").push("navigation");
        NAVIGATION_THREADS = builder.comment(
                        "Worker threads for building navigation data and finding paths.",
                        "-1 picks for this machine: on a dedicated server cores minus two, at most six; in"
                                + " singleplayer, which shares the machine with the game drawing it, half of that,"
                                + " at most three; none with two cores or fewer, in which case the work runs on the"
                                + " server thread within the budget below.",
                        "0 always runs it on the server thread.")
                .defineInRange("workerThreads", -1, -1, 64);
        NAVIGATION_EVERYWHERE = builder.comment(
                        "Build navigation data for every loaded chunk, not only around navigation invokers.",
                        "Paths are then ready anywhere at once, at the cost of building where nobody needs one.")
                .define("buildEverywhere", false);
        NAVIGATION_BUILD_AHEAD = builder.comment(
                        "Build navigation ahead of a body going to a goal on ground not built yet: along the way on from"
                                + " where its path ends, toward the goal (short of the goal's own ground).",
                        "Off, ground is built round invokers only, and a far goal is gone toward by a guess"
                                + " across ground nobody has built, put right as the body comes to it.")
                .define("buildAhead", true);
        NAVIGATION_BUDGET_MICROS = builder.comment(
                        "Server-thread time per tick, in microseconds, for copying sections to build and,"
                                + " without worker threads, for building them.")
                .defineInRange("serverThreadBudgetMicros", DEFAULT_BUDGET_MICROS, 100, 50_000);
        NAVIGATION_REGION_GRAPH = builder.comment(
                        "Ask the region graph before searching cell by cell: a goal it shows out of reach is answered"
                                + " at once instead of after the whole node budget, a goal sealed off is gone towards"
                                + " as near as can be, and a long search is held to a corridor through the graph.",
                        "Off, every search goes cell by cell within its node budget, and long paths come out"
                                + " differently — what to try if a reachable goal is ever said to be unreachable. The"
                                + " graph is still built.")
                .define("useRegionGraph", true);
        builder.pop();
        builder.comment("AI perception").push("perception");
        PERCEPTION_FORGET_STALE = builder.comment(
                        "Forget a body once nothing is perceiving it any more and its stimuli have aged past their"
                                + " sense's max age.",
                        "Off, a body once perceived stays known until it goes away.")
                .define("forgetStaleActors", false);
        PERCEPTION_SIGHT_TRACES = builder.comment(
                        "Line-of-sight checks sight makes per tick at most, all listeners together. The longest unchecked"
                                + " and nearest go first; a pair not checked keeps what it last saw until its turn.")
                .defineInRange("sightTracesPerTick", DEFAULT_SIGHT_TRACES, 1, 10_000);
        PERCEPTION_SIGHT_BUDGET_MICROS = builder.comment(
                        "Server-thread time per tick sight may spend, in microseconds.")
                .defineInRange("sightBudgetMicros", DEFAULT_SIGHT_BUDGET_MICROS, 50, 50_000);
        PERCEPTION_HEAR_GAME_EVENTS = builder.comment(
                        "Every vanilla game event with a source body — a step, a splash, a block broken, a door"
                                + " opened — is a noise hearing perceives, carrying as far as the event does, by"
                                + " vanilla's vibration rules (sneaking, wool, spectators).",
                        "Off, only noises reported on purpose (Report Noise Event, Make Noise) are heard.")
                .define("hearGameEvents", true);
        PERCEPTION_REPORT_DAMAGE = builder.comment(
                        "Damage a body takes is reported to its own perception's damage sense, its attacker the"
                                + " source.",
                        "Off, only damage reported on purpose (Report Damage Event) is perceived.")
                .define("reportDamage", true);
        PERCEPTION_VANILLA_ALLIES = builder.comment(
                        "Two bodies vanilla calls allied — one scoreboard team, a pet and its owner — are friendly"
                                + " to each other where neither carries a team id of its own.",
                        "Off, a body without a team id is neutral to everybody.")
                .define("vanillaAlliesAreFriendly", false);
        builder.pop();
        builder.comment("Physics").push("physics");
        MAX_MOVING_RAGDOLLS = builder.comment(MAX_MOVING_RAGDOLLS_COMMENT)
                .defineInRange("maxMovingRagdolls", DEFAULT_MOVING_RAGDOLLS, 0, 1024);
        builder.pop();
        builder.comment("Preloading").push("preload");
        PRELOAD_ON_SPAWN = builder.comment(PRELOAD_ON_SPAWN_COMMENT).define("preloadOnSpawn", true);
        builder.pop();
        builder.comment("Players").push("players");
        WEAR_BUILT_IN_PLAYER = builder.comment(
                        "Put EntityStudio's own player model (es:player) on a player the first time they join this"
                                + " world, as the mount 'body' (/es unmount <player> body takes it off).",
                        "Once per player: taken off or replaced later, it is not put back. A player already wearing"
                                + " something when they first join is left as they are.")
                .define("wearBuiltInPlayerOnFirstJoin", true);
        builder.pop();
        builder.comment("Colliders").push("colliders");
        BUILDABLE_COLLIDERS = builder.comment(
                        "Colliders ticked Buildable are met as the faces of blocks: blocks go in against them and"
                                + " torches, ladders, rails, signs and item frames hold on them.",
                        "Off, they are met as their entity, as any other collider, and what held on them drops when"
                                + " next it looks.")
                .define("buildableColliders", true);
        builder.pop();
        builder.comment("Far visibility").push("farVisibility");
        FAR_VISIBILITY_LIMIT = builder.comment(
                        "The furthest, in blocks, a body with a Far Visibility component is seen from, whatever its"
                                + " Distance says. Each player within it is sent the body's state like one nearby.",
                        "0 turns far visibility off: bodies are seen as far as Minecraft shows them.")
                .defineInRange("maxDistance", DEFAULT_FAR_VISIBILITY_LIMIT, 0, DEFAULT_FAR_VISIBILITY_LIMIT);
        builder.pop();
        SPEC = builder.build();
    }

    /** The furthest a body is seen from by its Far Visibility component, blocks; 0 for off (doc 99 §2.3). */
    public static int farVisibilityLimit() {
        try {
            return FAR_VISIBILITY_LIMIT.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return DEFAULT_FAR_VISIBILITY_LIMIT; // not loaded yet
        }
    }

    /** Whether colliders ticked Buildable are met as the faces of blocks (doc 83). */
    public static boolean buildableColliders() {
        try {
            return BUILDABLE_COLLIDERS.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return true; // not loaded yet
        }
    }

    /** Whether a spawned prefab has what it uses later loaded in the background (doc 66 §5.3). */
    public static boolean preloadOnSpawn() {
        try {
            return PRELOAD_ON_SPAWN.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return true; // not loaded yet
        }
    }

    /** Whether a player joining for the first time is put in the built-in player ({@code DefaultPlayerBody}). */
    public static boolean wearBuiltInPlayerOnFirstJoin() {
        try {
            return WEAR_BUILT_IN_PLAYER.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return true; // not loaded yet
        }
    }

    /** How many ragdolls of a server level may move at once; 0 for no limit (doc 56 §20.13). */
    public static int maxMovingRagdolls() {
        try {
            return MAX_MOVING_RAGDOLLS.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return DEFAULT_MOVING_RAGDOLLS; // not loaded yet
        }
    }

    /** Whether a body no sense perceives any more is forgotten once its stimuli expire (doc 50 §6). */
    public static boolean perceptionForgetStaleActors() {
        try {
            return PERCEPTION_FORGET_STALE.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return false;
        }
    }

    public static int perceptionSightTracesPerTick() {
        try {
            return PERCEPTION_SIGHT_TRACES.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return DEFAULT_SIGHT_TRACES;
        }
    }

    public static long perceptionSightBudgetNanos() {
        int micros = DEFAULT_SIGHT_BUDGET_MICROS;
        try {
            micros = PERCEPTION_SIGHT_BUDGET_MICROS.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            // the default is the same number the file would have said
        }
        return micros * 1_000L;
    }

    public static boolean perceptionHearsGameEvents() {
        try {
            return PERCEPTION_HEAR_GAME_EVENTS.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return true;
        }
    }

    public static boolean perceptionReportsDamage() {
        try {
            return PERCEPTION_REPORT_DAMAGE.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return true;
        }
    }

    public static boolean perceptionVanillaAlliesAreFriendly() {
        try {
            return PERCEPTION_VANILLA_ALLIES.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return false;
        }
    }

    private ESServerConfig() {}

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

    /** {@code navigation.buildAhead} (doc 50 §5.14). Server thread. */
    public static boolean navigationBuildAhead() {
        try {
            return NAVIGATION_BUILD_AHEAD.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return true;
        }
    }

    /**
     * Whether searches go by the region graph — proof, sealed goal, corridor and hierarchical test (doc 50 §5.12).
     */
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
