package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import org.jetbrains.annotations.Nullable;

/**
 * Which rig a blueprint is authored against, answered in one place for the editor parts that need it:
 *
 * <ol>
 *   <li>the blueprint's Target Skeleton when it names one — Unreal's {@code UAnimBlueprint::TargetSkeleton}, and the
 *       only way to reach a rig that per-bone tables have been added to, since a Source Model always imports the
 *       untouchable {@code cache/} original;
 *   <li>otherwise the rig the preview subject brings (the Source Model's imported skeleton, or the first pose source in
 *       the Preview Prefab), which is what blueprints used before Target Skeleton existed;
 *   <li>otherwise nothing: legal, but it cannot be checked against a skeleton and nothing that needs one should
 *       appear.
 * </ol>
 *
 * <p>Editor-only. At runtime a graph is bound to the skeleton the prefab's {@code AnimationBlueprintComponent} names;
 * neither field reaches the IR.
 */
public final class AbpRig {

    private AbpRig() {}

    /**
     * One-slot cache of the last resolution, keyed on the two references the answer depends on. It is asked from a UI
     * tick, every bone-field update and every graph change, and with a blank Target Skeleton (the default) resolving
     * lists the source's cache directory ({@code PrefabBuilder.skeletonRefOf}): a filesystem call twenty times a second
     * while a Skeleton pane is open.
     *
     * <p>Keyed on the refs rather than the blueprint, so pointing the blueprint elsewhere invalidates it by
     * construction. One entry is enough because the editor looks at one blueprint at a time.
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
        String key = blueprint.targetSkeleton() + " -> " + blueprint.previewSubject();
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
        String ref = PreviewRig.skeletonRefOf(blueprint.previewSubject());
        return ref.isEmpty() ? null : AssetLookup.findByRef(SkeletonResource.INSTANCE, ref);
    }

    /**
     * What to call the rig on screen: the Target Skeleton's name, or the preview subject's, or
     * {@code ""} when neither resolves.
     */
    public static String nameOf(@Nullable AnimationBlueprint blueprint) {
        if (blueprint == null) {
            return "";
        }
        if (!blueprint.targetSkeleton().isEmpty()) {
            return AssetLookup.displayName(blueprint.targetSkeleton());
        }
        return PreviewSubjects.displayName(blueprint.previewSubject());
    }
}
