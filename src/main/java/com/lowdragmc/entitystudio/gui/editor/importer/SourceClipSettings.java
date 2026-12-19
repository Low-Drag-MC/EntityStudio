package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.clip.Clip;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * What an author set on the clips one source imports, kept with the source rather than in its cache (doc 95): a clip's
 * Enable Root Motion and Force Root Lock, by the clip's name.
 *
 * <p>Unreal keeps both on the animation asset, and a re-import keeps them: the import replaces the asset's keys and
 * leaves its own properties alone. Our clips of an import are its cache, which every import writes again from the
 * file, so what was set on one is kept here and laid over the clip each time it is written ({@code SourceCache}).
 *
 * <p>Not an import setting: changing one re-imports nothing, so it is outside {@link ImportSettings#stamp()}, and the
 * cache is brought up to date by rewriting the two flags in the one file ({@link ImportedClips}). Only what is on is
 * kept: an import writes both off, so a source nobody set anything on is saved and imported exactly as before.
 *
 * @param byClip the flags by clip name, as the cache names its files; none whose flags are both off
 */
public record SourceClipSettings(Map<String, ClipFlags> byClip) {

    /**
     * One clip's flags.
     *
     * @param enableRootMotion the clip's travel moves the body ({@link Clip#enableRootMotion})
     * @param forceRootLock    its root is held where it starts ({@link Clip#forceRootLock})
     */
    public record ClipFlags(boolean enableRootMotion, boolean forceRootLock) {

        public static final ClipFlags NONE = new ClipFlags(false, false);

        public boolean isNone() {
            return !enableRootMotion && !forceRootLock;
        }
    }

    public static final SourceClipSettings NONE = new SourceClipSettings(Map.of());

    public SourceClipSettings {
        // sorted, so the same settings are always saved as the same bytes
        TreeMap<String, ClipFlags> kept = new TreeMap<>();
        byClip.forEach((name, flags) -> {
            if (name != null && flags != null && !flags.isNone()) {
                kept.put(name, flags);
            }
        });
        byClip = Collections.unmodifiableMap(kept);
    }

    public boolean isEmpty() {
        return byClip.isEmpty();
    }

    /** The flags set on the clip called {@code name}; both off when none were. */
    public ClipFlags flags(String name) {
        return byClip.getOrDefault(name, ClipFlags.NONE);
    }

    /** The same, with the clip called {@code name} set to these; both off forgets it. */
    public SourceClipSettings with(String name, ClipFlags flags) {
        if (flags(name).equals(flags)) {
            return this;
        }
        TreeMap<String, ClipFlags> changed = new TreeMap<>(byClip);
        changed.put(name, flags);
        return new SourceClipSettings(changed);
    }

    /**
     * {@code clip}, as the import writes it, with its flags as set here: the record decides, a clip it does not name
     * being off, which is what an import writes (no importer turns either on). So what the clip editor turns off stays
     * off through every import. The same instance when that is how the import wrote it.
     */
    public Clip apply(String name, Clip clip) {
        ClipFlags flags = flags(name);
        if (clip.enableRootMotion() == flags.enableRootMotion() && clip.forceRootLock() == flags.forceRootLock()) {
            return clip;
        }
        return clip.withRootMotionEnabled(flags.enableRootMotion()).withForceRootLock(flags.forceRootLock());
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        byClip.forEach((name, flags) -> {
            CompoundTag each = new CompoundTag();
            if (flags.enableRootMotion()) {
                each.putBoolean("enableRootMotion", true);
            }
            if (flags.forceRootLock()) {
                each.putBoolean("forceRootLock", true);
            }
            tag.put(name, each);
        });
        return tag;
    }

    public static SourceClipSettings fromTag(CompoundTag tag) {
        TreeMap<String, ClipFlags> read = new TreeMap<>();
        for (String name : tag.getAllKeys()) {
            if (tag.contains(name, Tag.TAG_COMPOUND)) {
                CompoundTag each = tag.getCompound(name);
                read.put(name, new ClipFlags(each.getBoolean("enableRootMotion"), each.getBoolean("forceRootLock")));
            }
        }
        return new SourceClipSettings(read);
    }
}
