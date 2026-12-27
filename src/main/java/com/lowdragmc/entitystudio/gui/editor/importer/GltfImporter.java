package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.io.AssetNames;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Colors;
import com.lowdragmc.entitystudio.core.util.Rotations;
import de.javagl.jgltf.model.*;
import de.javagl.jgltf.model.io.GltfModelReader;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * glTF 2.0 -> internal asset group conversion (design doc 02). Pure function of (file, settings): all validation
 * findings become {@link ImportIssue}s, coordinate bakes (scale, facing) happen here once, and the runtime never sees
 * glTF again.
 */
public final class GltfImporter implements ModelImporter {

    /**
     * Fixed for good; see {@link ModelImporter#formatVersion}. Until it was, each change to what this importer writes
     * bumped it and re-parsed every cache: 2: the root motion joint heads the weighted hierarchy. 3: scene props are
     * left out of a skeletal import. 4: material slots are numbered per mesh. 5: fit to a height in blocks. 6: the
     * scale is distributed into every joint's translation, the inverse binds and the vertices rather than left on the
     * root joint. 7: the root motion joint has to travel ({@link Conversion#travels}). 8: a file with no skin builds
     * its skeleton from the animated nodes, and an unskinned mesh under a joint is bound to it. 9: the root motion
     * joint is chosen once per file. 10: the heading is lifted through the root's parent basis read unnormalized.
     * 11: glTF PBR maps (normal, occlusion, metallic-roughness, emissive) packed into LabPBR _n / _s.
     */
    public static final int FORMAT_VERSION = 11;
    /**
     * The skeleton's own bound, a sanity one. What draws is bounded by a mesh's joint table ({@link BoneChunks#MAX}: a
     * vertex names its joints in a byte), and a mesh weighting more is split into pieces that are not.
     */
    public static final int MAX_JOINTS = 4096;

    private static final int GL_TRIANGLES = 4;

    @Override
    public int formatVersion() {
        return FORMAT_VERSION;
    }

