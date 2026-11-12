package com.lowdragmc.entitystudio.gui.editor.preview;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Editor-only facts about assets that cannot carry them themselves</b> — the library's sidecar.
 *
 * <p>An asset the author can write keeps its editor segment in its own file ({@code esEditor}, the
 * part the runtime never reads). An asset in an import's {@code cache/} cannot be written and is
 * regenerated on the next import, so a preview choice made on one had nowhere to go and was
 * re-inferred — and re-guessed — every time the tab opened. This is where it goes: one file beside
 * the library, keyed by the asset's own path, surviving re-import because it is not in the cache.
 *
 * <p>Unreal has no equivalent because Unreal has no read-only imported assets: an import produces a
 * regular asset that carries {@code PreviewSkeletalMesh} itself. Ours does not, so this is the
 * smallest thing that gives the same guarantee — "set it once, and reopening finds it".
 *
 * <h2>It shrinks as well as grows</h2>
 *
 * <p>A record follows its asset: {@link #rename} moves it when the asset is renamed, {@link #forget}
 * drops it when the asset is removed through the editor, and {@link #pruneDead} — run every time
 * the file is loaded or written — drops every record whose asset is no longer on disk, which covers
 * a source deleted with its whole {@code cache/} folder, a re-import under a new uuid, and files
 * removed behind the editor's back. Nothing here is append-only.
 *
 * <p>Loaded on first use, written through on every change. Editor thread only.
 */
public final class EditorMeta {

    static final String FILE = "entitystudio/editor/meta.nbt";
    static final String PREVIEW_SKELETON_TAG = "previewSkeleton";
    static final String PREVIEW_ANIMATION_TAG = "previewAnimation";

    @Nullable
    private static CompoundTag loaded;

    @Nullable
    private static File loadedFrom;

    private EditorMeta() {}

    /** The preview subject recorded for an asset, or {@link PreviewSubject#NONE}. */
    public static PreviewSubject previewSubject(@Nullable IResourcePath asset) {
        CompoundTag entry = entry(keyOf(asset));
        return entry == null ? PreviewSubject.NONE : PreviewSubject.read(entry);
    }

    /** The skeleton override recorded beside the subject, or {@code ""}. */
    public static String previewSkeleton(@Nullable IResourcePath asset) {
        CompoundTag entry = entry(keyOf(asset));
        return entry == null ? "" : entry.getString(PREVIEW_SKELETON_TAG);
    }

    /** Records an asset's preview choice; {@link PreviewSubject#NONE} with no skeleton and no animation forgets it. */
    public static void setPreview(@Nullable IResourcePath asset, PreviewSubject subject, @Nullable String skeletonRef) {
        String key = keyOf(asset);
        if (key == null) {
            return;
        }
        CompoundTag all = all();
        String skeleton = skeletonRef == null ? "" : skeletonRef;
        CompoundTag old = all.contains(key, Tag.TAG_COMPOUND) ? all.getCompound(key) : new CompoundTag();
        String animation = old.getString(PREVIEW_ANIMATION_TAG);
        if (subject.isEmpty() && skeleton.isEmpty() && animation.isEmpty()) {
            all.remove(key);
        } else {
            CompoundTag entry = new CompoundTag();
            subject.write(entry);
            if (!skeleton.isEmpty()) {
                entry.putString(PREVIEW_SKELETON_TAG, skeleton);
            }
            if (!animation.isEmpty()) {
                entry.putString(PREVIEW_ANIMATION_TAG, animation);
            }
            all.put(key, entry);
        }
        save(all);
    }

    /** The animation an asset's preview plays (UE's preview scene animation), or {@code ""} for its reference pose. */
    public static String previewAnimation(@Nullable IResourcePath asset) {
        CompoundTag entry = entry(keyOf(asset));
        return entry == null ? "" : entry.getString(PREVIEW_ANIMATION_TAG);
    }

    /** Records the animation an asset's preview plays, beside its subject; {@code ""} for none. */
    public static void setPreviewAnimation(@Nullable IResourcePath asset, @Nullable String clipRef) {
        String key = keyOf(asset);
        if (key == null) {
            return;
        }
        CompoundTag all = all();
        CompoundTag entry = all.contains(key, Tag.TAG_COMPOUND) ? all.getCompound(key) : new CompoundTag();
        if (clipRef == null || clipRef.isEmpty()) {
            entry.remove(PREVIEW_ANIMATION_TAG);
        } else {
            entry.putString(PREVIEW_ANIMATION_TAG, clipRef);
        }
        if (entry.isEmpty()) {
            all.remove(key);
        } else {
            all.put(key, entry);
        }
        save(all);
    }

    /** Drops whatever was recorded for an asset — the asset was removed. */
    public static void forget(@Nullable IResourcePath asset) {
        String key = keyOf(asset);
        if (key == null) {
            return;
        }
        CompoundTag all = all();
        if (all.contains(key)) {
            all.remove(key);
            save(all);
        }
    }

    /** Moves an asset's record to its new path — the asset was renamed. Nothing recorded, nothing moved. */
    public static void rename(@Nullable IResourcePath from, @Nullable IResourcePath to) {
        String fromKey = keyOf(from);
        String toKey = keyOf(to);
        if (fromKey == null || toKey == null || fromKey.equals(toKey)) {
            return;
        }
        CompoundTag all = all();
        if (!all.contains(fromKey, Tag.TAG_COMPOUND)) {
            return;
        }
        all.put(toKey, all.getCompound(fromKey).copy());
        all.remove(fromKey);
        save(all);
    }

    /**
     * Drops every record whose asset is no longer on disk. Runs on every load and write; call it
     * after a removal that bypassed {@link #forget} — a whole {@code cache/} folder going with its
     * source, say.
     *
     * @return how many records went
     */
    public static int pruneDead() {
        CompoundTag all = all();
        int before = all.size();
        if (prune(all) > 0) {
            save(all);
        }
        return before - all.size();
    }

    /**
     * A listener that writes an asset's preview choice through to the sidecar whenever it changes —
     * for an editor whose document cannot be saved. Hang it on the editor state's change list; it
     * compares before it writes, so the every-frame changes a playing transport makes cost two
     * comparisons and no I/O.
     */
    public static Runnable follow(
            @Nullable IResourcePath asset, Supplier<PreviewSubject> subject, Supplier<String> skeletonRef) {
        return new Runnable() {
            private PreviewSubject lastSubject = subject.get();
            private String lastSkeleton = skeletonRef.get();

            @Override
            public void run() {
                PreviewSubject now = subject.get();
                String skeleton = skeletonRef.get();
                if (now.equals(lastSubject) && skeleton.equals(lastSkeleton)) {
                    return;
                }
                lastSubject = now;
                lastSkeleton = skeleton;
                setPreview(asset, now, skeleton);
            }
        };
    }

    /** Whether the sidecar says anything about an asset. */
    public static boolean has(@Nullable IResourcePath asset) {
        return entry(keyOf(asset)) != null;
    }

    /** Forgets what was loaded, so the next read sees the disk — a test, or a library switch. */
    public static synchronized void reload() {
        loaded = null;
        loadedFrom = null;
    }

    @Nullable
    private static CompoundTag entry(@Nullable String key) {
        if (key == null) {
            return null;
        }
        CompoundTag all = all();
        return all.contains(key, Tag.TAG_COMPOUND) ? all.getCompound(key) : null;
    }

    @Nullable
    private static String keyOf(@Nullable IResourcePath asset) {
        return asset == null ? null : asset.getPathWithType();
    }

    /**
     * A record is dead when its key names a file that is gone. A key that is not a file — a pack
     * entry, a built-in — is kept: its presence is not a matter of the filesystem.
     */
    private static boolean isDead(String key) {
        try {
            IResourcePath path = IResourcePath.parse(key);
            return path instanceof FilePath filePath && !filePath.file.exists();
        } catch (Exception unparseable) {
            return true; // a key nothing can read again is a record nothing can ever find
        }
    }

    private static int prune(CompoundTag all) {
        List<String> dead = new ArrayList<>();
        for (String key : all.getAllKeys()) {
            if (isDead(key)) {
                dead.add(key);
            }
        }
        for (String key : dead) {
            all.remove(key);
        }
        return dead.size();
    }

    private static File file() {
        return new File(LDLib2.getAssetsDir(), FILE);
    }

    private static synchronized CompoundTag all() {
        File file = file();
        if (loaded != null && file.equals(loadedFrom)) {
            return loaded;
        }
        CompoundTag read = new CompoundTag();
        if (file.isFile()) {
            try {
                CompoundTag tag = NbtIo.read(file.toPath());
                if (tag != null) {
                    read = tag;
                }
            } catch (IOException e) {
                EntityStudio.LOGGER.warn("[es] could not read the editor sidecar {}: {}", file, e.toString());
            }
        }
        loaded = read;
        loadedFrom = file;
        // ⚠️ before anything reads it: a record whose asset is gone is never seen, so nothing can
        // act on it, and the file does not carry the dead forward
        if (prune(read) > 0) {
            save(read);
        }
        return read;
    }

    private static synchronized void save(CompoundTag all) {
        File file = file();
        try {
            File dir = file.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
                EntityStudio.LOGGER.warn("[es] could not create {}", dir);
                return;
            }
            NbtIo.write(all, file.toPath());
        } catch (IOException e) {
            EntityStudio.LOGGER.warn("[es] could not write the editor sidecar {}: {}", file, e.toString());
        }
    }
}
