package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The edit-time form of a {@link Skeleton}.
 *
 * <p><b>The joints are not editable and are not meant to be.</b> A rig's hierarchy and bind pose are
 * import products — Unreal's Skeleton editor does not edit them either, and the plugin that does
 * (Skeletal Mesh Editing Tools) has to rewrite every mesh's inverse bind matrices to do it. What is
 * editable here is what Unreal's Skeleton asset owns: the per-bone tables, and which model to look
 * at them on.
 *
 * <p>Held as a base {@link Skeleton} plus a mutable table map, rather than as a pile of copied
 * fields, so the immutable half cannot drift: {@link #toAsset()} is the base with the tables
 * swapped in.
 *
 * <p>{@link #version()} / {@link #snapshot()} / {@link #restore} are the clip editor's undo
 * contract: history entries are whole-document snapshots rather than inverse operations.
 */
public class SkeletonDocument {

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

    /** One table while it is being edited: a mode and an ordered entry list. */
    public static final class Profile {
        public BlendProfileMode mode;
        public final List<Entry> entries = new ArrayList<>();

        /**
         * This table in its immutable asset form.
         *
         * <p>⚠️ Per table, not per document. Asking {@link #toAsset()} for one table rebuilt the
         * whole rig around it — every joint re-validated and cloned and a fresh bind pose copied —
         * on a path that runs once per keystroke.
         */
        BlendProfile toAsset(String name) {
            List<BlendProfile.Entry> boneEntries = new ArrayList<>(entries.size());
            for (Entry boneEntry : entries) {
                boneEntries.add(new BlendProfile.Entry(boneEntry.bone, boneEntry.scale,
                        boneEntry.includeChildren));
            }
            return new BlendProfile(name, mode, boneEntries);
        }

        Profile(BlendProfileMode mode) {
            this.mode = mode;
        }
    }

    /** The joints and bind pose, which this editor never changes. */
    private final Skeleton base;
    /** Name → table, insertion-ordered because the editor lists them and a graph names them. */
    private final Map<String, Profile> profiles = new LinkedHashMap<>();
    /**
     * What the editor shows this rig on. <b>Not part of the asset</b> and not part of undo: a view
     * setting the library's editor sidecar keeps ({@code EditorMeta}), filled on open and written
     * through on change — so choosing it does not dirty the document.
     */
    private PreviewSubject previewSubject = PreviewSubject.NONE;
    /** Bumped by every mutation; the editor's dirty flag and undo both compare it. */
    private int version;

    public SkeletonDocument(Skeleton base) {
        this.base = base;
        for (var entry : base.profiles().entrySet()) {
            Profile profile = new Profile(entry.getValue().mode());
            for (BlendProfile.Entry boneEntry : entry.getValue().entries()) {
                profile.entries.add(new Entry(boneEntry.bone(), boneEntry.scale(),
                        boneEntry.includeChildren()));
            }
            profiles.put(entry.getKey(), profile);
        }
    }

    /** The rig itself — what the bone tree lists and what a table expands against. */
    public Skeleton skeleton() {
        return base;
    }

    /** Snapshot for saving and for previewing: the base rig with the edited tables on it. */
    public Skeleton toAsset() {
        Map<String, BlendProfile> assetProfiles = new LinkedHashMap<>();
        for (var entry : profiles.entrySet()) {
            assetProfiles.put(entry.getKey(), entry.getValue().toAsset(entry.getKey()));
        }
        return base.withProfiles(assetProfiles);
    }

    /** One table in its asset form, without rebuilding the rig around it. */
    @Nullable
    public BlendProfile profileAsset(@Nullable String profileName) {
        Profile profile = profileName == null ? null : profiles.get(profileName);
        return profile == null ? null : profile.toAsset(profileName);
    }

    // ------------------------------------------------------------------ undo

    public int version() {
        return version;
    }

    /**
     * ⚠️ Through the codec rather than a hand-written copy. The codec is the one description of what
     * a skeleton <i>is</i>, so a field added later cannot be forgotten here and start silently
     * surviving undo.
     */
    public CompoundTag snapshot() {
        return SkeletonCodec.write(toAsset());
    }

    public void restore(CompoundTag snapshot) {
        Skeleton restored = SkeletonCodec.read(snapshot);
        profiles.clear();
        for (var entry : restored.profiles().entrySet()) {
            Profile profile = new Profile(entry.getValue().mode());
            for (BlendProfile.Entry boneEntry : entry.getValue().entries()) {
                profile.entries.add(new Entry(boneEntry.bone(), boneEntry.scale(),
                        boneEntry.includeChildren()));
            }
            profiles.put(entry.getKey(), profile);
        }
        version++;
    }

    private void changed() {
        version++;
    }

    // ------------------------------------------------------------------ preview model

    public PreviewSubject previewSubject() {
        return previewSubject;
    }

    /** Fills the preview subject in only when none is set yet — opening a tab; see {@link #previewSubject}. */
    public void setPreviewSubjectIfUnset(@Nullable PreviewSubject subject) {
        if (previewSubject.isEmpty() && subject != null) {
            previewSubject = subject;
        }
    }

    /** No version bump: the subject is a view setting the sidecar keeps, not something Save writes. */
    public void setPreviewSubject(@Nullable PreviewSubject subject) {
        previewSubject = subject == null ? PreviewSubject.NONE : subject;
    }

    // ------------------------------------------------------------------ the tables

    /** Every table's name, in the order a graph would see them listed. */
    public List<String> profileNames() {
        return List.copyOf(profiles.keySet());
    }

    @Nullable
    public Profile profile(String name) {
        return profiles.get(name);
    }

    public boolean hasProfile(String name) {
        return profiles.containsKey(name);
    }

    /**
     * Adds a table under a name nothing else uses.
     *
     * @return the name it actually got, which may carry a numeric suffix
     */
    public String addProfile(String wanted, BlendProfileMode mode) {
        String name = wanted == null || wanted.isBlank() ? "Profile" : wanted.trim();
        // ⚠️ Uniqueness matters more here than it looks: a graph names a table, so two tables of one
        // name would make which one a layer reads depend on map order.
        if (profiles.containsKey(name)) {
            int suffix = 2;
            while (profiles.containsKey(name + " " + suffix)) {
                suffix++;
            }
            name = name + " " + suffix;
        }
        profiles.put(name, new Profile(mode));
        changed();
        return name;
    }

    public void removeProfile(String name) {
        if (profiles.remove(name) != null) {
            changed();
        }
    }

    /**
     * Renames a table, keeping its position in the list.
     *
     * <p>⚠️ <b>Graphs name these.</b> Renaming one here does not follow into the blueprints that
     * reference it — they will report "blend profile not on this skeleton" at bind time, which is
     * the honest outcome but not a silent one. Refused when the new name is taken, so a rename can
     * never merge two tables into one.
     *
     * @return true when the rename happened
     */
    public boolean renameProfile(String from, String to) {
        String next = to == null ? "" : to.trim();
        if (next.isEmpty() || from.equals(next) || !profiles.containsKey(from)
                || profiles.containsKey(next)) {
            return false;
        }
        // rebuilt rather than put/remove: a LinkedHashMap would move the entry to the end, and the
        // order is what the editor lists and what an author navigates by
        Map<String, Profile> rebuilt = new LinkedHashMap<>();
        for (var entry : profiles.entrySet()) {
            rebuilt.put(entry.getKey().equals(from) ? next : entry.getKey(), entry.getValue());
        }
        profiles.clear();
        profiles.putAll(rebuilt);
        changed();
        return true;
    }

    public void setMode(String profileName, BlendProfileMode mode) {
        Profile profile = profiles.get(profileName);
        if (profile != null && mode != null && profile.mode != mode) {
            profile.mode = mode;
            changed();
        }
    }

    // ------------------------------------------------------------------ one table's entries

    @Nullable
    public Entry entryFor(String profileName, String bone) {
        Profile profile = profiles.get(profileName);
        if (profile == null) {
            return null;
        }
        // the LAST one, because that is the one expand() ends up applying to the bone itself
        Entry found = null;
        for (Entry entry : profile.entries) {
            if (entry.bone.equals(bone)) {
                found = entry;
            }
        }
        return found;
    }

    public boolean hasEntry(String profileName, String bone) {
        return entryFor(profileName, bone) != null;
    }

    /** What this bone is worth in that table: its own entry, or the mode's default. */
    public float scaleOf(String profileName, String bone) {
        Profile profile = profiles.get(profileName);
        if (profile == null) {
            return 0f;
        }
        Entry entry = entryFor(profileName, bone);
        return entry == null ? profile.mode.defaultScale() : entry.scale;
    }

    /**
     * Gives a bone a value, adding an entry or updating the one it already has.
     *
     * <p>Updating in place rather than appending: appending would work — a later entry wins — but a
     * table would then grow one entry per edit, and an author who set the same bone five times would
     * save five entries whose first four do nothing.
     */
    public void set(String profileName, String bone, float scale, boolean includeChildren) {
        Profile profile = profiles.get(profileName);
        if (profile == null) {
            return;
        }
        Entry entry = entryFor(profileName, bone);
        if (entry == null) {
            profile.entries.add(new Entry(bone, scale, includeChildren));
        } else {
            entry.scale = scale;
            entry.includeChildren = includeChildren;
        }
        changed();
    }

    public void setScale(String profileName, String bone, float scale) {
        Entry entry = entryFor(profileName, bone);
        if (entry == null) {
            Profile profile = profiles.get(profileName);
            if (profile != null) {
                set(profileName, bone, scale, false);
            }
            return;
        }
        if (entry.scale != scale) {
            entry.scale = scale;
            changed();
        }
    }

    public void setIncludeChildren(String profileName, String bone, boolean includeChildren) {
        Entry entry = entryFor(profileName, bone);
        if (entry == null) {
            Profile profile = profiles.get(profileName);
            if (profile != null) {
                // ⚠️⚠️ At the weight this bone ALREADY HAS, not at the mode's default. A bone with
                // no entry of its own is not necessarily at the default — it inherits from an
                // ancestor's subtree entry, and the details pane says so in words ("Not in this
                // profile — it inherits 1"). Creating at the default meant ticking "Include
                // Children" on such a bone in a mask appended an entry at 0, and since later
                // entries win in BlendProfile.expand, the bone and its whole subtree dropped from
                // 1 to 0. The author asked to INCLUDE the children and got them excluded, with the
                // box they had just ticked as the only visible cause.
                set(profileName, bone, weightOf(profileName, bone), includeChildren);
            }
            return;
        }
        if (entry.includeChildren != includeChildren) {
            entry.includeChildren = includeChildren;
            changed();
        }
    }

    /**
     * The weight this bone currently ends up with under a table — what the editor draws beside it.
     *
     * <p>Through the same {@link BlendProfile#expand} the runtime binds with, so "what it shows" and
     * "what it is" cannot be two different answers. The mode's default is only right for a bone that
     * inherits nothing.
     */
    public float weightOf(String profileName, String bone) {
        Profile profile = profiles.get(profileName);
        int joint = base.indexOf(bone);
        if (profile == null || joint < 0) {
            return profile == null ? 0f : profile.mode.defaultScale();
        }
        return profile.toAsset(profileName).expand(base, null)[joint];
    }

    /** Drops every entry naming this bone, so it falls back to the mode's default. */
    public void remove(String profileName, String bone) {
        Profile profile = profiles.get(profileName);
        if (profile != null && profile.entries.removeIf(entry -> entry.bone.equals(bone))) {
            changed();
        }
    }

    /**
     * Moves an entry one place later, so it wins over the one it passed.
     *
     * <p>Exposed because the order <i>is</i> the semantics and an author who cannot see or change it
     * has no way to express "the arm, except the hand".
     */
    public void moveLater(String profileName, Entry entry) {
        move(profileName, entry, 1);
    }

    public void moveEarlier(String profileName, Entry entry) {
        move(profileName, entry, -1);
    }

    private void move(String profileName, Entry entry, int delta) {
        Profile profile = profiles.get(profileName);
        if (profile == null) {
            return;
        }
        int at = profile.entries.indexOf(entry);
        int to = at + delta;
        if (at < 0 || to < 0 || to >= profile.entries.size()) {
            return;
        }
        profile.entries.set(at, profile.entries.get(to));
        profile.entries.set(to, entry);
        changed();
    }
}
