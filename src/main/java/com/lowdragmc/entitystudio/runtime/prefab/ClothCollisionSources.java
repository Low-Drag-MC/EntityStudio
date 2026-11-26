package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.cloth.ClothBones;
import com.lowdragmc.entitystudio.core.cloth.ClothColliderSource;
import com.lowdragmc.entitystudio.core.cloth.ClothColliders;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;

/**
 * Other renderers' physics assets a renderer's cloth collides with as well as its own: each source renderer's spheres,
 * capsules and tapered capsules, where that renderer's bones are. Kept on the renderer, so they last while its cloth is
 * built anew.
 *
 * <p>Two halves, as the cloth's: {@link #capture} on the render thread reads where each source's bones are, into the
 * cloth's simulation space; {@link #collect} on the cloth's worker places the shapes on them. A source's bones are read
 * as its renderer has them when this cloth's frame starts — the pose its own source last left, so a frame behind when
 * that source runs after this one.
 *
 * @implNote Unreal's {@code AddClothCollisionSource} / {@code RemoveClothCollisionSources} /
 *     {@code RemoveClothCollisionSource} / {@code ResetClothCollisionSources}
 *     ({@code SkeletalMeshComponentPhysics.cpp:3318-3414}) and {@code FClothCollisionSource::ExtractCollisions}
 *     ({@code :173-292}), which takes only spheres, capsules and tapered capsules from the other component's asset.
 *     Unreal makes the cloth's tick wait for the source's, so its bones are this frame's; here the frame's components
 *     run side by side. Unreal holds the source component weakly ({@code :175-180}) and drops the ones gone in its
 *     removes; here they are dropped as they are found gone, each frame too.
 */
final class ClothCollisionSources implements ClothSimulation.ColliderProvider {

    private static final String[] NO_NAMES = new String[0];
    private static final Matrix4f[] NO_MATRICES = new Matrix4f[0];
    private static final Matrix4fc IDENTITY = new Matrix4f();

    private static final class Source {
        /** Not held: a renderer taken away or its body gone is dropped from here, as Unreal's weak pointer lets go */
        final WeakReference<SkinnedMeshRendererComponent> renderer;

        final String physicsAsset;

        @Nullable
        PhysicsAsset resolved;

        int generation = Integer.MIN_VALUE;

        @Nullable
        ClothColliderSource shapes;

        @Nullable
        Mesh laidOutFor;

        Matrix4f[] matrices = NO_MATRICES;
        ClothBones bones = ClothBones.of(NO_NAMES, NO_MATRICES);
        /** Its bones were read this frame */
        boolean ready;

        Source(SkinnedMeshRendererComponent renderer, String physicsAsset) {
            this.renderer = new WeakReference<>(renderer);
            this.physicsAsset = physicsAsset;
        }

        /** The renderer, or null once it is gone: collected, destroyed, or on no tree any more. */
        @Nullable
        SkinnedMeshRendererComponent live() {
            SkinnedMeshRendererComponent held = renderer.get();
            if (held == null || held.isDestroyed()) {
                return null;
            }
            ESObject owner = held.owner();
            return owner == null || owner.tree() == null ? null : held;
        }
    }

    private final List<Source> sources = new ArrayList<>(0);
    /** Moves whenever the shapes there are change: a cloth hands the list to its simulation again, starting afresh */
    private int version;

    private final Matrix4f sourceToSim = new Matrix4f();
    private final Quaternionf turn = new Quaternionf();

    /** Adds {@code renderer}'s bones carrying {@code physicsAsset}'s shapes; a pair already there is not added twice. */
    void add(SkinnedMeshRendererComponent renderer, String physicsAsset) {
        purge();
        for (Source source : sources) {
            if (source.renderer.get() == renderer && source.physicsAsset.equals(physicsAsset)) {
                return;
            }
        }
        sources.add(new Source(renderer, physicsAsset));
        version++;
    }

    /** Takes away every pair of {@code renderer}'s, and any whose renderer is gone. */
    void remove(SkinnedMeshRendererComponent renderer) {
        purge();
        if (sources.removeIf(source -> source.renderer.get() == renderer)) {
            version++;
        }
    }

    /** Takes away the one pair, and any whose renderer is gone. */
    void remove(SkinnedMeshRendererComponent renderer, String physicsAsset) {
        purge();
        if (sources.removeIf(source -> source.renderer.get() == renderer && source.physicsAsset.equals(physicsAsset))) {
            version++;
        }
    }

