package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.CollisionGroup;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetSolverType;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.ShapeOverlap;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportIssue;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <b>Physics assets ready to simulate</b> (doc 56 §17.13.5) — what the physics asset editor's Simulate is for, without
 * building one by hand first. Each opens on its model with a walk as its preview animation (the editor's own record).
 *
 * <p>Her single mesh weights 276 joints, more than one draw carries: it imports as two meshes ({@code BoneChunks}).
 *
 * <ul>
 *   <li><b>{@code <name>Yunling}</b> — a character whose every loose part is rigged on a {@code PHY_} bone: skirt panels
 *       and folds, wide sleeves and their ribbons, a long braid with its wisps, bangs and side locks, hair ribbons,
 *       earrings, charms, pendants, tassels and belt chains. Every {@code PHY_} part simulates, on a body of its own, tuned
 *       by what it is ({@link Kind}), and meets her body; her body is Default — following the animation as an animation
 *       blueprint's Rigid Body node has it (the asset's solver type RBAN, what Simulate shows), a ragdoll when the game
 *       turns her to physics (switch the solver type to World to see it). She has no clips of her own: her body is the
 *       snow sword's rig bone for bone (both files put {@code Root} at {@value #ROOT_HEIGHT}), so imported at its scale
 *       every one of its clips plays on her — the walk, held on the spot, is her preview, and any other can be picked.</li>
 *   <li><b>{@code <name>Ragdoll}</b> — mc_man generated as it comes: every body simulates, to fall, poke and grab.</li>
 * </ul>
 */
public final class PhysicsAssetExample {

    public static final String SOURCE_FILE = "yunling.glb";
    public static final String SOURCE_NAME = "yunling";
    private static final String RAGDOLL_FILE = "mc_man.glb";
    /** Every part that is to move by itself is on a bone named so */
    private static final String LOOSE = "PHY_";
    /** Where both her file and the snow sword's put the {@code Root} joint, authored units: what tells their scales apart */
    private static final float ROOT_HEIGHT = 0.970f;

    /**
     * What a loose part is, by its bone's name, and how it hangs: its shape, what each link weighs, how far each link may
     * swing — root to tip, degrees — and turn, how hard it is held toward the shape it was modelled in (Hz, 0 for not at
     * all), and how quickly its swing dies away. The first that matches decides.
     *
     * <p>⚠️ Every link of a part weighs the same (UE's Mass Override). Weighed by their shapes, a belt chain's 26 g top link
     * held a 383 g bead four links down and a pendant below it — fifty times its own weight on its joint: the joint
     * stretches by centimetres and its limits cannot hold the twist of what hangs below, and the top link spins.
     *
     * @param swingAtRoot the link at the body: cloth is sewn there, so it is held close; the tip is free
     */
    enum Kind {
        /** Hair, sleeve and skirt ribbons and the bows: long, flat and loose — they trail */
        RIBBON(GeneratorSettings.ShapeType.BOX, 0.02f, 30, 40, 15, 1.5f, 0.1f, 0.5f, "Ribbon", "Bow"),
        /** Charms, earrings, pendants, tassels, belt chains: they hang and swing, held by nothing */
        DANGLE(GeneratorSettings.ShapeType.CAPSULE, 0.04f, 45, 45, 20, 0, 0.3f, 1, "Charm", "Earring", "Pendant", "Tassel",
                "Chain"),
        /** The braid, its wisps, the bangs and side locks: hair keeps its shape, loosely */
        HAIR(GeneratorSettings.ShapeType.CAPSULE, 0.03f, 15, 30, 10, 4, 0.3f, 1.5f, "Braid", "Fringe", "SideLock"),
        /** Short sleeve flaps at the shoulder */
        FLAP(GeneratorSettings.ShapeType.BOX, 0.05f, 20, 20, 5, 6, 0.2f, 1, "UpperSleeve"),
        /** The wide sleeves: cloth hanging off the forearm */
        SLEEVE(GeneratorSettings.ShapeType.BOX, 0.06f, 10, 40, 5, 5, 0.2f, 1, "Sleeve"),
        /** The skirt's panels and folds: cloth, held at the waist and free at the hem */
        CLOTH(GeneratorSettings.ShapeType.BOX, 0.08f, SkirtExample.SWING_AT_WAIST, 45, 5, 6, 0.2f, 1, "");

