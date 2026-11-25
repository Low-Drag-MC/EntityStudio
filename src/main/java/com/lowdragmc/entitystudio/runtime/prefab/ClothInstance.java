package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothBones;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothRenderMapping;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * One renderer's cloth, running (doc 72 §4.2, §4.3): its simulation, stepped as a post-pose stage of the pose source
 * that drives the renderer's bones, and what the last step left for drawing.
 *
 * <p><b>Space.</b> What it leaves is in the tree's root space — the space the renderer's bone matrices and so its
 * skinned vertices are in — particles and their normals both, so a drawn vertex is rebuilt from them exactly as
 * {@link ClothRenderMapping#reconstruct} says, with the mesh's scale in that space ({@link #scale()}), and blended with
 * the skinned one. The GPU and the CPU fallback do the same arithmetic on the same numbers.
 *
 * <p><b>Bones.</b> The matrices the particles are skinned with and the colliders placed by are the ones the renderer
 * skins with: for a bone the source poses, the source's root object times the pose, read on the worker once the pose
 * is final; for any other, its own matrix, read on the render thread before the frame's work leaves it.
 *
 * <p>Built anew when the cloth, the mesh or the skeleton changes. A cloth made for another mesh, or for this one before
 * it changed, is left off and said once.
 */
public final class ClothInstance implements PoseSourceComponent.PostPoseStage {

    private static final float[] NONE = new float[0];
    private static final Matrix4f IDENTITY = new Matrix4f();

    private final SkinnedMeshRendererComponent renderer;

    // ---- what it was built for, by identity; a refused combination too, so it is said once ----
    @Nullable
    private ClothAsset asset;

    @Nullable
    private Mesh mesh;

    @Nullable
    private Skeleton skeleton;

    @Nullable
    private ClothBuild build;

    @Nullable
    private ClothSimulation simulation;
    /** The mesh's joints the cloth's particles hang from */
    private boolean[] usedJoints = new boolean[0];

    private Bones bones = Bones.EMPTY;
    private int appliedChanges = Integer.MIN_VALUE;

    @Nullable
    private PhysicsAsset colliders;

    private boolean collidersChosen;
    private String collidersRef = "";
    private int collidersGeneration;

    // ---- what the last step left, the tree's root space ----
    private float[] positions = NONE;
    private float[] normals = NONE;
    private final float[] bounds = new float[6];
    private float scale = 1;
    private int version;
    private boolean hasResult;
    private float blendWeight = 1;
    private boolean prepared;
    /** Not simulated last frame (beyond its size bracket, or switched off): starts again from rest */
    private boolean asleep;

    private final Matrix4f rigWorld = new Matrix4f();
    private final Matrix4f scratch = new Matrix4f();
    private final Vector3f point = new Vector3f();
    private final float[] rebuilt = new float[6];

    ClothInstance(SkinnedMeshRendererComponent renderer) {
        this.renderer = renderer;
    }

    // =====================================================================================================
    // The render thread's half
    // =====================================================================================================

    @Override
    public boolean prepare(PoseSourceComponent source, PostPoseFrame frame) {
        if (!drivenBy(source)) {
            return false; // another source's, or none's: what that one prepared stands
        }
        prepared = false;
        if (!renderer.isActive() || !ensureBuilt(source)) {
            sleep();
            return false;
        }
        int threshold = renderer.clothSizeThreshold();
        if (threshold >= 0 && frame.tier > threshold) {
            sleep();
            return false;
        }
        ClothSimulation running = simulation;
        ClothInteractor controls = renderer.clothInteractor();
        if (controls.changes() != appliedChanges) {
            controls.applyTo(running);
            appliedChanges = controls.changes();
        }
        if (controls.blendWeight() != blendWeight) {
            blendWeight = controls.blendWeight();
            version++;
        }
        // as the body's own simulations: out of sight, or out of its bracket, it starts again from rest (doc 72 §4.9)
        if (asleep || frame.resumed) {
            running.teleportAndReset();
            asleep = false;
        } else if (frame.teleported) {
            running.teleport();
        }
        chooseColliders(source);
        Bones rig = bones;
        if (!rig.laidOutFor(renderer.boneObjects(), source.poseSkeleton())) {
            rig = bones = Bones.layOut(mesh, renderer.boneObjects(), source.poseSkeleton());
        }
        rig.capture(source);
        running.prepare(
                frame.deltaSeconds,
                frame.treeToSim,
                frame.originX,
                frame.originY,
                frame.originZ,
                frame.gravity,
                frame.wind);
        prepared = true;
        return true;
    }

    private void sleep() {
        asleep = true;
        hasResult = false;
    }

    /** The source whose pose moves the renderer's bones: the one its bones are bound to, else its nearest. */
    private boolean drivenBy(PoseSourceComponent source) {
        for (ESObject bone : renderer.boneObjects()) {
            IPoseSource bound = bone == null ? null : bone.transform().jointSource();
            if (bound != null) {
                return bound == source;
            }
        }
        ESObject at = renderer.owner();
        if (at == null) {
            return false;
        }
        // asked again only when the tree's shape changes: the walk up allocates its iterators every frame otherwise
        ESObject root = at.root();
        if (root != nearestRoot || root.structureEpoch() != nearestEpoch) {
            nearestRoot = root;
            nearestEpoch = root.structureEpoch();
            nearest = at.findPoseSource();
        }
        return nearest == source;
    }

    @Nullable
    private ESObject nearestRoot;

    private int nearestEpoch;

    @Nullable
    private IPoseSource nearest;

    private boolean ensureBuilt(PoseSourceComponent source) {
        ClothAsset wanted = renderer.resolvedCloth();
        Mesh on = renderer.mesh();
        Skeleton rig = source.poseSkeleton();
        if (wanted == asset && on == mesh && rig == skeleton) {
            return simulation != null;
        }
        asset = wanted;
        mesh = on;
        skeleton = rig;
        build = null;
        simulation = null;
        bones = Bones.EMPTY;
        hasResult = false;
        if (wanted == null || on == null) {
            return false;
        }
        String refused = refusal(wanted, on);
        if (refused == null) {
            try {
                build = ClothBuild.of(wanted, on, rig);
            } catch (IllegalArgumentException e) {
                refused = e.getMessage();
            }
        }
        if (refused != null) {
            WarnOnce.warn(
                    "cloth:" + renderer.clothRef() + "@" + renderer.meshName(),
                    "the cloth '{}' is left off the mesh '{}': {}",
                    renderer.clothRef(),
                    renderer.meshName(),
                    refused);
            return false;
        }
        simulation = new ClothSimulation(build);
        int particles = build.particleCount();
        positions = new float[3 * particles];
        normals = new float[3 * particles];
        usedJoints = usedJoints(on.submesh(wanted.simSubmeshIndex()), on.skinJointCount());
        appliedChanges = Integer.MIN_VALUE;
        collidersChosen = false;
        version++;
        return true;
    }

    /** Why this cloth cannot go on this mesh, or null: made for another mesh, or for this one before it changed. */
    @Nullable
    private String refusal(ClothAsset wanted, Mesh on) {
        Mesh named = renderer.assets().get(ESAssetKinds.MESH, wanted.mesh);
        if (named != on && !wanted.mesh.equals(renderer.meshName())) {
            return "it was made for the mesh '" + wanted.mesh + "'";
        }
        if (wanted.isStale(on)) {
            return "the mesh has changed since the cloth was painted";
        }
        if (!on.submesh(wanted.renderSubmesh).isSkinned()) {
            return "the part of the mesh it covers is weighted to no bone";
        }
        return null;
    }

    private static boolean[] usedJoints(SubMesh sim, int jointCount) {
        boolean[] used = new boolean[jointCount];
        byte[] joints = sim.joints();
        float[] weights = sim.weights();
        for (int i = 0; joints != null && i < joints.length; i++) {
            int joint = joints[i] & 0xFF;
            if (weights[i] > 0 && joint < jointCount) {
                used[joint] = true;
            }
        }
        return used;
    }

    /**
     * The cloth's own physics asset, else its source's; looked up when the reference or the library changes, and handed
     * over only when the asset does, as that allocates.
     */
    private void chooseColliders(PoseSourceComponent source) {
        String ref = asset.physicsAsset.isEmpty() ? source.physicsAssetRef().ref() : asset.physicsAsset;
        int generation = ESAssets.reloadGeneration();
        if (collidersChosen && ref.equals(collidersRef) && generation == collidersGeneration) {
            return;
        }
        boolean first = !collidersChosen;
        collidersChosen = true;
        collidersRef = ref;
        collidersGeneration = generation;
        PhysicsAsset chosen = ref.isEmpty() ? null : renderer.assets().get(ESAssetKinds.PHYSICS_ASSET, ref);
        if (first || chosen != colliders) {
            simulation.setPhysicsAsset(chosen);
            colliders = chosen;
        }
    }

    // =====================================================================================================
    // The worker's half
    // =====================================================================================================

    @Override
    public void apply(PoseSourceComponent source) {
        if (!prepared) {
            return;
        }
        prepared = false;
        ClothSimulation running = simulation;
        Bones rig = bones;
        ModelPose pose = source.modelPose();
        if (rig.usesPose && pose != null) {
            // the source's own object, which its own worker moves (root motion) and nothing else touches now
            ESObject root = source.poseRoot();
            rigWorld.set(root == null ? IDENTITY : root.transform().localToWorld());
        }
        rig.fill(pose, rigWorld);
        running.simulate(rig);
        if (running.framesSimulated() == 0) {
            hasResult = false;
            return;
        }
        intoTreeSpace(running);
        hasResult = true;
    }

    private void intoTreeSpace(ClothSimulation running) {
        Matrix4fc back = running.simToModel();
        float[] x = running.positions();
        float[] n = running.normals();
        boolean moved = !hasResult;
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < x.length; i += 3) {
            back.transformPosition(x[i], x[i + 1], x[i + 2], point);
            moved |= point.x != positions[i] || point.y != positions[i + 1] || point.z != positions[i + 2];
            positions[i] = point.x;
            positions[i + 1] = point.y;
            positions[i + 2] = point.z;
            minX = Math.min(minX, point.x);
            minY = Math.min(minY, point.y);
            minZ = Math.min(minZ, point.z);
            maxX = Math.max(maxX, point.x);
            maxY = Math.max(maxY, point.y);
            maxZ = Math.max(maxZ, point.z);
            back.transformDirection(n[i], n[i + 1], n[i + 2], point);
            float length = point.length();
            if (length > 1.0e-8f) {
                point.div(length);
            } else {
                point.set(0, 0, 1);
            }
            normals[i] = point.x;
            normals[i + 1] = point.y;
            normals[i + 2] = point.z;
        }
        bounds[0] = minX;
        bounds[1] = minY;
        bounds[2] = minZ;
        bounds[3] = maxX;
        bounds[4] = maxY;
        bounds[5] = maxZ;
        scale = meshScale();
        if (moved) {
            version++;
        }
    }

    /**
     * The mesh's scale in the tree's space — how far a mesh unit reaches there — off the skin matrix of the bone the
     * cloth hangs from: the drawn surface's offsets from the simulated one are baked in mesh units.
     */
    private float meshScale() {
        int joint = build.referenceJoint();
        if (joint < 0 || joint >= bones.meshJoints) {
            return 1f;
        }
        bones.matrices[joint].mul(mesh.inverseBind(joint), scratch);
        float length = (float) Math.sqrt(
                scratch.m00() * scratch.m00() + scratch.m01() * scratch.m01() + scratch.m02() * scratch.m02());
        return Float.isFinite(length) && length > 1.0e-6f ? length : 1f;
    }

    // =====================================================================================================
    // What the drawing reads, on the render thread after the workers have joined
    // =====================================================================================================

    /** Whether the last step left something to draw. False draws the cloth's part of the mesh as skinned. */
    public boolean hasResult() {
        return hasResult && build != null;
    }

    /** Bumped when what is drawn changes: the particles moved, or the blend weight did. */
    public int version() {
        return version;
    }

    /** The submesh the cloth is drawn on. */
    public int renderSubmesh() {
        return asset == null ? -1 : asset.renderSubmesh;
    }

    @Nullable
    public ClothBuild build() {
        return build;
    }

    @Nullable
    public ClothSimulation simulation() {
        return simulation;
    }

    /** The particles, the tree's root space. Do not write. */
    public float[] positions() {
        return positions;
    }

    /** Their unit normals, the same space. */
    public float[] normals() {
        return normals;
    }

    /** {@code [minX, minY, minZ, maxX, maxY, maxZ]} of the particles, the tree's root space. */
    public float[] bounds() {
        return bounds;
    }

    /** A mesh unit in the tree's space: what the drawn surface's baked offsets are scaled by. */
    public float scale() {
        return scale;
    }

    /** How far the drawn mesh goes from skinned toward the cloth. */
    public float blendWeight() {
        return blendWeight;
    }

    /**
     * The CPU's half of the drawing, as {@code es_cloth.comp} does it: each drawn vertex of the cloth's submesh rebuilt
     * from the particles and blended into its skinned position and normal, in place.
     *
     * @param skinnedPositions the submesh skinned into the tree's space, xyz a vertex
     */
    public void blend(float[] skinnedPositions, float[] skinnedNormals) {
        ClothRenderMapping mapping = build.renderMapping();
        float weight = blendWeight;
        for (int v = 0; v < mapping.vertexCount(); v++) {
            float alpha = weight * mapping.reconstruct(positions, normals, scale, v, rebuilt);
            if (!(alpha > 0f)) {
                continue;
            }
            int p = 3 * v;
            float keep = 1 - alpha;
            skinnedPositions[p] = skinnedPositions[p] * keep + rebuilt[0] * alpha;
            skinnedPositions[p + 1] = skinnedPositions[p + 1] * keep + rebuilt[1] * alpha;
            skinnedPositions[p + 2] = skinnedPositions[p + 2] * keep + rebuilt[2] * alpha;
            float nx = skinnedNormals[p] * keep + rebuilt[3] * alpha;
            float ny = skinnedNormals[p + 1] * keep + rebuilt[4] * alpha;
            float nz = skinnedNormals[p + 2] * keep + rebuilt[5] * alpha;
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (length > 1.0e-8f) {
                skinnedNormals[p] = nx / length;
                skinnedNormals[p + 1] = ny / length;
                skinnedNormals[p + 2] = nz / length;
            }
        }
    }

    /**
     * Whether drawing from inside the body collapses a bone this cloth hangs from ({@code hiddenInFirstPerson}): its part
     * is drawn skinned there, collapsed with the rest, rather than as a cloth hanging in front of the camera.
     */
    public boolean collapsedInFirstPerson() {
        List<ESObjectRef> hidden = renderer.hiddenInFirstPerson();
        ESObject owner = renderer.owner();
        if (hidden.isEmpty() || owner == null) {
            return false;
        }
        ESObject root = owner.root();
        ESObject[] objects = renderer.boneObjects();
        for (int j = 0; j < usedJoints.length && j < objects.length; j++) {
            if (!usedJoints[j]) {
                continue;
            }
            for (ESObject at = objects[j]; at != null; at = at.parent()) {
                for (int k = 0; k < hidden.size(); k++) {
                    ESObjectRef ref = hidden.get(k);
                    if (ref != null && ref.resolve(root) == at) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // =====================================================================================================

    /**
     * The rig as the cloth reads it: the mesh's joints first, as the renderer skins them, then the pose's other joints
     * (a physics asset's bodies may sit on bones the mesh is not weighted to). Laid out once for a mesh, a rig and the
     * renderer's bone objects; a new layout is a new object, which the simulation binds to again.
     */
    private static final class Bones implements ClothBones {

        static final Bones EMPTY = new Bones(new String[0], new ESObject[0], null, 0);

        final String[] names;
        final Matrix4f[] matrices;
        final ESObject[] objects;

        @Nullable
        final Skeleton skeleton;

        final int meshJoints;
        /** Each entry's joint in the pose, or -1 for one read off its object on the render thread */
        final int[] poseJoint;
        /** What each entry is while the pose has none, or for one no pose drives: read on the render thread */
        final Matrix4f[] fallback;
        /** The rig's joints at rest, for the entries the mesh has no object for */
        @Nullable
        final ModelPose rest;

        boolean usesPose;

        private Bones(String[] names, ESObject[] objects, @Nullable Skeleton skeleton, int meshJoints) {
            this.names = names;
            this.objects = objects;
            this.skeleton = skeleton;
            this.meshJoints = meshJoints;
            matrices = new Matrix4f[names.length];
            fallback = new Matrix4f[names.length];
            poseJoint = new int[names.length];
            for (int i = 0; i < names.length; i++) {
                matrices[i] = new Matrix4f();
                fallback[i] = new Matrix4f();
                poseJoint[i] = i < meshJoints || skeleton == null ? -1 : skeleton.indexOf(names[i]);
            }
            if (skeleton != null && names.length > meshJoints) {
                LocalPose bind = new LocalPose(skeleton.jointCount());
                skeleton.copyBindPoseTo(bind);
                rest = new ModelPose(skeleton.jointCount());
                rest.computeFrom(skeleton, bind);
            } else {
                rest = null;
            }
        }

        static Bones layOut(Mesh mesh, ESObject[] objects, @Nullable Skeleton skeleton) {
            List<String> names = new ArrayList<>();
            int meshJoints = Math.min(mesh.skinJointCount(), objects.length);
            for (int i = 0; i < meshJoints; i++) {
                names.add(mesh.skinJointName(i));
            }
            for (int j = 0; skeleton != null && j < skeleton.jointCount(); j++) {
                if (!names.contains(skeleton.joint(j).name())) {
                    names.add(skeleton.joint(j).name());
                }
            }
            return new Bones(names.toArray(new String[0]), objects, skeleton, meshJoints);
        }

        boolean laidOutFor(ESObject[] objects, @Nullable Skeleton skeleton) {
            return this != EMPTY && this.objects == objects && this.skeleton == skeleton;
        }

        /** Render thread: which entries the source poses, and what the others are now. */
        void capture(PoseSourceComponent source) {
            boolean any = false;
            for (int i = 0; i < meshJoints; i++) {
                ESObject bone = objects[i];
                if (bone == null) {
                    poseJoint[i] = -1;
                    fallback[i].identity(); // as the renderer: an unbound joint does not deform
                } else if (bone.transform().jointSource() == source
                        && bone.transform().jointIndex() >= 0) {
                    poseJoint[i] = bone.transform().jointIndex();
                    // what the bone is while its pose has none: its own place under its parent
                    bone.transform()
                            .parentSpace(fallback[i])
                            .mul(bone.transform().localMatrix());
                    any = true;
                } else {
                    poseJoint[i] = -1;
                    fallback[i].set(bone.transform().localToWorld());
                }
            }
            if (names.length > meshJoints) {
                ESObject root = source.poseRoot();
                Matrix4fc rig = root == null ? IDENTITY : root.transform().localToWorld();
                for (int i = meshJoints; i < names.length; i++) {
                    int joint = poseJoint[i];
                    if (joint >= 0 && rest != null) {
                        rig.mul(rest.matrix(joint), fallback[i]);
                        any = true;
                    } else {
                        fallback[i].identity();
                    }
                }
            }
            usesPose = any;
        }

        /** The worker: every entry as it is drawn this frame. */
        void fill(@Nullable ModelPose pose, Matrix4fc rigWorld) {
            for (int i = 0; i < names.length; i++) {
                int joint = poseJoint[i];
                if (joint >= 0 && pose != null && joint < pose.size()) {
                    rigWorld.mul(pose.matrix(joint), matrices[i]);
                } else {
                    matrices[i].set(fallback[i]);
                }
            }
        }

        @Override
        public int indexOf(String bone) {
            for (int i = 0; i < names.length; i++) {
                if (names[i].equals(bone)) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public Matrix4fc matrix(int index) {
            return matrices[index];
        }
    }
}
