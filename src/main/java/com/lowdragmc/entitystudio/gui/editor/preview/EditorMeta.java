package com.lowdragmc.entitystudio.gui.editor.preview;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.function.Supplier;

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
 * <p>Loaded on first use, written through on every change. Editor thread only.
 */
public final class EditorMeta {

    static final String FILE = "entitystudio/editor/meta.nbt";
    static final String PREVIEW_SKELETON_TAG = "previewSkeleton";

    @Nullable
    private static CompoundTag loaded;
    @Nullable
    private static File loadedFrom;

    private EditorMeta() {
    }

    /** The preview subject recorded for an asset, or {@link PreviewSubject#NONE}. */
    public static PreviewSubject previewSubject(@Nullable IResourcePath asset) {
        return previewSubject(keyOf(asset));
    }

    public static PreviewSubject previewSubject(@Nullable String key) {
        CompoundTag entry = entry(key);
        return entry == null ? PreviewSubject.NONE : PreviewSubject.read(entry);
    }

    /** The skeleton override recorded beside the subject, or {@code ""}. */
    public static String previewSkeleton(@Nullable IResourcePath asset) {
        return previewSkeleton(keyOf(asset));
    }

    public static String previewSkeleton(@Nullable String key) {
        CompoundTag entry = entry(key);
        return entry == null ? "" : entry.getString(PREVIEW_SKELETON_TAG);
    }

    /** Records an asset's preview choice; {@link PreviewSubject#NONE} with no skeleton forgets it. */
    public static void setPreview(@Nullable IResourcePath asset, PreviewSubject subject, @Nullable String skeletonRef) {
        setPreview(keyOf(asset), subject, skeletonRef);
    }

    /** The same, keyed by what {@code IResourcePath.getPathWithType()} answers for the asset. */
    public static void setPreview(@Nullable String key, PreviewSubject subject, @Nullable String skeletonRef) {
        if (key == null || key.isEmpty()) {
            return;
        }
        CompoundTag all = all();
        String skeleton = skeletonRef == null ? "" : skeletonRef;
        if (subject.isEmpty() && skeleton.isEmpty()) {
            all.remove(key);
        } else {
            CompoundTag entry = new CompoundTag();
            subject.write(entry);
            if (!skeleton.isEmpty()) {
                entry.putString(PREVIEW_SKELETON_TAG, skeleton);
            }
            all.put(key, entry);
        }
        save(all);
    }

    /**
     * A listener that writes an asset's preview choice through to the sidecar whenever it changes —
     * for an editor whose document cannot be saved. Hang it on the editor state's change list; it
     * compares before it writes, so the every-frame changes a playing transport makes cost two
     * comparisons and no I/O.
     */
    public static Runnable follow(@Nullable IResourcePath asset, Supplier<PreviewSubject> subject, Supplier<String> skeletonRef) {
        String key = keyOf(asset);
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
                setPreview(key, now, skeleton);
            }
        };
    }

    /** Whether the sidecar says anything about an asset. */
    public static boolean has(@Nullable IResourcePath asset) {
        return has(keyOf(asset));
    }

    public static boolean has(@Nullable String key) {
        return entry(key) != null;
    }

    /** Forgets what was loaded, so the next read sees the disk — a test, or a library switch. */
    public static synchronized void reload() {
        loaded = null;
        loadedFrom = null;
    }

    @Nullable
    private static CompoundTag entry(@Nullable String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        CompoundTag all = all();
        return all.contains(key, Tag.TAG_COMPOUND) ? all.getCompound(key) : null;
    }

    @Nullable
    private static String keyOf(@Nullable IResourcePath asset) {
        return asset == null ? null : asset.getPathWithType();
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
