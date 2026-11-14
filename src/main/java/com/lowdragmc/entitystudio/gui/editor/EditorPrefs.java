package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.LDLib2;
import java.io.File;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * The editor's own settings, kept for the next time it opens: which viewport options are on, and anything else about
 * how an author works rather than what they are working on.
 *
 * <p>One file for the whole editor, beside LDLib2's {@code editor_layouts}: a view option is not a property of a clip
 * or a montage (see {@code ClipEditorState}), and not per project either — "draw the bones" means the same in every
 * project. Unreal keeps this class of setting in {@code UPersonaOptions}, a config object saved per user.
 *
 * <p>Read through, not copied: every editor state asks this on every read, so two tabs on two assets never disagree.
 * The file is small enough to write on each change.
 *
 * <p>Every file operation is guarded: a JUnit test builds editor documents with no game directory at all, and a
 * setting that cannot be saved is no reason to fail an editor. The values then live for the session only.
 */
public final class EditorPrefs {

    /** The viewport draws the previewed rig's bones while one is focused. */
    public static final String SHOW_SKELETON = "preview.skeleton";
    /** The viewport's effects stand for the playhead rather than for wall-clock time. */
    public static final String FX_SCRUB = "preview.fx_scrub";
    /** Each time round takes the last round's effects with it. */
    public static final String FX_CLEAR_ON_LOOP = "preview.fx_clear_on_loop";
    /** The viewport draws what it is costing and what it is drawing — Unreal's viewport statistics. */
    public static final String SHOW_STATS = "preview.stats";
    /** The blueprint viewport has a floor at y = 0: drawn as the grid, and stood on by Foot Placement — Persona's Floor. */
    public static final String SHOW_FLOOR = "preview.floor";

    private static final String FILE_NAME = "entitystudio_editor.nbt";

    @Nullable
    private static CompoundTag loaded;

    private EditorPrefs() {}

    public static boolean flag(String key, boolean fallback) {
        CompoundTag tag = tag();
        return tag.contains(key) ? tag.getBoolean(key) : fallback;
    }

    public static void setFlag(String key, boolean value) {
        tag().putBoolean(key, value);
        save();
    }

    public static float number(String key, float fallback) {
        CompoundTag tag = tag();
        return tag.contains(key) ? tag.getFloat(key) : fallback;
    }

    public static void setNumber(String key, float value) {
        tag().putFloat(key, value);
        save();
    }

    /**
     * One of an enum's constants, saved by name. The fallback when there is none or it names no constant: like every
     * other setting here, a bad one is no reason to fail an editor.
     */
    public static <E extends Enum<E>> E choice(String key, E fallback) {
        CompoundTag tag = tag();
        if (tag.contains(key, Tag.TAG_STRING)) {
            String name = tag.getString(key);
            for (E constant : fallback.getDeclaringClass().getEnumConstants()) {
                if (constant.name().equals(name)) {
                    return constant;
                }
            }
        }
        return fallback;
    }

    public static void setChoice(String key, Enum<?> value) {
        tag().putString(key, value.name());
        save();
    }

    /** A setting made of several values, as it was saved; empty when there is none. */
    public static CompoundTag compound(String key) {
        CompoundTag tag = tag();
        return tag.contains(key, Tag.TAG_COMPOUND) ? tag.getCompound(key).copy() : new CompoundTag();
    }

    public static void setCompound(String key, CompoundTag value) {
        tag().put(key, value.copy());
        save();
    }

    /** Every setting as it is now, copied — what a UI test takes before it changes some, to put them back after. */
    public static CompoundTag snapshot() {
        return tag().copy();
    }

    /** Puts back what {@link #snapshot} took, and saves it. */
    public static void restore(CompoundTag saved) {
        loaded = saved.copy();
        save();
    }

    /** Forgets a setting: the next read gets its fallback. */
    public static void remove(String key) {
        if (tag().contains(key)) {
            tag().remove(key);
            save();
        }
    }

    private static CompoundTag tag() {
        if (loaded == null) {
            loaded = read();
        }
        return loaded;
    }

    private static CompoundTag read() {
        try {
            File file = file();
            if (file != null && file.isFile()) {
                CompoundTag tag = NbtIo.read(file.toPath());
                if (tag != null) {
                    return tag;
                }
            }
        } catch (Throwable e) {
            EntityStudio.LOGGER.warn("could not read the editor settings", e);
        }
        return new CompoundTag();
    }

    private static void save() {
        try {
            File file = file();
            if (file != null) {
                NbtIo.write(tag(), file.toPath());
            }
        } catch (Throwable e) {
            EntityStudio.LOGGER.warn("could not save the editor settings", e);
        }
    }

    @Nullable
    private static File file() {
        // beside editor_layouts, which is where LDLib2 puts the editor's other per-user state
        File dir = LDLib2.getAssetsDir().getParentFile();
        if (dir == null || (!dir.isDirectory() && !dir.mkdirs())) {
            return null;
        }
        return new File(dir, FILE_NAME);
    }
}
