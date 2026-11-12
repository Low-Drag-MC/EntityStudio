package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.Colors;
import de.javagl.jgltf.model.AccessorByteData;
import de.javagl.jgltf.model.AccessorData;
import de.javagl.jgltf.model.AccessorFloatData;
import de.javagl.jgltf.model.AccessorIntData;
import de.javagl.jgltf.model.AccessorModel;
import de.javagl.jgltf.model.AccessorShortData;
import de.javagl.jgltf.model.AnimationModel;
import de.javagl.jgltf.model.GltfModel;
import de.javagl.jgltf.model.ImageModel;
import de.javagl.jgltf.model.MaterialModel;
import de.javagl.jgltf.model.MeshModel;
import de.javagl.jgltf.model.MeshPrimitiveModel;
import de.javagl.jgltf.model.NodeModel;
import de.javagl.jgltf.model.SkinModel;
import de.javagl.jgltf.model.TextureModel;
import de.javagl.jgltf.model.io.GltfModelReader;
import de.javagl.jgltf.model.v2.MaterialModelV2;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * glTF 2.0 -> internal asset group conversion (design doc 02). Pure function of
 * (file, settings): all validation findings become {@link ImportIssue}s, coordinate
 * bakes (scale, facing) happen here once, and the runtime never sees glTF again.
 */
public final class GltfImporter implements ModelImporter {

    /**
     * Bumped whenever this importer would write different files for the same source and settings,
     * so that {@link SourceCache} re-parses what it already has. 2: the root motion joint is the
     * translated joint heading the weighted hierarchy (IK targets and a Blender armature beside or
     * above the root no longer hide it). 3: a mesh that is neither skinned nor under a joint is a
     * scene prop and is left out of a skeletal import. 4: material slots are numbered per mesh, not
     * across the file. 5: the import brings the model to a height in blocks
     * ({@code ImportSettings.fitHeight}) instead of leaving it in the exporter's units. 6: that scale
     * is <b>distributed</b> — into every joint's translation, the inverse binds and the vertices —
     * rather than left on the root joint, so the rig's own numbers are in blocks and a length typed
     * anywhere in the editor means what it says. 7: the root motion joint has to <b>travel</b> rather
     * than merely carry a translation channel ({@link Conversion#travels}), so a fully sampled export
     * no longer hands the travel-free armature object the job. 8: a file with no skin builds its
     * skeleton from the nodes it animates instead of dropping every clip, and a mesh with no skin
     * that hangs under a joint is bound to that joint instead of standing still at its bind position.
     * 9: the root motion joint is chosen once for the whole file, not clip by clip — a clip whose root
     * stands still has no root motion, instead of having a lower joint's sway and turn lifted out of it.
     * 10: the heading is lifted through the root's parent basis read as the scaled matrix it is — under
     * a Mixamo Armature (Z-up, 0.01) a quarter turn used to come out as 2° and stay in the pose.
     *
     * <p>Every cache written before the current number holds geometry, bind poses and clips at the
     * wrong scale and has to be built again, which is exactly what bumping this does.
     */
    public static final int FORMAT_VERSION = 10;
    /**
     * The skeleton's own bound — a sanity one. What draws is bounded by a mesh's joint table ({@link BoneChunks#MAX}, a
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
            if (settings.fitHeight() <= 0f) {
                return new Conversion(model, settings, issues, true).run();
            }
            return new Conversion(model, settings.withScale(fittedScale(model, settings)), issues, true).run();
        } catch (Exception e) {
            issues.add(ImportIssue.error("conversion_failed", "Import failed: " + e));
            return ImportResult.failure(issues);
        }
    }

    /**
     * The scale that brings this model to {@link ImportSettings#fitHeight} blocks.
     *
     * <p>⚠️ Measured by converting it <b>at a scale of one</b> and reading the geometry, which is the
     * only measurement that means the same thing for a skinned model and a static one: the import
     * bakes the scale into the vertices of a static mesh but onto the <i>root joint</i> of a skinned
     * one, so "how tall did that come out" answers two different questions at any other scale.
     *
     * <p>A whole extra conversion to ask one number, and it is worth it: the alternative is scaling
     * the finished result, and the scale reaches vertices, bind locals, translation tracks and root
     * motion — a rescale that forgets one of them makes a model the right size that animates at the
     * wrong one. Converting again cannot forget; it is the same code with a different number. Import
     * is a one-time authoring action and the file is parsed once either way.
     *
     * <p>A source with no geometry — an animation-only import — is left exactly as asked: its clips
     * are in the rig's units and there is nothing to say what those are.
     */
    private static float fittedScale(GltfModel model, ImportSettings settings) {
        // the clips have nothing to say about how tall the model is, and on a rig with a hundred
        // takes they are most of what a conversion costs
        ImportResult probe = new Conversion(model, settings.withScale(1f), new ArrayList<>(), false).run();
        if (!probe.success()) {
            return settings.scale();
        }
        float tallest = 0f;
        for (var mesh : probe.meshes()) {
            tallest = Math.max(tallest, PrefabBuilder.measureHeight(mesh));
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
        Skeleton skeleton;
        /**
         * Whether {@link #skeleton} came from the animated nodes of a file with no skin rather than
         * from a skin — and so whether a mesh outside it is a scene prop. With a skin, the joints are
         * what the exporter bound the character to and anything beside them is the scene it was
         * made in; without one there is no such line to draw, and a static part of a node-animated
         * model is as much the model as the parts that move.
         */
        boolean skeletonFromNodes;
        /** Model-space bind matrices of {@link #skeleton}'s joints, built on first use. */
        @Nullable
        com.lowdragmc.entitystudio.core.skeleton.ModelPose bindModel;
        /**
         * Topological indices of every joint some vertex is weighted to — the deform hierarchy.
         * Filled by {@link #convertMeshes}, read by {@link #rootMotionJoint}: a rig's IK targets,
         * aim helpers and pole vectors sit at the top level next to the real root and are animated
         * in every clip, and they must not be allowed to decide where the character's travel is.
         */
        final java.util.Set<Integer> deformJoints = new java.util.HashSet<>();

        // bake: applied to roots and static vertices; identity when disabled
        final Quaternionf bakeRotation;
        final float bakeScale;
        final boolean hasBake;

        final List<Mesh> meshes = new ArrayList<>();
        /** Per mesh, the material name behind each of its own slots — see {@link ImportResult#meshMaterials}. */
        final Map<String, List<String>> meshMaterials = new java.util.LinkedHashMap<>();
        /** A skinned primitive's joints as the file numbers them, kept where its skin has more than a byte names */
        final Map<SubMesh, int[]> rawJointsOf = new java.util.IdentityHashMap<>();

        final List<MaterialData> materials = new ArrayList<>();
        final Map<MaterialModel, Integer> materialSlots = new IdentityHashMap<>();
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
                for (NodeModel child : node.getChildren()) {
                    parentOf.put(child, node);
                }
            }
        }

