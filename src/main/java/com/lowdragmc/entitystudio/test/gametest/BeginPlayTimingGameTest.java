package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.addEvent;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.addNode;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFilter;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFrom;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setInputConstant;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ComponentEvents;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.EndPlayReason;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.VariableNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2f;

/**
 * When {@code Begin Play} runs (doc 90 §7.10, §7.11): before anything of a tree ticks, where a component starts running
 * in a tree already in play, and in a script's next tick when its graph is replaced — so nothing the entity's
 * components raise as they tick reaches a script before its own {@code Begin Play}, and every component's (the mover's,
 * a rigid body's, an ability system's, set up there) comes before any script's. What other components raise in their
 * own {@code Begin Play} (a state tree starting), and a Java timer set in {@code onEnable}, can come before it.
 *
 * <p>The scripts count with one shared counter, {@code n}, and write down the count each entry ran at, so a test reads
 * the order the entries ran in rather than only that they ran.
 */
@GameTestHolder(EntityStudio.MODID)
public final class BeginPlayTimingGameTest {

    /** Its own batch: every test here serves one library, as the server's is one for all tests running together. */
    private static final String BATCH = "es_begin_play_timing";

    private static final ResourceLocation LANDING = ResourceLocation.fromNamespaceAndPath("estest", "begin_landing");
    private static final ResourceLocation REPLAY = ResourceLocation.fromNamespaceAndPath("estest", "begin_replay");
    private static final ResourceLocation GRAFTER = ResourceLocation.fromNamespaceAndPath("estest", "begin_grafter");
    private static final ResourceLocation TARGET = ResourceLocation.fromNamespaceAndPath("estest", "begin_target");
    private static final ResourceLocation SWAP = ResourceLocation.fromNamespaceAndPath("estest", "begin_swap");
    private static final ResourceLocation POKED = ResourceLocation.fromNamespaceAndPath("estest", "begin_poked");
    private static final ResourceLocation PEEK = ResourceLocation.fromNamespaceAndPath("estest", "begin_peek");
    private static final ResourceLocation READER = ResourceLocation.fromNamespaceAndPath("estest", "begin_reader");
    private static final ResourceLocation MOVER = ResourceLocation.fromNamespaceAndPath("estest", "begin_mover");
    private static final ResourceLocation MOVER_READ =
            ResourceLocation.fromNamespaceAndPath("estest", "begin_mover_read");
    private static final ResourceLocation RIGID = ResourceLocation.fromNamespaceAndPath("estest", "begin_rigid");
    private static final ResourceLocation GRANT_READ =
            ResourceLocation.fromNamespaceAndPath("estest", "begin_grant_read");
    private static final ResourceLocation VITALS = ResourceLocation.fromNamespaceAndPath("estest", "begin_vitals");

    private static final String LANDING_SCRIPT = "estest:begin_landing_script";
    private static final String REPLAY_SCRIPT = "estest:begin_replay_script";
    private static final String COUNT_SCRIPT = "estest:begin_count_script";
    private static final String SWAP_A = "estest:begin_swap_a";
    private static final String SWAP_B = "estest:begin_swap_b";
    private static final String SAVED_SCRIPT = "estest:begin_saved_script";
    private static final String PEEKER_SCRIPT = "estest:begin_peeker_script";
    private static final String EXPOSED_SCRIPT = "estest:begin_exposed_script";

    /** Four hundred of four hundred: what a body loaded at three is not at. */
    private static final String VITALS_SET = "estest:begin_vitals_set";
    /** Given by a grant on one mount to the ability system on another. */
    private static final String GRANTED_SET = "estest:begin_granted_set";

    private static final String GRANTED_POINTS = "estest:begin_points";

    private static final String MOUNT = "body";

    /** What the library hands out for {@link #SAVED_SCRIPT}: a test saves over it by setting a new tag. */
    private static final AtomicReference<CompoundTag> SAVED = new AtomicReference<>();

    private static final Map<String, CompoundTag> SCRIPTS = new HashMap<>();

    private BeginPlayTimingGameTest() {}

    // ---- a tree on an entity ----

