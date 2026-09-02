package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which rig a blueprint is being authored against</b> — the one question three different parts of
 * the editor were each answering for themselves.
 *
 * <p>The answer, in order:
 *
 * <ol>
 *   <li>the blueprint's <b>Target Skeleton</b> when it names one — Unreal's
 *       {@code UAnimBlueprint::TargetSkeleton}, and the only way to reach a rig that per-bone tables
 *       have been added to, since a Source Model always imports the untouchable {@code cache/}
 *       original;</li>
 *   <li>otherwise the rig the <b>Preview Model</b> imported, which is what every blueprint used
 *       before that field existed;</li>
 *   <li>otherwise <b>nothing</b>. A blueprint with neither is perfectly legal — it just cannot be
 *       checked against a skeleton, and nothing that depends on one should appear.</li>
 * </ol>
 *
 * <p>⚠️ This is <b>editor-only</b>. At runtime a graph is bound to whatever skeleton the prefab's
 * {@code AnimationBlueprintComponent} names, and neither field here reaches the IR.
 */
public final class AbpRig {

    private AbpRig() {
    }

    /**
     * What the last resolution was asked and what it answered.
     *
     * <p>⚠️ ONE slot, keyed on the two references the answer depends on. This is asked from a UI
     * tick, from every value update of a bone field, and from every graph change — and when the
     * Target Skeleton is blank, which is the default, resolving does a real
     * {@code listFiles} on the source's cache directory ({@code PrefabBuilder.skeletonRefOf}). That
     * is a filesystem syscall twenty times a second for as long as a Skeleton pane is open.
     *
     * <p>Keyed on the refs rather than on the blueprint, so re-importing a source or pointing the
     * blueprint elsewhere invalidates it by construction. A one-entry cache is enough because the
     * editor looks at one blueprint at a time, and a miss is only as expensive as no cache at all.
     */
    private static String cachedKey = null;
    @Nullable
    private static Skeleton cachedRig;

    /** @return the rig this blueprint is authored against, or null when it names none. */
    @Nullable
    public static Skeleton of(@Nullable AnimationBlueprint blueprint) {
        if (blueprint == null) {
            return null;
        }
        String key = blueprint.targetSkeleton() + " -> " + blueprint.previewSource();
        if (key.equals(cachedKey)) {
            return cachedRig;
        }
        Skeleton resolved = resolve(blueprint);
        cachedKey = key;
        cachedRig = resolved;
        return resolved;
    }

    /**
     * Drops the cache — after an import or a save, when the same reference may resolve to a
     * different asset.
     */
    public static void invalidate() {
        cachedKey = null;
        cachedRig = null;
    }

    @Nullable
    private static Skeleton resolve(AnimationBlueprint blueprint) {
        if (!blueprint.targetSkeleton().isEmpty()) {
            return AssetLookup.findByRef(SkeletonResource.INSTANCE, blueprint.targetSkeleton());
        }
        if (blueprint.previewSource().isEmpty()) {
            return null;
        }
        var source = AssetLookup.findByRef(SourceModelResource.INSTANCE, blueprint.previewSource());
        if (source == null) {
            return null;
        }
        String ref = PrefabBuilder.skeletonRefOf(source);
        return ref == null || ref.isEmpty() ? null
                : AssetLookup.findByRef(SkeletonResource.INSTANCE, ref);
    }

    /**
     * What to call the rig on screen: the Target Skeleton's name, or the Preview Model's, or
     * {@code ""} when neither resolves.
     */
    public static String nameOf(@Nullable AnimationBlueprint blueprint) {
        if (blueprint == null) {
            return "";
        }
        if (!blueprint.targetSkeleton().isEmpty()) {
            return AssetLookup.displayName(blueprint.targetSkeleton());
        }
        return blueprint.previewSource().isEmpty() ? ""
                : AssetLookup.displayName(blueprint.previewSource());
    }
}
