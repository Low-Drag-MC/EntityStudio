package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.ChainPresets;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetSolverType;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.physics.gen.ChainGenerator;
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
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import java.io.File;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Physics assets ready to simulate (doc 56 §17.13.5): what the physics asset editor's Simulate is for, without building
 * one by hand first. Each opens on its model with a walk as its preview animation (the editor's own record).
 *
 * <p>Her single mesh weights 276 joints, more than one draw carries: it imports as two meshes ({@code BoneChunks}).
 *
 * <ul>
 *   <li>{@code <name>Yunling}: a character whose every loose part is rigged on a {@code PHY_} bone (skirt panels and
 *       folds, wide sleeves and their ribbons, a long braid with its wisps, bangs and side locks, hair ribbons,
 *       earrings, charms, pendants, tassels and belt chains). Every {@code PHY_} part simulates, in a chain of what it
 *       is ({@link Kind}) loading that kind's preset, and meets her body. Her body is Default: following the animation
 *       as an animation blueprint's Rigid Body node has it (the asset's solver type RBAN, what Simulate shows), a
 *       ragdoll when the game turns her to physics (switch the solver type to World to see it). She has no clips of
 *       her own: her body is the snow sword's rig bone for bone (both files put {@code Root} at
 *       {@value #ROOT_HEIGHT}), so imported at its scale every one of its clips plays on her; the walk, held on the
 *       spot, is her preview, and any other can be picked.</li>
 *   <li>{@code <name>Ragdoll}: mc_man generated as it comes, every body simulating, to fall, poke and grab.</li>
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
     * What a loose part is, by its bone's name: the chain it is in and the preset that chain loads (the tuning this
     * example found, §17.13.5, now the presets every project has). The first that matches decides.
     */
    enum Kind {
        /** Hair, sleeve and skirt ribbons and the bows: long, flat and loose; they trail */
        RIBBON("Ribbons", "ribbon", "Ribbon", "Bow"),
        /** Charms, earrings, pendants, tassels, belt chains: they hang and swing, held by nothing */
        DANGLE("Charms", "pendant", "Charm", "Earring", "Pendant", "Tassel", "Chain"),
        /** The braid, its wisps, the bangs and side locks: hair keeps its shape, loosely */
        HAIR("Hair", "long_hair", "Braid", "Fringe", "SideLock"),
        /** Short sleeve flaps at the shoulder */
        FLAP("Sleeve Flaps", "sleeve_flap", "UpperSleeve"),
        /** The wide sleeves: cloth hanging off the forearm */
        SLEEVE("Sleeves", "sleeve", "Sleeve"),
        /** The skirt's panels and folds: cloth, held at the waist and free at the hem */
        CLOTH("Skirt", "skirt", "");

        final String chainName;
        final ChainPresets.Preset preset;
        private final String[] words;

        Kind(String chainName, String preset, String... words) {
            this.chainName = chainName;
            this.preset = Objects.requireNonNull(ChainPresets.byId(preset), preset);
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

    private PhysicsAssetExample() {}

    /**
     * What was written: each asset's reference, the animation yunling plays, and the character she walks about as ("" for
     * both with the snow sword missing).
     */
    public record Installed(
            String yunling,
            String ragdoll,
            String walk,
            String ragdollSkipped,
            String character,
            String physicsCharacter,
            List<Prop> props) {}

    /**
     * A prop to spawn in the world: its prefab's reference, what it is, and what to do with it (lines of
     * {@link com.lowdragmc.entitystudio.client.ChatMarkup}).
     */
    public record Prop(String ref, String what, List<String> tryIt) {}

    /** Where her character goes: the prefab's name and the library folder of what it is made of. */
    public static final String CHARACTER_FOLDER = "physics_yunling";

    public static Installed install(String name) {
        String[] walk = new String[1];
        String[] character = new String[2];
        String yunling = installYunling(name + "Yunling", walk, character);
        List<Prop> props = List.of(
                new Prop(
                        installCrate(name + "Crate"),
                        "a barrel that is a rigid body",
                        List.of(
                                "as a vanilla player, walk into it to push it; jump on it, knock it off a ledge, drop a ragdoll "
                                        + "on it",
                                "⚠ as an ES character (her, below) it is a wall: her mover pushes no rigid body, as Unreal's "
                                        + "Mover does not — worn with the physics backend (her twin, below) she pushes it",
                                "spawn a few and stack them")),
                new Prop(
                        installLidCrate(name + "LidCrate"),
                        "the barrel with a lid on a hinge",
                        List.of("push it over as a vanilla player and the lid swings open about its back edge")),
                new Prop(
                        installBentPost(name + "LampPost"),
                        "a lamp post that stays bent (angular plasticity)",
                        List.of(
                                "leaned more than 10° it stays leaning where you leave it, nudged less it springs back up",
                                "lean it by walking into it as her physics twin (below); a vanilla player pushes only by the "
                                        + "speed of each step, of which a body a joint holds takes next to none, and her default "
                                        + "mover pushes no rigid body")),
                new Prop(
                        installTurnstile(name + "Turnstile"),
                        "a turnstile on a motor",
                        List.of(
                                "a twist velocity drive: a quarter turn a second, at most 300 N·m",
                                "stand in its way and it pushes you")),
                new Prop(
                        installSeesaw(name + "Seesaw"),
                        "a seesaw: a board on a pivot",
                        List.of(
                                "as her physics twin (below), walk up one end and over the middle: it tips under her; jump near "
                                        + "the middle and the jump kicks her side down",
                                "as her with the default mover it stays put: that mover puts no weight on rigid bodies",
                                "with one end down, walk up it as yourself unmounted, or lead a mob up: vanilla entities step up "
                                        + "a rigid body as movers do - its collider's {n:Can Character Step Up On}")));
        // the ragdoll is the smaller half: without mc_man she is still worth opening
        try {
            return new Installed(
                    yunling, installRagdoll(name + "Ragdoll"), walk[0], "", character[0], character[1], props);
        } catch (IllegalStateException skipped) {
            return new Installed(yunling, "", walk[0], skipped.getMessage(), character[0], character[1], props);
        }
    }

    // ---- a crate ----

    /**
     * A barrel that is a rigid body (doc 56 §21.7): the root object's rigid body made of its one collider, a block across
     * standing on the entity's feet, a Physics Actor (solid to everything, found by blades), and a barrel drawn on it,
     * weighing 40 kg. The entity goes where the body goes.
     */
    public static String installCrate(String name) {
        return CharacterExample.writePrefab(name, crate(name)).toString();
    }

    /** The barrel's tree, unwritten: what {@link #installCrate} writes, and what a test mounts. */
    public static ESObject crate(String name) {
        ESObject root = new ESObject(name);
        ColliderComponent box = new ColliderComponent();
        box.shape().kind = EsShape.Kind.BOX;
        box.shape().halfExtents.set(0.5f, 0.5f, 0.5f);
        box.offset().set(0f, 0.5f, 0f);
        box.setProfile(CollisionProfiles.PHYSICS_ACTOR);
        root.addComponent(box);
        RigidBodyComponent body = new RigidBodyComponent();
        // a barrel's weight, not Unreal's 178 kg of a block of water: one a player shoves along at a walk
        body.setMassOverrideInKg(40, true);
        root.addComponent(body);
        ESObject barrel = new ESObject("Barrel");
        barrel.transform().localPosition(0f, 0.5f, 0f);
        BlockRendererComponent look = new BlockRendererComponent();
        look.setBlockState(Blocks.BARREL.defaultBlockState());
        barrel.addComponent(look);
        root.addChild(barrel);
        return root;
    }

    /** The lid's half thickness: a trapdoor's three pixels */
    public static final float LID_HALF = 3 / 32f;

    /**
     * The barrel with a lid (doc 56 §21.7 #8): a trapdoor of its own rigid body lying on its top, held along the top's
     * back edge by a Physics Constraint (turning about that edge alone, the two still meeting), so it lies shut on the
     * barrel and swings open when the barrel is knocked over or the lid is struck.
     */
    public static String installLidCrate(String name) {
        return CharacterExample.writePrefab(name, lidCrate(name)).toString();
    }

    /** The barrel with a lid's tree, unwritten: what {@link #installLidCrate} writes, and what a test mounts. */
    public static ESObject lidCrate(String name) {
        ESObject root = crate(name);
        RigidBodyComponent crate = root.getComponent(RigidBodyComponent.class);

        ESObject lid = new ESObject("Lid");
        lid.transform().localPosition(0f, 1f + LID_HALF, 0f);
        ColliderComponent plank = new ColliderComponent();
        plank.shape().kind = EsShape.Kind.BOX;
        plank.shape().halfExtents.set(0.5f, LID_HALF, 0.5f);
        plank.setProfile(CollisionProfiles.PHYSICS_ACTOR);
        lid.addComponent(plank);
        RigidBodyComponent lidBody = new RigidBodyComponent();
        lidBody.setMassOverrideInKg(4, true);
        lid.addComponent(lidBody);
        ESObject trapdoor = new ESObject("Trapdoor");
        // a trapdoor lies in the bottom three pixels of its block, and the block is drawn about the object's middle
        trapdoor.transform().localPosition(0f, 0.5f - LID_HALF, 0f);
        BlockRendererComponent planks = new BlockRendererComponent();
        planks.setBlockState(Blocks.SPRUCE_TRAPDOOR.defaultBlockState());
        trapdoor.addComponent(planks);
        lid.addChild(trapdoor);
        root.addChild(lid);

        // along the top's back edge: Unreal's twist turns about the joint's X (the edge), free; the swings locked
        ESObject hinge = new ESObject("Hinge");
        hinge.transform().localPosition(0f, 1f, -0.5f);
        PhysicsConstraintComponent joint = new PhysicsConstraintComponent();
        // Unreal's order: Component 1 the child, Component 2 the parent
        joint.setComponents(lidBody, crate);
        joint.profile().twistMotion = JointMotion.FREE;
        joint.profile().swing1Motion = JointMotion.LOCKED;
        joint.profile().swing2Motion = JointMotion.LOCKED;
        hinge.addComponent(joint);
        root.addChild(hinge);
        return root;
    }

    // ---- a lamp post that stays bent ----

    /** The lamp post's height: two fence posts and the lantern on them */
    public static final float POST_HEIGHT = 2 + 9 / 16f;

    private static final float POST_FOOT = 0.2f;
    public static final float POST_KG = 20;

    public static String installBentPost(String name) {
        return CharacterExample.writePrefab(name, bentPost(name, true)).toString();
    }

    /**
     * A lamp post that stays bent (doc 56 §21.11.3): two fence posts and a lantern, one weightless rigid body, held to the
     * world at its foot by a Physics Constraint (free to lean up to 80°, not to twist or come off) whose swing drive
     * stands it up. With angular plasticity, leaned more than 10° past where the drive pulls, the drive pulls toward
     * where it is: knocked over, it stays leaning where it was left.
     */
    public static ESObject bentPost(String name, boolean plastic) {
        ESObject root = new ESObject(name);
        ColliderComponent pole = new ColliderComponent();
        pole.shape().kind = EsShape.Kind.BOX;
        // clear of the ground at its foot, which it turns about: a corner there would dig in as soon as it leaned
        pole.shape().halfExtents.set(0.125f, (POST_HEIGHT - POST_FOOT) / 2, 0.125f);
        pole.offset().set(0f, (POST_HEIGHT + POST_FOOT) / 2, 0f);
        pole.setProfile(CollisionProfiles.PHYSICS_ACTOR);
        root.addComponent(pole);
        RigidBodyComponent body = new RigidBodyComponent();
        body.setMassOverrideInKg(POST_KG, true);
        // weightless: Minecraft's gravity on a leaning post outpulls a spring soft enough to push past, and it would
        // creep down past each threshold to the ground
        body.setEnableGravity(false);
        root.addComponent(body);
        root.addChild(block("Post", Blocks.OAK_FENCE, 0, 0.5f, 0, 1, 1, 1));
        root.addChild(block("Post", Blocks.OAK_FENCE, 0, 1.5f, 0, 1, 1, 1));
        root.addChild(block("Lantern", Blocks.LANTERN, 0, 2.5f, 0, 1, 1, 1));

        // the joint's X (its twist axis) up the post: the lean is its swing
        ESObject foot = new ESObject("Foot");
        foot.transform().localRotation(new Quaternionf().rotationZ((float) Math.PI / 2));
        PhysicsConstraintComponent joint = new PhysicsConstraintComponent();
        joint.setComponents(body, null);
        ConstraintProfile p = joint.profile();
        p.twistMotion = JointMotion.LOCKED;
        p.swing1Motion = JointMotion.LIMITED;
        p.swing2Motion = JointMotion.LIMITED;
        p.swing1Limit = 80;
        p.swing2Limit = 80;
        // Twist and Swing: Unreal's SLERP drive does nothing while an angle is locked
        p.angularDriveMode = AngularDriveMode.TWIST_AND_SWING;
        p.swingDrive.positionDrive = true;
        p.swingDrive.velocityDrive = true;
        // in physical units, damped to a stop about its foot: a post turning about its end, which the acceleration
        // mode's spring does not know
        float inertia = POST_KG * POST_HEIGHT * POST_HEIGHT / 3;
        float stiffness = 1500;
        p.swingDrive.spring.set(SpringSetting.physical(stiffness, (float) (2 * Math.sqrt(stiffness * inertia))));
        p.angularPlasticity = plastic;
        p.angularPlasticityThreshold = 10;
        foot.addComponent(joint);
        root.addChild(foot);
        return root;
    }

    // ---- a seesaw ----

    /** The seesaw's board: its half length, and its middle's height above the foot, where it turns */
    public static final float SEESAW_REACH = 2.5f;

    public static final float SEESAW_HEIGHT = 0.6f;

    public static String installSeesaw(String name) {
        return CharacterExample.writePrefab(name, seesaw(name)).toString();
    }

    /**
     * A seesaw (doc 61): a board, one rigid body of 40 kg, held to the world at its middle by a Physics Constraint free
     * only to tip about the horizontal across it. What stands on one end weighs it down: a body the physics moves does,
     * a body the default mover moves does not.
     */
    public static ESObject seesaw(String name) {
        ESObject root = new ESObject(name);
        ColliderComponent board = new ColliderComponent();
        board.shape().kind = EsShape.Kind.BOX;
        board.shape().halfExtents.set(SEESAW_REACH, 0.1f, 0.5f);
        board.offset().set(0f, SEESAW_HEIGHT, 0f);
        board.setProfile(CollisionProfiles.PHYSICS_ACTOR);
        root.addComponent(board);
        root.addChild(block("Board", Blocks.STRIPPED_OAK_LOG, 0, SEESAW_HEIGHT, 0, 2 * SEESAW_REACH, 0.2f, 1));
        // the stand it tips on, drawn with it: turning about its own top it barely moves
        root.addChild(block("Stand", Blocks.OAK_FENCE, 0, SEESAW_HEIGHT / 2 - 0.1f, 0, 1, SEESAW_HEIGHT - 0.2f, 1));
        RigidBodyComponent body = new RigidBodyComponent();
        body.setMassOverrideInKg(40, true);
        root.addComponent(body);

        ESObject pivot = new ESObject("Pivot");
        pivot.transform().localPosition(0f, SEESAW_HEIGHT, 0f);
        // the twist is about the constraint's x: across the board
        pivot.transform().localRotation(new Quaternionf().rotationY((float) Math.PI / 2));
        PhysicsConstraintComponent joint = new PhysicsConstraintComponent();
        joint.setComponents(body, null);
        ConstraintProfile p = joint.profile();
        p.twistMotion = JointMotion.FREE;
        p.swing1Motion = JointMotion.LOCKED;
        p.swing2Motion = JointMotion.LOCKED;
        pivot.addComponent(joint);
        root.addChild(pivot);
        return root;
    }

    // ---- a turnstile on a motor ----

    /** The turnstile's arms' height above its foot, and their reach from the middle */
    public static final float TURNSTILE_HEIGHT = 1.25f;

    public static final float TURNSTILE_REACH = 1.5f;
    /** How fast its motor turns it, degrees a second */
    public static final float TURNSTILE_SPEED = 90;

    public static String installTurnstile(String name) {
        return CharacterExample.writePrefab(name, turnstile(name)).toString();
    }

    /**
     * A turnstile on a motor (doc 56 §21.11.2): two crossed bars, one rigid body, held to the world at their middle by a
     * Physics Constraint free only to turn about the upright, whose twist velocity drive turns it at a quarter turn a
     * second with a torque limit (Unreal's angular velocity drive). Walked into, it pushes; held, it stops and starts
     * again.
     */
    public static ESObject turnstile(String name) {
        ESObject root = new ESObject(name);
        for (boolean across : new boolean[] {false, true}) {
            ColliderComponent bar = new ColliderComponent();
            bar.shape().kind = EsShape.Kind.BOX;
            bar.shape().halfExtents.set(across ? 0.1f : TURNSTILE_REACH, 0.1f, across ? TURNSTILE_REACH : 0.1f);
            bar.offset().set(0f, TURNSTILE_HEIGHT, 0f);
            bar.setProfile(CollisionProfiles.PHYSICS_ACTOR);
            root.addComponent(bar);
            float length = 2 * TURNSTILE_REACH;
            root.addChild(block(
                    "Bar",
                    Blocks.STRIPPED_OAK_LOG,
                    0,
                    TURNSTILE_HEIGHT,
                    0,
                    across ? 0.2f : length,
                    0.2f,
                    across ? length : 0.2f));
        }
        // the upright it turns on, drawn with it: a post turning about itself looks the same
        root.addChild(block("Upright", Blocks.OAK_FENCE, 0, 0.5f, 0, 1, 1, 1));
        root.addChild(block("Upright", Blocks.OAK_FENCE, 0, 1.5f, 0, 1, 1, 1));
        RigidBodyComponent body = new RigidBodyComponent();
        body.setMassOverrideInKg(30, true);
        root.addComponent(body);

        ESObject pivot = new ESObject("Pivot");
        pivot.transform().localPosition(0f, TURNSTILE_HEIGHT, 0f);
        pivot.transform().localRotation(new Quaternionf().rotationZ((float) Math.PI / 2));
        PhysicsConstraintComponent joint = new PhysicsConstraintComponent();
        joint.setComponents(body, null);
        ConstraintProfile p = joint.profile();
        p.twistMotion = JointMotion.FREE;
        p.swing1Motion = JointMotion.LOCKED;
        p.swing2Motion = JointMotion.LOCKED;
        p.angularDriveMode = AngularDriveMode.TWIST_AND_SWING;
        // a velocity drive alone is a damper toward the target speed: Unreal's motor
        p.twistDrive.velocityDrive = true;
        p.twistDrive.spring.set(SpringSetting.physical(0, 400));
        p.twistDrive.maxForce = 300;
        p.angularVelocityTarget.set(TURNSTILE_SPEED, 0, 0);
        pivot.addComponent(joint);
        root.addChild(pivot);
        return root;
    }

    /** An object drawing {@code block} at a place in its parent, stretched by a scale. */
    static ESObject block(String name, Block block, float x, float y, float z, float sx, float sy, float sz) {
        ESObject object = new ESObject(name);
        object.transform().localPosition(x, y, z);
        object.transform().localScale(sx, sy, sz);
        BlockRendererComponent look = new BlockRendererComponent();
        look.setBlockState(block.defaultBlockState());
        object.addComponent(look);
        return object;
    }

    // ---- yunling ----

    private static String installYunling(String name, String[] walk, String[] character) {
        SnowSwordExample.Registered snow = snowSword();
        // her file faces −Z as the snow sword's does; at the snow sword's scale its clips' bone lengths are hers
        ImportSettings settings = snow == null
                ? ImportSettings.DEFAULT.facingAuthoredForward().withFitHeight(ESObject.AUTHORED_HEIGHT)
                : new ImportSettings(scaleOf(skeletonOf(snow.model())), false, true, true, 0f);
        Registered registered = register(SOURCE_FILE, SOURCE_NAME, settings);
        // the library answers from before an import for half a second: what was just parsed is not listed yet
        AssetLookup.invalidate();
        PhysicsAsset asset = yunling(skeletonOf(registered.model()), meshesOf(registered.model()));
        walk[0] = snow == null ? "" : heldWalk(snow, name + "Walk");
        String assetRef = write(name, asset, registered.ref(), walk[0]);
        // and her walking about (doc 56 §18): the snow sword's character on her body, her asset simulated by its
        // blueprint's Rigid Body node
        if (snow == null) {
            character[0] = "";
            character[1] = "";
            return assetRef;
        }
        String prefab = CHARACTER_FOLDER + "/" + name.toLowerCase(Locale.ROOT);
        var built = SnowSwordExample.install(
                SnowSwordExample.SOURCE,
                name,
                prefab,
                CHARACTER_FOLDER,
                new SnowSwordExample.OtherModel(
                        registered.model(),
                        assetRef,
                        root -> YunlingKeys.addTo(root, name, CHARACTER_FOLDER),
                        prefab + PHYSICS_TWIN));
        character[0] = built.prefabRef().toString();
        character[1] =
                built.physicsTwinRef() == null ? "" : built.physicsTwinRef().toString();
        return assetRef;
    }

    /** Her character again with the physics backend on (doc 61), named so. */
    public static final String PHYSICS_TWIN = "_physics";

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
     * The snow sword's walk as a copy that holds its root at its first frame ({@link Clip#forceRootLock}), as the snow
     * sword's own state machine plays it. Played as imported, the body walks off and snaps back every loop, and every
     * body following it is dragged back across a block in one tick, flinging what hangs off it.
     */
    private static String heldWalk(SnowSwordExample.Registered snow, String assetName) {
        String ref = new SourceClips(snow.model().uuid()).require(SnowSwordMoves.clip("walk_f"), "walk forward");
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        if (clip == null || clip.forceRootLock()) {
            return ref;
        }
        return CharacterExample.copiedFrom(
                ref, CharacterExample.writeAsset(ClipResource.INSTANCE, assetName, clip.withForceRootLock(true)));
    }

    /** A library entry for a source: its reference and the model */
    private record Registered(String ref, SourceModel model) {}

    /** The library's entry for {@code file} with {@code settings}, found by file name or made, corrected to them. */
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
            // the uuid carried across: it keys the cache, and a new one would orphan what was made from it; and what
            // was
            // set on its clips, which an import keeps
            SourceModel corrected = found.withSettings(settings);
            parse(corrected);
            return new Registered(
                    CharacterExample.writeAsset(SourceModelResource.INSTANCE, entry.getValue(), corrected), corrected);
        }
        if (!new File(SourceCache.sourcesDir(), file).isFile()) {
            throw new IllegalStateException("no " + file + " in " + SourceCache.sourcesDir()
                    + " — put it there (or import it in the Resources panel) and try again");
        }
        SourceModel model = new SourceModel(file, SourceModel.create(file).uuid(), settings);
        parse(model);
        return new Registered(CharacterExample.writeAsset(SourceModelResource.INSTANCE, displayName, model), model);
    }

    /** Parsed into its cache, or what stopped it said, rather than an empty rig found later. */
    private static void parse(SourceModel model) {
        List<ImportIssue> issues = SourceCache.ensureParsed(model);
        List<ImportIssue> errors = issues.stream()
                .filter(issue -> issue.severity() == ImportIssue.Severity.ERROR)
                .toList();
        if (!errors.isEmpty()) {
            throw new IllegalStateException("could not import " + model.fileName() + ": " + errors);
        }
    }

    /**
     * The body generated as it comes, Default; every loose part in the chain of its kind, which loads the kind's
     * preset: one chain a kind, starting at every bone where a part of it begins, what hangs off a part of another kind
     * left out to that kind's chain. The chains make the rest as for anyone: a body on every bone however small, the
     * bodies they hang off fitted again without them, the group chains share and no collision where they touch the body
     * as modelled.
     */
    static PhysicsAsset yunling(Skeleton skeleton, List<Mesh> meshes) {
        PhysicsAsset asset = PhysicsAssetGenerator.generate(skeleton, meshes, new GeneratorSettings());
        // her body Default: following the animation in a Rigid Body node (RBAN, what Simulate shows), a ragdoll when
        // the game turns her to physics (World), UE's way of having both in one asset
        asset.solverType = PhysicsAssetSolverType.RBAN;
        for (PhysicsBody body : asset.bodies) {
            body.physicsType = PhysicsType.DEFAULT;
        }
        Map<Kind, PhysicsChain> chains = new EnumMap<>(Kind.class);
        for (int j = 0; j < skeleton.jointCount(); j++) {
            String bone = skeleton.joint(j).name();
            int parent = skeleton.joint(j).parent();
            String above = parent < 0 ? "" : skeleton.joint(parent).name();
            if (!bone.startsWith(LOOSE) || above.startsWith(LOOSE) && Kind.of(above) == Kind.of(bone)) {
                continue;
            }
            chains.computeIfAbsent(Kind.of(bone), kind -> chain(asset, kind))
                    .roots
                    .add(bone);
            if (above.startsWith(LOOSE)) {
                chains.computeIfAbsent(Kind.of(above), kind -> chain(asset, kind))
                        .excluded
                        .add(bone);
            }
        }
        ChainGenerator.makeAll(asset, new ChainGenerator.Fits(skeleton, meshes));
        return asset;
    }

    private static PhysicsChain chain(PhysicsAsset asset, Kind kind) {
        PhysicsChain chain =
                new PhysicsChain().setSettings(kind.preset.settings().get());
        chain.id = ChainGenerator.newId(asset);
        chain.name = kind.chainName;
        chain.preset = kind.preset.name();
        asset.chains.add(chain);
        return chain;
    }

    // ---- the ragdoll ----

    private static String installRagdoll(String name) {
        Registered mcMan = mcMan();
        SourceModel source = mcMan.model();
        PhysicsAsset asset =
                PhysicsAssetGenerator.generate(skeletonOf(source), meshesOf(source), new GeneratorSettings());
        String walk = new CharacterExample.Clips(List.of(source.uuid()), ClipSet.MC_MAN)
                .or(ClipSet.MC_MAN.walk(), ClipSet.MC_MAN.idle());
        return write(name, asset, mcMan.ref(), walk);
    }

    /**
     * mc_man's library entry however it was imported, or (for a library that has only the file, as a copied project
     * folder has) imported now from the sources folder as the examples import it: it already faces Minecraft's forward.
     */
    private static Registered mcMan() {
        for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
            if (found != null && found.fileName().equalsIgnoreCase(RAGDOLL_FILE)) {
                parse(found);
                return new Registered(entry.getKey(), found);
            }
        }
        Registered imported = register(
                RAGDOLL_FILE,
                "mc_man",
                ImportSettings.DEFAULT.facingAuthoredForward().withFitHeight(ESObject.AUTHORED_HEIGHT));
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

    /** The rig a source was imported into: the one its cache holds. */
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
        throw new IllegalStateException(
                "no rig imported from " + source.fileName() + " — import it in the Resources panel");
    }

    /** Every mesh a source was imported into: what generating fits shapes to. */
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
}
