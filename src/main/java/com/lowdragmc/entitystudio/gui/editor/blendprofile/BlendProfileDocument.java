package com.lowdragmc.entitystudio.gui.editor.blendprofile;

import com.lowdragmc.entitystudio.core.animgraph.BlendProfile;
import com.lowdragmc.entitystudio.core.animgraph.BlendProfileMode;
import com.lowdragmc.entitystudio.runtime.asset.BlendProfileCodec;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The edit-time form of a {@link BlendProfile}: mutable, so bones can be given values one at a time,
 * while the asset the runtime binds is immutable. Same split as {@code BlendSpaceDocument} and the
 * Animation Blueprint's document.
 *
 * <h2>Why entries are a list and not a map</h2>
 *
 * <p>Because {@link BlendProfile#expand} applies them <b>in order</b> and later ones win. "The whole
 * arm at 1, the hand back at 0" is two overlapping entries and only says what the author means if
 * the second one is second. A map keyed by bone would hold the same numbers and lose that, and the
 * loss would show up as a hand that moves with the layer — a plausible pose, not an error.
 *
 * <p>{@link #version()} / {@link #snapshot()} / {@link #restore} are the clip editor's undo
 * contract: history entries are whole-document snapshots rather than inverse operations, because
 * a single click here can add an entry, reorder nothing and change a mode, and hand-written
 * inverses for that are how an undo stack comes to disagree with the document it is undoing.
 */
public class BlendProfileDocument {

    /** One bone's authored value while it is being edited. */
    public static final class Entry {
        public String bone;
        public float scale;
        public boolean includeChildren;

        public Entry(String bone, float scale, boolean includeChildren) {
            this.bone = bone;
            this.scale = scale;
            this.includeChildren = includeChildren;
        }
    }

    private String name;
    private BlendProfileMode mode = BlendProfileMode.BLEND_MASK;
    private String previewSource = "";
    private final List<Entry> entries = new ArrayList<>();
    /** Bumped by every mutation; the editor's dirty flag and undo both compare it. */
    private int version;

    public BlendProfileDocument(String name) {
        this.name = name == null ? "" : name;
    }

    public static BlendProfileDocument fromAsset(BlendProfile profile) {
        BlendProfileDocument document = new BlendProfileDocument(profile.name());
        document.mode = profile.mode();
        document.previewSource = profile.previewSource();
        for (BlendProfile.Entry entry : profile.entries()) {
            document.entries.add(new Entry(entry.bone(), entry.scale(), entry.includeChildren()));
        }
        return document;
    }

    /** Snapshot for binding, previewing and saving — the same value in all three cases. */
    public BlendProfile toAsset() {
        List<BlendProfile.Entry> assetEntries = new ArrayList<>(entries.size());
        for (Entry entry : entries) {
            assetEntries.add(new BlendProfile.Entry(entry.bone, entry.scale, entry.includeChildren));
        }
        return new BlendProfile(name, mode, assetEntries, previewSource);
    }

    // ------------------------------------------------------------------ undo

    public int version() {
        return version;
    }

    /**
     * ⚠️ Through the codec rather than a hand-written copy. The codec is the one description of what
     * this document <i>is</i>, so a field added later cannot be forgotten here and start silently
     * surviving undo.
     */
    public CompoundTag snapshot() {
        return BlendProfileCodec.write(toAsset());
    }

    public void restore(CompoundTag snapshot) {
        BlendProfile profile = BlendProfileCodec.read(snapshot);
        name = profile.name();
        mode = profile.mode();
        previewSource = profile.previewSource();
        entries.clear();
        for (BlendProfile.Entry entry : profile.entries()) {
            entries.add(new Entry(entry.bone(), entry.scale(), entry.includeChildren()));
        }
        version++;
    }

    private void changed() {
        version++;
    }

    // ------------------------------------------------------------------ fields

    public String name() {
        return name;
    }

    public void setName(String value) {
        String next = value == null ? "" : value;
        if (!next.equals(name)) {
            name = next;
            changed();
        }
    }

    public BlendProfileMode mode() {
        return mode;
    }

    /**
     * ⚠️ Changing the mode changes what every <b>unlisted</b> bone is worth (0 for a mask, 1 for the
     * two factors), so it silently reinterprets the whole rig. The entries are deliberately left
     * alone: they are the bones the author actually spoke about, and rewriting them would destroy
     * the work to make one number look unchanged.
     */
    public void setMode(BlendProfileMode value) {
        if (value != null && value != mode) {
            mode = value;
            changed();
        }
    }

    public String previewSource() {
        return previewSource;
    }

    public void setPreviewSource(@Nullable String value) {
        String next = value == null ? "" : value;
        if (!next.equals(previewSource)) {
            previewSource = next;
            changed();
        }
    }

    /** Live list — mutate through the methods below so the version keeps up. */
    public List<Entry> entries() {
        return entries;
    }

    @Nullable
    public Entry entryFor(String bone) {
        // the LAST one, because that is the one expand() ends up applying to the bone itself
        Entry found = null;
        for (Entry entry : entries) {
            if (entry.bone.equals(bone)) {
                found = entry;
            }
        }
        return found;
    }

    /** What this bone is worth today: its own entry, or the mode's default. */
    public float scaleOf(String bone) {
        Entry entry = entryFor(bone);
        return entry == null ? mode.defaultScale() : entry.scale;
    }

    public boolean hasEntry(String bone) {
        return entryFor(bone) != null;
    }

    /**
     * Gives a bone a value, adding an entry or updating the one it already has.
     *
     * <p>Updating in place rather than appending: appending would work — a later entry wins — but
     * a profile would then grow one entry per edit, and an author who set the same bone five times
     * would save five entries whose first four do nothing.
     */
    public Entry set(String bone, float scale, boolean includeChildren) {
        Entry entry = entryFor(bone);
        if (entry == null) {
            entry = new Entry(bone, scale, includeChildren);
            entries.add(entry);
        } else {
            entry.scale = scale;
            entry.includeChildren = includeChildren;
        }
        changed();
        return entry;
    }

    public void setScale(String bone, float scale) {
        Entry entry = entryFor(bone);
        if (entry == null) {
            set(bone, scale, false);
            return;
        }
        if (entry.scale != scale) {
            entry.scale = scale;
            changed();
        }
    }

    public void setIncludeChildren(String bone, boolean includeChildren) {
        Entry entry = entryFor(bone);
        if (entry == null) {
            set(bone, mode.defaultScale(), includeChildren);
            return;
        }
        if (entry.includeChildren != includeChildren) {
            entry.includeChildren = includeChildren;
            changed();
        }
    }

    /** Drops every entry naming this bone, so it falls back to the mode's default. */
    public void remove(String bone) {
        if (entries.removeIf(entry -> entry.bone.equals(bone))) {
            changed();
        }
    }

    public void clear() {
        if (!entries.isEmpty()) {
            entries.clear();
            changed();
        }
    }

    /**
     * Moves an entry one place later, so it wins over the one it passed.
     *
     * <p>Exposed because the order <i>is</i> the semantics and an author who cannot see or change it
     * has no way to express "the arm, except the hand" — see the class comment.
     */
    public void moveLater(Entry entry) {
        int at = entries.indexOf(entry);
        if (at >= 0 && at < entries.size() - 1) {
            entries.set(at, entries.get(at + 1));
            entries.set(at + 1, entry);
            changed();
        }
    }

    public void moveEarlier(Entry entry) {
        int at = entries.indexOf(entry);
        if (at > 0) {
            entries.set(at, entries.get(at - 1));
            entries.set(at - 1, entry);
            changed();
        }
    }
}
