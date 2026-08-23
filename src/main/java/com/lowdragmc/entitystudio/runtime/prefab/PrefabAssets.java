package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * How a prefab tree finds the assets it references — installed from above, never reached for from
 * below, and <b>never the same answer on both sides</b>.
 *
 * <p>The library lives in {@code gui/editor/resource} and the things that need it live below, so a
 * component that called {@code AssetLookup} directly would make every renderer depend on the editor.
 * That is the same inversion {@link ESComponents} applies to the component registry, for the same
 * reason: the layer that owns the data must not have to know the layer that indexes it.
 *
 * <p><b>Two resolvers, not one.</b> A single-player world is one process running both an integrated
 * server and its client, and they must not answer the same question the same way: the client has the
 * whole library, the server deliberately has a subset (no meshes, no materials). A single static
 * resolver cannot express that, which is why there is no way to ask this class for an asset without
 * saying which side is asking. Callers reach a resolver through the tree they are in
 * ({@link PrefabContext#assets()}), so the answer travels with the tree — exactly the argument
 * {@link PrefabContext} already makes about the editor's play gate.
 *
 * <p>Unresolved is not an error — a prefab may reference an asset this side does not have, and the
 * right answer is to degrade (bind pose, no mesh) rather than to throw.
 */
public final class PrefabAssets {

    /**
     * Answers questions about assets for one side.
     *
     * <p>Implementations may assume a non-blank reference: {@link #of} filters those out, because
     * "this slot is unassigned" is not a lookup and every implementation would otherwise repeat the
     * same guard.
     */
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
         */
        @Nullable
        CompoundTag blueprintEventGraph(String ref);

        /**
         * The shared template tree of a prefab. Callers copy it; they never mutate it.
         *
         * <p><b>A {@link net.minecraft.resources.ResourceLocation} while everything above is still a
         * string</b>, and the inconsistency is deliberate rather than half-finished: a prefab is
         * named from outside — by a mount on an entity, by a command, over the network — so its name
         * is part of a contract other things have to be able to write down. The rest are named from
         * <i>inside</i> a prefab by the importer that produced them, and their turn comes with the
         * layout question that goes with it ({@code cache/<uuid>/mesh_0} has no obvious id yet).
         */
        @Nullable
        ESObject prefabTemplate(net.minecraft.resources.ResourceLocation ref);

        /** Human-readable form of a reference, for labels. The raw reference is a fine fallback. */
        default String displayName(String ref) {
            return ref;
        }

        /** A fresh copy of the named prefab, so it has its own mutable state. */
        @Nullable
        default ESObject instantiate(net.minecraft.resources.ResourceLocation ref) {
            ESObject template = prefabTemplate(ref);
            return template == null ? null : template.deepCopy();
        }
    }

    /** Answers nothing — a host with no library, and the resolver of an unplaced tree. */
    public static final Resolver NONE = new Resolver() {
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
        public ESObject prefabTemplate(net.minecraft.resources.ResourceLocation ref) {
            return null;
        }
    };

    private static Resolver client = NONE;
    private static Resolver server = NONE;

    private PrefabAssets() {
    }

    /** The client's library — the editor's, in practice. */
    public static void installClient(@Nullable Resolver resolver) {
        client = resolver == null ? NONE : guard(resolver);
    }

    /** The server's, which is deliberately a subset. */
    public static void installServer(@Nullable Resolver resolver) {
        server = resolver == null ? NONE : guard(resolver);
    }

    public static Resolver client() {
        return client;
    }

    public static Resolver server() {
        return server;
    }

    /**
     * The resolver for one side.
     *
     * <p>The only way to get one, and it takes the side as an argument, because every caller knows
     * which side it is on and the ones that did not were the bug this replaced.
     */
    public static Resolver of(boolean clientSide) {
        return clientSide ? client : server;
    }

    /**
     * Wraps a resolver so a blank reference never reaches it.
     *
     * <p>An unassigned material slot is an empty string, not a missing asset, and asking the library
     * for {@code ""} is at best a wasted lookup and at worst a match on an unnamed provider.
     *
     * <p>Applied once at install, not per lookup: {@code resolve()} runs per component per frame,
     * and a wrapper allocated there would be garbage at exactly the rate the renderer draws.
     */
    private static Resolver guard(Resolver inner) {
        return new Resolver() {
            @Nullable
            @Override
            public Mesh mesh(String ref) {
                return isBlank(ref) ? null : inner.mesh(ref);
            }

            @Nullable
            @Override
            public MaterialData material(String ref) {
                return isBlank(ref) ? null : inner.material(ref);
            }

            @Nullable
            @Override
            public Clip clip(String ref) {
                return isBlank(ref) ? null : inner.clip(ref);
            }

            @Nullable
            @Override
            public Skeleton skeleton(String ref) {
                return isBlank(ref) ? null : inner.skeleton(ref);
            }

            @Nullable
            @Override
            public BlendSpace blendSpace(String ref) {
                return isBlank(ref) ? null : inner.blendSpace(ref);
            }

            @Nullable
            @Override
            public CompoundTag blueprintIr(String ref) {
                return isBlank(ref) ? null : inner.blueprintIr(ref);
            }

            @Nullable
            @Override
            public CompoundTag blueprintEventGraph(String ref) {
                return isBlank(ref) ? null : inner.blueprintEventGraph(ref);
            }

            @Nullable
            @Override
            public ESObject prefabTemplate(net.minecraft.resources.ResourceLocation ref) {
                // no blank filter: a ResourceLocation has no empty value, which is one of the
                // reasons for having made it one
                return ref == null ? null : inner.prefabTemplate(ref);
            }

            @Override
            public String displayName(String ref) {
                return isBlank(ref) ? "" : inner.displayName(ref);
            }
        };
    }

    private static boolean isBlank(@Nullable String ref) {
        return ref == null || ref.isEmpty();
    }
}
