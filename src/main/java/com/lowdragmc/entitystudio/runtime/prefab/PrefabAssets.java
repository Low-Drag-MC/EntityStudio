package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;


/**
 * How a prefab component finds the assets it references — installed from above, never reached for
 * from below.
 *
 * <p>The components live in {@code client/prefab} and the asset library lives in
 * {@code gui/editor/resource}, so a component that called {@code AssetLookup} directly would make
 * every renderer depend on the editor. That is the same inversion {@link ESComponents} already
 * applies to the component registry, and for the same reason: the layer that owns the data must not
 * have to know the layer that indexes it.
 *
 * <p>Unresolved is not an error — a prefab may reference an asset this client does not have
 * installed, and the right answer is to degrade (bind pose, no mesh) rather than to throw.
 */
public final class PrefabAssets {

    public interface Resolver {
        @Nullable
        Mesh mesh(String ref);

        @Nullable
        MaterialData material(String ref);

        @Nullable
        Clip clip(String ref);

        @Nullable
        Skeleton skeleton(String ref);

        @Nullable
        BlendSpace blendSpace(String ref);

        /**
         * The compiled-IR segment of a blueprint asset — never the editor document.
         *
         * <p>The identity of the returned tag changes when the asset is re-saved, which is what
         * lets a component notice an edit without diffing anything.
         */
        @Nullable
        CompoundTag blueprintIr(String ref);

        /**
         * The Event Graph segment of a blueprint asset — a KilaGraph blueprint's graph model.
         *
         * <p>Separate from {@link #blueprintIr} because it is a different <i>kind</i> of thing: the
         * IR is EntityStudio's own compiled form of the pose graph, while this is a graph model that
         * KilaGraph's interpreter walks. Keeping them apart is also what stops a world entity from
         * silently running no Event Graph at all — the failure mode when one asset segment quietly
         * fails to reach the runtime is nothing happening, with nothing to see.
         *
         * <p>Identity changes when the asset is re-saved, same as the IR, which is what lets a
         * component notice an edit without diffing.
         */
        @Nullable
        CompoundTag blueprintEventGraph(String ref);

        /** The shared template tree of a prefab. Callers copy it; they never mutate it. */
        @Nullable
        ESObject prefabTemplate(String ref);

        /** Human-readable form of a reference, for labels. The raw reference is a fine fallback. */
        default String displayName(String ref) {
            return ref;
        }
    }

    /** Answers nothing — what a headless host without an asset library sees. */
    private static final Resolver NONE = new Resolver() {
        @Nullable
        @Override
        public Mesh mesh(String ref) {
            return null;
        }

        @Nullable
        @Override
        public MaterialData material(String ref) {
            return null;
        }

        @Nullable
        @Override
        public Clip clip(String ref) {
            return null;
        }

        @Nullable
        @Override
        public Skeleton skeleton(String ref) {
            return null;
        }

        @Nullable
        @Override
        public BlendSpace blendSpace(String ref) {
            return null;
        }

        @Nullable
        @Override
        public CompoundTag blueprintIr(String ref) {
            return null;
        }

        @Nullable
        @Override
        public CompoundTag blueprintEventGraph(String ref) {
            return null;
        }

        @Nullable
        @Override
        public ESObject prefabTemplate(String ref) {
            return null;
        }

    };

    private static Resolver resolver = NONE;

    private PrefabAssets() {
    }

    public static void install(Resolver newResolver) {
        resolver = newResolver == null ? NONE : newResolver;
    }

    /**
     * The resolver in force, so a caller that installs one temporarily can put the old one back.
     *
     * <p>Only tests need this: a GameTest that wants a component to resolve a skeleton has to stand
     * in for the asset library, and leaving its stub installed would poison every test after it.
     */
    public static Resolver resolver() {
        return resolver;
    }

    @Nullable
    public static Mesh mesh(String ref) {
        return isBlank(ref) ? null : resolver.mesh(ref);
    }

    @Nullable
    public static MaterialData material(String ref) {
        return isBlank(ref) ? null : resolver.material(ref);
    }

    @Nullable
    public static Clip clip(String ref) {
        return isBlank(ref) ? null : resolver.clip(ref);
    }

    @Nullable
    public static Skeleton skeleton(String ref) {
        return isBlank(ref) ? null : resolver.skeleton(ref);
    }

    @Nullable
    public static BlendSpace blendSpace(String ref) {
        return isBlank(ref) ? null : resolver.blendSpace(ref);
    }

    @Nullable
    public static CompoundTag blueprintIr(String ref) {
        return isBlank(ref) ? null : resolver.blueprintIr(ref);
    }

    @Nullable
    public static CompoundTag blueprintEventGraph(String ref) {
        return isBlank(ref) ? null : resolver.blueprintEventGraph(ref);
    }

    /** A fresh instance of the named prefab — a deep copy, so it has its own mutable state. */
    @Nullable
    public static ESObject instantiatePrefab(String ref) {
        if (isBlank(ref)) {
            return null;
        }
        ESObject template = resolver.prefabTemplate(ref);
        return template == null ? null : template.deepCopy();
    }

    public static String displayName(@Nullable String ref) {
        return isBlank(ref) ? "" : resolver.displayName(ref);
    }

    private static boolean isBlank(@Nullable String ref) {
        return ref == null || ref.isEmpty();
    }
}
