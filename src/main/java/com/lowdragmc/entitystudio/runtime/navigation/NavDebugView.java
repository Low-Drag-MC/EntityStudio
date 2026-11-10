package com.lowdragmc.entitystudio.runtime.navigation;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The client's copy of what the navigation debug view was sent</b> — the cells {@code /es nav show} and F3+R
 * stream, the paths being followed around the player, the search of the body they look at, and what the server says
 * they are being shown (doc 50 §5.6): what the navigation renderer draws, and where F3+R goes on from.
 *
 * <p>⚠️ Here in {@code runtime}, holding data only: {@code runtime} may not name
 * {@code net.minecraft.client} ({@code ArchitectureGuardTest}), so the drawing lives in
 * {@code client.render.NavDebugRenderer} and reads from this. A picture of the server a moment ago,
 * for drawing — nothing may act on it.
 */
public final class NavDebugView {

    private static final Long2ObjectOpenHashMap<long[]> SECTIONS = new Long2ObjectOpenHashMap<>();
    /** Each section's cells' regions, by the cell's index, while the regions are shown; none otherwise. */
    private static final Long2ObjectOpenHashMap<char[]> REGIONS = new Long2ObjectOpenHashMap<>();
    private static List<Body> bodies = List.of();
    @Nullable
    private static NavDebugPayloads.Trace trace;
    /** What the trace's dearest node cost, for its colour scale, and its line — worked out once, not every frame. */
    private static float traceMaxCost;
    private static String traceSummary = "";
    private static boolean showingPaths;
    private static int showingCells;
    private static int showingRegions;

    /** One body's reading, with the words over it worked out when it arrives rather than every frame. */
    public static final class Body {

        private final NavDebugPayloads.BodyPath path;
        private final String status;
        private final String lastResult;
        private long lastAt = Long.MIN_VALUE;
        private String last = "";

        Body(NavDebugPayloads.BodyPath path) {
            this.path = path;
            this.status = path.statusLine();
            this.lastResult = path.lastResult();
        }

        public NavDebugPayloads.BodyPath path() {
            return path;
        }

        /** {@link NavDebugPayloads.BodyPath#statusLine()}. */
        public String status() {
            return status;
        }

        /** {@link NavDebugPayloads.BodyPath#lastLine}, at game time {@code now} — written again once a tick at most. */
        public String last(long now) {
            if (lastResult.isEmpty()) {
                return lastResult;
            }
            if (now != lastAt) {
                lastAt = now;
                last = path.lastLine(now);
            }
            return last;
        }
    }

    private NavDebugView() {
    }

    static void receive(NavDebugPayloads.Sections payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            cellsVersion++;
            for (NavDebugPayloads.SectionCells section : payload.sections()) {
                SECTIONS.put(section.key(), section.cells());
                if (section.regions().length == section.cells().length && section.regions().length > 0) {
                    REGIONS.put(section.key(), section.regions());
                } else {
                    REGIONS.remove(section.key());
                }
            }
        });
    }

    static void receive(NavDebugPayloads.Forget payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            cellsVersion++;
            if (payload.all()) {
                SECTIONS.clear();
                REGIONS.clear();
                return;
            }
            for (long key : payload.keys()) {
                SECTIONS.remove(key);
                REGIONS.remove(key);
            }
        });
    }

    static void receive(NavDebugPayloads.Paths payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            List<Body> read = new ArrayList<>(payload.bodies().size());
            for (NavDebugPayloads.BodyPath body : payload.bodies()) {
                read.add(new Body(body));
            }
            bodies = List.copyOf(read);
        });
    }

    static void receive(NavDebugPayloads.Trace payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (payload.entityId() < 0) {
                trace = null;
                traceMaxCost = 0f;
                traceSummary = "";
                return;
            }
            float max = 0f;
            for (float cost : payload.cost()) {
                max = Math.max(max, cost);
            }
            trace = payload;
            traceMaxCost = max;
            traceSummary = payload.summary();
        });
    }

    static void receive(NavDebugPayloads.Showing payload, IPayloadContext context) {
        context.enqueueWork(() -> setShowing(payload.paths(), payload.cells(), payload.regions()));
    }

    public static boolean isEmpty() {
        return SECTIONS.isEmpty() && bodies.isEmpty() && trace == null;
    }

    /** Moves on whenever the cells, or how they are coloured, may have changed — what a drawing of them is kept by */
    private static int cellsVersion;

    public static int cellsVersion() {
        return cellsVersion;
    }

    /** Each section's key and cells — the entry is reused from one to the next, as fastutil's fast iteration does. Client thread. */
    public static Iterable<Long2ObjectMap.Entry<long[]>> sections() {
        return Long2ObjectMaps.fastIterable(SECTIONS);
    }

    /** Section {@code key}'s cells' regions, by the cell's index — null when they were not sent. Client thread. */
    @Nullable
    public static char[] regions(long key) {
        return REGIONS.get(key);
    }

    /** The paths being followed around the player, a body each, nearest first. Client thread. */
    public static List<Body> bodies() {
        return bodies;
    }

    /** The body {@code entityId}'s reading, or null. */
    @Nullable
    public static Body body(int entityId) {
        for (Body body : bodies) {
            if (body.path.entityId() == entityId) {
                return body;
            }
        }
        return null;
    }

    /** The search of the body looked at, or null. Client thread. */
    @Nullable
    public static NavDebugPayloads.Trace trace() {
        return trace;
    }

    /** What {@link #trace()}'s dearest node cost; 0 with none. */
    public static float traceMaxCost() {
        return traceMaxCost;
    }

    /** {@link NavDebugPayloads.Trace#summary()} of {@link #trace()}; empty with none. */
    public static String traceSummary() {
        return traceSummary;
    }

    /** Whether the paths and the search are being shown, as the server last said — or F3+R last asked. */
    public static boolean showingPaths() {
        return showingPaths;
    }

    /** How far the cells are being shown; 0 when they are not. */
    public static int showingCells() {
        return showingCells;
    }

    /**
     * Which level of the region graph the cells are coloured by (doc 50 §5.12), 1 its first; 0 when they are coloured by
     * their ground.
     */
    public static int showingRegions() {
        return showingRegions;
    }

    /** What is being shown: what the server says, or what F3+R has just asked, ahead of the server's word. */
    public static void setShowing(boolean paths, int cells, int regions) {
        cellsVersion++;
        showingPaths = paths;
        showingCells = cells;
        showingRegions = regions;
    }

    /** Leaving a world, or F3+R switched off, leaves nothing drawn. */
    public static void reset() {
        cellsVersion++;
        SECTIONS.clear();
        REGIONS.clear();
        bodies = List.of();
        trace = null;
        traceMaxCost = 0f;
        traceSummary = "";
        showingPaths = false;
        showingCells = 0;
        showingRegions = 0;
    }
}