        final GeneratorSettings.ShapeType shape;
        /** kg */
        final float mass;
        final float swingAtRoot, swingAtTip, twist, driveHertz, linearDamping, angularDamping;
        private final String[] words;

        Kind(GeneratorSettings.ShapeType shape, float mass, float swingAtRoot, float swingAtTip, float twist,
             float driveHertz, float linearDamping, float angularDamping, String... words) {
            this.shape = shape;
            this.mass = mass;
            this.swingAtRoot = swingAtRoot;
            this.swingAtTip = swingAtTip;
            this.twist = twist;
            this.driveHertz = driveHertz;
            this.linearDamping = linearDamping;
            this.angularDamping = angularDamping;
            this.words = words;
        }

        static Kind of(String bone) {
            for (Kind kind : values()) {
                for (String word : kind.words) {
                    if (bone.contains(word)) {
                        return kind;
                    }
                }
            }
            return CLOTH;
        }
    }

    /** The damping of the drive back to the modelled shape: a little under critical, so it settles with a sway */
    private static final float DRIVE_DAMPING = 0.6f;
    /** A loose part's every bone gets a body, however small */
    private static final float LOOSE_MIN_BONE_SIZE = 0.001f;

    private PhysicsAssetExample() {
    }

    /** What was written: each asset's reference, and the animation yunling plays ("" with the snow sword missing). */
    public record Installed(String yunling, String ragdoll, String walk, String ragdollSkipped) {
    }

    public static Installed install(String name) {
        String[] walk = new String[1];
        String yunling = installYunling(name + "Yunling", walk);
        // the ragdoll is the smaller half: without mc_man she is still worth opening
        try {
            return new Installed(yunling, installRagdoll(name + "Ragdoll"), walk[0], "");
        } catch (IllegalStateException skipped) {
            return new Installed(yunling, "", walk[0], skipped.getMessage());
        }
    }

    // ---- yunling ----

    private static String installYunling(String name, String[] walk) {
        SnowSwordExample.Registered snow = snowSword();
        // her file faces −Z as the snow sword's does; at the snow sword's scale its clips' bone lengths are hers
        ImportSettings settings = snow == null ? ImportSettings.DEFAULT.facingAuthoredForward()
                : new ImportSettings(scaleOf(skeletonOf(snow.model())), false, true, true, 0f);
        Registered registered = register(SOURCE_FILE, SOURCE_NAME, settings);
        // ⚠️ the library answers from before an import for half a second: what was just parsed is not listed yet
        AssetLookup.invalidate();
        PhysicsAsset asset = yunling(skeletonOf(registered.model()), meshesOf(registered.model()));
        walk[0] = snow == null ? "" : heldWalk(snow, name + "Walk");
        return write(name, asset, registered.ref(), walk[0]);
    }

    @Nullable
    private static SnowSwordExample.Registered snowSword() {
        try {
            SnowSwordExample.Registered snow = SnowSwordExample.source(SnowSwordExample.SOURCE);
            AssetLookup.invalidate();
            return snow;
        } catch (IllegalStateException notThere) {
            return null;
        }
    }

    /** The scale a file of this rig was imported at, read off where its {@code Root} came to be. */
    private static float scaleOf(Skeleton rig) {
        int root = rig.indexOf("Root");
        if (root < 0) {
            return 1;
        }
        LocalPose bind = new LocalPose(rig.jointCount());
        rig.copyBindPoseTo(bind);
        return bind.ty(root) / ROOT_HEIGHT;
    }

