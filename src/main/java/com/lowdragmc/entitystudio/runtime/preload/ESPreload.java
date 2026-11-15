package com.lowdragmc.entitystudio.runtime.preload;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Preloading prefabs and assets ahead of their first use, so that use does not stall on loading (doc 66).
 *
 * <pre>{@code
 * ESPreload.client().preload(id);          // in the background, until the handle is released
 * ESPreload.client().preloadNow(id);       // right now, on the render thread
 * ESPreload.server().keepPreloaded(id);    // for the whole session
 * ESPreload.client().unload(id);           // let go of what it loaded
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

    public static Preloader of(Level level) {
        return of(level.isClientSide());
    }

    /**
     * Loads a prefab and everything it names — its meshes and animations, what its abilities play and spawn, their
     * effects — in the background on the side this runs on, so its first spawn and their first use do not stall. Call it
     * ahead of when it is needed: a boss's room entered, a wave about to come. It stays loaded until Unload Prefab.
     *
     * @param prefab  the prefab to load
     * @param context an object of the body running this — which side it is on
     */
    @ScriptCallable(name = "preloadPrefab")
    public static void preloadPrefab(
            @ScriptPin(kind = "asset:" + ESAssetKinds.PREFAB_ID) String prefab,
            @ScriptPin(defaultToSelf = true) @Nullable ESObject context) {
        ResourceLocation id = prefab == null ? null : ResourceLocation.tryParse(prefab);
        Boolean client = sideOf(context);
        if (id != null && client != null) {
            of(client).preload(id);
        }
    }

    /**
     * Whether a prefab has been preloaded on the side this runs on: a Preload Prefab of it has finished.
     *
     * @param prefab  the prefab
     * @param context an object of the body running this — which side it is on
     * @return true once everything it names is loaded
     */
    @ScriptCallable(name = "isPrefabPreloaded", pure = true)
    public static boolean isPrefabPreloaded(
            @ScriptPin(kind = "asset:" + ESAssetKinds.PREFAB_ID) String prefab,
            @ScriptPin(defaultToSelf = true) @Nullable ESObject context) {
        ResourceLocation id = prefab == null ? null : ResourceLocation.tryParse(prefab);
        Boolean client = sideOf(context);
        return id != null && client != null && of(client).isPreloaded(id);
    }

    /**
     * Unloads a prefab on the side this runs on: what preloading it loaded is let go of, unless another preloaded
     * prefab uses it too. Bodies in the world using any of it keep it; the rest is freed once nothing uses it. Call it
     * once it is no longer needed: a boss beaten, a level left.
     *
     * @param prefab  the prefab to unload
     * @param context an object of the body running this — which side it is on
     */
    @ScriptCallable(name = "unloadPrefab")
    public static void unloadPrefab(
            @ScriptPin(kind = "asset:" + ESAssetKinds.PREFAB_ID) String prefab,
            @ScriptPin(defaultToSelf = true) @Nullable ESObject context) {
        ResourceLocation id = prefab == null ? null : ResourceLocation.tryParse(prefab);
        Boolean client = sideOf(context);
        if (id != null && client != null) {
            of(client).unload(id);
        }
    }

    @Nullable
    private static Boolean sideOf(@Nullable ESObject context) {
        PrefabInstance tree = context == null ? null : context.tree();
        var host = tree == null ? null : tree.host();
        return host == null ? null : host.level().isClientSide();
    }

    /** Whether this is the thread a background preload reads and decodes on. */
    public static boolean isPreloadThread() {
        return Thread.currentThread() == PreloadLanes.workerThread;
    }

    /** One side's assets were dropped ({@code /es reload}, a re-import). */
    public static void reloaded(boolean clientSide) {
        of(clientSide).reloaded();
    }

    /** A world joined, a server started. */
    public static void started(boolean clientSide) {
        of(clientSide).started();
    }

    /** A world left, a server stopping. */
    public static void stopped(boolean clientSide) {
        of(clientSide).stopped();
    }

    /** On that side's game thread. */
    public static void drain(boolean clientSide, long budgetNanos) {
        of(clientSide).lane().drain(budgetNanos);
    }
}