    /**
     * A body spawned a little above the floor lands in its first tick: the mover reports the landing to the script on
     * it. The script's {@code Begin Play} ran first, so the landing handler reads what {@code Begin Play} set.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodysFirstLandingReachesAScriptThatHasBegun(GameTestHelper helper) {
        serve();
        buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, LANDING, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        ScriptComponent script = ESEntityRuntime.find(entity, ScriptComponent.class);
        assertTrue(helper, "the tree built its script", script != null && script.runner() != null);
        EsScriptRunner runner = script.runner();

        assertTrue(
                helper,
                "the first tick was a landing the script heard (else the rest proves nothing)",
                number(runner, "landed") > 0f);
        assertEq(helper, "Begin Play ran first", 1f, number(runner, "began"), 1e-4f);
        assertEq(helper, "the landing second", 2f, number(runner, "landed"), 1e-4f);
        assertEq(
                helper,
                "and the landing handler read what Begin Play set",
                1f,
                number(runner, "beganWhenLanded"),
                1e-4f);
        helper.succeed();
    }

    /**
     * What was already so when a script started listening (a component running) is still told after its
     * {@code Begin Play}, once: in a new tree's first tick, and at once when the script is switched back on.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatWasAlreadySoIsToldAfterBeginPlayOnce(GameTestHelper helper) {
        serve();
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        IESEntity.of(pig).addESMount(new ESMount(MOUNT, REPLAY, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        ScriptComponent script = ESEntityRuntime.find(pig, ScriptComponent.class);
        assertTrue(helper, "the tree built its script", script != null && script.runner() != null);
        EsScriptRunner runner = script.runner();
        Starter starter = ESEntityRuntime.find(pig, Starter.class);
        assertEq(
                helper,
                "the component began before the script, and the remote call its Begin Play made had a slot",
                "begin began=0 sent=true",
                starter.log.get(1));
        assertEq(helper, "a new tree: Begin Play first", 1f, number(runner, "began"), 1e-4f);
        assertEq(helper, "then the component already running", 2f, number(runner, "activated"), 1e-4f);
        assertEq(helper, "told once", 1f, number(runner, "activations"), 1e-4f);

        script.setEnabled(false);
        script.setEnabled(true);
        assertEq(helper, "switched back on: the same graph", runner, script.runner());
        assertEq(helper, "Begin Play ran again at once, no tick between", 3f, number(runner, "began"), 1e-4f);
        assertEq(helper, "and what was so was told after it", 4f, number(runner, "activated"), 1e-4f);
        assertEq(helper, "once more, not twice", 2f, number(runner, "activations"), 1e-4f);

        ESGameTestHelpers.tick(pig);
        assertEq(helper, "the next tick begins nothing again", 3f, number(runner, "began"), 1e-4f);
        helper.succeed();
    }

    /**
     * A branch moved into a tree in play, from another tree's tick: its components begin once the whole branch runs
     * (a component on a child object has started too), the components' before the script's, there and then rather than
     * on a later tick — and a remote call made from a component's {@code Begin Play} has its slot.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBranchMovedInMidTickBeginsWholeAndAtOnce(GameTestHelper helper) {
        serve();
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        IESEntity.of(pig).addESMount(new ESMount("grafter", GRAFTER, ESMountFlags.NONE));
        IESEntity.of(pig).addESMount(new ESMount("target", TARGET, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        Grafter grafter = ESEntityRuntime.find(pig, Grafter.class);
        PrefabInstance target = ESEntityRuntime.instance(pig, "target");
        assertTrue(helper, "both trees built", grafter != null && target != null);

        ESObject branch = countingBranch();
        Starter starter = branch.findByName("arm").getComponent(Starter.class);
        ScriptComponent script = branch.getComponent(ScriptComponent.class);
        grafter.into = target.root();
        grafter.branch = branch;
        ESGameTestHelpers.tick(pig);

        assertEq(
                helper,
                "the child's component started before anything began, then began before the script",
                "[enable began=0, begin began=0 sent=true]",
                starter.log.toString());
        assertEq(helper, "the script had begun by the time the move returned", "1", grafter.afterGraft);

        ESGameTestHelpers.tick(pig);
        assertEq(helper, "and its first tick begins it no second time", 1f, number(script.runner(), "began"), 1e-4f);
        assertEq(helper, "the component ticks after it began", "tick began=1", starter.log.get(2));
        helper.succeed();
    }

    // ---- a tree standing by itself ----

    /**
     * Placed in the level: begins the moment it is placed, the component on the child before the script on the root;
     * switched off and on again, at once.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPlacedTreeBeginsWhenPlacedAndWhenSwitchedBackOn(GameTestHelper helper) {
        serve();
        buildFloor(helper);
        PrefabInstance placed = LocalPrefabs.spawn(
                helper.getLevel(),
                countingBranch(),
                helper.absoluteVec(new Vec3(1.5, 2, 1.5)),
                new Quaternionf(),
                null);
        try {
            Starter starter = placed.root().findByName("arm").getComponent(Starter.class);
            ScriptComponent script = placed.root().getComponent(ScriptComponent.class);
            assertEq(
                    helper,
                    "placed: the component began before the script",
                    "[enable began=0, begin began=0]",
                    starter.log.toString());
            assertEq(helper, "and the script began", 1f, number(script.runner(), "began"), 1e-4f);

            placed.root().setEnabled(false);
            placed.root().setEnabled(true);
            assertEq(
                    helper,
                    "switched off and on: started, then began, before the script began again",
                    "[enable began=0, begin began=0, enable began=1, begin began=1]",
                    starter.log.toString());
            assertEq(helper, "which it did at once", 2f, number(script.runner(), "began"), 1e-4f);

            script.setEnabled(false);
            script.setEnabled(true);
            assertEq(
                    helper,
                    "the script alone switched back on begins at once",
                    3f,
                    number(script.runner(), "began"),
                    1e-4f);
        } finally {
            LocalPrefabs.destroy(placed);
        }
        helper.succeed();
    }

    /** A tree in the level that nothing put into play, ticked by hand, begins at the start of its first tick. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTreeTickedByHandBeginsBeforeItsFirstTick(GameTestHelper helper) {
        serve();
        PrefabInstance tree = PrefabInstance.placedIn(
                        helper.getLevel(), helper.absoluteVec(new Vec3(1.5, 2, 1.5)), new Quaternionf())
                .adopt(countingBranch());
        try {
            Starter starter = tree.root().findByName("arm").getComponent(Starter.class);
            ScriptComponent script = tree.root().getComponent(ScriptComponent.class);
            assertEq(helper, "made: running, not begun", "[enable began=0]", starter.log.toString());

            tree.updateTick();
            assertEq(
                    helper,
                    "its first tick: began, the script too, then ticked",
                    "[enable began=0, begin began=0, tick began=1]",
                    starter.log.toString());
            assertEq(helper, "the script began once", 1f, number(script.runner(), "began"), 1e-4f);
        } finally {
            tree.destroy();
        }
        helper.succeed();
    }

    // ---- a script given another graph ----

    /**
     * Given another script while it runs: the old graph's {@code End Play} where that is noticed, the new one's
     * {@code Begin Play} in the component's next tick, before its {@code Tick}. Given one while switched off: begun
     * once as it is switched back on.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptGivenAnotherGraphBeginsItInItsNextTick(GameTestHelper helper) {
        serve();
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        IESEntity.of(pig).addESMount(new ESMount(MOUNT, SWAP, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        ScriptComponent script = ESEntityRuntime.find(pig, ScriptComponent.class);
        assertTrue(helper, "the tree built its script", script != null && script.runner() != null);
        EsScriptRunner first = script.runner();
        assertEq(helper, "the first graph began", 1f, number(first, "began"), 1e-4f);

        script.setScriptRef(SWAP_B);
        EsScriptRunner second = script.runner();
        assertTrue(helper, "another graph", second != null && second != first);
        assertEq(helper, "the first ended as replaced", EndPlayReason.REPLACED, first.variable("stopReason"));
        assertTrue(helper, "the second has not begun where it was noticed", Float.isNaN(number(second, "began")));
        assertTrue(helper, "the component has, its graph not", script.hasBegunPlay() && !script.hasGraphBegunPlay());
        assertTrue(helper, "a custom event called meanwhile", script.callCustomScriptEvent("poke"));
        assertTrue(helper, "is held, not run before its Begin Play", Float.isNaN(number(second, "beganWhenPoked")));
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "it began in the component's next tick", 1f, number(second, "began"), 1e-4f);
        assertEq(helper, "the held call ran after it", 1f, number(second, "beganWhenPoked"), 1e-4f);
        assertEq(helper, "before its Tick", 1f, number(second, "beganWhenTicked"), 1e-4f);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "and not again", 1f, number(second, "began"), 1e-4f);

        script.setEnabled(false);
        script.setScriptRef(SWAP_A);
        script.setEnabled(true);
        EsScriptRunner third = script.runner();
        assertTrue(helper, "given the first script back while off", third != null && third != second);
        assertEq(helper, "it began once as it was switched back on", 1f, number(third, "began"), 1e-4f);
        helper.succeed();
    }

    /**
     * A custom event called on a body built to stand by for its first tick (doc 97) does not run, then or later, as on
     * one switched off; from its first tick on it does.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptOnABodyStandingByIsNotCalled(GameTestHelper helper) {
        serve();
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        IESEntity.of(pig).addESMount(new ESMount(MOUNT, POKED, ESMountFlags.NONE));
        ESLevelRuntime.standByNow(pig);
        ScriptComponent script = ESEntityRuntime.find(pig, ScriptComponent.class);
        assertTrue(helper, "there, standing by", script != null && script.isStandingBy());
        script.callCustomScriptEvent("poke");
        ESLevelRuntime.tick(pig);
        assertEq(helper, "it began with its first tick", 1f, number(script.runner(), "began"), 1e-4f);
        assertTrue(helper, "⭐ the call before it never ran", Float.isNaN(number(script.runner(), "beganWhenPoked")));
        script.callCustomScriptEvent("poke");
        assertEq(helper, "one after it does", 1f, number(script.runner(), "beganWhenPoked"), 1e-4f);
        helper.succeed();
    }

    /** Saved over while it runs: the saved graph begins in the component's next tick. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptSavedOverBeginsTheSavedGraphInItsNextTick(GameTestHelper helper) {
        SAVED.set(endingCounter());
        serve();
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        IESEntity.of(pig).addESMount(new ESMount(MOUNT, SWAP, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        ScriptComponent script = ESEntityRuntime.find(pig, ScriptComponent.class);
        assertTrue(helper, "the tree built its script", script != null);
        script.setScriptRef(SAVED_SCRIPT);
        ESGameTestHelpers.tick(pig); // given it, then a tick: begun by now however the swap is noticed
        EsScriptRunner first = script.runner();
        assertEq(helper, "the script began", 1f, number(first, "began"), 1e-4f);

        SAVED.set(endingCounter()); // a new tag: what the library hands out when the author saves
        EsScriptRunner saved = script.runner();
        assertTrue(helper, "the save was noticed", saved != null && saved != first);
        assertEq(
                helper, "the graph saved over ended as replaced", EndPlayReason.REPLACED, first.variable("stopReason"));
        assertTrue(helper, "the saved one has not begun where it was noticed", Float.isNaN(number(saved, "began")));
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "it began in the component's next tick", 1f, number(saved, "began"), 1e-4f);
        helper.succeed();
    }

    /**
     * Noticed by another script reading one of its variables ({@code Get Script Variable}): the reader sees a graph not
     * begun, and the graph begins in its own component's tick, before its {@code Tick}, rather than inside the reader.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aGraphNoticedByAnotherScriptBeginsInItsOwnTick(GameTestHelper helper) {
        serve();
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        IESEntity.of(pig).addESMount(new ESMount(MOUNT, PEEK, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        PrefabInstance tree = ESEntityRuntime.instance(pig, MOUNT);
        assertTrue(helper, "the tree built", tree != null);
        ScriptComponent reader = tree.root().getComponent(ScriptComponent.class);
        ScriptComponent watched = tree.root().findByName("watched").getComponent(ScriptComponent.class);
        assertTrue(
                helper,
                "nothing exposed to read yet",
                Float.isNaN(number(reader.runner(), "peek")) && watched.hasGraphBegunPlay());

        watched.setScriptRef(EXPOSED_SCRIPT);
        ESGameTestHelpers.tick(pig);
        EsScriptRunner fresh = watched.runner();
        assertEq(helper, "the reader noticed it and saw it not begun", 0f, number(reader.runner(), "peek"), 1e-4f);
        assertEq(helper, "it began in its own tick", 1f, number(fresh, "began"), 1e-4f);
        assertEq(helper, "before its Tick", 1f, number(fresh, "beganWhenTicked"), 1e-4f);
        helper.succeed();
    }

    // ---- what the components set up for a script's Begin Play ----

    /**
     * A script's Begin Play — here a component that begins last, as one does — reads the mover set up: its body found,
     * facing as the body does, in its starting mode. On the same prefab, and on another mount of the entity declared
     * after its own.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptsBeginPlayReadsItsMoverSetUp(GameTestHelper helper) {
        serve();
        buildFloor(helper);
        Pig same = facing(pig(helper, new BlockPos(1, 2, 1)), 90f);
        IESEntity.of(same).addESMount(new ESMount(MOUNT, MOVER_READ, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(same);
        assertMoverRead(helper, "the same prefab", ESEntityRuntime.find(same, Reader.class), 90f);

        Pig other = facing(pig(helper, new BlockPos(3, 2, 3)), -45f);
        IESEntity.of(other).addESMount(new ESMount("reader", READER, ESMountFlags.NONE));
        IESEntity.of(other).addESMount(new ESMount(MOUNT, MOVER, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(other);
        assertMoverRead(helper, "a mount declared after", ESEntityRuntime.find(other, Reader.class), -45f);
        helper.succeed();
    }

    private static Pig facing(Pig pig, float yaw) {
        pig.setYRot(yaw);
        pig.setYBodyRot(yaw);
        pig.setYHeadRot(yaw);
        return pig;
    }

    private static void assertMoverRead(GameTestHelper helper, String where, @Nullable Reader reader, float yaw) {
        assertTrue(helper, where + ": the reader began", reader != null && reader.read.containsKey("mode"));
        Object mode = reader.read.get("mode");
        assertTrue(
                helper,
                where + ": in its starting mode, got '" + mode + "'",
                MovementModes.WALKING.equals(mode) || MovementModes.FALLING.equals(mode));
        assertEq(helper, where + ": facing as the body does", yaw, (Float) reader.read.get("yaw"), 1e-3f);
        assertEq(helper, where + ": its body found", Boolean.TRUE, reader.read.get("hasBody"));
    }

    /** A script's Begin Play finds its rigid body made, weighed and ready to push. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptsBeginPlayFindsItsRigidBodyMade(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable() || LevelPhysicsScene.of(helper.getLevel()) == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return;
        }
        serve();
        buildFloor(helper);
        StudioEntity crate = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 3, 2));
        IESEntity.of(crate).addESMount(new ESMount(MOUNT, RIGID, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(crate);
        Reader reader = ESEntityRuntime.find(crate, Reader.class);
        assertTrue(helper, "the reader began", reader != null && reader.read.containsKey("physicsBody"));
        assertEq(helper, "its body made", Boolean.TRUE, reader.read.get("physicsBody"));
        assertTrue(helper, "and weighed: " + reader.read.get("mass"), (Float) reader.read.get("mass") > 0f);
        helper.succeed();
    }

    /**
     * A script's Begin Play reads the body's own health, not its sets' (a body loaded at three of ten), and what a grant
     * on its own mount gave the ability system on a mount built after it; switched back on, the health the body has
     * now, though the ability system has not ticked since.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptsBeginPlayReadsTheBodysHealthAndWhatWasGranted(GameTestHelper helper) {
        serve();
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        pig.setData(ESAttachments.VITALS_STARTED, true);
        pig.setHealth(3f);
        IESEntity.of(pig).addESMount(new ESMount("reader", GRANT_READ, ESMountFlags.NONE));
        IESEntity.of(pig).addESMount(new ESMount(MOUNT, VITALS, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(pig);
        Reader reader = ESEntityRuntime.find(pig, Reader.class);
        assertTrue(helper, "the reader began", reader != null && reader.read.containsKey("health"));
        assertEq(helper, "the body's own health", 3f, (Float) reader.read.get("health"), 1e-3f);
        assertEq(helper, "and the grant given", Boolean.TRUE, reader.read.get("granted"));

        // switched off, the ability system lets go of the body; hurt meanwhile, and both switched back on
        AbilitySystemComponent system = ESEntityRuntime.find(pig, AbilitySystemComponent.class);
        system.setEnabled(false);
        reader.setEnabled(false);
        pig.setHealth(2f);
        system.setEnabled(true);
        reader.setEnabled(true);
        assertEq(helper, "switched back on, the body as it is now", 2f, (Float) reader.read.get("health"), 1e-3f);
        helper.succeed();
    }

    // ---- what a component's Begin Play is told by ----

    /** A component a spawn adds before the prefab begins has a slot for the remote call its Begin Play makes. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aComponentAddedBeforeASpawnBeginsHasItsSlot(GameTestHelper helper) {
        serve();
        buildFloor(helper);
        Starter[] added = new Starter[1];
        StudioEntity body = StudioEntities.spawn(
                helper.getLevel(),
                TARGET,
                helper.absoluteVec(new Vec3(1.5, 2, 1.5)),
                new Quaternionf(),
                StudioEntities.Options.DEFAULT,
                tree -> tree.root().addComponent(added[0] = new Starter()));
        assertTrue(helper, "spawned", body != null && added[0] != null);
        assertEq(
                helper,
                "it began with the prefab, and its remote call was sent",
                "[enable began=none, begin began=none sent=true]",
                added[0].log.toString());
        helper.succeed();
    }

    /**
     * A branch running in a tree not in play, moved into one in play, begins there as it arrives; moved on into a tree
     * not in play again, it has begun already, and that tree beginning begins it no second time.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBranchMovedIntoATreeInPlayBeginsThere(GameTestHelper helper) {
        serve();
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        IESEntity.of(pig).addESMount(new ESMount("target", TARGET, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        PrefabInstance target = ESEntityRuntime.instance(pig, "target");
        ESObject holder = new ESObject("holder");
        ESObject branch = countingBranch();
        holder.addChild(branch);
        PrefabInstance waiting = PrefabInstance.placedIn(
                        helper.getLevel(), helper.absoluteVec(new Vec3(3.5, 2, 3.5)), new Quaternionf())
                .adopt(holder);
        ESObject parked = new ESObject("parked");
        PrefabInstance later = PrefabInstance.placedIn(
                        helper.getLevel(), helper.absoluteVec(new Vec3(3.5, 2, 1.5)), new Quaternionf())
                .adopt(parked);
        try {
            Starter starter = branch.findByName("arm").getComponent(Starter.class);
            ScriptComponent script = branch.getComponent(ScriptComponent.class);
            assertEq(helper, "running where nothing is in play", "[enable began=0]", starter.log.toString());

            target.root().addChild(branch);
            assertEq(
                    helper,
                    "moved in, still running: began there, the script after it",
                    "[enable began=0, begin began=0 sent=true]",
                    starter.log.toString());
            assertEq(helper, "and the script began", 1f, number(script.runner(), "began"), 1e-4f);

            parked.addChild(branch);
            later.updateTick();
            assertEq(
                    helper,
                    "moved on and that tree begun: not begun again",
                    1f,
                    number(script.runner(), "began"),
                    1e-4f);
            assertEq(
                    helper,
                    "nor the component",
                    "[enable began=0, begin began=0 sent=true, tick began=1]",
                    starter.log.toString());
        } finally {
            waiting.destroy();
            later.destroy();
        }
        helper.succeed();
    }

    // ---- the fixture ----

    /** Every prefab and script these tests use, in one library. */
    private static void serve() {
        ESComponents.register(Starter.TYPE, Starter::new);
        ESComponents.register(Grafter.TYPE, Grafter::new);
        ESComponents.register(Reader.TYPE, Reader::new);
        AttributeSets.register(AttributeSetDef.of(
                VITALS_SET,
                AttributeDef.of(AttributeSets.MAX_HEALTH, 400f, 1f, Float.POSITIVE_INFINITY),
                AttributeDef.atLeast(AttributeSets.HEALTH, 400f, 0f).withMaxAttribute(AttributeSets.MAX_HEALTH)));
        AttributeSets.register(AttributeSetDef.of(GRANTED_SET, AttributeDef.of(GRANTED_POINTS, 7f, 0f, 100f)));
        if (SCRIPTS.isEmpty()) {
            SCRIPTS.put(LANDING_SCRIPT, landingScript());
            SCRIPTS.put(REPLAY_SCRIPT, replayScript());
            SCRIPTS.put(COUNT_SCRIPT, beginCounter());
            SCRIPTS.put(SWAP_A, endingCounter());
            SCRIPTS.put(SWAP_B, tickingCounter(false));
            SCRIPTS.put(PEEKER_SCRIPT, peeker());
            SCRIPTS.put(EXPOSED_SCRIPT, tickingCounter(true));
        }
        if (SAVED.get() == null) {
            SAVED.set(endingCounter());
        }
        ESAssets.installServer(ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.PREFAB, BeginPlayTimingGameTest::prefab))
                .source(AssetSource.of(
                        ESAssetKinds.SCRIPT, ref -> SAVED_SCRIPT.equals(ref) ? SAVED.get() : SCRIPTS.get(ref)))
                .build());
    }

    @Nullable
    private static ESObject prefab(String ref) {
        if (LANDING.toString().equals(ref)) {
            ESObject root = new ESObject("landing");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(script(LANDING_SCRIPT));
            return root;
        }
        if (REPLAY.toString().equals(ref)) {
            ESObject root = new ESObject("replay");
            // before the script: running already as the script starts listening
            root.addComponent(new Starter());
            root.addComponent(script(REPLAY_SCRIPT));
            return root;
        }
        if (GRAFTER.toString().equals(ref)) {
            ESObject root = new ESObject("grafter");
            root.addComponent(new Grafter());
            return root;
        }
        if (TARGET.toString().equals(ref)) {
            return new ESObject("target");
        }
        if (SWAP.toString().equals(ref)) {
            ESObject root = new ESObject("swap");
            root.addComponent(script(SWAP_A));
            return root;
        }
        if (POKED.toString().equals(ref)) {
            ESObject root = new ESObject("poked");
            root.addComponent(script(SWAP_B));
            return root;
        }
        if (PEEK.toString().equals(ref)) {
            // the reader on the root ticks before the script it reads, on the child
            ESObject root = new ESObject("peek");
            root.addComponent(script(PEEKER_SCRIPT));
            ESObject watched = new ESObject("watched");
            watched.addComponent(script(SWAP_A));
            root.addChild(watched);
            return root;
        }
        if (READER.toString().equals(ref)) {
            ESObject root = new ESObject("reader");
            root.addComponent(new Reader());
            return root;
        }
        if (MOVER.toString().equals(ref)) {
            ESObject root = new ESObject("mover");
            root.addComponent(new CharacterMovementComponent());
            return root;
        }
        if (MOVER_READ.toString().equals(ref)) {
            ESObject root = new ESObject("mover_read");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new Reader());
            return root;
        }
        if (RIGID.toString().equals(ref)) {
            ESObject root = new ESObject("rigid");
            ColliderComponent box = new ColliderComponent();
            box.shape().kind = EsShape.Kind.BOX;
            box.shape().halfExtents.set(0.4f, 0.4f, 0.4f);
            box.offset().set(0f, 0.4f, 0f);
            box.setProfile(CollisionProfiles.PHYSICS_ACTOR);
            root.addComponent(box);
            root.addComponent(new RigidBodyComponent());
            root.addComponent(new Reader());
            return root;
        }
        if (GRANT_READ.toString().equals(ref)) {
            ESObject root = new ESObject("grant_read");
            AbilityGrantComponent grant = new AbilityGrantComponent();
            grant.setAttributeSetRefs(List.of(GRANTED_SET));
            root.addComponent(grant);
            root.addComponent(new Reader());
            return root;
        }
        if (VITALS.toString().equals(ref)) {
            ESObject root = new ESObject("vitals");
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(VITALS_SET));
            root.addComponent(system);
            return root;
        }
        return null;
    }

    /** A script on the root and a {@link Starter} on a child, not in any tree yet. */
    private static ESObject countingBranch() {
        ESObject root = new ESObject("graft");
        root.addComponent(script(COUNT_SCRIPT));
        ESObject arm = new ESObject("arm");
        arm.addComponent(new Starter());
        root.addChild(arm);
        return root;
    }

    private static ScriptComponent script(String ref) {
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(ref);
        return script;
    }

    /**
     * <pre>
     * Begin Play          → n += 1 → began = n
     * On Movement Impact  → n += 1 → landed = n → beganWhenLanded = began
     * </pre>
     */
    private static CompoundTag landingScript() {
        Graph graph = new Graph();
        NodeModel begin = addNode(graph.model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        graph.chain(begin, graph.increment("n", 0), graph.copy("began", "n", 0));
        NodeModel impact = addEvent(graph.model, MovementComponent.ON_MOVEMENT_IMPACT, new Vector2f(0, 400));
        graph.chain(
                impact,
                graph.increment("n", 400),
                graph.copy("landed", "n", 400),
                graph.copy("beganWhenLanded", "began", 400));
        return graph.save();
    }

    /**
     * <pre>
     * Begin Play                                  → n += 1 → began = n
     * On Component Activated (type = the starter) → n += 1 → activated = n → activations += 1
     * </pre>
     */
    private static CompoundTag replayScript() {
        Graph graph = new Graph();
        NodeModel begin = addNode(graph.model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        graph.chain(begin, graph.increment("n", 0), graph.copy("began", "n", 0));
        NodeModel activated = addEvent(graph.model, ComponentEvents.ON_COMPONENT_ACTIVATED, new Vector2f(0, 400));
        setFilter(activated, "componentType", Starter.TYPE);
        graph.chain(
                activated,
                graph.increment("n", 400),
                graph.copy("activated", "n", 400),
                graph.increment("activations", 400));
        return graph.save();
    }

    /** {@code Begin Play → began += 1}. */
    private static CompoundTag beginCounter() {
        Graph graph = new Graph();
        NodeModel begin = addNode(graph.model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        graph.chain(begin, graph.increment("began", 0));
        return graph.save();
    }

    /**
     * {@code Begin Play → began += 1}; {@code Tick → beganWhenTicked = began}; {@code poke → beganWhenPoked = began}:
     * whether its first {@code Tick}, and a custom event, came after its {@code Begin Play}.
     *
     * @param exposed {@code began} readable by another script's {@code Get Script Variable}
     */
    private static CompoundTag tickingCounter(boolean exposed) {
        Graph graph = new Graph();
        if (exposed) {
            graph.declare("began").setScope(VariableScope.EXPOSED);
        }
        NodeModel begin = addNode(graph.model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        graph.chain(begin, graph.increment("began", 0));
        NodeModel tick = addNode(graph.model, EsScriptNodes.Tick.class, new Vector2f(0, 400));
        graph.chain(tick, graph.copy("beganWhenTicked", "began", 400));
        NodeModel poke = addNode(graph.model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 800));
        GraphAuthoring.setOption(poke, "name", "poke");
        graph.chain(poke, graph.copy("beganWhenPoked", "began", 800));
        return graph.save();
    }

    /**
     * {@code Tick → if Get Script Variable(began) is there: peek = it} — {@code began} of whichever script under its
     * object exposes it.
     */
    private static CompoundTag peeker() {
        Graph graph = new Graph();
        NodeModel tick = addNode(graph.model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel read = addNode(graph.model, EsScriptNodes.GetScriptVariable.class, new Vector2f(200, 150));
        GraphAuthoring.setOption(read, EsScriptNodes.VARIABLE_OPTION, "began");
        NodeModel found = addNode(graph.model, BranchNode.class, new Vector2f(400, 0));
        wire(graph.model, tick, "next", found, "in");
        wire(graph.model, read, "ok", found, "cond");
        NodeModel keep = setFrom(graph.model, "peek", read, "value", 600, 0);
        wire(graph.model, found, "trueExec", keep, "trigger");
        return graph.save();
    }

    /** {@code Begin Play → began += 1}; {@code End Play → stopReason = reason}. */
    private static CompoundTag endingCounter() {
        Graph graph = new Graph();
        NodeModel begin = addNode(graph.model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        graph.chain(begin, graph.increment("began", 0));
        NodeModel end = addNode(graph.model, EsScriptNodes.EndPlay.class, new Vector2f(0, 400));
        wire(graph.model, end, "next", setFrom(graph.model, "stopReason", end, "reason", 400, 400), "trigger");
        return graph.save();
    }

    /** A script graph whose float variables are declared once each, however many nodes read or write them. */
    private static final class Graph {
        final CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        private final Map<String, VariableDeclarationModelBase> declared = new HashMap<>();
        private float x = 300;

        VariableDeclarationModelBase declare(String name) {
            return declared.computeIfAbsent(name, n ->
                    (VariableDeclarationModelBase) model.createVariable(n, float.class, 0f, VariableKind.LOCAL));
        }

        private VariableNodeModel read(String name, float y) {
            return model.createVariableNode(declare(name), new Vector2f(x, y + 150), null, null);
        }

        private NodeModel set(String name, float y) {
            declare(name);
            NodeModel set = addNode(model, SetVarNode.class, new Vector2f(x += 300, y));
            GraphAuthoring.setOption(set, "varName", name);
            return set;
        }

        /** {@code name = name + 1}. */
        NodeModel increment(String name, float y) {
            NodeModel add = addNode(model, AddNode.class, new Vector2f(x, y + 100));
            model.createWire(
                    GraphAuthoring.port(add, PortIds.in(1), true), read(name, y).getOutputPort());
            setInputConstant(add, PortIds.in(2), 1f);
            NodeModel set = set(name, y);
            wire(model, add, "out", set, "value");
            return set;
        }

        /** {@code to = from}. */
        NodeModel copy(String to, String from, float y) {
            VariableNodeModel source = read(from, y);
            NodeModel set = set(to, y);
            model.createWire(GraphAuthoring.port(set, "value", true), source.getOutputPort());
            return set;
        }

        void chain(NodeModel entry, NodeModel... steps) {
            NodeModel previous = entry;
            for (NodeModel step : steps) {
                wire(model, previous, "next", step, "trigger");
                previous = step;
            }
        }

        CompoundTag save() {
            return model.serializeNBT(Platform.getFrozenRegistry());
        }
    }

    private static float number(@Nullable EsScriptRunner runner, String name) {
        Object value = runner == null ? null : runner.variable(name);
        return value instanceof Number n ? n.floatValue() : Float.NaN;
    }

    /**
     * What the script nearest above {@code from} has counted in {@code began}: "off" while it is not running yet, so
     * asking does not resolve it ahead of its own start.
     */
    private static String began(ESObject from) {
        for (ESObject object = from; object != null; object = object.parent()) {
            ScriptComponent script = object.getComponent(ScriptComponent.class);
            if (script != null) {
                if (!script.isActive()) {
                    return "off";
                }
                EsScriptRunner runner = script.runner();
                if (runner == null) {
                    return "none";
                }
                // a variable nothing has set yet reads as nothing
                return runner.variable("began") instanceof Number n ? String.valueOf(n.intValue()) : "0";
            }
        }
        return "none";
    }

    /**
     * Writes down when it started, began and first ticked, each with what the nearest script had counted by then; its
     * {@code Begin Play} on an entity makes a remote call and writes down whether it was sent.
     */
    public static final class Starter extends ESComponent {
        static final String TYPE = "es_test:begin_play_starter";

        final List<String> log = new ArrayList<>();
        private boolean ticked;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {
            builder.as(Starter.class).multicast("hello", RpcArgs.of(RpcArgTypes.STRING), (self, args, call) -> {});
        }

        @Override
        public void onEnable() {
            log.add("enable began=" + began(owner()));
        }

        @Override
        public void onBeginPlay() {
            PrefabInstance tree = owner().tree();
            String sent = tree != null && tree.host() != null ? " sent=" + rpc("hello", "begin") : "";
            log.add("begin began=" + began(owner()) + sent);
        }

        @Override
        public void updateTick(float deltaSeconds) {
            if (!ticked) {
                ticked = true;
                log.add("tick began=" + began(owner()));
            }
        }
    }

    /**
     * Begins after every other component, as a script does, and writes down what it finds set up then: the entity's
     * mover, a rigid body beside it, the ability system it reaches.
     */
    public static final class Reader extends ESComponent {
        static final String TYPE = "es_test:begin_play_reader";

        final Map<String, Object> read = new HashMap<>();

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected boolean beginsPlayLast() {
            return true;
        }

        @Override
        public void onBeginPlay() {
            Entity host = hostEntity();
            MovementComponent mover = host == null ? null : ESEntityRuntime.find(host, MovementComponent.class);
            if (mover != null) {
                read.put("mode", mover.getMovementModeName());
                read.put("yaw", mover.state().yaw);
                read.put("hasBody", mover.hasBody());
            }
            RigidBodyComponent rigid = owner().getComponent(RigidBodyComponent.class);
            if (rigid != null) {
                read.put("physicsBody", rigid.getPhysicsBody() != null);
                read.put("mass", rigid.getMass());
            }
            AbilitySystemComponent system = AbilitySystems.of(owner());
            if (system != null) {
                read.put("health", system.attribute(AttributeSets.HEALTH));
                read.put("granted", system.attributes().has(GRANTED_POINTS));
            }
        }
    }

    /** Moves {@link #branch} under {@link #into} from its own tick, once, and writes down how far the move got. */
    public static final class Grafter extends ESComponent {
        static final String TYPE = "es_test:begin_play_grafter";

        @Nullable
        ESObject into;

        @Nullable
        ESObject branch;

        @Nullable
        String afterGraft;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void updateTick(float deltaSeconds) {
            if (into != null && branch != null) {
                ESObject target = into;
                ESObject moved = branch;
                into = null;
                branch = null;
                target.addChild(moved);
                afterGraft = began(moved);
            }
        }
    }
}