    /**
     * The snow sword's walk as a copy that holds its root at its first frame — {@link Clip#forceRootLock}, as the snow
     * sword's own state machine plays it. Played as imported, the body walks off and snaps back every loop, and every
     * body following it is dragged back across a block in one tick, flinging what hangs off it.
     */
    private static String heldWalk(SnowSwordExample.Registered snow, String assetName) {
        String ref = new SourceClips(snow.model().uuid()).require(SnowSwordMoves.clip("walk_f"), "walk forward");
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        if (clip == null || clip.forceRootLock()) {
            return ref;
        }
        return CharacterExample.copiedFrom(ref, CharacterExample.writeAsset(ClipResource.INSTANCE, assetName,
                clip.withForceRootLock(true)));
    }

    /** A library entry for a source: its reference and the model */
    private record Registered(String ref, SourceModel model) {
    }

    /** The library's entry for {@code file} with {@code settings}, found by file name — or made — and corrected to them. */
    private static Registered register(String file, String displayName, ImportSettings settings) {
        for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
            if (found == null || !found.fileName().equalsIgnoreCase(file)) {
                continue;
            }
            if (found.settings().equals(settings)) {
                parse(found);
                return new Registered(entry.getKey(), found);
            }
            // the uuid carried across: it keys the cache, and a new one would orphan what was made from it
            SourceModel corrected = new SourceModel(found.fileName(), found.uuid(), settings);
            parse(corrected);
            return new Registered(CharacterExample.writeAsset(SourceModelResource.INSTANCE, entry.getValue(), corrected),
                    corrected);
        }
        if (!new File(SourceCache.sourcesDir(), file).isFile()) {
            throw new IllegalStateException("no " + file + " in " + SourceCache.sourcesDir()
                    + " — put it there (or import it in the Resources panel) and try again");
        }
        SourceModel model = new SourceModel(file, SourceModel.create(file).uuid(), settings);
        parse(model);
        return new Registered(CharacterExample.writeAsset(SourceModelResource.INSTANCE, displayName, model), model);
    }

    /** Parsed into its cache, or what stopped it said — not an empty rig found later. */
    private static void parse(SourceModel model) {
        List<ImportIssue> issues = SourceCache.ensureParsed(model);
        List<ImportIssue> errors = issues.stream().filter(issue -> issue.severity() == ImportIssue.Severity.ERROR).toList();
        if (!errors.isEmpty()) {
            throw new IllegalStateException("could not import " + model.fileName() + ": " + errors);
        }
    }

    /**
     * The body generated as it comes, Default; a body on every loose bone however small, of its
     * kind's shape; the body parts they hang from fitted again without them (a head that swallowed the bangs would sit
     * inside them); every loose part tuned by its kind, in a group of its own that passes through itself and meets the
     * body — but for the pairs already overlapping in the modelled pose, which would only push each other apart.
     */
    static PhysicsAsset yunling(Skeleton skeleton, List<Mesh> meshes) {
        GeneratorSettings bodySettings = new GeneratorSettings();
        PhysicsAsset asset = PhysicsAssetGenerator.generate(skeleton, meshes, bodySettings);

        Map<Kind, List<String>> loose = new HashMap<>();
        Set<String> hangFrom = new HashSet<>();
        for (int j = 0; j < skeleton.jointCount(); j++) {
            String bone = skeleton.joint(j).name();
            int parent = skeleton.joint(j).parent();
            if (!bone.startsWith(LOOSE)) {
                continue;
            }
            loose.computeIfAbsent(Kind.of(bone), kind -> new ArrayList<>()).add(bone);
            if (parent >= 0 && !skeleton.joint(parent).name().startsWith(LOOSE)) {
                String above = PhysicsAssetEdits.bodyAbove(asset, skeleton, bone);
                if (above != null && !above.startsWith(LOOSE)) {
                    hangFrom.add(above);
                }
            }
        }
        for (Kind kind : Kind.values()) {
            List<String> bones = loose.get(kind);
            if (bones == null) {
                continue;
            }
            GeneratorSettings fine = new GeneratorSettings().set(bodySettings);
            fine.minBoneSize = LOOSE_MIN_BONE_SIZE;
            fine.shapeType = kind.shape;
            fine.includeChildBones = false;
            asset = PhysicsAssetGenerator.generateBones(asset, skeleton, meshes, fine, bones);
        }
        asset = PhysicsAssetGenerator.generateBones(asset, skeleton, meshes, bodySettings, hangFrom);

        // her body Default: following the animation in a Rigid Body node (RBAN, what Simulate shows), a ragdoll when the game
        // turns her to physics (World) — UE's way of having both in one asset
        asset.solverType = PhysicsAssetSolverType.RBAN;
        Set<String> looseBodies = new HashSet<>();
        for (PhysicsBody body : asset.bodies) {
            if (!body.bone.startsWith(LOOSE)) {
                body.physicsType = PhysicsType.DEFAULT;
                continue;
            }
            Kind kind = Kind.of(body.bone);
            body.physicsType = PhysicsType.SIMULATED;
            body.overrideMass = true;
            body.massKg = kind.mass;
            body.linearDamping = kind.linearDamping;
            body.angularDamping = kind.angularDamping;
            looseBodies.add(body.bone);
        }
        for (PhysicsConstraint joint : asset.constraints) {
            if (looseBodies.contains(joint.childBone)) {
                Kind kind = Kind.of(joint.childBone);
                float along = along(skeleton, skeleton.indexOf(joint.childBone));
                tune(joint.profile, kind.swingAtRoot + (kind.swingAtTip - kind.swingAtRoot) * along, kind.twist, kind.driveHertz);
            }
        }

        CollisionGroup group = PhysicsAssetEdits.newGroup(asset, looseBodies);
        group.name = "Loose";
        Matrix4f[] bind = new Matrix4f[skeleton.jointCount()];
        Matrix4f scratch = new Matrix4f();
        for (int j = 0; j < bind.length; j++) {
            bind[j] = skeleton.bindComponentTransform(j, new Matrix4f(), scratch);
        }
        for (PhysicsBody part : asset.bodies) {
            if (!looseBodies.contains(part.bone)) {
                continue;
            }
            for (PhysicsBody body : asset.bodies) {
                if (!looseBodies.contains(body.bone) && overlap(part, bind[skeleton.indexOf(part.bone)], body,
                        bind[skeleton.indexOf(body.bone)])) {
                    asset.setPairRule(part.bone, body.bone, false);
                }
            }
        }
        return asset;
    }

    /** How far down its part a loose bone is: 0 at the link on the body, 1 at the tip. */
    private static float along(Skeleton skeleton, int joint) {
        int above = 0;
        for (int j = skeleton.joint(joint).parent(); j >= 0 && skeleton.joint(j).name().startsWith(LOOSE);
             j = skeleton.joint(j).parent()) {
            above++;
        }
        int below = longestBelow(skeleton, joint);
        return above + below == 0 ? 1 : above / (float) (above + below);
    }

    private static int longestBelow(Skeleton skeleton, int joint) {
        int longest = 0;
        for (int j = 0; j < skeleton.jointCount(); j++) {
            if (skeleton.joint(j).parent() == joint && skeleton.joint(j).name().startsWith(LOOSE)) {
                longest = Math.max(longest, 1 + longestBelow(skeleton, j));
            }
        }
        return longest;
    }

    /** Limited every way round its modelled pose, and driven back toward it (a slerp drive to the frames' bind turn). */
    private static void tune(ConstraintProfile p, float swing, float twist, float hertz) {
        p.angularMotion(JointMotion.LIMITED, JointMotion.LIMITED, JointMotion.LIMITED);
        p.swing1Limit = swing;
        p.swing2Limit = swing;
        p.lowerTwistLimit = -twist;
        p.upperTwistLimit = twist;
        p.angularDriveMode = AngularDriveMode.SLERP;
        p.slerpDrive.positionDrive = hertz > 0;
        p.slerpDrive.velocityDrive = hertz > 0;
        p.slerpDrive.spring.frequency = hertz;
        p.slerpDrive.spring.dampingRatio = DRIVE_DAMPING;
    }

    private static boolean overlap(PhysicsBody a, Matrix4f aToModel, PhysicsBody b, Matrix4f bToModel) {
        for (PhysicsShape sa : a.shapes) {
            for (PhysicsShape sb : b.shapes) {
                if (ShapeOverlap.overlaps(sa, aToModel, sb, bToModel)) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- the ragdoll ----

    private static String installRagdoll(String name) {
        Registered mcMan = mcMan();
        SourceModel source = mcMan.model();
        PhysicsAsset asset = PhysicsAssetGenerator.generate(skeletonOf(source), meshesOf(source), new GeneratorSettings());
        String walk = new CharacterExample.Clips(List.of(source.uuid()), ClipSet.MC_MAN)
                .or(ClipSet.MC_MAN.walk(), ClipSet.MC_MAN.idle());
        return write(name, asset, mcMan.ref(), walk);
    }

    /**
     * mc_man's library entry however it was imported, or — a library that has only the file, as a copied project folder
     * has — imported now from the sources folder as the examples import it: it already faces Minecraft's forward.
     */
    private static Registered mcMan() {
        for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
            if (found != null && found.fileName().equalsIgnoreCase(RAGDOLL_FILE)) {
                parse(found);
                return new Registered(entry.getKey(), found);
            }
        }
        Registered imported = register(RAGDOLL_FILE, "mc_man", ImportSettings.DEFAULT.facingAuthoredForward());
        AssetLookup.invalidate();
        return imported;
    }

    // ---- shared ----

    /** The asset into the library, opening on its model and playing {@code animation} (the editor's record of both). */
    private static String write(String name, PhysicsAsset asset, String sourceRef, String animation) {
        IResourceProvider<PhysicsAsset> provider = ResourceFolders.library(PhysicsAssetResource.INSTANCE);
        if (provider == null) {
            throw new IllegalStateException("no library folder for physics assets");
        }
        IResourcePath path = provider.createSubPath(name);
        if (!provider.addResource(path, asset)) {
            throw new IllegalStateException("could not write " + name + " into " + provider.getName());
        }
        EditorMeta.setPreview(path, PreviewSubject.source(sourceRef), null);
        EditorMeta.setPreviewAnimation(path, animation);
        return path.getPathWithType();
    }

    /** The rig a source was imported into — the one its cache holds. */
    private static Skeleton skeletonOf(SourceModel source) {
        String marker = "/" + source.uuid() + "/";
        for (var entry : AssetLookup.listRefs(SkeletonResource.INSTANCE)) {
            if (entry.getKey().contains(marker)) {
                Skeleton skeleton = AssetLookup.findByRef(SkeletonResource.INSTANCE, entry.getKey());
                if (skeleton != null) {
                    return skeleton;
                }
            }
        }
        throw new IllegalStateException("no rig imported from " + source.fileName() + " — import it in the Resources panel");
    }

    /** Every mesh a source was imported into — what generating fits shapes to. */
    private static List<Mesh> meshesOf(SourceModel source) {
        String marker = "/" + source.uuid() + "/";
        List<Mesh> meshes = new ArrayList<>();
        for (var entry : AssetLookup.listRefs(MeshResource.INSTANCE)) {
            if (entry.getKey().contains(marker)) {
                Mesh mesh = AssetLookup.findByRef(MeshResource.INSTANCE, entry.getKey());
                if (mesh != null) {
                    meshes.add(mesh);
                }
            }
        }
        return meshes;
    }

    @Nullable
    static PhysicsConstraint jointOf(PhysicsAsset asset, String childBone) {
        for (PhysicsConstraint constraint : asset.constraints) {
            if (constraint.childBone.equals(childBone)) {
                return constraint;
            }
        }
        return null;
    }
}