    /**
     * Drops the pairs whose renderer is gone, as Unreal's removes do ({@code SkeletalMeshComponentPhysics.cpp:3353,3373}).
     */
    private void purge() {
        if (sources.removeIf(source -> source.live() == null)) {
            version++;
        }
    }

    void clear() {
        if (!sources.isEmpty()) {
            sources.clear();
            version++;
        }
    }

    boolean isEmpty() {
        return sources.isEmpty();
    }

    int size() {
        return sources.size();
    }

    int version() {
        return version;
    }

    /** Reads each physics asset's shapes again on the next capture: one changed in place. */
    void refresh() {
        for (Source source : sources) {
            source.generation = Integer.MIN_VALUE;
            source.resolved = null;
        }
    }

    /**
     * Render thread, before the frame's work leaves it: each source's bones as its renderer has them now, carried into
     * the simulation space {@code frame} describes, and its physics asset looked up again after a reload. A source
     * whose renderer is gone — destroyed, or on no tree any more — is dropped; one whose renderer has no bones, or no
     * such asset, adds nothing this frame.
     *
     * @param ownTree the cloth's own tree, whose space {@code frame} carries into the simulation's
     */
    void capture(PostPoseFrame frame, @Nullable PrefabInstance ownTree, ESAssets assets) {
        int generation = ESAssets.reloadGeneration();
        for (int s = 0; s < sources.size(); s++) {
            Source source = sources.get(s);
            source.ready = false;
            SkinnedMeshRendererComponent renderer = source.live();
            if (renderer == null) {
                // its body gone: not collided with at the level's zero where its bones were left, and let go of
                sources.remove(s--);
                version++;
                continue;
            }
            // looked up again after a reload, and every frame until it is there: an asset still loading is not missing
            if (source.generation != generation || source.shapes == null) {
                source.generation = generation;
                PhysicsAsset asset = source.physicsAsset.isEmpty()
                        ? null
                        : assets.get(ESAssetKinds.PHYSICS_ASSET, source.physicsAsset);
                if (asset != source.resolved || source.shapes == null && asset != null) {
                    source.resolved = asset;
                    source.shapes = asset == null ? null : new ClothColliderSource(asset, true);
                    version++;
                }
            }
            ESObject owner = renderer.owner();
            Mesh mesh = renderer.mesh();
            Matrix4f[] bones = source.shapes == null || owner == null ? null : renderer.boneMatrices();
            if (bones == null || mesh == null) {
                continue;
            }
            if (source.laidOutFor != mesh || source.matrices.length != bones.length) {
                String[] names = new String[bones.length];
                Matrix4f[] matrices = new Matrix4f[bones.length];
                for (int i = 0; i < names.length; i++) {
                    names[i] = i < mesh.skinJointCount() ? mesh.skinJointName(i) : "";
                    matrices[i] = new Matrix4f();
                }
                source.laidOutFor = mesh;
                source.matrices = matrices;
                source.bones = ClothBones.of(names, matrices);
            }
            PrefabInstance tree = owner.tree();
            if (tree == ownTree) {
                sourceToSim.set(frame.treeToSim);
            } else if (tree == null || tree.host() == null && !tree.isPlaced()) {
                // a tree in no level stands at the level's zero
                sourceToSim.translation((float) -frame.originX, (float) -frame.originY, (float) -frame.originZ);
            } else {
                tree.hostToWorld(sourceToSim, frame.partialTicks, frame.originX, frame.originY, frame.originZ, turn);
            }
            for (int i = 0; i < bones.length; i++) {
                sourceToSim.mul(bones[i], source.matrices[i]);
            }
            source.ready = true;
        }
    }

    /** The cloth's worker: every source's shapes where its bones were read, one place each, empty when not read. */
    @Override
    public void collect(ClothBones bones, Matrix4fc modelToSim, ClothColliders out) {
        for (int s = 0; s < sources.size(); s++) {
            Source source = sources.get(s);
            ClothColliderSource shapes = source.shapes;
            if (shapes == null) {
                continue;
            }
            if (!source.ready) {
                for (int i = 0; i < shapes.shapeCount(); i++) {
                    out.skip();
                }
                continue;
            }
            shapes.place(source.bones, IDENTITY, out);
        }
    }
}
