package com.lowdragmc.entitystudio.runtime.preload;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * What one preload is told an asset needs before its first use. Objects — components, notifies — ({@link
 * Preloads#object}) and asset kinds ({@link Preloads#kind}) report into it; each request is served once per preload.
 *
 * <p>A preload in the background reads and decodes on a worker thread, and runs what has to be on the game thread a
 * few milliseconds a frame (a tick on a server); {@code preloadNow} does everything there and then.
 */
public interface PreloadContext {

    ESAssets library();

    /** Whether this is the client's preload: the only one that draws, so the only one that uploads anything. */
    boolean clientSide();

    /** An asset, loaded and then walked for what it needs in turn. Nothing for an empty reference. */
    void asset(ESAssetKind<?> kind, @Nullable String ref);

    /** A prefab, loaded and its components walked. */
    void prefab(@Nullable ResourceLocation prefab);

    /** A Photon effect by id ({@code photon:fire}), preloaded by Photon. Nothing on a server. */
    void fx(@Nullable String fx);

    /** What answers a gameplay cue here, and what it shows. Cues play on clients only: nothing on a server. */
    default void cue(@Nullable GameplayTag tag) {
        if (clientSide()) {
            GameplayCueManager.notifiesFor(library(), tag).forEach(notify -> Preloads.walkObject(notify, this));
        }
    }

    /**
     * A saved script graph, read for sharing ({@code SharedScriptGraphs}) by the game thread that runs it, and every
     * asset its pins name walked.
     */
    void script(@Nullable CompoundTag graph, Supplier<? extends EsScriptGraph> type);

    /** Work that must run on the game thread (the render thread on a client): an upload, a compile, a bind. */
    default void onGameThread(Runnable job) {
        onGameThread(job, () -> {});
    }

    /** {@link #onGameThread(Runnable)}, with what to let go of if it never runs: the side went away first. */
    void onGameThread(Runnable job, Runnable dropped);

    /**
     * Something loaded outside {@link #asset} — a texture, a shared binding — that unloading the prefab lets go of.
     * What {@link #asset} and {@link #prefab} load is told already.
     */
    void loaded(Preloaded preloaded);
}