        ImportResult run() {
            convertSkeleton();
            convertMeshes();
            // every clip, whatever the source writes: what is written is ImportSelection's business,
            // and a listing of what the file holds has to see the ones that are left out too
            if (convertClips) {
                convertAnimations();
            }
            // only when asked: a physics asset the import does not make has nothing to report
            PhysicsAsset physics = convertClips && settings.createPhysicsAsset() ? readPhysics() : null;
            if (issues.stream().anyMatch(issue -> issue.severity() == ImportIssue.Severity.ERROR)) {
                return ImportResult.failure(issues);
            }
            return new ImportResult(skeleton, meshes, materials, textures, clips, meshMaterials, issues, physics);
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
            buildSkeleton(ancestorClosure(skin.getJoints()));
        }

        /**
         * <b>A file with no skin still has a skeleton when it animates nodes</b>: every animated node
         * and every node above one is a joint.
         *
         * <p>⚠️ Without this the skeleton came only from a skin, so an export of an armature and its
         * takes with no skinned mesh beside it — the usual way to ship animations on their own —
         * imported as a static model and <b>dropped every clip</b>, with one warning in the report. So
         * did a model built from rigid parts that the file animates node by node, which is how
         * Blockbench and most prop animation exports look: no skin, just nodes that move.
         *
         * <p>Unity treats every transform as a bone, and this is the same idea cut down to the nodes
         * the file actually moves. A node nothing animates and nothing animated hangs from is not a
         * joint; the geometry under it stays where it is, which is where the file put it.
         */
        void convertSkeletonFromAnimatedNodes() {
            Set<NodeModel> animated = new HashSet<>();
            for (AnimationModel animation : model.getAnimationModels()) {
                for (AnimationModel.Channel channel : animation.getChannels()) {
                    String path = channel.getPath();
                    if (channel.getNodeModel() != null
                            && ("translation".equals(path) || "rotation".equals(path) || "scale".equals(path))) {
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
            if (buildSkeleton(ancestorClosure(ordered))) {
                skeletonFromNodes = true;
                issues.add(ImportIssue.info(
                        "skeleton_from_nodes",
                        "No skin found — the skeleton is the " + animated.size()
                                + " animated nodes and the nodes above them."));
            }
        }

        /**
         * {@code nodes} and every ancestor of each, each chain root first.
         *
         * <p>ANCESTOR CLOSURE: every ancestor node of a joint (e.g. Mixamo's "Armature" carrying
         * scale 0.01 / rotation) becomes a skeleton joint too. Folding ancestors into the root
         * joint's bind local is WRONG — animation tracks overwrite that local with the node's raw
         * values, silently dropping the folded transform (giant/rotated playback). With the closure,
         * bind locals are each node's OWN local TRS and stay consistent under animation.
         */
        List<NodeModel> ancestorClosure(List<NodeModel> nodes) {
            List<NodeModel> closure = new ArrayList<>();
            Set<NodeModel> inClosure = new HashSet<>();
            for (NodeModel joint : nodes) {
                List<NodeModel> chain = new ArrayList<>();
                for (NodeModel node = joint; node != null && !inClosure.contains(node); node = parentOf.get(node)) {
                    chain.add(node);
                }
                for (int i = chain.size() - 1; i >= 0; i--) { // root-first insertion
                    closure.add(chain.get(i));
                    inClosure.add(chain.get(i));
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

                // bind local = the node's OWN local transform (no folding, see closure note)
                decompose(localOf(node), t, r, s);
                if (hasBake) {
                    // ⚠️⚠️ EVERY joint's translation, and no scale on the root. The scale used to go
                    // on the root joint alone, which draws the model at the right size and leaves the
                    // rig's own numbers in the exporter's units — so a bone was 18 units long, a
                    // collider radius typed as 0.3 came out seven millimetres, and every consumer
                    // needed a conversion it could get wrong. Distributed, bone space IS block space:
                    // Unreal's ImportUniformScale lands in the skeleton the same way, which is why a
                    // UE skeleton's bones are in centimetres rather than 100 on a scaled root.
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

        /** Where a joint of {@link #skeleton} is in the bind pose, in model space — after the bake. */
        Matrix4f bindMatrix(int joint) {
            if (bindModel == null) {
                LocalPose bind = new LocalPose(skeleton.jointCount());
                skeleton.copyBindPoseTo(bind);
                bindModel = new com.lowdragmc.entitystudio.core.skeleton.ModelPose(skeleton.jointCount());
                bindModel.computeFrom(skeleton, bind);
            }
            return new Matrix4f(bindModel.matrix(joint));
        }

        // ---- meshes -------------------------------------------------------------------

        void convertMeshes() {
            // a mesh is pure geometry: submesh material SLOTS are global indices into the
            // import's material list; the slot->material-name binding is emitted separately
            // (ImportResult.materials order) and recorded by the cache manifest, never on the mesh
            for (NodeModel node : model.getNodeModels()) {
                for (MeshModel meshModel : node.getMeshModels()) {
                    boolean skinned = node.getSkinModel() != null && skeleton != null;
                    if (node.getSkinModel() != null && skeleton == null) {
                        issues.add(ImportIssue.warning(
                                "skin_skipped", "Mesh node references a skin but no skeleton was imported."));
                    }
                    // ⚠️ A skeletal file's unskinned meshes are of two kinds, and the difference is
                    // where they hang. One parented under a joint is a rigid attachment — a helmet on
                    // the head bone — and rides with the character: it is bound to that joint below.
                    // One beside the armature is the scene the animator worked in: the floor, a
                    // reference cube, a camera target. Blender exports the whole scene, and a
                    // character imported with a 15×15 floor under its feet is not what anybody asked
                    // for. Unreal's skeletal import leaves such geometry out; so does this, and says
                    // so — unless the skeleton is the animated nodes of a file with no skin, where
                    // there is no armature to be beside (see skeletonFromNodes).
                    NodeModel rigidJoint = skinned ? null : jointAtOrAbove(node);
                    if (skeleton != null && !skinned && rigidJoint == null && !skeletonFromNodes) {
                        issues.add(ImportIssue.info(
                                "scene_prop_skipped",
                                "'"
                                        + nameOf(meshModel, nameOf(node, "mesh")) + "' is neither skinned nor "
                                        + "under a joint — a scene prop, left out of the skeletal import."));
                        continue;
                    }
                    List<SubMesh> submeshes = new ArrayList<>();
                    // ⚠️ Slots are THIS mesh's, numbered from zero in order of first use. The
                    // material list is the file's, interned once across every mesh — but a mesh
                    // whose primitives use the file's second and third materials has two slots,
                    // not three with an empty first. Numbering slots by the file's list gave the
                    // weapon of hf_man a phantom first slot that nothing filled.
                    Map<Integer, Integer> localSlotOf = new java.util.LinkedHashMap<>();
                    List<String> slotMaterials = new ArrayList<>();
                    // the shapes' names are the MESH's, not the primitive's — glTF has nowhere else
                    // to put them, so every primitive of this mesh shares the list (doc 31 §2.2)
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
                        }
                    }
                    if (submeshes.isEmpty()) continue;
                    String name = uniqueName(nameOf(meshModel, nameOf(node, "mesh_" + meshes.size())));
                    meshMaterials.put(name, List.copyOf(slotMaterials));
                    if (skinned) {
                        // the mesh's local joint table is the SKIN's joints in skin order —
                        // JOINTS_0 bytes index it raw, invBind aligns with it (glTF layout)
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
                }
            }
        }

        /**
         * The nearest skeleton joint at or above the node — the armature node included — or null
         * when it hangs under none. A joint may carry a mesh itself (glTF allows it; rigid-part rigs
         * do it), and that mesh is the character's as much as one parented under the joint.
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
            AccessorFloatData data = (AccessorFloatData) accessor.getAccessorData();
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
         * Puts an inverse bind matrix into the scaled rig's space.
         *
         * <p>The import scale is distributed through the joints, so every joint's global transform
         * has its translation multiplied by {@code bakeScale} — {@code S·M·S⁻¹} for a uniform S. For
         * {@code jointGlobal · inverseBind · v} to come out scaled rather than scrambled, the inverse
         * bind has to be conjugated the same way and the vertices scaled; {@code S·[R|t]·S⁻¹} is
         * {@code [R|k·t]}, which is this one line.
         */
        void scaleInverseBind(Matrix4f matrix) {
            if (!hasBake || bakeScale == 1f) {
                return;
            }
            matrix.setTranslation(matrix.m30() * bakeScale, matrix.m31() * bakeScale, matrix.m32() * bakeScale);
        }

        /**
         * @param rigid whether the mesh is bound whole to one joint (see {@link #convertMeshes}): its
         *              vertices are baked into model space like a static mesh's, and every one of them
         *              weighs fully on joint 0 of its one-entry table
         * @param slot  the primitive's material slot <b>within its mesh</b> — see {@link #convertMeshes}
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
                AccessorData data = attributes.get("COLOR_0").getAccessorData();
                if (data instanceof AccessorFloatData floatData) {
                    int comps = floatData.getNumComponentsPerElement();
                    colors = new byte[vertexCount * 4];
                    for (int v = 0; v < vertexCount; v++) {
                        for (int c = 0; c < 4; c++) {
                            float value = c < comps ? floatData.get(v, c) : 1f;
                            colors[v * 4 + c] = (byte) Colors.channel(value);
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
                // static mesh: bake node transform (and the global orientation/scale bake) into vertices
                Matrix4f bake = staticBakeMatrix(node);
                bakeVertices(bake, positions, normals);
                if (rigid) {
                    joints = new byte[vertexCount * 4];
                    weights = new float[vertexCount * 4];
                    for (int v = 0; v < vertexCount; v++) {
                        weights[v * 4] = 1f;
                    }
                }
            }
            if (skinned && hasBake && bakeScale != 1f) {
                // ⚠️ A skinned mesh's vertices are in the skin's own space and the node transform
                // does NOT apply to them — but the import scale does, now that it is distributed
                // through the joints rather than sitting on the root. Skinning is
                // `jointGlobal · inverseBind · v`: scaling the joints scales the first, so the other
                // two have to follow or the model comes out the right size inside out. The inverse
                // binds are scaled in readInverseBind, and this is the vertices.
                for (int i = 0; i < positions.length; i++) {
                    positions[i] *= bakeScale;
                }
            }
            // ⚠️⚠️ …and so do its morph deltas, for the same reason: a delta is a displacement of
            // those same vertices, so a shape authored on a rig the import scales would move the
            // face by the unscaled amount. A skinned mesh takes the scale ALONE (its node transform
            // is not its own), a static one takes the whole bake.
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
         * The primitive's morph targets — glTF's {@code targets}, Unreal's morph targets, Blender's
         * shape keys (doc 31 §3.1). Empty when the file has none, which costs the import nothing.
         *
         * <p>⚠️⚠️ <b>Deltas are transformed as vectors, not points.</b> glTF stores displacements, so
         * a static mesh's bake must go through {@code transformDirection} — rotation and scale, never
         * the translation. Adding the translation would move every shape by the whole node offset,
         * which looks like the mesh exploding the moment a weight goes above zero. A skinned mesh's
         * vertices are not baked at all (the bake lives on the rig's root joint), so its deltas are
         * not either — {@code bake} is null for them.
         *
         * <p>⚠️ Stored <b>sparsely</b>: only the vertices a target actually moves. A shape that moves
         * nothing at all is reported and dropped — it is usually an export that lost the shape.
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
            int[] vertices = java.util.Arrays.copyOf(moved, count);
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
         * A morph delta below this in every component is not stored. One ten-thousandth of a glTF
         * unit is a tenth of a millimetre at human scale — below what any shape means and above what
         * an exporter's float noise produces.
         */
        static final float MORPH_EPS = 1e-4f;

        /**
         * The names glTF puts in {@code mesh.extras.targetNames} — the convention every exporter
         * that names its shapes follows, because the spec has nowhere else to put them. Absent for
         * a file whose shapes were never named, and then the targets are {@code morph_0..n}.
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
            if (!(materialModel instanceof MaterialModelV2 v2)) {
                issues.add(ImportIssue.warning("material_version", "Non-glTF-2.0 material '" + name + "' defaulted."));
                return MaterialData.defaultMaterial(name);
            }
            // a lit material with exactly the overrides the file states; a factor at the shader's
            // default (white, no glow, MASK) is agreement and is not written — see MaterialData
            MaterialData material = MaterialData.defaultMaterial(name);
            String baseColorTex = textureNameOf(v2.getBaseColorTexture());
            if (!baseColorTex.isEmpty()) {
                material = material.withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(baseColorTex));
            }
            if (v2.getBaseColorFactor() != null) {
                material = material.withParam(
                        BuiltinShaders.TINT,
                        MaterialValue.color(v2.getBaseColorFactor().clone()));
            }
            String emissiveTex = textureNameOf(v2.getEmissiveTexture());
            if (!emissiveTex.isEmpty()) {
                material = material.withParam(BuiltinShaders.EMISSION, MaterialValue.texture(emissiveTex));
            }
            if (v2.getEmissiveFactor() != null) {
                float[] emissive = v2.getEmissiveFactor();
                material = material.withParam(
                        BuiltinShaders.EMISSION_COLOR, MaterialValue.color(emissive[0], emissive[1], emissive[2], 1f));
            }
            material = material.withBlend(
                            switch (v2.getAlphaMode()) {
                                case MASK -> BlendMode.CUTOUT;
                                case BLEND -> BlendMode.TRANSLUCENT;
                                default -> BlendMode.OPAQUE;
                            })
                    .withCutoff(v2.getAlphaCutoff())
                    .withTwoSided(v2.isDoubleSided());
            if (v2.getMetallicFactor() > 0 || v2.getMetallicRoughnessTexture() != null) {
                issues.add(ImportIssue.info(
                        "pbr_dropped", "PBR metallic/roughness of '" + name + "' dropped (MC is not PBR)."));
            }
            return material;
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
            java.util.Set<Integer> animated = new java.util.TreeSet<>();
            java.util.Set<Integer> translated = new java.util.HashSet<>();
            for (AnimationModel animation : animations) {
                ReadClip clip = readAnimation(animation, read.size());
                if (clip != null) {
                    read.add(clip);
                    animated.addAll(clip.animatedJoints());
                    translated.addAll(clip.translatedJoints());
                }
            }
            // ⚠️ ONE joint for the whole file, as Unreal takes every clip's root motion from the skeleton's
            // root bone (AnimSequence.cpp:2234). It used to be chosen clip by clip, and a clip whose
            // root stands still then had the next joint down chosen for it: on a rig whose centre of
            // mass sits under the root, every in-place clip — idle, the walks, a stance, a laser held on
            // the spot — had that joint's sway and turn lifted out of its pose as travel. Played with root
            // motion, the body kept facing the camera while the pose lost its turn; the block turned
            // right, snapped front at its loop and ended facing left. Now such a clip has no root
            // motion, and its pose is as authored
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
         * {@link ImportSettings#bakeHelperJoints}: every helper joint's animation moved onto the
         * joints under it, clip by clip, so that each helper stands at its bind pose in all of them.
         *
         * <p>A helper is a joint no vertex is weighted to that has weighted joints below it. For a
         * helper {@code H} and a child {@code C}, the child's new local transform at each key is
         * {@code bind(H)⁻¹ · H(t) · C(t)} — what puts it where it was, under a parent that no longer
         * moves. Helpers are visited root first, so one under another (the Wither Queen's Pelvis
         * under her {@code Bone001_All}) hands the motion it has just been given on down — which is
         * also why a helper no clip animates is still a candidate: it is animated once the one above
         * it has been folded into it.
         *
         * <p>Before the root motion is lifted, and never the root motion joint or anything above it:
         * what is lifted is that joint's own travel, through its ancestors' bind pose
         * ({@link #rootParentBasis}), and folding either away would leave nothing to lift.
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
            java.util.Set<Integer> baked = new java.util.TreeSet<>();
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
         * One helper of one clip — see {@link #bakeHelperJoints}. Keyed at every time either curve
         * has a key, and every sixtieth of a second where one of them is not linear: the product of
         * two curves between their keys is only what linear keys say it is when the keys are dense,
         * and a stepped or cubic curve's shape is not in its keys at all.
         *
         * @return whether this clip animated the helper at all
         */
        private boolean foldIntoChildren(List<Track> tracks, int helper, LocalPose bind) {
            Track[] own = channels(tracks, jointNames[helper]);
            if (own[0] == null && own[1] == null && own[2] == null) {
                return false; // this clip leaves it at its bind pose already
            }
            Matrix4f unbind =
                    localMatrix(helper, bind, new Track[3], 0f, new Matrix4f()).invertAffine();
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
                    // ⚠️ UNnormalized: JOML's "normalized" means it assumes unit columns, and her
                    // skulls are scaled 1.65 — read that way their turn came out 12° wrong
                    local.getUnnormalizedRotation(q);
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
            java.util.TreeSet<Float> times = new java.util.TreeSet<>();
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
                java.util.Set<Integer> animatedJoints,
                java.util.Set<Integer> translatedJoints) {}

        @Nullable
        ReadClip readAnimation(AnimationModel animation, int index) {
            String name = uniqueName(nameOf(animation, "clip_" + index));
            List<Track> tracks = new ArrayList<>();
            float duration = 0;
            // every joint this clip animates, in topological (root-first) order — the root motion
            // joint is picked from them afterwards
            java.util.Set<Integer> animatedJoints = new java.util.TreeSet<>();
            // and the ones it moves, not merely turns: only those can be where the travel is
            java.util.Set<Integer> translatedJoints = new java.util.HashSet<>();
            for (AnimationModel.Channel channel : animation.getChannels()) {
                Integer topoIndex = topoIndexOf.get(channel.getNodeModel());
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
                if (hasBake) {
                    if (jointIsRoot[topoIndex]) {
                        bakeRootTrack(path, interp, values);
                    } else if (path == TrackPath.TRANSLATION) {
                        // ⚠️ …and every other joint's travel too, for the same reason the bind pose
                        // gets it: a track overwrites the bind local, so a rig whose bind pose is in
                        // blocks and whose animation is in the exporter's units explodes the moment
                        // anything with translated joints plays.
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
         * The joint whose travel is the character's travel — design doc 05's "first animated node on
         * the scene's root chain". Concretely: the topmost animated joint that heads the <b>deform</b>
         * hierarchy — no ancestor of it carries skin weight, and every animated joint that does
         * carry weight hangs below it.
         *
         * <p>Not simply "a parentless joint": a Mixamo rig's parentless joint is the Armature, which
         * carries the export's scale/orientation and is never animated, while the thing that walks is
         * the Hips one level down. Requiring the candidate to head the weighted hierarchy is what
         * keeps a partial-body clip (an arm-only take, say) from having its shoulder mistaken for the
         * character root: the shoulder has weighted ancestors.
         *
         * <p>⚠️ And only the <i>weighted</i> joints have to hang below it. A game rig keeps its IK
         * targets, aim helpers and pole vectors at the top level next to the real root, and every
         * exported clip animates them; the earlier rule — "every animated joint descends from the
         * candidate" — took one look at {@code Leg_ik_L} sitting beside {@code Root} and returned
         * null, so <b>no clip of such a rig ever had its root motion extracted</b>, silently, and a
         * dodge that travels two blocks in its animation moved the body not at all. A rig with no
         * skin at all (an animation-only file) still uses the strict rule, having nothing better.
         *
         * <p>⚠️ And it has to be a joint the clip <b>moves</b>. A Blender export carries the armature
         * object as a joint above the real root and gives it a static rotation channel in some
         * clips and not others; it heads the whole hierarchy, so without this it would be chosen
         * for exactly those clips, and having no translation to lift, they would come out with no
         * root motion at all while their siblings had it. A root that only turns has nothing to
         * extract anyway.
         *
         * <p>⚠️⚠️ <b>"Moves" means the values change, not that the channel is there</b> — see
         * {@link #travels}. Exported with <b>Always Sample Animations</b>, that same armature object
         * gets a translation channel of constant zero in <i>every</i> clip, which satisfied the
         * weaker test and put the travel-free node back in charge of every clip rather than some.
         *
         * <p>⚠️⚠️ <b>Asked once, of every clip of the file together</b> ({@link #convertAnimations}):
         * the joint the file moves anywhere, not the joint each clip moves. See there for what asking
         * it clip by clip did.
         *
         * @param translatedJoints the animated joints whose translation actually changes
         * @return the joint name, or null when no animated joint heads the deform hierarchy
         */
        @Nullable
        String rootMotionJoint(java.util.Set<Integer> animatedJoints, java.util.Set<Integer> translatedJoints) {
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
                // heads a weighted hierarchy: nothing weighted above it, something weighted below —
                // an IK target has neither, and is animated in every clip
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
         * Lifts the root joint's horizontal travel out of the clip (design doc 05 §4): the returned
         * track carries it, and the track left in {@code tracks} is pinned in place. Vertical motion
         * stays behind — a jump's height is how the character is posed, not where it stands —
         * <b>unless the source asks for it</b> ({@code ImportSettings.extractVerticalRootMotion}):
         * then the whole translation goes, as Unreal's root motion is the whole of it, and the pose
         * keeps the root where the clip's first frame had it (Unreal's Root Motion Root Lock at
         * Anim First Frame, the same lock the horizontal has always had here).
         *
         * <p>"Horizontal" is decided in MODEL space, never in the joint's own axes. A Mixamo rig
         * hangs its Hips under an Armature that is Z-up and scaled 0.01, so the joint's local Y is
         * the direction of travel and its local Z is height; splitting on local X/Z there pins the
         * height and leaves the walk in the pose — the exact opposite of the intent. The parent
         * chain is a constant because the importer only picks a joint whose ancestors this clip does
         * not animate, so one matrix converts both ways.
         *
         * <p>The heading is extracted the same way — see {@link #extractHeading}, which is the
         * swing-twist split about the model's up axis (NOT the joint's local Y, as above). Doing
         * that naively removes whatever rest offset the rig carries and visibly breaks the pose,
         * which is why the twist is put back into the first key rather than simply taken out.
         *
         * @param rootJoint the animated root, or null when this clip animates no single hierarchy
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
                // splitting a cubic curve means splitting its tangents too; rather than mangle them
                // silently, leave this clip alone and say so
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
                // the lifted curve is exactly what leaves the pose: horizontal, at a fixed height —
                // or all of it, when the source lifts the height too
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
         * <b>The heading, lifted out of the root's rotation</b> — the rotational half of what
         * {@link #extractRootMotion} does to the translation, and doc 05's open question closed.
         *
         * <h2>Why it is a swing–twist split and not "read the Y euler"</h2>
         *
         * <p>A root rotation is not only a heading: an animator leans the hips, and that lean has to
         * <b>stay in the pose</b> exactly as the vertical translation does. What leaves is the turn
         * about the <b>model's</b> up axis, which is not the joint's local Y — a Mixamo rig hangs its
         * Hips under a Z-up Armature, and splitting about the joint's own Y would take the rig's rest
         * offset with it and visibly break every frame.
         *
         * <p>So the same basis the translation uses does the work here:
         *
         * <pre>{@code
         * Q      = parentRotation · qLocal          // the root's rotation in MODEL space
         * twist  = normalize(0, Q.y, 0, Q.w)        // its component about model +Y
         * swing  = twist⁻¹ · Q                      // everything else: the lean, the tilt
         * }</pre>
         *
         * <p>and the two halves are handed out as {@code Q = twist · swing} — the heading applied
         * <i>outermost</i>, which is what makes the split reconstructible:
         *
         * <ul>
         *   <li>the <b>lifted curve</b> gets {@code twist}, and {@code RootMotionTrack.deltaYawBetween}
         *       takes differences of it, so whatever rest heading the rig carries cancels out;</li>
         *   <li>the <b>pose</b> gets {@code twist₀ · swing}, so at t=0 it is exactly the original
         *       rotation and the rest offset is untouched. Dropping that {@code twist₀} is the
         *       "visibly breaks the pose" the old note warned about, and it is one factor.</li>
         * </ul>
         *
         * <p>⚠️ <b>A clip that does not turn produces no track at all</b>, which keeps every asset
         * already imported byte-identical and keeps {@code hasRootMotion} meaning what it meant.
         *
         * @param toModel the root joint's parent's bind-pose model matrix — the same one the
         *                translation is lifted through, so the two halves cannot disagree about
         *                which way is up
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
                // the same reason the translation bails: splitting a cubic means splitting its
                // tangents, and mangling them silently is worse than leaving the turn in the pose
                issues.add(ImportIssue.warning(
                        "root_motion_cubic",
                        "'" + clipName + "': root joint rotates with CUBIC keys; its heading is left in the pose."));
                return null;
            }

            // ⚠️ unnormalized — see decompose: a Mixamo Armature's basis is a hundredth the size, and
            // read as unit columns its quarter turn came out as 2°, so no heading was ever lifted
            Quaternionf parentRot = toModel.getUnnormalizedRotation(new Quaternionf());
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
                    // ⚠️ dot rather than component compare: q and −q are the same rotation, and an
                    // exporter is free to flip the sign between keys.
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
         * The component of {@code q} about the model's up axis, normalized — the standard
         * swing–twist projection, with +Y as the axis.
         *
         * <p>⚠️ The degenerate case is real: a rotation of exactly 180° about a horizontal axis has
         * {@code y} and {@code w} both zero, and normalizing that is a division by nothing. Identity
         * is the right answer there — such a rotation has no heading component — and it is what
         * every implementation of this returns.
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

        /** Bind-pose model matrix of the root motion joint's parent — identity when it has none. */
        Matrix4f rootParentBasis(String rootJoint) {
            int index = skeleton.indexOf(rootJoint);
            int parent = index < 0 ? -1 : skeleton.joint(index).parent();
            return parent < 0 ? new Matrix4f() : bindMatrix(parent);
        }

        /**
         * <b>Whether a translation track actually goes anywhere</b>, rather than merely existing.
         *
         * <p>⚠️⚠️ <b>This is the difference between {@code rootMotionJoint}'s rule working and
         * silently picking the wrong joint.</b> That method's "it has to be a joint the clip
         * <i>moves</i>" was implemented as "it has a translation channel", and those are not the
         * same test for a Blender export with <b>Always Sample Animations</b> on: that setting bakes
         * translation, rotation and scale onto <i>every</i> node of <i>every</i> clip, so the
         * armature object above the real root gets a translation channel that is constant zero. It
         * heads the whole hierarchy and so satisfies every other condition, and it beat the real root
         * one level below it — producing a root motion track containing no motion.
         *
         * <p>What that looks like downstream is worth writing down, because none of it points here:
         * the clip has a track, {@code enableRootMotion} is true, the montage reports
         * {@code hasRootMotion}, the mover queues a {@code MontageRootMotionMove} and the move
         * advances — and the body does not move a millimetre. Every check but the last one passes.
         *
         * <p>The tolerance is in blocks (the bake has already been applied): a tenth of a millimetre
         * of float noise across a baked constant is not travel, and any real displacement is orders
         * of magnitude above it.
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

        /** See {@link #travels} — a tenth of a millimetre, in blocks. */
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

        /** Applies the orientation/scale bake to a root joint's animation values. */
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
                        /* local scale is orientation-independent; global scale enters via root T/S */
                    }
                }
            }
        }

        // ---- shared helpers -----------------------------------------------------------

        Matrix4f globalOf(NodeModel node) {
            return globalCache.computeIfAbsent(node, n -> {
                float[] matrix = n.computeGlobalTransform(new float[16]);
                return new Matrix4f().set(matrix);
            });
        }

        static Matrix4f localOf(NodeModel node) {
            return new Matrix4f().set(node.computeLocalTransform(new float[16]));
        }

        static void decompose(Matrix4f matrix, Vector3f t, Quaternionf r, Vector3f s) {
            matrix.getTranslation(t);
            matrix.getScale(s);
            // setFromUnnormalized handles a SCALED basis. JOML's getNormalizedRotation does NOT
            // ("normalized" is a precondition on the matrix, not an action) — using it on
            // Mixamo's RotX(-90)*S(0.01) Armature mangled the rotation AND leaked |q|^2 as an
            // extra shrink (the lying-down quarter-size model bug).
            r.setFromUnnormalized(matrix);
        }

        float[] readFloats(AccessorModel accessor, int expectedComps) {
            AccessorData data = accessor.getAccessorData();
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
            AccessorData data = accessor.getAccessorData();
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
            if (named instanceof de.javagl.jgltf.model.NamedModelElement element) {
                name = element.getName();
            }
            return name == null || name.isBlank() ? fallback : name;
        }

        String uniqueName(String rawBase) {
            String base = com.lowdragmc.entitystudio.core.io.AssetNames.fileSafe(rawBase);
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
