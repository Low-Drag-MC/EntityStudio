package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

/**
 * Scenes as they are placed ({@link ESAssetKinds#SCENE}, doc 65 §10.20): each read from its file once and shared by
 * every placement of it, read again once the file has changed. Released as any asset is, it is held weakly from then
 * on, so whatever still places it keeps the same one. Registered for both sides' libraries, which say what they
 * release. A scene's biomes need the server's registries, so with no server running there is none.
 */
public final class SceneAssets implements AssetSource {

    public static final SceneAssets INSTANCE = new SceneAssets();

    /** A scene read, with its file's modified time then; held, or only weakly once released. */
    private static final class Entry {

        final long stamp;
        final WeakReference<SceneClip> weak;

        @Nullable
        SceneClip held;

        Entry(long stamp, SceneClip clip) {
            this.stamp = stamp;
            this.weak = new WeakReference<>(clip);
            this.held = clip;
        }
    }

    private final Map<ResourceLocation, Entry> entries = new HashMap<>();

    private SceneAssets() {}

    /**
     * Read outside the lock, since a large scene takes a while and every side's lookups of every kind come through
     * here; kept unless another thread kept one of the same file meanwhile, so one instance is handed out.
     */
    @Nullable
    @Override
    public <T> T find(ESAssetKind<T> kind, String ref) {
        ResourceLocation id = idOf(kind, ref);
        if (id == null) {
            return null;
        }
        File file = SceneLoader.fileFor(id);
        // through the layers: one only in the packs is stamped by their last reload
        long stamp = AssetFiles.isFile(file) ? AssetFiles.lastModified(file) : -1L;
        SceneClip kept = kept(id, stamp);
        if (kept != null) {
            return kind.cast(kept);
        }
        SceneClip read = stamp < 0 ? null : read(id, file);
        synchronized (this) {
            SceneClip meanwhile = kept(id, stamp);
            if (meanwhile != null) {
                return kind.cast(meanwhile);
            }
            if (read == null) {
                entries.remove(id);
                return null;
            }
            entries.put(id, new Entry(stamp, read));
            return kind.cast(read);
        }
    }

    @Nullable
    private synchronized SceneClip kept(ResourceLocation id, long stamp) {
        Entry entry = entries.get(id);
        return entry == null || entry.stamp != stamp ? null : entry.weak.get();
    }

    @Override
    public synchronized void release(ESAssetKind<?> kind, String ref) {
        ResourceLocation id = idOf(kind, ref);
        Entry entry = id == null ? null : entries.get(id);
        if (entry != null) {
            entry.held = null;
        }
    }

    @Override
    public synchronized void keep(ESAssetKind<?> kind, String ref) {
        ResourceLocation id = idOf(kind, ref);
        Entry entry = id == null ? null : entries.get(id);
        if (entry != null) {
            entry.held = entry.weak.get();
        }
    }

    /** Forgets everything read: a reload, a server gone. */
    public synchronized void clear() {
        entries.clear();
    }

    @Nullable
    private static ResourceLocation idOf(ESAssetKind<?> kind, String ref) {
        ResourceLocation id = kind == ESAssetKinds.SCENE ? ResourceLocation.tryParse(ref) : null;
        if (id == null) {
            return null;
        }
        try {
            return SceneLoader.checkId(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Nullable
    private static SceneClip read(ResourceLocation id, File file) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        CompoundTag tag = server == null ? null : SceneFile.read(file);
        if (tag == null) {
            return null;
        }
        SceneSettings settings = SceneFile.settings(tag);
        return SceneClip.ofScene(
                id.getPath(),
                SceneTerrain.read(SceneFile.terrain(tag), server.registryAccess()),
                settings.bounds(),
                SceneObjects.read(SceneFile.objects(tag)).write(settings.bounds()));
    }
}
