package com.lowdragmc.entitystudio.runtime.preload;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import net.minecraft.world.level.Level;

/**
 * Preloading prefabs and assets ahead of their first use, so that use does not stall on loading (doc 66).
 *
 * <pre>{@code
 * ESPreload.client().preload(id);          // in the background
 * ESPreload.client().preloadNow(id);       // right now, on the render thread
 * ESPreload.server().keepPreloaded(id);    // for the whole session
 * }</pre>
 *
 * <p>Each side loads its own: a server what its simulation reads, a client that and what it draws and plays.
 */
public final class ESPreload {

    private static final Preloader CLIENT = new Preloader(true, ESAssets::client, PreloadLanes.CLIENT);
    private static final Preloader SERVER = new Preloader(false, ESAssets::server, PreloadLanes.SERVER);

    private ESPreload() {}

    public static Preloader client() {
        return CLIENT;
    }

    public static Preloader server() {
        return SERVER;
    }

    public static Preloader of(boolean clientSide) {
        return clientSide ? CLIENT : SERVER;
    }

    /** The preloader of the side {@code level} is on. */
    public static Preloader of(Level level) {
        return of(level.isClientSide());
    }

    /** One side's assets were dropped ({@code /es reload}, a re-import): its kept prefabs are preloaded again. */
    public static void reloaded(boolean clientSide) {
        of(clientSide).reloaded();
    }

    /** A side came up — a world joined, a server started. */
    public static void started(boolean clientSide) {
        of(clientSide).started();
    }

    /** A side went away — a world left, a server stopped. */
    public static void stopped(boolean clientSide) {
        of(clientSide).stopped();
    }

    /** Runs a slice of one side's game-thread preload work. On that side's game thread. */
    public static void drain(boolean clientSide, long budgetNanos) {
        of(clientSide).lane().drain(budgetNanos);
    }
}