    @Override
    public boolean supports(File source) {
        String name = source.getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".gltf") || name.endsWith(".glb");
    }

    @Override
    public ImportResult importModel(File source, ImportSettings settings) {
        List<ImportIssue> issues = new ArrayList<>();
        GltfModel model;
        try {
            model = new GltfModelReader().read(source.toPath());
        } catch (Exception e) {
            issues.add(ImportIssue.error("parse_failed", "Cannot parse glTF: " + e.getMessage()));
            return ImportResult.failure(issues);
        }
        try {
            ImportResult result = settings.fitHeight() <= 0f
                    ? new Conversion(model, settings, issues, true).run()
                    : new Conversion(model, settings.withScale(fittedScale(model, settings)), issues, true).run();
            return settings.combineMeshes() == CombineMeshes.NONE ? result : ModelImport.combined(result, settings);
        } catch (Exception e) {
            issues.add(ImportIssue.error("conversion_failed", "Import failed: " + e));
            return ImportResult.failure(issues);
        }
    }

    /**
     * The scale that brings this model to {@link ImportSettings#fitHeight} blocks, measured by converting it at a scale
     * of one and reading the geometry ({@link PrefabBuilder#measureHeight}).
     *
     * <p>A whole extra conversion to ask one number, and worth it: the alternative is scaling the finished result, and
     * the scale reaches vertices, bind locals, translation tracks and root motion, so a rescale that forgets one makes
     * a model the right size that animates at the wrong one. Converting again is the same code with a different
     * number. Import is a one-time authoring action and the file is parsed once either way.
     *
     * <p>A source with no geometry (an animation-only import) is left exactly as asked: its clips are in the rig's
     * units and there is nothing to say what those are.
     */
    private static float fittedScale(GltfModel model, ImportSettings settings) {
        // the clips say nothing about how tall the model is, and on a rig with a hundred takes they are most of what
        // a conversion costs
        ImportResult probe = new Conversion(model, settings.withScale(1f), new ArrayList<>(), false).run();
        if (!probe.success()) {
            return settings.scale();
        }
        if (settings.generateLods()) {
            probe = ImportLods.takeAuthored(probe); // a level is not a part of the scene
        }
        float tallest = 0f;
        if (settings.combineMeshes() != CombineMeshes.NONE) {
            // the tallest part of a scene is not the scene: combined, it is measured whole, as the prefab built from it
            // is (PrefabBuilder)
            tallest = PrefabBuilder.measureHeightTogether(probe.meshes());
        } else {
            for (var mesh : probe.meshes()) {
                tallest = Math.max(tallest, PrefabBuilder.measureHeight(mesh));
            }
        }
        if (tallest <= 1e-4f) {
            return settings.scale();
        }
        return settings.fitHeight() / tallest;
    }

    // ------------------------------------------------------------------------------------

    static final class Conversion {
        final GltfModel model;
        final ImportSettings settings;
        final List<ImportIssue> issues;
        /** False for a conversion that only needs the geometry, see {@link #fittedScale}. */
        final boolean convertClips;

        final Map<NodeModel, NodeModel> parentOf = new IdentityHashMap<>();
        final Map<NodeModel, Matrix4f> globalCache = new IdentityHashMap<>();

        // skeleton
        SkinModel skin;
        List<NodeModel> topoJoints = List.of();
        final Map<NodeModel, Integer> topoIndexOf = new IdentityHashMap<>();
        final Map<NodeModel, String> nodeNames = new IdentityHashMap<>();
        String[] jointNames = new String[0];
        boolean[] jointIsRoot = new boolean[0];
        /** By root joint, the global transform of the nodes above it, folded into it; absent where that is identity. */
        final Map<Integer, Matrix4f> aboveRoot = new HashMap<>();
        /** The nodes above the skeleton's roots: part of the model, not joints. */
        final Set<NodeModel> aboveSkeleton = new HashSet<>();

        Skeleton skeleton;
        /**
         * Whether {@link #skeleton} came from the animated nodes of a file with no skin, and so whether a mesh outside
         * it is a scene prop. With a skin, the joints are what the exporter bound the character to and anything beside
         * them is the scene it was made in; without one, a static part of a node-animated model is as much the model
         * as the parts that move.
         */
        boolean skeletonFromNodes;
        /** Model-space bind matrices of {@link #skeleton}'s joints, built on first use. */
        @Nullable
        ModelPose bindModel;
        /**
         * Topological indices of every joint some vertex is weighted to: the deform hierarchy. Filled by
         * {@link #convertMeshes}, read by {@link #rootMotionJoint}: a rig's IK targets, aim helpers and pole vectors
         * sit at the top level next to the real root, animated in every clip, and must not decide where the
         * character's travel is.
         */
        final Set<Integer> deformJoints = new HashSet<>();

        // bake: the rotation goes on root joints and static vertices, the scale through every joint, inverse bind and
        // vertex (see buildSkeleton); identity when disabled
        final Quaternionf bakeRotation;
        final float bakeScale;
        final boolean hasBake;

        final List<Mesh> meshes = new ArrayList<>();
        /** Per mesh, the material name behind each of its own slots; see {@link ImportResult#meshMaterials}. */
        final Map<String, List<String>> meshMaterials = new LinkedHashMap<>();
        /** A skinned primitive's joints as the file numbers them, kept where its skin has more than a byte names. */
        final Map<SubMesh, int[]> rawJointsOf = new IdentityHashMap<>();
        /** Per mesh, the node it sits under; see {@link ImportResult#meshGroups}. */
        final Map<String, MeshGroup> meshGroups = new LinkedHashMap<>();
        /** Per mesh, the name of the node that carries it, where it has one; see {@link ImportResult#meshNodes}. */
        final Map<String, String> meshNodes = new HashMap<>();
        /** By node, that node as the group of the meshes under it, made on first use. */
        final Map<NodeModel, MeshGroup> groupUnder = new IdentityHashMap<>();

        final Map<NodeModel, Integer> nodeIndex = new IdentityHashMap<>();

        final List<MaterialData> materials = new ArrayList<>();
        final Map<MaterialModel, Integer> materialSlots = new IdentityHashMap<>();
        /** The BLEND materials whose texture said they are not see-through, by name ({@link #blendAsDrawn}). */
        final Map<MaterialModel, String> blendReadFromTexture = new IdentityHashMap<>();

        final Map<ImageModel, BlendMode> drawnAlphaOf = new IdentityHashMap<>();
        final List<ImportedTexture> textures = new ArrayList<>();
        final Map<ImageModel, String> textureNames = new IdentityHashMap<>();
        final List<Clip> clips = new ArrayList<>();
        final Map<String, Integer> usedNames = new HashMap<>();

        Conversion(GltfModel model, ImportSettings settings, List<ImportIssue> issues, boolean convertClips) {
            this.model = model;
            this.settings = settings;
            this.issues = issues;
            this.convertClips = convertClips;
            this.bakeRotation =
                    settings.rotateY180() ? new Quaternionf().rotationY((float) Math.PI) : new Quaternionf();
            this.bakeScale = settings.scale();
            this.hasBake = settings.rotateY180() || settings.scale() != 1f;
            for (NodeModel node : model.getNodeModels()) {
                nodeIndex.put(node, nodeIndex.size());
                for (NodeModel child : node.getChildren()) {
                    parentOf.put(child, node);
                }
            }
        }

        ImportResult run() {
            convertSkeleton();
            convertMeshes();
            blendReadFromTexture.forEach((model, name) -> issues.add(ImportIssue.info(
                    "blend_as_drawn",
                    "'" + name + "' is marked see-through (BLEND), but its texture has no see-through texels beyond"
                            + " its edges; imported as "
                            + materials.get(materialSlots.get(model)).blend().name()
                            + ".")));
            // every clip, whatever the source writes: what is written is ImportSelection's business, and a listing of
            // what the file holds has to see the ones left out too
            if (convertClips) {
                convertAnimations();
            }
            // only when asked: a physics asset the import does not make has nothing to report
            PhysicsAsset physics = convertClips && settings.createPhysicsAsset() ? readPhysics() : null;
            if (issues.stream().anyMatch(issue -> issue.severity() == ImportIssue.Severity.ERROR)) {
                return ImportResult.failure(issues);
            }
            return new ImportResult(
                    skeleton,
                    meshes,
                    materials,
                    textures,
                    clips,
                    meshMaterials,
                    issues,
                    physics,
                    meshGroups,
                    meshNodes);
        }

        /** The file's own physics; a broken one loses only itself, not the model. */
        @Nullable
        PhysicsAsset readPhysics() {
            try {
                return KhrPhysics.read(this);
            } catch (RuntimeException e) {
                issues.add(ImportIssue.warning("physics_unreadable", "The file's physics could not be read: " + e));
                return null;
            }
        }

        // ---- skeleton -----------------------------------------------------------------

        void convertSkeleton() {
            List<SkinModel> skins = model.getSkinModels();
            if (skins.isEmpty()) {
                convertSkeletonFromAnimatedNodes();
                return;
            }
            if (skins.size() > 1) {
                issues.add(
                        ImportIssue.warning("multi_skin", skins.size() + " skins found; only the first is imported."));
            }
            skin = skins.get(0);
            List<NodeModel> joints = new ArrayList<>(skin.getJoints());
            // a body the file's physics moves, hung over a bone, is a joint as the bone is: Blender's physics add-on
            // reparents every bone under its body, the root's too
            Set<NodeModel> bodies = KhrPhysics.bodies(model);
            for (NodeModel joint : skin.getJoints()) {
                for (NodeModel walk = parentOf.get(joint); walk != null; walk = parentOf.get(walk)) {
                    if (bodies.contains(walk) && !joints.contains(walk)) {
                        joints.add(walk);
                    }
                }
            }
            buildSkeleton(skeletonClosure(joints));
        }

        /**
         * A file with no skin still has a skeleton when it animates nodes: the animated nodes are its joints, made a
         * hierarchy as a skin's are ({@link #skeletonClosure}). Otherwise an armature exported with its takes and no
         * skinned mesh (the usual way to ship animations on their own) would import as a static model and drop every
         * clip, and so would a model of rigid parts animated node by node (how Blockbench and most prop animation
         * exports look).
         *
         * <p>Animated means moved: a channel that holds its node where it stands does not count, or a Blender export's
         * armature object, which Always Sample Animations keys in every take, would be the root again. A node nothing
         * animates and nothing animated hangs from is not a joint; the geometry under it stays where the file put it.
         */
        void convertSkeletonFromAnimatedNodes() {
            Set<NodeModel> animated = new HashSet<>();
            for (AnimationModel animation : model.getAnimationModels()) {
                for (AnimationModel.Channel channel : animation.getChannels()) {
                    if (channel.getNodeModel() != null && leavesRest(channel)) {
                        animated.add(channel.getNodeModel());
                    }
                }
            }
            if (animated.isEmpty()) {
                issues.add(ImportIssue.info("no_skin", "No skin found — importing as static model."));
                return;
            }
            // in the file's node order, so the joint order does not depend on which clip names a node first
            List<NodeModel> ordered = new ArrayList<>();
            for (NodeModel node : model.getNodeModels()) {
                if (animated.contains(node)) {
                    ordered.add(node);
                }
            }
            if (buildSkeleton(skeletonClosure(ordered))) {
                skeletonFromNodes = true;
                issues.add(ImportIssue.info(
                        "skeleton_from_nodes",
                        "No skin found — the skeleton is the " + animated.size() + " nodes the takes move."));
            }
        }

        /**
         * {@code joints} made a hierarchy: with every node between two of them, and a parent several of them hang
         * from side by side, which becomes their one root. Nothing above is a joint: {@link #buildSkeleton} folds it
         * into the root, in the bind pose and in every key, as Unreal's import does (its glTF reader adds the joints
         * between, and a root joint over side-by-side roots). So a Blender export's armature object, or Mixamo's
         * scaled Armature, is not a joint: with every ancestor made one, a file exported with that node had a joint
         * above the root that the same rig exported without it did not, the import's turn went onto that joint, and a
         * take from one file played on a body from the other turned it round.
         *
         * @return each chain root first, otherwise in {@code joints}' order
         */
        List<NodeModel> skeletonClosure(List<NodeModel> joints) {
            Set<NodeModel> stated = new HashSet<>(joints);
            Set<NodeModel> member = new HashSet<>(joints);
            for (NodeModel joint : joints) {
                List<NodeModel> between = new ArrayList<>();
                for (NodeModel walk = parentOf.get(joint); walk != null; walk = parentOf.get(walk)) {
                    if (stated.contains(walk)) {
                        member.addAll(between);
                        break;
                    }
                    between.add(walk);
                }
            }
            Map<NodeModel, Integer> rootsUnder = new IdentityHashMap<>();
            for (NodeModel node : member) {
                NodeModel parent = parentOf.get(node);
                if (parent != null && !member.contains(parent)) {
                    rootsUnder.merge(parent, 1, Integer::sum);
                }
            }
            rootsUnder.forEach((parent, roots) -> {
                if (roots > 1) {
                    member.add(parent);
                }
            });
            List<NodeModel> closure = new ArrayList<>();
            Set<NodeModel> placed = new HashSet<>();
            for (NodeModel joint : joints) {
                List<NodeModel> chain = new ArrayList<>();
                for (NodeModel node = joint;
                        node != null && member.contains(node) && !placed.contains(node);
                        node = parentOf.get(node)) {
                    chain.add(node);
                }
                for (int i = chain.size() - 1; i >= 0; i--) {
                    closure.add(chain.get(i));
                    placed.add(chain.get(i));
                }
            }
            return closure;
        }

        /** Builds {@link #skeleton} from an ancestor-complete set of nodes; false when it cannot. */
        boolean buildSkeleton(List<NodeModel> closure) {
            Set<NodeModel> inClosure = new HashSet<>(closure);
            if (closure.size() > MAX_JOINTS) {
                issues.add(ImportIssue.error("too_many_joints", closure.size() + " joints > limit " + MAX_JOINTS));
                return false;
            }
            // topological order (direct node parents; closure is ancestor-complete)
            List<NodeModel> ordered = new ArrayList<>(closure.size());
            Set<NodeModel> placed = new HashSet<>();
            while (ordered.size() < closure.size()) {
                boolean progress = false;
                for (NodeModel node : closure) {
                    if (placed.contains(node)) continue;
                    NodeModel parent = parentOf.get(node);
                    if (parent == null || !inClosure.contains(parent) || placed.contains(parent)) {
                        ordered.add(node);
                        placed.add(node);
                        progress = true;
                    }
                }
                if (!progress) {
                    issues.add(ImportIssue.error("joint_cycle", "Joint hierarchy contains a cycle."));
                    return false;
                }
            }
            topoJoints = ordered;
            for (int i = 0; i < ordered.size(); i++) {
                topoIndexOf.put(ordered.get(i), i);
            }

            int count = ordered.size();
            jointNames = new String[count];
            jointIsRoot = new boolean[count];
            Joint[] jointArray = new Joint[count];
            LocalPose bind = new LocalPose(count);
            Vector3f t = new Vector3f();
            Vector3f s = new Vector3f();
            Quaternionf r = new Quaternionf();
            for (int i = 0; i < count; i++) {
                NodeModel node = ordered.get(i);
                NodeModel parent = parentOf.get(node);
                int parentIndex = parent != null && topoIndexOf.containsKey(parent) ? topoIndexOf.get(parent) : -1;
                jointIsRoot[i] = parentIndex < 0;
                jointNames[i] = uniqueName(nameOf(node, "joint_" + i));
                nodeNames.put(node, jointNames[i]);
                jointArray[i] = new Joint(jointNames[i], parentIndex);

                Matrix4f local = localOf(node);
                if (parent != null && parentIndex < 0) {
                    // what is above the skeleton is the root's (skeletonClosure), and so is every key of its tracks
                    Matrix4f above = new Matrix4f(globalOf(parent));
                    if (!above.equals(new Matrix4f(), 0f)) {
                        aboveRoot.put(i, above);
                        local = new Matrix4f(above).mul(local);
                    }
                    for (NodeModel walk = parent; walk != null; walk = parentOf.get(walk)) {
                        aboveSkeleton.add(walk);
                    }
                }
                decompose(local, t, r, s);
                if (hasBake) {
                    // Every joint's translation, and no scale on the root. On the root alone the model draws at the
                    // right size but the rig's own numbers stay in the exporter's units (a collider radius typed as
                    // 0.3 came out seven millimetres), and every consumer needs a conversion it can get wrong.
                    // Distributed, bone space is block space: Unreal's ImportUniformScale lands in the skeleton the
                    // same way, which is why a UE skeleton's bones are in centimetres rather than under a scaled root.
                    t.mul(bakeScale);
                    if (jointIsRoot[i]) {
                        bakeRotation.transform(t);
                        new Quaternionf(bakeRotation).mul(r, r);
                    }
                }
                bind.setTranslation(i, t.x, t.y, t.z);
                bind.setRotation(i, r.x, r.y, r.z, r.w);
                bind.setScale(i, s.x, s.y, s.z);
            }
            skeleton = new Skeleton(jointArray, bind);
            return true;
        }

        /** Where a joint of {@link #skeleton} is in the bind pose, in model space, after the bake. */
        Matrix4f bindMatrix(int joint) {
            if (bindModel == null) {
                LocalPose bind = new LocalPose(skeleton.jointCount());
                skeleton.copyBindPoseTo(bind);
                bindModel = new ModelPose(skeleton.jointCount());
                bindModel.computeFrom(skeleton, bind);
            }
            return new Matrix4f(bindModel.matrix(joint));
        }

        // ---- meshes -------------------------------------------------------------------

        void convertMeshes() {
            // a mesh is pure geometry: a submesh's material slot is its mesh's own (numbered below); the
            // slot->material-name binding is emitted separately (meshMaterials) and recorded by the cache manifest,
            // never on the mesh
            for (NodeModel node : model.getNodeModels()) {
                for (MeshModel meshModel : node.getMeshModels()) {
                    boolean skinned = node.getSkinModel() != null && skeleton != null;
                    if (node.getSkinModel() != null && skeleton == null) {
                        issues.add(ImportIssue.warning(
                                "skin_skipped", "Mesh node references a skin but no skeleton was imported."));
                    }
                    // A skeletal file's unskinned meshes are of two kinds, by where they hang. One under a joint is a
                    // rigid attachment (a helmet on the head bone) and is bound to that joint below. One beside the
                    // armature is the scene the animator worked in (the floor, a reference cube): Blender exports the
                    // whole scene. Unreal's skeletal import leaves such geometry out; so does this, and says so,
                    // unless the skeleton is the animated nodes of a file with no skin (see skeletonFromNodes). One
                    // under the armature beside its bones is the model's, and stands still in it.
                    NodeModel rigidJoint = skinned ? null : jointAtOrAbove(node);
                    if (skeleton != null
                            && !skinned
                            && rigidJoint == null
                            && !skeletonFromNodes
                            && !underArmature(node)) {
                        issues.add(ImportIssue.info(
                                "scene_prop_skipped",
                                "'"
                                        + nameOf(meshModel, nameOf(node, "mesh")) + "' is neither skinned nor "
                                        + "under a joint — a scene prop, left out of the skeletal import."));
                        continue;
                    }
                    List<SubMesh> submeshes = new ArrayList<>();
                    // Slots are this mesh's, numbered from zero in order of first use. The material list is the
                    // file's, interned once across every mesh, but a mesh whose primitives use the file's second and
                    // third materials has two slots, not three with a phantom first that nothing fills.
                    Map<Integer, Integer> localSlotOf = new LinkedHashMap<>();
                    List<String> slotMaterials = new ArrayList<>();
                    // the shapes' names are the mesh's, not the primitive's: glTF has nowhere else to put them, so
                    // every primitive of this mesh shares the list (doc 31 §2.2)
                    List<String> morphNames = morphTargetNames(meshModel);
                    for (MeshPrimitiveModel primitive : meshModel.getMeshPrimitiveModels()) {
                        int global = materialSlotOf(primitive.getMaterialModel());
                        int local = localSlotOf.computeIfAbsent(global, g -> {
                            slotMaterials.add(materials.get(g).name());
                            return slotMaterials.size() - 1;
                        });
                        SubMesh submesh =
                                convertPrimitive(node, primitive, skinned, rigidJoint != null, local, morphNames);
                        if (submesh != null) {
                            submeshes.add(submesh);
                            // glTF multiplies the vertex colour's alpha in: a material whose texture is solid
                            // fades where its vertices do, and is see-through after all
                            if (blendReadFromTexture.containsKey(primitive.getMaterialModel())
                                    && seeThrough(submesh.colors())) {
                                blendReadFromTexture.remove(primitive.getMaterialModel());
                                materials.set(global, materials.get(global).withBlend(BlendMode.TRANSLUCENT));
                            }
                        }
                    }
                    if (submeshes.isEmpty()) continue;
                    String name = uniqueName(nameOf(meshModel, nameOf(node, "mesh_" + meshes.size())));
                    meshMaterials.put(name, List.copyOf(slotMaterials));
                    int before = meshes.size();
                    if (skinned) {
                        // the mesh's local joint table is the skin's joints in skin order: JOINTS_0 bytes index it raw,
                        // invBind aligns with it (glTF layout)
                        List<NodeModel> skinJoints = skin.getJoints();
                        String[] table = new String[skinJoints.size()];
                        for (int i = 0; i < table.length; i++) {
                            table[i] = nodeNames.getOrDefault(skinJoints.get(i), "");
                        }
                        if (table.length > BoneChunks.MAX) {
                            // more joints than a byte names: pieces that each weight few enough (UE's bone chunks)
                            List<Mesh> pieces = BoneChunks.split(
                                    name,
                                    table,
                                    readInverseBind(table.length),
                                    submeshes,
                                    rawJointsOf::get,
                                    BoneChunks.MAX);
                            meshMaterials.remove(name);
                            for (Mesh piece : pieces) {
                                meshMaterials.put(piece.name(), List.copyOf(slotMaterials));
                                meshes.add(piece);
                            }
                            if (pieces.size() > 1) {
                                issues.add(ImportIssue.info(
                                        "bone_chunks",
                                        "'" + name + "' weights more than "
                                                + BoneChunks.MAX + " joints, so it was split into " + pieces.size()
                                                + " meshes that each weight fewer."));
                            }
                        } else {
                            meshes.add(new Mesh(
                                    name, table, readInverseBind(table.length), submeshes.toArray(SubMesh[]::new)));
                        }
                    } else if (rigidJoint != null) {
                        // a one-joint skin: the vertices are already in model space at the bind pose
                        // (convertPrimitive baked the node's transform in), so the inverse bind is the
                        // joint's own bind matrix inverted, and the mesh follows the joint rigidly
                        int joint = topoIndexOf.get(rigidJoint);
                        deformJoints.add(joint);
                        meshes.add(new Mesh(
                                name,
                                new String[] {jointNames[joint]},
                                new Matrix4f[] {bindMatrix(joint).invert()},
                                submeshes.toArray(SubMesh[]::new)));
                    } else {
                        meshes.add(new Mesh(name, new String[0], new Matrix4f[0], submeshes.toArray(SubMesh[]::new)));
                    }
                    MeshGroup group = groupOf(node);
                    for (Mesh added : meshes.subList(before, meshes.size())) {
                        meshGroups.put(added.name(), group);
                        if (node.getName() != null) {
                            meshNodes.put(added.name(), node.getName());
                        }
                    }
                }
            }
        }

        /** The group of what sits directly under {@code node}'s parent: that parent, or {@link MeshGroup#ROOT}. */
        MeshGroup groupOf(NodeModel node) {
            NodeModel parent = parentOf.get(node);
            return parent == null ? MeshGroup.ROOT : asGroup(parent);
        }

        private MeshGroup asGroup(NodeModel node) {
            MeshGroup known = groupUnder.get(node);
            if (known == null) {
                int index = nodeIndex.get(node);
                known = MeshGroup.of(index, nameOf(node, "node_" + index), groupOf(node));
                groupUnder.put(node, known);
            }
            return known;
        }

        /**
         * The nearest skeleton joint at or above the node, or null when it hangs under
         * none. A joint may carry a mesh itself (glTF allows it; rigid-part rigs do it), and that mesh is the
         * character's as much as one parented under the joint.
         */
        @Nullable
        NodeModel jointAtOrAbove(NodeModel node) {
            for (NodeModel walk = node; walk != null; walk = parentOf.get(walk)) {
                if (topoIndexOf.containsKey(walk)) {
                    return walk;
                }
            }
            return null;
        }

        /** Whether the node is at or under one of {@link #aboveSkeleton}. */
        boolean underArmature(NodeModel node) {
            for (NodeModel walk = node; walk != null; walk = parentOf.get(walk)) {
                if (aboveSkeleton.contains(walk)) {
                    return true;
                }
            }
            return false;
        }

        Matrix4f[] readInverseBind(int jointCount) {
            Matrix4f[] result = new Matrix4f[jointCount];
            AccessorModel accessor = skin.getInverseBindMatrices();
            if (accessor == null) {
                issues.add(ImportIssue.warning(
                        "no_inverse_bind", "Skin has no inverseBindMatrices; reconstructing from bind pose."));
                for (int i = 0; i < jointCount; i++) {
                    result[i] = new Matrix4f(globalOf(skin.getJoints().get(i))).invert();
                }
                return result;
            }
            AccessorFloatData data = (AccessorFloatData) dataOf(accessor);
            float[] floats = new float[16];
            for (int i = 0; i < jointCount; i++) { // skin order, aligned with the mesh joint table
                for (int c = 0; c < 16; c++) {
                    floats[c] = data.get(i, c);
                }
                result[i] = new Matrix4f().set(floats); // glTF is column-major
                scaleInverseBind(result[i]);
            }
            return result;
        }

        /**
         * Puts an inverse bind matrix into the scaled rig's space. The import scale is distributed through the joints,
         * so every joint's global transform has its translation multiplied by {@code bakeScale}: {@code S·M·S⁻¹} for a
         * uniform S. For {@code jointGlobal · inverseBind · v} to come out scaled rather than scrambled, the inverse
         * bind has to be conjugated the same way and the vertices scaled; {@code S·[R|t]·S⁻¹} is {@code [R|k·t]}, this
         * one line.
         */
        void scaleInverseBind(Matrix4f matrix) {
            if (!hasBake || bakeScale == 1f) {
                return;
            }
            matrix.setTranslation(matrix.m30() * bakeScale, matrix.m31() * bakeScale, matrix.m32() * bakeScale);
        }

        /**
         * @param rigid whether the mesh is bound whole to one joint (see {@link #convertMeshes}): its vertices are
         *              baked into model space like a static mesh's, and every one weighs fully on joint 0 of its
         *              one-entry table
         * @param slot  the primitive's material slot within its mesh; see {@link #convertMeshes}
         */
        SubMesh convertPrimitive(
                NodeModel node,
                MeshPrimitiveModel primitive,
                boolean skinned,
                boolean rigid,
                int slot,
                List<String> names) {
            if (primitive.getMode() != GL_TRIANGLES) {
                issues.add(ImportIssue.error(
                        "non_triangles",
                        "Primitive mode " + primitive.getMode() + " unsupported — export triangulated meshes."));
                return null;
            }
            Map<String, AccessorModel> attributes = primitive.getAttributes();
            AccessorModel positionAccessor = attributes.get("POSITION");
            if (positionAccessor == null) {
                issues.add(ImportIssue.error("no_position", "Primitive has no POSITION attribute."));
                return null;
            }
            float[] positions = readFloats(positionAccessor, 3);
            int vertexCount = positions.length / 3;

            int[] indices;
            if (primitive.getIndices() != null) {
                indices = readInts(primitive.getIndices());
            } else {
                indices = new int[vertexCount];
                for (int i = 0; i < vertexCount; i++) indices[i] = i;
            }

            float[] normals;
            if (attributes.containsKey("NORMAL")) {
                normals = readFloats(attributes.get("NORMAL"), 3);
            } else {
                normals = recomputeNormals(positions, indices);
                issues.add(ImportIssue.warning("no_normals", "NORMAL missing; flat normals were rebuilt."));
            }

            float[] uv0;
            if (attributes.containsKey("TEXCOORD_0")) {
                uv0 = readFloats(attributes.get("TEXCOORD_0"), 2);
            } else {
                uv0 = new float[vertexCount * 2];
                issues.add(ImportIssue.info("no_uv", "TEXCOORD_0 missing; zero UVs assigned."));
            }

            byte[] colors = null;
            if (attributes.containsKey("COLOR_0")) {
                AccessorData data = dataOf(attributes.get("COLOR_0"));
                if (data instanceof AccessorFloatData floatData) {
                    int comps = floatData.getNumComponentsPerElement();
                    colors = new byte[vertexCount * 4];
                    // linear in the file, as glTF's colours are; drawn here as display values (alpha is not a colour)
                    for (int v = 0; v < vertexCount; v++) {
                        for (int c = 0; c < 4; c++) {
                            float value = c < comps ? floatData.get(v, c) : 1f;
                            colors[v * 4 + c] = (byte) Colors.channel(c < 3 ? Colors.linearToSrgb(value) : value);
                        }
                    }
                } else {
                    issues.add(ImportIssue.warning("color_format", "Non-float COLOR_0 skipped."));
                }
            }

            byte[] joints = null;
            float[] weights = null;
            int[] keptRawJoints = null;
            if (skinned) {
                if (!attributes.containsKey("JOINTS_0") || !attributes.containsKey("WEIGHTS_0")) {
                    issues.add(ImportIssue.warning(
                            "no_skin_attrs",
                            "Skinned primitive without JOINTS_0/WEIGHTS_0; bound rigidly to the root joint."));
                    joints = new byte[vertexCount * 4];
                    weights = new float[vertexCount * 4];
                    for (int v = 0; v < vertexCount; v++) weights[v * 4] = 1f;
                } else {
                    int[] rawJoints = readInts4(attributes.get("JOINTS_0"), vertexCount);
                    weights = readFloats(attributes.get("WEIGHTS_0"), 4);
                    joints = new byte[vertexCount * 4];
                    List<NodeModel> skinJoints = skin.getJoints();
                    if (skinJoints.size() > BoneChunks.MAX) {
                        // the bytes below wrap past 255; the mesh is split by these (BoneChunks)
                        keptRawJoints = rawJoints;
                    }
                    for (int v = 0; v < vertexCount; v++) {
                        float sum = 0;
                        for (int c = 0; c < 4; c++) sum += weights[v * 4 + c];
                        if (sum <= 1e-6f) {
                            weights[v * 4] = 1f;
                        } else if (Math.abs(sum - 1f) > 1e-3f) {
                            for (int c = 0; c < 4; c++) weights[v * 4 + c] /= sum;
                        }
                        for (int c = 0; c < 4; c++) {
                            // raw skin-order indices — the mesh joint table IS the skin table
                            joints[v * 4 + c] = (byte) rawJoints[v * 4 + c];
                            if (weights[v * 4 + c] > 0f && rawJoints[v * 4 + c] < skinJoints.size()) {
                                Integer topo = topoIndexOf.get(skinJoints.get(rawJoints[v * 4 + c]));
                                if (topo != null) {
                                    deformJoints.add(topo);
                                }
                            }
                        }
                    }
                }
            } else {
                // static mesh: bake node transform (and the global orientation / scale bake) into vertices
                Matrix4f bake = staticBakeMatrix(node);
                bakeVertices(bake, positions, normals);
                if (bake.determinant3x3() < 0f) {
                    // a mirroring node turns the winding round with the positions (glTF: its determinant says which
                    // way the faces are wound), and baked into the vertices nothing turns it back
                    reverseWinding(indices);
                }
                if (rigid) {
                    joints = new byte[vertexCount * 4];
                    weights = new float[vertexCount * 4];
                    for (int v = 0; v < vertexCount; v++) {
                        weights[v * 4] = 1f;
                    }
                }
            }
            if (skinned && hasBake && bakeScale != 1f) {
                // A skinned mesh's vertices are in the skin's own space and the node transform does not apply to
                // them, but the import scale does, since it is distributed through the joints. Skinning is
                // `jointGlobal · inverseBind · v`: scaling the joints scales the first, so the other two have to
                // follow or the model comes out the right size inside out. The inverse binds are scaled in
                // readInverseBind; this is the vertices.
                for (int i = 0; i < positions.length; i++) {
                    positions[i] *= bakeScale;
                }
            }
            // ...and so do its morph deltas: a delta is a displacement of those same vertices, so a shape on a rig the
            // import scales would otherwise move the face by the unscaled amount. A skinned mesh takes the scale alone
            // (its node transform is not its own), a static one the whole bake.
            MorphTarget[] morphTargets = readMorphTargets(
                    primitive,
                    vertexCount,
                    names,
                    skinned
                            ? (hasBake && bakeScale != 1f ? new Matrix4f().scale(bakeScale) : null)
                            : staticBakeMatrix(node));
            SubMesh submesh =
                    new SubMesh(slot, positions, normals, uv0, colors, joints, weights, indices, morphTargets);
            if (keptRawJoints != null) {
                rawJointsOf.put(submesh, keptRawJoints);
            }
            return submesh;
        }

        /**
         * The primitive's morph targets: glTF's {@code targets}, Unreal's morph targets, Blender's shape keys (doc 31
         * §3.1). Empty when the file has none, which costs the import nothing.
         *
         * <p>Deltas are transformed as vectors, not points. glTF stores displacements, so the bake must go through
         * {@code transformDirection} (rotation and scale, never the translation): adding the translation would move
         * every shape by the whole node offset, the mesh exploding the moment a weight goes above zero. A skinned
         * mesh's {@code bake} is the import scale alone, or null when there is none (see {@link #convertPrimitive}).
         *
         * <p>Stored sparsely: only the vertices a target actually moves. A shape that moves nothing is reported and
         * dropped; it is usually an export that lost the shape.
         */
        MorphTarget[] readMorphTargets(
                MeshPrimitiveModel primitive, int vertexCount, List<String> names, @Nullable Matrix4f bake) {
            List<Map<String, AccessorModel>> targets = primitive.getTargets();
            if (targets == null || targets.isEmpty()) {
                return new MorphTarget[0];
            }
            List<MorphTarget> out = new ArrayList<>();
            Vector3f v = new Vector3f();
            for (int t = 0; t < targets.size(); t++) {
                Map<String, AccessorModel> target = targets.get(t);
                AccessorModel positionAccessor = target.get("POSITION");
                if (positionAccessor == null) {
                    issues.add(ImportIssue.warning(
                            "morph_no_position", "Morph target " + t + " has no POSITION deltas; skipped."));
                    continue;
                }
                float[] deltas = readFloats(positionAccessor, 3);
                if (deltas.length != vertexCount * 3) {
                    issues.add(ImportIssue.warning(
                            "morph_vertex_count",
                            "Morph target " + t + " covers " + deltas.length / 3 + " vertices, not " + vertexCount
                                    + "; skipped."));
                    continue;
                }
                float[] normalDeltas = target.containsKey("NORMAL") ? readFloats(target.get("NORMAL"), 3) : null;
                if (normalDeltas != null && normalDeltas.length != deltas.length) {
                    normalDeltas = null;
                }
                if (bake != null) {
                    bakeDeltas(bake, deltas, v);
                    if (normalDeltas != null) {
                        bakeDeltas(bake, normalDeltas, v);
                    }
                }
                String name = t < names.size() && !names.get(t).isEmpty() ? names.get(t) : "morph_" + t;
                MorphTarget built = sparse(name, deltas, normalDeltas);
                if (built == null) {
                    issues.add(ImportIssue.info("morph_empty", "Morph target '" + name + "' moves nothing; dropped."));
                    continue;
                }
                out.add(built);
            }
            return out.toArray(new MorphTarget[0]);
        }

        /** Keeps only the vertices whose delta is worth storing; null when that is none of them. */
        @Nullable
        static MorphTarget sparse(String name, float[] deltas, @Nullable float[] normalDeltas) {
            int[] moved = new int[deltas.length / 3];
            int count = 0;
            for (int i = 0; i < moved.length; i++) {
                if (Math.abs(deltas[i * 3]) > MORPH_EPS
                        || Math.abs(deltas[i * 3 + 1]) > MORPH_EPS
                        || Math.abs(deltas[i * 3 + 2]) > MORPH_EPS) {
                    moved[count++] = i;
                }
            }
            if (count == 0) {
                return null;
            }
            int[] vertices = Arrays.copyOf(moved, count);
            float[] positions = new float[count * 3];
            float[] normals = normalDeltas == null ? null : new float[count * 3];
            for (int i = 0; i < count; i++) {
                int v = vertices[i];
                System.arraycopy(deltas, v * 3, positions, i * 3, 3);
                if (normals != null) {
                    System.arraycopy(normalDeltas, v * 3, normals, i * 3, 3);
                }
            }
            return new MorphTarget(name, vertices, positions, normals);
        }

        static void bakeDeltas(Matrix4f matrix, float[] deltas, Vector3f scratch) {
            for (int i = 0; i < deltas.length; i += 3) {
                matrix.transformDirection(scratch.set(deltas[i], deltas[i + 1], deltas[i + 2]));
                deltas[i] = scratch.x;
                deltas[i + 1] = scratch.y;
                deltas[i + 2] = scratch.z;
            }
        }

        /**
         * A morph delta below this in every component is not stored: a tenth of a millimetre at human scale, below
         * what any shape means and above an exporter's float noise.
         */
        static final float MORPH_EPS = 1e-4f;

        /**
         * The names in {@code mesh.extras.targetNames}: the convention every exporter that names its shapes follows,
         * since the spec has nowhere else to put them. Absent when the shapes were never named, and then the targets
         * are {@code morph_0..n}.
         */
        static List<String> morphTargetNames(MeshModel mesh) {
            Object extras = mesh.getExtras();
            if (!(extras instanceof Map<?, ?> map)) {
                return List.of();
            }
            Object names = map.get("targetNames");
            if (!(names instanceof List<?> list)) {
                return List.of();
            }
            List<String> out = new ArrayList<>();
            for (Object name : list) {
                out.add(name == null ? "" : String.valueOf(name));
            }
            return out;
        }

        Matrix4f staticBakeMatrix(NodeModel node) {
            Matrix4f bake = new Matrix4f();
            if (hasBake) {
                bake.rotate(bakeRotation).scale(bakeScale);
            }
            return bake.mul(globalOf(node));
        }

        static void bakeVertices(Matrix4f matrix, float[] positions, float[] normals) {
            Vector3f v = new Vector3f();
            for (int i = 0; i < positions.length; i += 3) {
                matrix.transformPosition(v.set(positions[i], positions[i + 1], positions[i + 2]));
                positions[i] = v.x;
                positions[i + 1] = v.y;
                positions[i + 2] = v.z;
                matrix.transformDirection(v.set(normals[i], normals[i + 1], normals[i + 2]))
                        .normalize();
                normals[i] = v.x;
                normals[i + 1] = v.y;
                normals[i + 2] = v.z;
            }
        }

        static void reverseWinding(int[] indices) {
            for (int i = 0; i + 2 < indices.length; i += 3) {
                int second = indices[i + 1];
                indices[i + 1] = indices[i + 2];
                indices[i + 2] = second;
            }
        }

        static float[] recomputeNormals(float[] positions, int[] indices) {
            float[] normals = new float[positions.length];
            Vector3f a = new Vector3f(), b = new Vector3f(), c = new Vector3f(), n = new Vector3f();
            for (int i = 0; i < indices.length; i += 3) {
                int i0 = indices[i] * 3, i1 = indices[i + 1] * 3, i2 = indices[i + 2] * 3;
                a.set(positions[i0], positions[i0 + 1], positions[i0 + 2]);
                b.set(positions[i1], positions[i1 + 1], positions[i1 + 2]);
                c.set(positions[i2], positions[i2 + 1], positions[i2 + 2]);
                b.sub(a, b);
                c.sub(a, c);
                b.cross(c, n);
                for (int idx : new int[] {i0, i1, i2}) {
                    normals[idx] += n.x;
                    normals[idx + 1] += n.y;
                    normals[idx + 2] += n.z;
                }
            }
            for (int i = 0; i < normals.length; i += 3) {
                n.set(normals[i], normals[i + 1], normals[i + 2]);
                if (n.lengthSquared() > 1e-12f) {
                    n.normalize();
                } else {
                    n.set(0, 1, 0);
                }
                normals[i] = n.x;
                normals[i + 1] = n.y;
                normals[i + 2] = n.z;
            }
            return normals;
        }

        // ---- materials ----------------------------------------------------------------

        int materialSlotOf(MaterialModel materialModel) {
            if (materialModel == null) {
                return materialSlots.computeIfAbsent(null, ignored -> {
                    materials.add(MaterialData.defaultMaterial("default"));
                    return materials.size() - 1;
                });
            }
            return materialSlots.computeIfAbsent(materialModel, mm -> {
                materials.add(convertMaterial(mm));
                return materials.size() - 1;
            });
        }

        MaterialData convertMaterial(MaterialModel materialModel) {
            String name = uniqueName(nameOf(materialModel, "material_" + materials.size()));
            if (!(materialModel instanceof PbrMaterialModel pbr)) {
                issues.add(ImportIssue.warning("material_version", "Non-glTF-2.0 material '" + name + "' defaulted."));
                return MaterialData.defaultMaterial(name);
            }
            // a lit material with exactly the overrides the file states; a factor at the shader's default (white, no
            // glow, MASK) is agreement and is not written (see MaterialData). What the file leaves out is null here
            // and read as glTF's default: metallic 1, cutoff 0.5, one-sided, opaque.
            MaterialData material = MaterialData.defaultMaterial(name);
            PbrMetallicRoughnessModel metallicRoughness = pbr.getPbrMetallicRoughnessModel();
            String baseColorTex = textureNameOf(pbr.getBaseColorTextureModel());
            if (!baseColorTex.isEmpty()) {
                material = material.withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(baseColorTex));
            } else if (pbr.getBaseColorTextureModel() == null) {
                // glTF's base colour is the factor times a texture that is white when the material names none: a
                // colour-only material, what Blender writes for a Principled BSDF with no image, is that colour. Left
                // unbound it would draw the missing-texture checker, which a named but unreadable texture still does.
                material = material.withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.WHITE));
            }
            // glTF's factors are linear, and a colour here is the display value a shader multiplies by: the file's red
            // 0.666 is drawn as Blender and Unreal show it, 0.84, not 40% darker
            double[] baseColor = metallicRoughness == null ? null : metallicRoughness.getBaseColorFactor();
            if (baseColor != null) {
                material = material.withParam(BuiltinShaders.TINT, MaterialValue.color(displayColour(baseColor)));
            }
            String emissiveTex = textureNameOf(pbr.getEmissiveTextureModel());
            if (!emissiveTex.isEmpty()) {
                material = material.withParam(BuiltinShaders.EMISSION, MaterialValue.texture(emissiveTex));
            }
            double[] emissive = pbr.getEmissiveFactor();
            if (emissive != null) {
                float[] glow = displayColour(new double[] {emissive[0], emissive[1], emissive[2], 1.0});
                material = material.withParam(BuiltinShaders.EMISSION_COLOR, MaterialValue.color(glow));
            }
            Double cutoff = pbr.getAlphaCutoff();
            material = material.withBlend(
                            switch (pbr.getAlphaMode()) {
                                case MASK -> BlendMode.CUTOUT;
                                case BLEND -> blendAsDrawn(materialModel, name, pbr, baseColor);
                                case null, default -> BlendMode.OPAQUE;
                            })
                    .withCutoff(cutoff == null ? 0.5f : cutoff.floatValue())
                    .withTwoSided(Boolean.TRUE.equals(pbr.isDoubleSided()));
            Double metallic = metallicRoughness == null ? null : metallicRoughness.getMetallicFactor();
            Double roughness = metallicRoughness == null ? null : metallicRoughness.getRoughnessFactor();
            material = attachLabPbrMaps(material, name, pbr, metallic, roughness, emissive);
            return material;
        }

        /**
         * What a material the file calls BLEND draws as, by its texture (doc 77 §8.15.1). Blender writes BLEND for any
         * material whose texture's alpha is wired to the shader, so a character with cut-out texels arrives marked
         * see-through; drawn translucent it writes no depth ({@code DrawMaterial.depthWrite}) and, two-sided, shows its
         * inside through its front. See-through vertex colours are checked per primitive, where they are read.
         */
        private BlendMode blendAsDrawn(
                MaterialModel materialModel, String name, PbrMaterialModel pbr, @Nullable double[] baseColor) {
            TextureModel texture = pbr.getBaseColorTextureModel();
            if (baseColor != null && baseColor.length > 3 && baseColor[3] < 1.0
                    || texture == null
                    || texture.getImageModel() == null) {
                return BlendMode.TRANSLUCENT;
            }
            BlendMode drawn = drawnAlphaOf.computeIfAbsent(
                    texture.getImageModel(), image -> drawnAlpha(LabPbrPacker.decode(imageBytesOf(texture))));
            if (drawn != BlendMode.TRANSLUCENT) {
                blendReadFromTexture.put(materialModel, name);
            }
            return drawn;
        }

        /**
         * The share of a texture's visible texels that may be half-clear and still be a cutout's: the soft rim a
         * painter's brush or a resize leaves along a cut edge, a few hundred texels of a 1024² character sheet, not a
         * pane of glass.
         */
        static final double CUT_EDGE_SHARE = 0.01;

        static BlendMode drawnAlpha(@Nullable BufferedImage image) {
            if (image == null) {
                return BlendMode.TRANSLUCENT;
            }
            if (!image.getColorModel().hasAlpha()) {
                return BlendMode.OPAQUE;
            }
            int width = image.getWidth();
            int[] row = new int[width];
            long clear = 0, half = 0, solid = 0;
            for (int y = 0; y < image.getHeight(); y++) {
                image.getRGB(0, y, width, 1, row, 0, width);
                for (int argb : row) {
                    int alpha = argb >>> 24;
                    if (alpha == 0) {
                        clear++;
                    } else if (alpha == 255) {
                        solid++;
                    } else {
                        half++;
                    }
                }
            }
            if (clear == 0 && half == 0) {
                return BlendMode.OPAQUE;
            }
            return half <= (solid + half) * CUT_EDGE_SHARE ? BlendMode.CUTOUT : BlendMode.TRANSLUCENT;
        }

        static boolean seeThrough(@Nullable byte[] rgba) {
            if (rgba == null) {
                return false;
            }
            for (int i = 3; i < rgba.length; i += 4) {
                if (rgba[i] != (byte) 255) {
                    return true;
                }
            }
            return false;
        }

        private MaterialData attachLabPbrMaps(
                MaterialData material,
                String matName,
                PbrMaterialModel pbr,
                @Nullable Double metallic,
                @Nullable Double roughness,
                @Nullable double[] emissive) {
            TextureModel normalModel = pbr.getNormalTextureModel();
            TextureModel occlusionModel = pbr.getOcclusionTextureModel();
            if (normalModel != null || occlusionModel != null) {
                var normalImg = LabPbrPacker.decode(imageBytesOf(normalModel));
                var occlusionImg = LabPbrPacker.decode(imageBytesOf(occlusionModel));
                if (normalImg != null || occlusionImg != null) {
                    double normalScale = pbr.getNormalScale() == null ? 1.0 : pbr.getNormalScale();
                    double occStrength = pbr.getOcclusionStrength() == null ? 1.0 : pbr.getOcclusionStrength();
                    try {
                        byte[] png = LabPbrPacker.packNormalMap(normalImg, normalScale, occlusionImg, occStrength);
                        String texName = uniqueName(matName + "_n");
                        textures.add(new ImportedTexture(texName, "image/png", png));
                        material = material.withParam(BuiltinShaders.NORMAL, MaterialValue.texture(texName));
                    } catch (Exception e) {
                        issues.add(ImportIssue.warning(
                                "pbr_normal_pack", "Cannot pack LabPBR normal map for '" + matName + "': " + e));
                    }
                }
            }

            TextureModel mrModel = pbr.getMetallicRoughnessTextureModel();
            TextureModel emissiveModel = pbr.getEmissiveTextureModel();
            boolean hasEmissiveFactor = emissive != null
                    && ((emissive.length > 0 && emissive[0] > 0.0)
                            || (emissive.length > 1 && emissive[1] > 0.0)
                            || (emissive.length > 2 && emissive[2] > 0.0));
            // glTF's defaults, as Blender and Unreal read them: a factor left out is 1, metal and rough. Blender writes
            // neither when it is 1, so a fully metal material comes with no metallic factor at all
            double roughnessFactor = roughness == null ? 1.0 : roughness;
            double metallicFactor = metallic == null ? 1.0 : metallic;
            boolean hasMrFactors = metallicFactor > 0.0 || roughnessFactor < 1.0;
            if (mrModel != null || emissiveModel != null || hasEmissiveFactor || hasMrFactors) {
                var mrImg = LabPbrPacker.decode(imageBytesOf(mrModel));
                var emissiveImg = LabPbrPacker.decode(imageBytesOf(emissiveModel));
                try {
                    byte[] png =
                            LabPbrPacker.packSpecularMap(mrImg, roughnessFactor, metallicFactor, emissiveImg, emissive);
                    String texName = uniqueName(matName + "_s");
                    textures.add(new ImportedTexture(texName, "image/png", png));
                    material = material.withParam(BuiltinShaders.SPECULAR, MaterialValue.texture(texName));
                } catch (Exception e) {
                    issues.add(ImportIssue.warning(
                            "pbr_specular_pack", "Cannot pack LabPBR specular map for '" + matName + "': " + e));
                }
            }
            return material;
        }

        @Nullable
        private byte[] imageBytesOf(@Nullable TextureModel texture) {
            if (texture == null || texture.getImageModel() == null) {
                return null;
            }
            try {
                var buffer = texture.getImageModel().getImageData();
                byte[] bytes = new byte[buffer.remaining()];
                buffer.slice().get(bytes);
                return bytes;
            } catch (Exception e) {
                return null;
            }
        }

        String textureNameOf(TextureModel texture) {
            if (texture == null || texture.getImageModel() == null) return "";
            ImageModel image = texture.getImageModel();
            return textureNames.computeIfAbsent(image, img -> {
                String name = uniqueName(nameOf(img, "texture_" + textures.size()));
                byte[] bytes;
                try {
                    var buffer = img.getImageData();
                    bytes = new byte[buffer.remaining()];
                    buffer.slice().get(bytes);
                } catch (Exception e) {
                    issues.add(ImportIssue.warning(
                            "texture_read", "Cannot read texture '" + name + "': " + e.getMessage()));
                    return "";
                }
                textures.add(
                        new ImportedTexture(name, img.getMimeType() == null ? "image/png" : img.getMimeType(), bytes));
                return name;
            });
        }

        // ---- animations ---------------------------------------------------------------

        void convertAnimations() {
            List<AnimationModel> animations = model.getAnimationModels();
            if (animations.isEmpty()) return;
            if (skeleton == null) {
                issues.add(ImportIssue.warning(
                        "anim_no_skeleton", animations.size() + " animations skipped: no skeleton was imported."));
                return;
            }
            List<ReadClip> read = new ArrayList<>();
            Set<Integer> animated = new TreeSet<>();
            Set<Integer> translated = new HashSet<>();
            for (AnimationModel animation : animations) {
                ReadClip clip = readAnimation(animation, read.size());
                if (clip != null) {
                    read.add(clip);
                    animated.addAll(clip.animatedJoints());
                    translated.addAll(clip.translatedJoints());
                }
            }
            // One joint for the whole file, as Unreal takes every clip's root motion from the skeleton's root bone
            // (UAnimSequence::ExtractRootTrackTransform reads bone 0). Chosen clip by clip, a clip whose root stands
            // still got the next joint down, and every in-place clip had that joint's sway and turn lifted out of its
            // pose as travel. Now such a clip has no root motion, and its pose is as authored.
            String rootJoint = rootMotionJoint(animated, translated);
            if (settings.bakeHelperJoints()) {
                bakeHelperJoints(read, rootJoint);
            }
            for (ReadClip clip : read) {
                // after the bake, so the lifted curve and the pose it was lifted from share one frame
                RootMotionTrack rootMotion = extractRootMotion(clip.name(), clip.tracks(), rootJoint, clip.duration());
                clips.add(new Clip(
                        clip.name(),
                        clip.duration(),
                        settings.defaultLoop(),
                        clip.tracks().toArray(Track[]::new),
                        Clip.NO_NOTIFIES,
                        rootMotion));
            }
        }

        /**
         * {@link ImportSettings#bakeHelperJoints}: every helper joint's animation moved onto the joints under it, clip
         * by clip, so each helper stands at its bind pose in all of them.
         *
         * <p>A helper is a joint no vertex is weighted to that has weighted joints below it. For a helper {@code H} and
         * a child {@code C}, the child's new local transform at each key is {@code bind(H)⁻¹ · H(t) · C(t)}: where it
         * was, under a parent that no longer moves. Helpers are visited root first, so one under another hands the
         * motion it has just been given on down; that is also why a helper no clip animates is still a candidate: it is
         * animated once the one above it has been folded into it.
         *
         * <p>Before the root motion is lifted, and never the root motion joint or anything above it: what is lifted is
         * that joint's own travel, through its ancestors' bind pose ({@link #rootParentBasis}), and folding either away
         * would leave nothing to lift.
         */
        void bakeHelperJoints(List<ReadClip> read, @Nullable String rootJoint) {
            int root = rootJoint == null ? -1 : skeleton.indexOf(rootJoint);
            List<Integer> helpers = new ArrayList<>();
            for (int joint = 0; joint < skeleton.jointCount(); joint++) { // topological, root first
                if (!deformJoints.contains(joint)
                        && headsSomethingWeighted(joint)
                        && (root < 0 || !descends(root, joint))) {
                    helpers.add(joint);
                }
            }
            LocalPose bind = new LocalPose(skeleton.jointCount());
            skeleton.copyBindPoseTo(bind);
            Set<Integer> baked = new TreeSet<>();
            for (ReadClip clip : read) {
                for (int helper : helpers) {
                    if (foldIntoChildren(clip.tracks(), helper, bind)) {
                        baked.add(helper);
                    }
                }
            }
            if (!baked.isEmpty()) {
                List<String> names = new ArrayList<>();
                for (int helper : baked) {
                    names.add(jointNames[helper]);
                }
                issues.add(ImportIssue.info(
                        "helper_joints_baked",
                        "Helper joints baked into the joints under them: " + String.join(", ", names) + "."));
            }
        }

        /**
         * One helper of one clip; see {@link #bakeHelperJoints}. Keyed at every time either curve has a key, and every
         * sixtieth of a second where one of them is not linear: the product of two curves between their keys is only
         * what linear keys say when the keys are dense, and a stepped or cubic curve's shape is not in its keys at all.
         *
         * @return whether this clip animated the helper at all
         */
        private boolean foldIntoChildren(List<Track> tracks, int helper, LocalPose bind) {
            Track[] own = channels(tracks, jointNames[helper]);
            if (own[0] == null && own[1] == null && own[2] == null) {
                return false; // this clip leaves it at its bind pose already
            }
            Matrix4f unbind = AffineInverse.invert(localMatrix(helper, bind, new Track[3], 0f, new Matrix4f()));
            Matrix4f parent = new Matrix4f();
            Matrix4f local = new Matrix4f();
            Vector3f t = new Vector3f();
            Vector3f s = new Vector3f();
            Quaternionf q = new Quaternionf();
            for (int child = helper + 1; child < skeleton.jointCount(); child++) {
                if (skeleton.joint(child).parent() != helper) {
                    continue;
                }
                Track[] theirs = channels(tracks, jointNames[child]);
                float[] times = foldTimes(own, theirs);
                float[] translation = new float[times.length * 3];
                float[] rotation = new float[times.length * 4];
                float[] scale = new float[times.length * 3];
                // written when it was there or now differs from the bind: a unit scale stays implicit
                boolean scaled = theirs[2] != null;
                for (int k = 0; k < times.length; k++) {
                    localMatrix(helper, bind, own, times[k], parent);
                    localMatrix(child, bind, theirs, times[k], local);
                    unbind.mulAffine(parent, parent).mulAffine(local, local);
                    local.getTranslation(t);
                    local.getScale(s);
                    // unnormalized: JOML's "normalized" assumes unit columns, and a joint scaled 1.65 read that way
                    // turned 12° wrong
                    Rotations.of(local, q);
                    translation[k * 3] = t.x;
                    translation[k * 3 + 1] = t.y;
                    translation[k * 3 + 2] = t.z;
                    rotation[k * 4] = q.x;
                    rotation[k * 4 + 1] = q.y;
                    rotation[k * 4 + 2] = q.z;
                    rotation[k * 4 + 3] = q.w;
                    scale[k * 3] = s.x;
                    scale[k * 3 + 1] = s.y;
                    scale[k * 3 + 2] = s.z;
                    scaled |= Math.abs(s.x - bind.sx(child)) > TRAVEL_EPSILON
                            || Math.abs(s.y - bind.sy(child)) > TRAVEL_EPSILON
                            || Math.abs(s.z - bind.sz(child)) > TRAVEL_EPSILON;
                }
                hemisphereFix(rotation, Interpolation.LINEAR);
                String name = jointNames[child];
                put(tracks, new Track(name, TrackPath.TRANSLATION, Interpolation.LINEAR, times, translation));
                put(tracks, new Track(name, TrackPath.ROTATION, Interpolation.LINEAR, times, rotation));
                if (scaled) {
                    put(tracks, new Track(name, TrackPath.SCALE, Interpolation.LINEAR, times, scale));
                }
            }
            tracks.removeIf(track -> track.jointName().equals(jointNames[helper]));
            return true;
        }

        /** A joint's translation, rotation and scale curves in {@code tracks}, by path; null where it has none. */
        private static Track[] channels(List<Track> tracks, String joint) {
            Track[] found = new Track[TrackPath.values().length];
            for (Track track : tracks) {
                if (track.jointName().equals(joint)) {
                    found[track.path().ordinal()] = track;
                }
            }
            return found;
        }

        /** A joint's local matrix at {@code time}: its curves where it has them, its bind pose where not. */
        private static Matrix4f localMatrix(int joint, LocalPose bind, Track[] curves, float time, Matrix4f dest) {
            float[] value = new float[4];
            float tx = bind.tx(joint), ty = bind.ty(joint), tz = bind.tz(joint);
            float rx = bind.rx(joint), ry = bind.ry(joint), rz = bind.rz(joint), rw = bind.rw(joint);
            float sx = bind.sx(joint), sy = bind.sy(joint), sz = bind.sz(joint);
            if (curves[TrackPath.TRANSLATION.ordinal()] != null) {
                curves[TrackPath.TRANSLATION.ordinal()].sample(time, -1, value);
                tx = value[0];
                ty = value[1];
                tz = value[2];
            }
            if (curves[TrackPath.ROTATION.ordinal()] != null) {
                curves[TrackPath.ROTATION.ordinal()].sample(time, -1, value);
                rx = value[0];
                ry = value[1];
                rz = value[2];
                rw = value[3];
            }
            if (curves[TrackPath.SCALE.ordinal()] != null) {
                curves[TrackPath.SCALE.ordinal()].sample(time, -1, value);
                sx = value[0];
                sy = value[1];
                sz = value[2];
            }
            return dest.translationRotateScale(tx, ty, tz, rx, ry, rz, rw, sx, sy, sz);
        }

        /** Every key time of the helper's and the child's curves, and a 60 Hz grid where one is not linear. */
        private static float[] foldTimes(Track[] own, Track[] theirs) {
            TreeSet<Float> times = new TreeSet<>();
            boolean dense = false;
            float first = Float.POSITIVE_INFINITY;
            float last = Float.NEGATIVE_INFINITY;
            for (Track[] curves : List.of(own, theirs)) {
                for (Track curve : curves) {
                    if (curve == null) {
                        continue;
                    }
                    for (float time : curve.copyTimes()) {
                        times.add(time);
                    }
                    dense |= curve.interp() != Interpolation.LINEAR;
                    first = Math.min(first, curve.startTime());
                    last = Math.max(last, curve.endTime());
                }
            }
            if (dense) {
                for (int step = 1; first + step / 60f < last; step++) {
                    float time = first + step / 60f;
                    Float below = times.floor(time);
                    Float above = times.ceiling(time);
                    // not a hair's breadth from a key: an interval that short divides by nearly zero
                    if ((below == null || time - below > 1e-4f) && (above == null || above - time > 1e-4f)) {
                        times.add(time);
                    }
                }
            }
            float[] out = new float[times.size()];
            int i = 0;
            for (float time : times) {
                out[i++] = time;
            }
            return out;
        }

        /** Replaces the curve on the same joint and path, or adds it when there was none. */
        private static void put(List<Track> tracks, Track track) {
            for (int i = 0; i < tracks.size(); i++) {
                Track old = tracks.get(i);
                if (old.jointName().equals(track.jointName()) && old.path() == track.path()) {
                    tracks.set(i, track);
                    return;
                }
            }
            tracks.add(track);
        }

        /** One animation as read, its root motion still in it: lifting that waits for every clip of the file. */
        private record ReadClip(
                String name,
                List<Track> tracks,
                float duration,
                Set<Integer> animatedJoints,
                Set<Integer> translatedJoints) {}

        @Nullable
        ReadClip readAnimation(AnimationModel animation, int index) {
            String name = uniqueName(nameOf(animation, "clip_" + index));
            List<Track> tracks = new ArrayList<>();
            float duration = 0;
            // every joint this clip animates, in topological (root-first) order; the root motion joint is picked from
            // them afterwards
            Set<Integer> animatedJoints = new TreeSet<>();
            // and the ones it moves, not merely turns: only those can be where the travel is
            Set<Integer> translatedJoints = new HashSet<>();
            for (AnimationModel.Channel channel : animation.getChannels()) {
                Integer topoIndex = topoIndexOf.get(channel.getNodeModel());
                if (topoIndex == null && aboveSkeleton.contains(channel.getNodeModel())) {
                    // where it stands is in the root; a channel holding it there is how Blender samples every take
                    if (leavesRest(channel)) {
                        issues.add(ImportIssue.warning(
                                "anim_above_skeleton",
                                "'" + name + "': '" + nameOf(channel.getNodeModel(), "node")
                                        + "' is above the skeleton's root and moves; that motion was left out."));
                    }
                    continue;
                }
                if (topoIndex == null) {
                    issues.add(ImportIssue.warning(
                            "anim_target_skipped", "'" + name + "': channel targets a non-joint node; skipped."));
                    continue;
                }
                TrackPath path =
                        switch (channel.getPath()) {
                            case "translation" -> TrackPath.TRANSLATION;
                            case "rotation" -> TrackPath.ROTATION;
                            case "scale" -> TrackPath.SCALE;
                            default -> null;
                        };
                if (path == null) {
                    issues.add(ImportIssue.warning(
                            "anim_path_skipped",
                            "'" + name + "': channel path '" + channel.getPath() + "' unsupported; skipped."));
                    continue;
                }
                AnimationModel.Sampler sampler = channel.getSampler();
                Interpolation interp =
                        switch (sampler.getInterpolation()) {
                            case STEP -> Interpolation.STEP;
                            case CUBICSPLINE -> Interpolation.CUBIC;
                            default -> Interpolation.LINEAR;
                        };
                float[] times = readFloats(sampler.getInput(), 1);
                int comps = path.components();
                int valuesPerKey = comps * (interp == Interpolation.CUBIC ? 3 : 1);
                float[] values = readFloats(sampler.getOutput(), valuesPerKey);
                if (times.length == 0 || values.length != times.length * valuesPerKey) {
                    issues.add(ImportIssue.warning(
                            "anim_data_mismatch",
                            "'" + name + "': sampler key/value count mismatch; channel skipped."));
                    continue;
                }
                float[][] fixed = ensureAscending(times, values, valuesPerKey, name);
                times = fixed[0];
                values = fixed[1];
                if (path == TrackPath.ROTATION) {
                    hemisphereFix(values, interp);
                }
                Matrix4f above = aboveRoot.get(topoIndex);
                if (above != null) {
                    foldAbove(above, path, interp, values);
                }
                if (hasBake) {
                    if (jointIsRoot[topoIndex]) {
                        bakeRootTrack(path, interp, values);
                    } else if (path == TrackPath.TRANSLATION) {
                        // ...and every other joint's translation too, as the bind pose gets it: a track overwrites
                        // the bind local, so a bind pose in blocks with animation in the exporter's units explodes
                        // the moment anything with translated joints plays.
                        for (int i = 0; i < values.length; i++) {
                            values[i] *= bakeScale;
                        }
                    }
                }
                animatedJoints.add(topoIndex);
                if (path == TrackPath.TRANSLATION && travels(values)) {
                    translatedJoints.add(topoIndex);
                }
                tracks.add(new Track(jointNames[topoIndex], path, interp, times, values));
                duration = Math.max(duration, times[times.length - 1]);
            }
            if (tracks.isEmpty()) {
                issues.add(ImportIssue.warning("anim_empty", "'" + name + "' has no usable channels; dropped."));
                return null;
            }
            if (duration <= 0) {
                duration = 1f / 60f; // single-pose clip
            }
            return new ReadClip(name, tracks, duration, animatedJoints, translatedJoints);
        }

        /**
         * The joint whose travel is the character's travel: design doc 05's "first animated node on the scene's root
         * chain". Concretely, the topmost animated joint that heads the deform hierarchy: no ancestor of it carries
         * skin weight, and every animated joint that does carry weight hangs below it.
         *
         * <p>Not simply "a parentless joint": a rig may have a root no take moves above the one that walks. Heading
         * the weighted hierarchy keeps a partial-body clip (an arm-only take) from having its shoulder mistaken for
         * the character root: the shoulder has weighted ancestors.
         *
         * <p>Only the weighted joints have to hang below it. A game rig keeps its IK targets, aim helpers and pole
         * vectors at the top level next to the real root, animated in every clip; requiring every animated joint to
         * descend from the candidate returned null for such a rig ({@code Leg_ik_L} beside {@code Root}), so no clip
         * had its root motion extracted, silently. A rig with no skin (an animation-only file) still uses that strict
         * rule, having nothing better.
         *
         * <p>It has to be a joint the clip moves. A joint heading the whole hierarchy with a static channel in some
         * clips would be chosen for those clips and, with no translation to lift, give them no root motion while
         * their siblings had it. "Moves" means the values change, not that the channel exists ({@link #travels}):
         * exported with Always Sample Animations, every joint gets a channel in every clip.
         *
         * <p>Asked once, of every clip of the file together ({@link #convertAnimations}): the joint the file moves
         * anywhere, not the joint each clip moves.
         *
         * @param translatedJoints the animated joints whose translation actually changes
         * @return the joint name, or null when no animated joint heads the deform hierarchy
         */
        @Nullable
        String rootMotionJoint(Set<Integer> animatedJoints, Set<Integer> translatedJoints) {
            if (animatedJoints.isEmpty()) {
                return null;
            }
            if (deformJoints.isEmpty()) {
                int candidate = animatedJoints.iterator().next(); // TreeSet: lowest topo index = topmost
                for (int joint : animatedJoints) {
                    if (!descends(joint, candidate)) {
                        return null;
                    }
                }
                return jointNames[candidate];
            }
            for (int candidate : animatedJoints) { // topological: the topmost qualifying joint wins
                // heads a weighted hierarchy: nothing weighted above it, something weighted below (an IK target has
                // neither, and is animated in every clip)
                if (!translatedJoints.contains(candidate)
                        || hasWeightedAncestor(candidate)
                        || !headsSomethingWeighted(candidate)) {
                    continue;
                }
                boolean headsThemAll = true;
                for (int joint : animatedJoints) {
                    if (joint != candidate && deformJoints.contains(joint) && !descends(joint, candidate)) {
                        headsThemAll = false;
                        break;
                    }
                }
                if (headsThemAll) {
                    return jointNames[candidate];
                }
            }
            return null;
        }

        private boolean descends(int joint, int ancestor) {
            for (int walk = joint; walk >= 0; walk = skeleton.joint(walk).parent()) {
                if (walk == ancestor) {
                    return true;
                }
            }
            return false;
        }

        private boolean headsSomethingWeighted(int joint) {
            for (int weighted : deformJoints) {
                if (descends(weighted, joint)) {
                    return true;
                }
            }
            return false;
        }

        private boolean hasWeightedAncestor(int joint) {
            for (int walk = skeleton.joint(joint).parent();
                    walk >= 0;
                    walk = skeleton.joint(walk).parent()) {
                if (deformJoints.contains(walk)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Lifts the root joint's horizontal travel out of the clip (design doc 05 §4): the returned track carries it,
         * and the track left in {@code tracks} is pinned in place. Vertical motion stays behind (a jump's height is how
         * the character is posed, not where it stands) unless the source asks for it
         * ({@code ImportSettings.extractVerticalRootMotion}): then the whole translation goes, as Unreal's root motion
         * is the whole of it, and the pose keeps the root where the clip's first frame had it (Unreal's Root Motion
         * Root Lock at Anim First Frame, the lock the horizontal has here too).
         *
         * <p>"Horizontal" is decided in model space, never in the joint's own axes. A Mixamo rig hangs its Hips under a
         * Z-up Armature scaled 0.01, so the joint's local Y is the direction of travel and its local Z is height;
         * splitting on local X/Z pins the height and leaves the walk in the pose. The parent chain is taken as a
         * constant, its bind pose ({@link #rootParentBasis}), so one matrix converts both ways.
         *
         * <p>The heading is extracted the same way by {@link #extractHeading}: the swing-twist split about the model's
         * up axis, not the joint's local Y.
         *
         * @param rootJoint the file's root motion joint ({@link #rootMotionJoint}), or null when it has none
         * @return the extracted motion, or null when there is nothing (or nothing safe) to extract
         */
        @Nullable
        RootMotionTrack extractRootMotion(
                String clipName, List<Track> tracks, @Nullable String rootJoint, float duration) {
            if (!settings.extractRootMotion() || rootJoint == null || skeleton == null) {
                return null;
            }
            int translationIndex = -1;
            for (int i = 0; i < tracks.size(); i++) {
                Track track = tracks.get(i);
                if (track.jointName().equals(rootJoint) && track.path() == TrackPath.TRANSLATION) {
                    translationIndex = i;
                }
            }
            if (translationIndex < 0) {
                return null; // the root never moves: nothing travels, nothing to lift
            }
            Track translation = tracks.get(translationIndex);
            if (translation.interp() == Interpolation.CUBIC) {
                // splitting a cubic curve means splitting its tangents too; rather than mangle them silently, leave
                // this clip alone and say so
                issues.add(ImportIssue.warning(
                        "root_motion_cubic",
                        "'" + clipName + "': root joint translates with CUBIC keys; root motion left in the pose."));
                return null;
            }

            Matrix4f toModel = rootParentBasis(rootJoint);
            Matrix4f toLocal = new Matrix4f(toModel).invert();
            float[] times = translation.copyTimes();
            float[] local = translation.copyValues();
            float[] travel = new float[local.length];
            float[] inPlace = new float[local.length];
            Vector3f v = new Vector3f();
            toModel.transformPosition(v.set(local[0], local[1], local[2]));
            float pinnedX = v.x, pinnedY = v.y, pinnedZ = v.z;
            boolean vertical = settings.extractVerticalRootMotion();
            for (int k = 0; k < times.length; k++) {
                int base = k * 3;
                toModel.transformPosition(v.set(local[base], local[base + 1], local[base + 2]));
                // the lifted curve is exactly what leaves the pose: horizontal at a fixed height, or all of it when the
                // source lifts the height too
                float height = v.y;
                travel[base] = v.x;
                travel[base + 1] = vertical ? height : pinnedY;
                travel[base + 2] = v.z;
                // and the pose keeps whatever was not lifted, standing still horizontally
                toLocal.transformPosition(v.set(pinnedX, vertical ? pinnedY : height, pinnedZ));
                inPlace[base] = v.x;
                inPlace[base + 1] = v.y;
                inPlace[base + 2] = v.z;
            }
            tracks.set(
                    translationIndex,
                    new Track(rootJoint, TrackPath.TRANSLATION, translation.interp(), times, inPlace));
            // the turn stays in the pose when the source says it is pose (ImportSettings.extractRootMotionTurn):
            // the travel above is then in the facing the clip was authored in, which the body keeps
            return new RootMotionTrack(
                    new Track(rootJoint, TrackPath.TRANSLATION, translation.interp(), times, travel),
                    settings.extractRootMotionTurn() ? extractHeading(clipName, tracks, rootJoint, toModel) : null,
                    duration);
        }

        /**
         * The heading, lifted out of the root's rotation: the rotational half of what {@link #extractRootMotion} does
         * to the translation.
         *
         * <p>A swing-twist split, not "read the Y euler": a root rotation is not only a heading. An animator leans the
         * hips, and that lean has to stay in the pose as the vertical translation does. What leaves is the turn about
         * the model's up axis, which is not the joint's local Y (a Mixamo rig hangs its Hips under a Z-up Armature),
         * and splitting about the joint's own Y would take the rig's rest offset with it and visibly break every
         * frame. So the basis the translation uses does the work here:
         *
         * <pre>{@code
         * Q      = parentRotation · qLocal          // the root's rotation in MODEL space
         * twist  = normalize(0, Q.y, 0, Q.w)        // its component about model +Y
         * swing  = twist⁻¹ · Q                      // everything else: the lean, the tilt
         * }</pre>
         *
         * <p>and the two halves are handed out as {@code Q = twist · swing}, the heading applied outermost, which makes
         * the split reconstructible:
         *
         * <ul>
         *   <li>the lifted curve gets {@code twist}, and {@code RootMotionTrack.deltaYawBetween} takes differences of
         *       it, so whatever rest heading the rig carries cancels out;</li>
         *   <li>the pose gets {@code twist₀ · swing}, so at t=0 it is exactly the original rotation and the rest offset
         *       is untouched. Dropping that {@code twist₀} is what visibly breaks the pose.</li>
         * </ul>
         *
         * <p>A clip that does not turn produces no heading track at all.
         *
         * @param toModel the root joint's parent's bind-pose model matrix, the one the translation is lifted through,
         *                so the two halves cannot disagree about which way is up
         * @return the heading curve, or null when this clip has no root rotation or never turns
         */
        @Nullable
        Track extractHeading(String clipName, List<Track> tracks, String rootJoint, Matrix4f toModel) {
            int rotationIndex = -1;
            for (int i = 0; i < tracks.size(); i++) {
                Track track = tracks.get(i);
                if (track.jointName().equals(rootJoint) && track.path() == TrackPath.ROTATION) {
                    rotationIndex = i;
                }
            }
            if (rotationIndex < 0) {
                return null; // the root never turns
            }
            Track rotation = tracks.get(rotationIndex);
            if (rotation.interp() == Interpolation.CUBIC) {
                // as for the translation: splitting a cubic means splitting its tangents, and mangling them silently is
                // worse than leaving the turn in the pose
                issues.add(ImportIssue.warning(
                        "root_motion_cubic",
                        "'" + clipName + "': root joint rotates with CUBIC keys; its heading is left in the pose."));
                return null;
            }

            // unnormalized (see decompose): a Mixamo Armature's basis is a hundredth the size, and read as unit
            // columns its quarter turn came out as 2°, so no heading was lifted
            Quaternionf parentRot = Rotations.of(toModel, new Quaternionf());
            Quaternionf parentInv = new Quaternionf(parentRot).conjugate();
            float[] times = rotation.copyTimes();
            float[] local = rotation.copyValues();
            float[] lifted = new float[local.length];
            float[] inPose = new float[local.length];

            Quaternionf model = new Quaternionf();
            Quaternionf twist = new Quaternionf();
            Quaternionf swing = new Quaternionf();
            Quaternionf firstTwist = null;
            boolean turns = false;
            for (int k = 0; k < times.length; k++) {
                int base = k * 4;
                model.set(local[base], local[base + 1], local[base + 2], local[base + 3]);
                parentRot.mul(model, model); // into model space
                twistAboutUp(model, twist);
                // swing = twist⁻¹ · Q, so that Q = twist · swing
                swing.set(twist).conjugate().mul(model);
                if (firstTwist == null) {
                    firstTwist = new Quaternionf(twist);
                } else if (!turns) {
                    // dot rather than component compare: q and −q are the same rotation, and an exporter is free to
                    // flip the sign between keys
                    turns = Math.abs(twist.dot(firstTwist)) < 1f - 1e-6f;
                }
                lifted[base] = twist.x;
                lifted[base + 1] = twist.y;
                lifted[base + 2] = twist.z;
                lifted[base + 3] = twist.w;
                // the pose keeps the lean, and the rig's own rest heading with it
                Quaternionf posed = new Quaternionf(firstTwist).mul(swing);
                parentInv.mul(posed, posed); // back into the joint's local space
                inPose[base] = posed.x;
                inPose[base + 1] = posed.y;
                inPose[base + 2] = posed.z;
                inPose[base + 3] = posed.w;
            }
            if (!turns) {
                return null; // nothing to lift; the pose keeps what it already had
            }
            tracks.set(rotationIndex, new Track(rootJoint, TrackPath.ROTATION, rotation.interp(), times, inPose));
            return new Track(rootJoint, TrackPath.ROTATION, rotation.interp(), times, lifted);
        }

        /**
         * The component of {@code q} about the model's up axis, normalized: the standard swing-twist projection, with
         * +Y as the axis. The degenerate case is real: a rotation of exactly 180° about a horizontal axis has
         * {@code y} and {@code w} both zero. Identity is the answer there, as such a rotation has no heading component.
         */
        private static void twistAboutUp(Quaternionf q, Quaternionf out) {
            float y = q.y;
            float w = q.w;
            float length = (float) Math.sqrt(y * y + w * w);
            if (length < 1e-6f) {
                out.set(0f, 0f, 0f, 1f);
                return;
            }
            out.set(0f, y / length, 0f, w / length);
        }

        /** Bind-pose model matrix of the root motion joint's parent; identity when it has none. */
        Matrix4f rootParentBasis(String rootJoint) {
            int index = skeleton.indexOf(rootJoint);
            int parent = index < 0 ? -1 : skeleton.joint(index).parent();
            return parent < 0 ? new Matrix4f() : bindMatrix(parent);
        }

        /**
         * Whether a translation track actually goes anywhere, rather than merely existing: the difference between
         * {@link #rootMotionJoint}'s "a joint the clip moves" working and silently picking the wrong joint. A Blender
         * export with Always Sample Animations bakes translation, rotation and scale onto every node of every clip, so
         * the armature object above the real root gets a constant-zero translation channel; it heads the whole
         * hierarchy, satisfies every other condition and beat the real root, producing a root motion track with no
         * motion in it.
         *
         * <p>Downstream, nothing points here: the clip has a track, {@code enableRootMotion} is true, the montage
         * reports {@code hasRootMotion}, the mover queues a {@code MontageRootMotionMove} and the move advances, and
         * the body does not move.
         *
         * <p>The tolerance is in blocks (the bake has already been applied): a tenth of a millimetre of float noise
         * across a baked constant is not travel.
         */
        static boolean travels(float[] values) {
            for (int axis = 0; axis < 3; axis++) {
                float first = values[axis];
                for (int i = axis; i < values.length; i += 3) {
                    if (Math.abs(values[i] - first) > TRAVEL_EPSILON) {
                        return true;
                    }
                }
            }
            return false;
        }

        /** See {@link #travels}: a tenth of a millimetre, in blocks. */
        static final float TRAVEL_EPSILON = 1e-4f;

        /** Drops keys with non-increasing times (some exporters emit duplicates). */
        float[][] ensureAscending(float[] times, float[] values, int valuesPerKey, String clipName) {
            boolean ok = true;
            for (int i = 1; i < times.length; i++) {
                if (times[i] <= times[i - 1]) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                return new float[][] {times, values};
            }
            List<Integer> keep = new ArrayList<>();
            float last = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < times.length; i++) {
                if (times[i] > last) {
                    keep.add(i);
                    last = times[i];
                }
            }
            issues.add(ImportIssue.warning(
                    "anim_time_order",
                    "'" + clipName + "': " + (times.length - keep.size()) + " non-ascending keys dropped."));
            float[] newTimes = new float[keep.size()];
            float[] newValues = new float[keep.size() * valuesPerKey];
            for (int i = 0; i < keep.size(); i++) {
                int src = keep.get(i);
                newTimes[i] = times[src];
                System.arraycopy(values, src * valuesPerKey, newValues, i * valuesPerKey, valuesPerKey);
            }
            return new float[][] {newTimes, newValues};
        }

        /**
         * Flips quaternion keys whose dot with the previous key is negative, so nlerp between
         * adjacent keys takes the short way round. {@link Track} trusts this invariant and does not
         * re-check it while sampling.
         */
        static void hemisphereFix(float[] values, Interpolation interp) {
            int stride = interp == Interpolation.CUBIC ? 12 : 4;
            int valueOffset = interp == Interpolation.CUBIC ? 4 : 0; // CUBIC: inTangent, value, outTangent
            int keys = values.length / stride;
            for (int k = 1; k < keys; k++) {
                int prev = (k - 1) * stride + valueOffset;
                int cur = k * stride + valueOffset;
                float dot = 0f;
                for (int c = 0; c < 4; c++) {
                    dot += values[prev + c] * values[cur + c];
                }
                if (dot < 0f) {
                    for (int c = 0; c < stride; c++) {
                        values[k * stride + c] = -values[k * stride + c];
                    }
                }
            }
        }

        /**
         * A root joint's keys under {@code above}, the nodes over it that its bind local took in
         * ({@link #buildSkeleton}): each becomes {@code above · key}. A cubic key's tangents are rates, so they take
         * the linear part only.
         */
        static void foldAbove(Matrix4f above, TrackPath path, Interpolation interp, float[] values) {
            Vector3f t = new Vector3f();
            Quaternionf r = new Quaternionf();
            Vector3f s = new Vector3f();
            decompose(above, t, r, s);
            int comps = path.components();
            Vector3f v = new Vector3f();
            Quaternionf q = new Quaternionf();
            for (int base = 0, chunk = 0; base < values.length; base += comps, chunk++) {
                boolean tangent = interp == Interpolation.CUBIC && chunk % 3 != 1;
                switch (path) {
                    case TRANSLATION -> {
                        v.set(values[base], values[base + 1], values[base + 2]);
                        if (tangent) {
                            above.transformDirection(v);
                        } else {
                            above.transformPosition(v);
                        }
                        values[base] = v.x;
                        values[base + 1] = v.y;
                        values[base + 2] = v.z;
                    }
                    case ROTATION -> {
                        q.set(values[base], values[base + 1], values[base + 2], values[base + 3]);
                        new Quaternionf(r).mul(q, q);
                        values[base] = q.x;
                        values[base + 1] = q.y;
                        values[base + 2] = q.z;
                        values[base + 3] = q.w;
                    }
                    case SCALE -> {
                        values[base] *= s.x;
                        values[base + 1] *= s.y;
                        values[base + 2] *= s.z;
                    }
                }
            }
        }

        /** Whether some key of the channel takes its node from where the node stands in the file. */
        boolean leavesRest(AnimationModel.Channel channel) {
            int comps =
                    switch (channel.getPath()) {
                        case "translation", "scale" -> 3;
                        case "rotation" -> 4;
                        default -> 0;
                    };
            if (comps == 0) {
                return false;
            }
            AnimationModel.Sampler sampler = channel.getSampler();
            boolean cubic = sampler.getInterpolation() == AnimationModel.Interpolation.CUBICSPLINE;
            float[] values = readFloats(sampler.getOutput(), comps);
            Vector3f t = new Vector3f();
            Quaternionf r = new Quaternionf();
            Vector3f s = new Vector3f();
            decompose(localOf(channel.getNodeModel()), t, r, s);
            float[] rest =
                    switch (comps) {
                        case 4 -> new float[] {r.x, r.y, r.z, r.w};
                        default ->
                            "scale".equals(channel.getPath())
                                    ? new float[] {s.x, s.y, s.z}
                                    : new float[] {t.x, t.y, t.z};
                    };
            for (int key = 0; key * comps < values.length; key++) {
                if (cubic && key % 3 != 1) {
                    continue;
                }
                float dot = 0f;
                float off = 0f;
                for (int c = 0; c < comps; c++) {
                    dot += values[key * comps + c] * rest[c];
                    off = Math.max(off, Math.abs(values[key * comps + c] - rest[c]));
                }
                if (comps == 4 ? Math.abs(dot) < 1f - 1e-6f : off > 1e-5f) {
                    return true;
                }
            }
            return false;
        }

        /** Applies the orientation / scale bake to a root joint's animation values. */
        void bakeRootTrack(TrackPath path, Interpolation interp, float[] values) {
            int comps = path.components();
            Vector3f v = new Vector3f();
            Quaternionf q = new Quaternionf();
            for (int base = 0; base < values.length; base += comps) {
                switch (path) {
                    case TRANSLATION -> {
                        v.set(values[base], values[base + 1], values[base + 2]).mul(bakeScale);
                        bakeRotation.transform(v);
                        values[base] = v.x;
                        values[base + 1] = v.y;
                        values[base + 2] = v.z;
                    }
                    case ROTATION -> {
                        q.set(values[base], values[base + 1], values[base + 2], values[base + 3]);
                        new Quaternionf(bakeRotation).mul(q, q);
                        values[base] = q.x;
                        values[base + 1] = q.y;
                        values[base + 2] = q.z;
                        values[base + 3] = q.w;
                    }
                    case SCALE -> {
                        /* local scale is orientation-independent; the import scale goes into translations */
                    }
                }
            }
        }

        // ---- shared helpers -----------------------------------------------------------

        Matrix4f globalOf(NodeModel node) {
            return globalCache.computeIfAbsent(
                    node, n -> new Matrix4f().set(floats(n.computeGlobalTransform(new double[16]))));
        }

        static Matrix4f localOf(NodeModel node) {
            return new Matrix4f().set(floats(node.computeLocalTransform(new double[16])));
        }

        static float[] floats(double[] values) {
            float[] out = new float[values.length];
            for (int i = 0; i < values.length; i++) {
                out[i] = (float) values[i];
            }
            return out;
        }

        /** A glTF RGBA factor, linear, as display values; alpha is not a colour and stays. */
        static float[] displayColour(double[] linear) {
            float[] out = floats(linear);
            for (int i = 0; i < Math.min(3, out.length); i++) {
                out[i] = Colors.linearToSrgb(out[i]);
            }
            return out;
        }

        static void decompose(Matrix4f matrix, Vector3f t, Quaternionf r, Vector3f s) {
            matrix.getTranslation(t);
            matrix.getScale(s);
            // setFromUnnormalized handles a scaled basis. JOML's getNormalizedRotation does not ("normalized" is a
            // precondition on the matrix, not an action): on Mixamo's RotX(-90)*S(0.01) Armature it mangled the
            // rotation and leaked |q|^2 as an extra shrink (a model lying down at a quarter size).
            r.setFromUnnormalized(matrix);
        }

        /**
         * An accessor's values. jglTF never makes them for a sparse accessor (Blender's shape keys with Try Sparse on):
         * it only gives it a zeroed or base-filled buffer view that applies the substitution when first read, so the
         * values are read from that view here.
         */
        static AccessorData dataOf(AccessorModel accessor) {
            AccessorData data = accessor.getAccessorData();
            return data != null ? data : AccessorDatas.create(accessor);
        }

        float[] readFloats(AccessorModel accessor, int expectedComps) {
            AccessorData data = dataOf(accessor);
            int elements = data.getNumElements();
            int comps = data.getNumComponentsPerElement();
            float[] out = new float[elements * expectedComps];
            if (data instanceof AccessorFloatData floatData) {
                for (int e = 0; e < elements; e++) {
                    for (int c = 0; c < Math.min(comps, expectedComps); c++) {
                        out[e * expectedComps + c] = floatData.get(e, c);
                    }
                }
            } else {
                issues.add(ImportIssue.warning(
                        "accessor_format", "Non-float accessor where floats were expected; zeros substituted."));
            }
            return out;
        }

        int[] readInts(AccessorModel accessor) {
            AccessorData data = dataOf(accessor);
            int elements = data.getNumElements();
            int comps = data.getNumComponentsPerElement();
            int[] out = new int[elements * comps];
            for (int e = 0; e < elements; e++) {
                for (int c = 0; c < comps; c++) {
                    out[e * comps + c] = readInt(data, e, c);
                }
            }
            return out;
        }

        int[] readInts4(AccessorModel accessor, int vertexCount) {
            int[] raw = readInts(accessor);
            if (raw.length == vertexCount * 4) return raw;
            int[] out = new int[vertexCount * 4];
            System.arraycopy(raw, 0, out, 0, Math.min(raw.length, out.length));
            return out;
        }

        static int readInt(AccessorData data, int element, int component) {
            if (data instanceof AccessorByteData byteData) {
                return byteData.getInt(element, component) & 0xFF;
            }
            if (data instanceof AccessorShortData shortData) {
                return shortData.getInt(element, component) & 0xFFFF;
            }
            if (data instanceof AccessorIntData intData) {
                return intData.get(element, component);
            }
            if (data instanceof AccessorFloatData floatData) {
                return Math.round(floatData.get(element, component));
            }
            return 0;
        }

        static String nameOf(Object named, String fallback) {
            String name = null;
            if (named instanceof NamedModelElement element) {
                name = element.getName();
            }
            return name == null || name.isBlank() ? fallback : name;
        }

        String uniqueName(String rawBase) {
            String base = AssetNames.fileSafe(rawBase);
            if (base.isBlank()) base = "asset";
            Integer seen = usedNames.get(base);
            if (seen == null) {
                usedNames.put(base, 1);
                return base;
            }
            usedNames.put(base, seen + 1);
            return base + "_" + (seen + 1);
        }
    }
}
