package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.addNode;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.blueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.findCustom;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setOption;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * An object set somewhere with Teleport tells what follows it physically, on it, under it and attached to it from
 * another mount: a kinematic body and a
 * solid shape are put there rather than driven there, an Anim Dynamics chain is carried as it hung. How it is drawn is
 * {@code ObjectTransformSmoothingGameTest}'s; a physics asset's bodies {@code PoseSourcePhysicsGameTest}'s; a cloth
 * {@code ClothStageTest}'s.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ObjectTeleportGameTest {

    private ObjectTeleportGameTest() {}

    /**
     * A body under the object teleported: a lid with a kinematic body and a wall that is a solid of its own, both
     * children of the root. Moved a block, the body is driven there — at a tick's speed — and the solid is too, not yet
     * there; teleported, both are where their objects are at once, the body still.
     */
    @GameTest(template = "empty", batch = "es_object_teleport_bodies", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aKinematicBodyAndASolidUnderItArePutThereNotDriven(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable() || LevelPhysicsScene.of(helper.getLevel()) == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return;
        }
        buildFloor(helper);
        StudioEntity holder = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 6, 3));
        PrefabInstance tree = MoverPrefabs.giveBody(holder, () -> {
            ESObject root = new ESObject("Holder");
            ESObject lid = new ESObject("Lid");
            lid.addComponent(box());
            RigidBodyComponent body = new RigidBodyComponent();
            body.setSimulatePhysics(false);
            lid.addComponent(body);
            root.addChild(lid);
            ESObject wall = new ESObject("Wall");
            wall.transform().localPosition(0f, 0f, 2f);
            wall.addComponent(box());
            root.addChild(wall);
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        helper.runAfterDelay(2, () -> {
            ESObject root = tree.root();
            RigidBodyComponent lid = root.getComponentInChildren(RigidBodyComponent.class);
            ColliderComponent wall = null;
            for (ESObject child : root.childObjects()) {
                if (child.name().equals("Wall")) {
                    wall = child.getComponent(ColliderComponent.class);
                }
            }
            assertTrue(
                    helper,
                    "the lid's body follows its object",
                    lid != null
                            && lid.currentBody() != null
                            && lid.currentBody().type() == BodyType.KINEMATIC);
            assertTrue(helper, "the wall is a solid of its own", wall != null && wall.hasSolid());

            root.transform().setLocalPosition(new Vector3f(1f, 0f, 0f), false);
            ESGameTestHelpers.tick(holder);
            float driven = lid.currentBody().linearVelocity(new Vector3f()).length();
            double behind = wall.solidPosition(new Vector3d()).distance(place(wall));
            assertTrue(helper, "moved a block, the body is driven there: at " + driven + " a second", driven > 5);
            assertTrue(helper, "and the solid is too, not there yet: " + behind + " off", behind > 0.5);

            root.transform().setLocalPosition(new Vector3f(3f, 0f, 0f), true);
            ESGameTestHelpers.tick(holder);
            Body body = lid.currentBody();
            Vector3d bodyAt = body.position(new Vector3d());
            Vector3d lidAt = place(lid.owner());
            assertTrue(
                    helper,
                    "⭐ teleported, the body is where its object is: " + bodyAt + " / " + lidAt,
                    bodyAt.distance(lidAt) < 1e-3);
            float speed = body.linearVelocity(new Vector3f()).length();
            assertTrue(helper, "⭐ and still: " + speed, speed < 1e-4f);
            Vector3d solidAt = wall.solidPosition(new Vector3d());
            Vector3d wallAt = place(wall);
            assertTrue(helper, "⭐ the solid too: " + solidAt + " / " + wallAt, solidAt.distance(wallAt) < 1e-3);
            helper.succeed();
        });
    }

    /**
     * A body another mount hangs from the object teleported: the weapon's grip, attached to the body's arm, carries a
     * kinematic body. The arm's tree is not the grip's, and the grip goes with it all the same: driven when the arm is
     * moved, put there when it is teleported.
     */
    @GameTest(template = "empty", batch = "es_object_teleport_attached", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aBodyAnotherMountAttachedToItIsPutThereToo(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable() || LevelPhysicsScene.of(helper.getLevel()) == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return;
        }
        buildFloor(helper);
        Prefabs.unregister(ARM);
        Prefabs.unregister(HELD);
        Prefabs.register(ARM, () -> {
            ESObject root = new ESObject("Body");
            root.addChild(new ESObject("arm"));
            return root;
        });
        Prefabs.register(HELD, () -> {
            ESObject root = new ESObject("Weapon");
            ESObject grip = new ESObject("grip");
            grip.setAttachment(ESMount.BODY, "arm");
            grip.addComponent(box());
            RigidBodyComponent body = new RigidBodyComponent();
            body.setSimulatePhysics(false);
            grip.addComponent(body);
            root.addChild(grip);
            return root;
        });
        Pig host = pig(helper, new BlockPos(3, 2, 3));
        IESEntity.of(host).addESMount(new ESMount(ESMount.BODY, ARM, ESMountFlags.SKIN));
        IESEntity.of(host).addESMount(new ESMount("weapon", HELD, ESMountFlags.ADDITIVE));
        frameThenTick(host);
        helper.runAfterDelay(2, () -> {
            try {
                PrefabInstance body = ESEntityRuntime.instance(host, ESMount.BODY);
                PrefabInstance weapon = ESEntityRuntime.instance(host, "weapon");
                assertTrue(helper, "both trees built", body != null && weapon != null);
                ESObject arm = body.root().findByName("arm");
                RigidBodyComponent grip = weapon.root().getComponentInChildren(RigidBodyComponent.class);
                assertTrue(
                        helper,
                        "the grip hangs from the arm with a kinematic body",
                        arm != null
                                && grip != null
                                && grip.owner().attachTarget() == arm
                                && grip.currentBody() != null
                                && grip.currentBody().type() == BodyType.KINEMATIC);

                arm.transform().setLocalPosition(new Vector3f(1f, 0f, 0f), false);
                ESGameTestHelpers.tick(host);
                float driven = grip.currentBody().linearVelocity(new Vector3f()).length();
                assertTrue(
                        helper,
                        "the arm moved a block, the grip's body is driven: " + driven + " a second",
                        driven > 5);

                arm.transform().setLocalPosition(new Vector3f(3f, 0f, 0f), true);
                ESGameTestHelpers.tick(host);
                Body held = grip.currentBody();
                Vector3d heldAt = held.position(new Vector3d());
                Vector3d gripAt = place(grip.owner());
                assertTrue(
                        helper,
                        "⭐ the arm teleported, the grip's body is where the grip is: " + heldAt + " / " + gripAt,
                        heldAt.distance(gripAt) < 1e-3);
                float speed = held.linearVelocity(new Vector3f()).length();
                assertTrue(helper, "⭐ and still: " + speed, speed < 1e-4f);
            } finally {
                host.discard();
                Prefabs.unregister(ARM);
                Prefabs.unregister(HELD);
            }
            helper.succeed();
        });
    }

    private static final ResourceLocation ARM = ResourceLocation.fromNamespaceAndPath("estest", "teleport_arm");
    private static final ResourceLocation HELD = ResourceLocation.fromNamespaceAndPath("estest", "teleport_held");

    /**
     * An Anim Dynamics chain in World space hanging off the object a blueprint is on. Settled, the object is set two
     * blocks along: untold, the chain is left where it hung and dragged after the rig; teleported, it is carried as it
     * hung and the next frame draws it so.
     */
    @GameTest(template = "empty", batch = "es_object_teleport_chain")
    @PrefixGameTestTemplate(false)
    public static void anAnimDynamicsChainOnItIsCarriedAsItHung(GameTestHelper helper) {
        buildFloor(helper);
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.SKELETON, "s", ClothWindScriptGameTest.tail())
                .put(ESAssetKinds.CLIP, "a", constX("a", "root", 0f, 1f, true))
                .build();
        Pig[] pigs = {pig(helper, new BlockPos(1, 2, 1)), pig(helper, new BlockPos(3, 2, 1))};
        float[] off = new float[2];
        try {
            for (int told = 0; told < 2; told++) {
                AnimationBlueprintComponent chain = giveBlueprint(pigs[told], worldChain(), library);
                assertTrue(
                        helper,
                        "the blueprint built with its chain",
                        chain != null
                                && chain.instance() != null
                                && chain.instance().animDynamicsNodes().size() == 1);
                chain.setUpdateRateOptimization(false);
                ClothWindScriptGameTest.frames(chain, 60);
                Vector3f hung = ClothWindScriptGameTest.tip(chain);
                chain.owner().transform().setLocalPosition(new Vector3f(2f, 0f, 0f), told == 1);
                ClothWindScriptGameTest.frames(chain, 1);
                Vector3f now = ClothWindScriptGameTest.tip(chain);
                assertTrue(helper, "posed", hung != null && now != null);
                off[told] = now.distance(hung);
            }
        } finally {
            for (Pig pig : pigs) {
                pig.discard();
            }
        }
        // most of the two blocks
        assertTrue(helper, "untold, the chain is dragged after the rig: its tip " + off[0] + " off", off[0] > 1.5f);
        assertTrue(helper, "⭐ teleported, it is carried as it hung: " + off[1] + " off", off[1] < 0.02f);
        helper.succeed();
    }

    /**
     * A Component-space chain on an object walking two blocks a second where game tests run, three frames drawn in
     * each tick: the travel the blueprint measures once a tick, from the tick's place, pushes back at two blocks per
     * second squared as it does near the level's zero, though the frames' places and the ticks' cross blocks on
     * different frames.
     */
    @GameTest(template = "empty", batch = "es_object_walk_chain")
    @PrefixGameTestTemplate(false)
    public static void aChainOnAWalkingObjectFarOutFeelsItsTravel(GameTestHelper helper) {
        buildFloor(helper);
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.SKELETON, "s", ClothWindScriptGameTest.tail())
                .put(ESAssetKinds.CLIP, "a", constX("a", "root", 0f, 1f, true))
                .build();
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        float[] along = {1f};
        FrameTime.install(() -> along[0]);
        try {
            assertTrue(
                    helper,
                    "game tests run far out, or this tests nothing: " + pig.position(),
                    Math.max(Math.abs(pig.getX()), Math.abs(pig.getZ())) > 1_000_000);
            AnimationBlueprintComponent chain = giveBlueprint(pig, chain("Component", 1f), library);
            assertTrue(
                    helper,
                    "the blueprint built with its chain",
                    chain != null
                            && chain.instance() != null
                            && chain.instance().animDynamicsNodes().size() == 1);
            chain.setUpdateRateOptimization(false);
            var sim = chain.instance().animDynamicsNodes().getFirst().sim(chain.instance());
            double x = pig.getX();
            for (int tick = 0; tick < 40; tick++) {
                pig.xo = x;
                pig.yo = pig.getY();
                pig.zo = pig.getZ();
                x += 0.1;
                pig.setPos(x, pig.getY(), pig.getZ());
                pig.tickCount++;
                if (tick == 3) {
                    sim.resetPeaks();
                }
                for (int frame = 1; frame <= 3; frame++) {
                    along[0] = frame / 3f;
                    ClothWindScriptGameTest.frames(chain, 1);
                }
            }
            assertTrue(helper, "sampled once a tick: " + sim.motionSamples(), sim.motionSamples() >= 38);
            assertEq(helper, "the travel's push", 2f, sim.peakExternalAcceleration(), 0.02f);
        } finally {
            FrameTime.install(null);
            pig.discard();
        }
        helper.succeed();
    }

    /** A block-wide Physics Actor box on its object's origin. */
    private static ColliderComponent box() {
        ColliderComponent box = new ColliderComponent();
        box.shape().kind = EsShape.Kind.BOX;
        box.shape().halfExtents.set(0.5f, 0.5f, 0.5f);
        box.offset().set(0f, 0f, 0f);
        box.setProfile(CollisionProfiles.PHYSICS_ACTOR);
        return box;
    }

    /** Where a collider's shape is placed in the level, as its solid is put there. */
    private static Vector3d place(ColliderComponent collider) {
        Matrix4f frame = new Matrix4f();
        Vector3d origin = new Vector3d();
        collider.levelPlace(frame, origin);
        Vector3f at = frame.getTranslation(new Vector3f());
        return origin.add(at.x, at.y, at.z);
    }

    /** Where an object is in the level, measured from its tree's place as a body's drive measures it. */
    private static Vector3d place(ESObject object) {
        Vec3 origin = object.tree().levelOrigin(1f);
        Vector3f at = object.levelMatrix(new Matrix4f(), 1f, origin.x, origin.y, origin.z)
                .getTranslation(new Vector3f());
        return new Vector3d(origin.x + at.x, origin.y + at.y, origin.z + at.z);
    }

    /** Clip {@code a}, then an Anim Dynamics chain from {@code tail1} to {@code tail3} simulating in World space. */
    private static AnimationBlueprint worldChain() {
        return chain("World", 0f);
    }

    /** The same chain simulating in {@code space}, the travel's velocity felt at {@code velocityScale}. */
    private static AnimationBlueprint chain(String space, float velocityScale) {
        AnimGraph main = new AnimGraph(true);
        var model = main.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel player = addNode(model, SequencePlayerEditorNode.class);
        setOption(player, "clip", "a");
        NodeModel chain = addNode(model, AnimDynamicsEditorNode.class);
        setOption(chain, "rootBone", BoneName.of("tail1"));
        setOption(chain, "tipBone", BoneName.of("tail3"));
        setOption(chain, "simulationSpace", space);
        setOption(chain, "componentLinearVelScale", velocityScale);
        AnimPhysBodyDefinition body = new AnimPhysBodyDefinition();
        body.coneAngle = 180f;
        body.sphereCollisionRadius = 0.02f;
        setOption(chain, "bodies", AnimPhysBodyDefinition.write(body));
        wire(model, player, "pose", chain, "source");
        wire(model, chain, "pose", output, "result");
        return blueprint(main);
    }
}
