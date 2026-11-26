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
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.wind.WindSample;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInteractor;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSources;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The level's wind reaching what feels it, end to end (doc 72 §4.8): a wind source standing in the level blows an
 * Anim Dynamics chain of an animation blueprint on a body, through the blueprint's own frame, and a script reaches the
 * cloth through its renderer's interactor and a wind source through its property.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ClothWindScriptGameTest {

    private static final float DT = 1 / 60f;
    /** The chain's two links, blocks */
    private static final float LINK = 0.5f;
    /** The tip joint of {@link #tail()} */
    private static final int TIP = 3;

    private static final String SCRIPT_REF = "estest:cloth_script";
    private static final float DAMPING = 0.25f;
    private static final float LOCAL_DAMPING = 0.15f;
    private static final float SPEED = 6.5f;

    private ClothWindScriptGameTest() {}

    /**
     * Two bodies with one blueprint each — a clip, then an Anim Dynamics chain hanging straight down from its bound
     * bone — alike but for Enable Wind. In still air the two hang alike, straight down. A directional wind of 8 blocks a
     * second placed in the level, blowing level across them: the chain feeling the wind swings downwind, the one not
     * feeling it hangs where it did. The way the wind blows is read off the level, as the chain reads it, not assumed.
     *
     * <p>A batch of its own: the wind blows the whole level, and giving a body installs the server's library.
     */
    @GameTest(template = "empty", batch = "es_anim_dynamics_wind")
    @PrefixGameTestTemplate(false)
    public static void aLevelWindSourceBlowsAnAnimDynamicsChainThatFeelsIt(GameTestHelper helper) {
        buildFloor(helper);
        var level = helper.getLevel();
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.SKELETON, "s", tail())
                .put(ESAssetKinds.CLIP, "a", constX("a", "root", 0f, 1f, true))
                .build();
        Pig feelingPig = pig(helper, new BlockPos(1, 2, 1));
        Pig deafPig = pig(helper, new BlockPos(3, 2, 1));
        face(feelingPig, 0f);
        face(deafPig, 0f);
        PrefabInstance placed = null;
        try {
            AnimationBlueprintComponent feeling = giveBlueprint(feelingPig, chainBlueprint(true), library);
            AnimationBlueprintComponent deaf = giveBlueprint(deafPig, chainBlueprint(false), library);
            assertTrue(
                    helper,
                    "both bodies got their blueprint, built",
                    feeling != null && deaf != null && feeling.instance() != null && deaf.instance() != null);
            assertEq(
                    helper,
                    "with its chain",
                    1,
                    feeling.instance().animDynamicsNodes().size());
            assertEq(
                    helper,
                    "the other too",
                    1,
                    deaf.instance().animDynamicsNodes().size());
            assertTrue(
                    helper,
                    "both on trees in the level",
                    feeling.owner() != null
                            && feeling.owner().tree() != null
                            && deaf.owner() != null
                            && deaf.owner().tree() != null);
            feeling.setUpdateRateOptimization(false);
            deaf.setUpdateRateOptimization(false);

            int had = WindSources.count(level);
            frames(feeling, 60);
            frames(deaf, 60);
            Vector3f feelingStill = tip(feeling), deafStill = tip(deaf);
            assertTrue(helper, "both posed", feelingStill != null && deafStill != null);
            assertEq(helper, "in still air the two hang alike", 0f, feelingStill.distance(deafStill), 1e-3f);
            assertEq(
                    helper,
                    "straight down from the bound bone: " + feelingStill,
                    0f,
                    Math.abs(feelingStill.x) + Math.abs(feelingStill.z),
                    1e-3f);

            ESObject windTree = new ESObject("level wind");
            windTree.addComponent(new WindSourceComponent()).setSpeed(8);
            Vec3 at = feelingPig.position();
            // its forward, +Z, turned a quarter about the vertical: level, across chains hanging down
            placed = LocalPrefabs.spawn(level, windTree, at, new Quaternionf().rotationY((float) (Math.PI / 2)), null);
            assertEq(helper, "the source stands in the level", had + 1, WindSources.count(level));
            WindSample sample = new WindSample();
            WindSources.windAt(level, at.x, at.y + 1, at.z, sample);
            assertEq(helper, "blowing at its speed", 8f, sample.speed, 1e-4f);
            assertEq(helper, "level", 0f, sample.directionY, 1e-4f);
            Vector3f along = new Vector3f(sample.directionX, sample.directionY, sample.directionZ);

            frames(feeling, 120);
            frames(deaf, 120);
            Vector3f feelingNow = tip(feeling), deafNow = tip(deaf);
            assertTrue(helper, "both posed still", feelingNow != null && deafNow != null);
            Vector3f feelingMoved = levelAxes(feeling, feelingNow.sub(feelingStill));
            Vector3f deafMoved = levelAxes(deaf, deafNow.sub(deafStill));
            float downwind = feelingMoved.dot(along);
            assertTrue(
                    helper,
                    "⭐ the chain with Enable Wind on swings downwind: its tip " + downwind + " along " + along,
                    downwind > 0.05f);
            assertEq(
                    helper,
                    "⭐ the one with it off, in the same wind, hangs where it did: moved " + deafMoved,
                    0f,
                    deafMoved.length(),
                    1e-3f);
        } finally {
            LocalPrefabs.destroy(placed);
            feelingPig.discard();
            deafPig.discard();
        }
        helper.succeed();
    }

    /**
     * A script on a cape's object, at Begin Play: Get Clothing Simulation Interactor (its renderer, the target left
     * unwired) wired into Set Damping, then Set Speed on the wind source beside them. The cloth runs with the damping
     * set — not its own — and the wind source holds the speed, at which it blows the cloth.
     *
     * <p>A batch of its own: the wind source on the body blows the whole level, and giving a body installs the server's
     * library.
     */
    @GameTest(template = "empty", batch = "es_cloth_script")
    @PrefixGameTestTemplate(false)
    public static void aScriptSetsTheClothsDampingThroughItsInteractorAndAWindsSpeed(GameTestHelper helper) {
        try (ClothGameTest.LogWatch log = new ClothGameTest.LogWatch()) {
            var level = helper.getLevel();
            ClothGameTest.Fixture fixture = new ClothGameTest.Fixture(false);
            ClothAsset own = fixture.library.get(ESAssetKinds.CLOTH, fixture.cloth);
            assertTrue(
                    helper,
                    "the cloth's own damping is not what the script sets",
                    own != null && own.config.damping != DAMPING && own.config.localDamping != LOCAL_DAMPING);
            assertTrue(helper, "nor is a wind source's speed", new WindSourceComponent().speed() != SPEED);
            CompoundTag script = ScriptMembersGameTest.script(chain -> {
                NodeModel interactor =
                        chain.pure(SkinnedMeshRendererComponent.class, "getClothingSimulationInteractor");
                NodeModel damping = chain.then(
                        GraphAuthoring.addFunction(chain.model, ClothInteractor.class, "setDamping", chain.next()));
                GraphAuthoring.wire(chain.model, interactor, MemberNodes.RESULT, damping, ScriptTargets.PORT);
                GraphAuthoring.setInputConstant(damping, "damping", DAMPING);
                GraphAuthoring.setInputConstant(damping, "localDamping", LOCAL_DAMPING);
                NodeModel speed = chain.then(
                        GraphAuthoring.addSetter(chain.model, WindSourceComponent.class, "speed", chain.next()));
                GraphAuthoring.setInputConstant(speed, MemberNodes.VALUE, SPEED);
            });
            buildFloor(helper);
            Pig pig = pig(helper, new BlockPos(1, 2, 1));
            int had = WindSources.count(level);
            try {
                ClothGameTest.Body body = scriptedBody(pig, fixture, script);
                assertTrue(helper, "the pig got its body", body != null);
                ESObject cape = body.renderer().owner();
                assertTrue(helper, "the renderer is on its object", cape != null);
                for (int i = 0; i < 3; i++) {
                    frameThenTick(pig);
                }
                ScriptComponent scripted = cape.getComponent(ScriptComponent.class);
                assertTrue(
                        helper,
                        "the script ran",
                        scripted != null
                                && scripted.runner() != null
                                && !scripted.runner().hasFailed());
                body.started().frames(3);
                ClothInstance cloth = body.cloth();
                assertTrue(helper, "the cloth runs", cloth != null && cloth.hasResult() && cloth.simulation() != null);
                assertEq(
                        helper,
                        "⭐ Set Damping, called on the interactor the script got, reached the cloth",
                        DAMPING,
                        cloth.simulation().config().damping,
                        0f);
                assertEq(
                        helper,
                        "and its local damping",
                        LOCAL_DAMPING,
                        cloth.simulation().config().localDamping,
                        0f);
                WindSourceComponent wind = cape.getComponent(WindSourceComponent.class);
                assertTrue(helper, "the wind source is there, in the level", wind != null && wind.isRegistered());
                assertEq(helper, "⭐ Set Speed reached the wind source", SPEED, wind.speed(), 0f);
                assertEq(helper, "the only one in the level", had + 1, WindSources.count(level));
                assertEq(
                        helper,
                        "⭐ and it blows the cloth at that speed: "
                                + cloth.simulation().wind(),
                        SPEED,
                        cloth.simulation().wind().length(),
                        1e-3f);
                log.assertNoErrors(helper);
            } finally {
                // its wind out of the level whatever failed, or it blows the tests after this one
                pig.discard();
                ESLevelRuntime.prune(level);
            }
            assertEq(helper, "its body gone, so is its wind", had, WindSources.count(level));
        }
        helper.succeed();
    }

    // ---- the chain ----

    /** {@code root}, then {@code tail1} a block and a half up and two links of {@link #LINK} hanging straight down. */
    private static Skeleton tail() {
        Joint[] joints = {
            new Joint("root", -1), new Joint("tail1", 0), new Joint("tail2", 1), new Joint("tail3", 2),
        };
        LocalPose bind = new LocalPose(4);
        bind.identity();
        bind.setTranslation(1, 0f, 1.5f, 0f);
        bind.setTranslation(2, 0f, -LINK, 0f);
        bind.setTranslation(3, 0f, -LINK, 0f);
        return new Skeleton(joints, bind);
    }

    /** Clip {@code a}, then an Anim Dynamics chain from {@code tail1} to {@code tail3}, its bodies free to swing. */
    private static AnimationBlueprint chainBlueprint(boolean feelsWind) {
        AnimGraph main = new AnimGraph(true);
        var model = main.graphModel;
        NodeModel output = findCustom(model, OutputPoseEditorNode.class);
        NodeModel player = addNode(model, SequencePlayerEditorNode.class);
        setOption(player, "clip", "a");
        NodeModel chain = addNode(model, AnimDynamicsEditorNode.class);
        setOption(chain, "rootBone", BoneName.of("tail1"));
        setOption(chain, "tipBone", BoneName.of("tail3"));
        setOption(chain, "enableWind", feelsWind);
        AnimPhysBodyDefinition body = new AnimPhysBodyDefinition();
        body.coneAngle = 180f;
        body.sphereCollisionRadius = 0.02f;
        // one row, lent to every bone of the chain
        setOption(chain, "bodies", AnimPhysBodyDefinition.write(body));
        wire(model, player, "pose", chain, "source");
        wire(model, chain, "pose", output, "result");
        return blueprint(main);
    }

    /** Frames as the client's frame pass runs them: the render thread's half, the worker's, the frame's end. */
    private static void frames(AnimationBlueprintComponent component, int count) {
        for (int i = 0; i < count; i++) {
            component.updateFrame(DT);
            component.evaluateFrame();
            component.afterFrame(DT);
        }
    }

    /** Where the chain's tip is in the blueprint's model space, or null with no pose. */
    @Nullable
    private static Vector3f tip(AnimationBlueprintComponent component) {
        ModelPose pose = component.modelPose();
        return pose == null || pose.size() <= TIP ? null : pose.matrix(TIP).getTranslation(new Vector3f());
    }

    /** A displacement in the blueprint's model space, along the level's axes. */
    private static Vector3f levelAxes(AnimationBlueprintComponent component, Vector3f moved) {
        PrefabInstance tree = component.owner().tree();
        return tree.hostToWorld(new Matrix4f(), 1f).transformDirection(moved);
    }

    private static void face(Pig pig, float yaw) {
        pig.setYRot(yaw);
        pig.setYBodyRot(yaw);
        pig.setYHeadRot(yaw);
        pig.yBodyRotO = yaw;
        pig.yRotO = yaw;
        pig.yHeadRotO = yaw;
    }

    // ---- the scripted cape ----

    /**
     * {@link ClothGameTest}'s body — the sheet pinned off its {@code Body} bone, posed by an animation component — with
     * a wind source (directional, as it comes) and a script on the cape's object, its library the fixture's and the
     * script.
     */
    @Nullable
    private static ClothGameTest.Body scriptedBody(Pig pig, ClothGameTest.Fixture fixture, CompoundTag script) {
        face(pig, 0f);
        Skeleton rig = fixture.library.get(ESAssetKinds.SKELETON, fixture.skeleton);
        if (rig == null) {
            return null;
        }
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.SCRIPT, SCRIPT_REF, script)
                .source(ESGameTestHelpers.asSource(fixture.library))
                .build();
        PrefabInstance tree =
                MoverPrefabs.giveBody(pig, ESMountFlags.CONTROL_ONLY, library, () -> clothTree(fixture, rig));
        if (tree == null) {
            return null;
        }
        AnimationComponent source = tree.root().getComponent(AnimationComponent.class);
        SkinnedMeshRendererComponent renderer = tree.root().getComponentInChildren(SkinnedMeshRendererComponent.class);
        return source == null || renderer == null ? null : new ClothGameTest.Body(pig, source, renderer);
    }

    private static ESObject clothTree(ClothGameTest.Fixture fixture, Skeleton rig) {
        ESObject root = new ESObject("scripted_cloth_body");
        ESObject[] bones = new ESObject[rig.jointCount()];
        LocalPose bind = new LocalPose(rig.jointCount());
        rig.copyBindPoseTo(bind);
        for (int i = 0; i < bones.length; i++) {
            bones[i] = new ESObject(rig.joint(i).name());
            bones[i].transform().localPosition(bind.getTranslation(i, new Vector3f()));
            int parent = rig.joint(i).parent();
            (parent < 0 ? root : bones[parent]).addChild(bones[i]);
        }
        ESObject cape = new ESObject("cape");
        root.addChild(cape);
        SkinnedMeshRendererComponent renderer = cape.addComponent(new SkinnedMeshRendererComponent());
        renderer.setMeshName(fixture.mesh);
        renderer.setRootBone(bones[0]);
        renderer.setBones(bones);
        renderer.setCloth(fixture.cloth);
        cape.addComponent(new WindSourceComponent());
        ScriptComponent scripted = new ScriptComponent();
        scripted.setScriptRef(SCRIPT_REF);
        cape.addComponent(scripted);
        AnimationComponent source = new AnimationComponent();
        source.setSkeletonRef(fixture.skeleton);
        source.setRootBone(bones[0]);
        source.setBones(bones);
        root.addComponent(source);
        return root;
    }
}
