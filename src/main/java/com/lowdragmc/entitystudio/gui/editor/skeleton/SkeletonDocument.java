package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.skeleton.TranslationRetarget;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * The edit-time form of a {@link Skeleton}.
 *
 * <p>The joints are not editable, on purpose: a rig's hierarchy and bind pose are import products. Unreal's Skeleton
 * editor does not edit them either (the plugin that does, Skeletal Mesh Editing Tools, has to rewrite every mesh's
 * inverse bind matrices). What is editable is what Unreal's Skeleton asset owns: the per-bone tables, and which model
 * to look at them on.
 *
 * <p>A base {@link Skeleton} plus a mutable table map rather than copied fields, so the immutable half cannot drift:
 * {@link #toAsset()} is the base with the tables swapped in.
 *
 * <p>{@link #version()} / {@link #snapshot()} / {@link #restore} are the clip editor's undo contract: history entries
 * are whole-document snapshots rather than inverse operations.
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
         * This table in its immutable asset form. Per table, not per document: going through {@link #toAsset()} for
         * one table rebuilt the whole rig around it (joints re-validated and cloned, bind pose copied) on a path that
         * runs once per keystroke.
         */
        BlendProfile toAsset(String name) {
            List<BlendProfile.Entry> boneEntries = new ArrayList<>(entries.size());
            for (Entry boneEntry : entries) {
                boneEntries.add(new BlendProfile.Entry(boneEntry.bone, boneEntry.scale, boneEntry.includeChildren));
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
    /** Explicit compatible source skeletons (Unreal's {@code USkeleton::CompatibleSkeletons}). */
    private final List<String> compatibleWith = new ArrayList<>();
    /** Per-joint translation retargeting mode, indexed by {@link Skeleton#indexOf}. */
    private final TranslationRetarget[] translationRetarget;
    /**
     * What the editor shows this rig on. Not part of the asset and not part of undo: a view setting the library's
     * editor sidecar keeps ({@code EditorMeta}), filled on open and written through on change, so choosing it does not
     * dirty the document.
     */
    private PreviewSubject previewSubject = PreviewSubject.NONE;
    /** Bumped by every mutation; the editor's dirty flag and undo both compare it. */
    private int version;

    public SkeletonDocument(Skeleton base) {
        this.base = base;
        for (var entry : base.profiles().entrySet()) {
            Profile profile = new Profile(entry.getValue().mode());
            for (BlendProfile.Entry boneEntry : entry.getValue().entries()) {
                profile.entries.add(new Entry(boneEntry.bone(), boneEntry.scale(), boneEntry.includeChildren()));
            }
            profiles.put(entry.getKey(), profile);
        }
        compatibleWith.addAll(base.compatibleWith());
        translationRetarget = base.translationRetargets();
    }

    /** The rig itself: what the bone tree lists and what a table expands against. */
    public Skeleton skeleton() {
        return base;
    }

    /** Snapshot for saving and for previewing: the base rig with the edited tables and retargeting settings on it. */
    public Skeleton toAsset() {
        Map<String, BlendProfile> assetProfiles = new LinkedHashMap<>();
        for (var entry : profiles.entrySet()) {
            assetProfiles.put(entry.getKey(), entry.getValue().toAsset(entry.getKey()));
        }
        return base.withMetadata(assetProfiles, compatibleWith, translationRetarget);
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
     * Through the codec rather than a hand-written copy: the codec is the one description of a skeleton, so a field
     * added later cannot be forgotten here and silently survive undo.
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
                profile.entries.add(new Entry(boneEntry.bone(), boneEntry.scale(), boneEntry.includeChildren()));
            }
            profiles.put(entry.getKey(), profile);
        }
        compatibleWith.clear();
        compatibleWith.addAll(restored.compatibleWith());
        TranslationRetarget[] restoredModes = restored.translationRetargets();
        int copyLen = Math.min(translationRetarget.length, restoredModes.length);
        System.arraycopy(restoredModes, 0, translationRetarget, 0, copyLen);
        if (copyLen < translationRetarget.length) {
            Arrays.fill(translationRetarget, copyLen, translationRetarget.length, TranslationRetarget.ANIMATION);
        }
        version++;
    }

    // ------------------------------------------------------------------ compatible skeletons & retargeting

    public List<String> compatibleWith() {
        return List.copyOf(compatibleWith);
    }

    public boolean addCompatibleSkeleton(@Nullable String ref) {
        if (ref == null || ref.isEmpty() || compatibleWith.contains(ref)) {
            return false;
        }
        compatibleWith.add(ref);
        changed();
        return true;
    }

    public boolean removeCompatibleSkeleton(@Nullable String ref) {
        if (ref == null || !compatibleWith.remove(ref)) {
            return false;
        }
        changed();
        return true;
    }

    public TranslationRetarget translationRetarget(int joint) {
        return joint >= 0 && joint < translationRetarget.length
                ? translationRetarget[joint]
                : TranslationRetarget.ANIMATION;
    }

    public TranslationRetarget translationRetarget(@Nullable String bone) {
        return bone == null ? TranslationRetarget.ANIMATION : translationRetarget(base.indexOf(bone));
    }

    /**
     * Sets the translation retargeting mode for {@code bone} (and optionally all its descendants).
     */
    public void setTranslationRetarget(@Nullable String bone, TranslationRetarget mode, boolean includeChildren) {
        if (bone == null || mode == null) {
            return;
        }
        int root = base.indexOf(bone);
        if (root < 0) {
            return;
        }
        boolean dirty = false;
        if (translationRetarget[root] != mode) {
            translationRetarget[root] = mode;
            dirty = true;
        }
        if (includeChildren) {
            // topological order: every descendant appears after root
            boolean[] inSubtree = new boolean[base.jointCount()];
            inSubtree[root] = true;
            for (int i = root + 1; i < base.jointCount(); i++) {
                int p = base.joint(i).parent();
                if (p >= 0 && inSubtree[p]) {
                    inSubtree[i] = true;
                    if (translationRetarget[i] != mode) {
                        translationRetarget[i] = mode;
                        dirty = true;
                    }
                }
            }
        }
        if (dirty) {
            changed();
        }
    }

    private void changed() {
        version++;
    }

    // ------------------------------------------------------------------ preview model

    public PreviewSubject previewSubject() {
        return previewSubject;
    }

    /** Fills the preview subject in only when none is set yet (opening a tab); see {@link #previewSubject}. */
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
        // unique because a graph names a table: with two of one name, which one a layer reads would depend on map
        // order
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
     * Renames a table, keeping its position in the list. Graphs name these, and the rename does not follow into the
     * blueprints that reference it: they report "blend profile not on this skeleton" at bind time. Refused when the new
     * name is taken, so a rename can never merge two tables.
     *
     * @return true when the rename happened
     */
    public boolean renameProfile(String from, String to) {
        String next = to == null ? "" : to.trim();
        if (next.isEmpty() || from.equals(next) || !profiles.containsKey(from) || profiles.containsKey(next)) {
            return false;
        }
        // rebuilt rather than put/remove, which would move the entry to the end; the order is what the editor lists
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
        // the last one, which is the one expand() ends up applying to the bone itself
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
     * Gives a bone a value, adding an entry or updating the one it already has. In place rather than appending (which
     * would work, since a later entry wins), or the table would grow one dead entry per edit.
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
                // At the weight the bone already has, not the mode's default: a bone with no entry may inherit from
                // an ancestor's subtree entry. Creating at the default made ticking "Include Children" on such a
                // bone in a mask append an entry at 0, which (later entries win) dropped the bone and its whole
                // subtree from 1 to 0.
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
     * The weight this bone ends up with under a table, what the editor draws beside it. Through the same
     * {@link BlendProfile#expand} the runtime binds with, so what it shows and what it is cannot differ.
     */
    public float weightOf(String profileName, String bone) {
        Profile profile = profiles.get(profileName);
        int joint = base.indexOf(bone);
        if (profile == null || joint < 0) {
            return profile == null ? 0f : profile.mode.defaultScale();
        }
        return profile.toAsset(profileName).expand(base, null)[joint];
    }

    /** Drops every entry naming this bone, so it inherits again (an ancestor's subtree entry or the mode's default). */
    public void remove(String profileName, String bone) {
        Profile profile = profiles.get(profileName);
        if (profile != null && profile.entries.removeIf(entry -> entry.bone.equals(bone))) {
            changed();
        }
    }

    /**
     * Moves an entry one place later, so it wins over the one it passed. Exposed because order is the semantics:
     * without it there is no way to express "the arm, except the hand".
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
