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
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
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
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.VariableNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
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
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2f;

/**
 * When {@code Begin Play} runs (doc 90 §7.10): before anything of a tree ticks, where a component starts running in a
 * tree already in play, and where a script's graph is replaced — so nothing a script hears comes before its own
 * {@code Begin Play}, and every component's comes before the script's.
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

    private static final String LANDING_SCRIPT = "estest:begin_landing_script";
    private static final String REPLAY_SCRIPT = "estest:begin_replay_script";
    private static final String COUNT_SCRIPT = "estest:begin_count_script";
    private static final String SWAP_A = "estest:begin_swap_a";
    private static final String SWAP_B = "estest:begin_swap_b";
    private static final String SAVED_SCRIPT = "estest:begin_saved_script";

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
     * Given another script while it runs: the old graph's {@code End Play} and the new one's {@code Begin Play} where
     * that is noticed, with no tick between. Given one while switched off: begun once as it is switched back on.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptGivenAnotherGraphBeginsItWhereThatIsNoticed(GameTestHelper helper) {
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
        assertEq(helper, "and the second began, no tick between", 1f, number(second, "began"), 1e-4f);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "and not again on its first tick", 1f, number(second, "began"), 1e-4f);

        script.setEnabled(false);
        script.setScriptRef(SWAP_A);
        script.setEnabled(true);
        EsScriptRunner third = script.runner();
        assertTrue(helper, "given the first script back while off", third != null && third != second);
        assertEq(helper, "it began once as it was switched back on", 1f, number(third, "began"), 1e-4f);
        helper.succeed();
    }

    /** Saved over while it runs: the saved graph begins where the save is noticed. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptSavedOverBeginsTheSavedGraphWhereThatIsNoticed(GameTestHelper helper) {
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
        assertEq(helper, "and the saved one began there", 1f, number(saved, "began"), 1e-4f);
        helper.succeed();
    }

    // ---- the fixture ----

    /** Every prefab and script these tests use, in one library. */
    private static void serve() {
        ESComponents.register(Starter.TYPE, Starter::new);
        ESComponents.register(Grafter.TYPE, Grafter::new);
        if (SCRIPTS.isEmpty()) {
            SCRIPTS.put(LANDING_SCRIPT, landingScript());
            SCRIPTS.put(REPLAY_SCRIPT, replayScript());
            SCRIPTS.put(COUNT_SCRIPT, beginCounter());
            SCRIPTS.put(SWAP_A, endingCounter());
            SCRIPTS.put(SWAP_B, beginCounter());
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

        private VariableDeclarationModelBase declare(String name) {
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
