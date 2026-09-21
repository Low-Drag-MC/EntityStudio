package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.script.EsMovementNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>Being stopped by something is an event a graph can answer</b> — Unreal's
 * {@code HandleImpact}, end to end.
 *
 * <p>The mechanism was half present and entirely unreachable: every mode read
 * {@code horizontalCollision} to repair the velocity and then dropped it, so a body could slide
 * along a wall forever and nothing in the world could tell that it had touched one.
 *
 * <p>⚠️ The assertions that matter most here are the <b>negative</b> ones. An impact event that
 * fires on every tick a body stands on the floor is worse than no event: it is twenty callbacks a
 * second, per body, for something that never happened.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovementImpactGameTest {

    private MovementImpactGameTest() {
    }

    private static final ResourceLocation PREFAB =
            ResourceLocation.fromNamespaceAndPath("estest", "impact_body");
    private static final String SCRIPT_REF = "estest:impact_script";
    private static final String MOUNT = "body";
    private static final float EPS = 1e-3f;

    /** {@code On Movement Impact} writing every pin that matters into a variable. */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel entry = GraphAuthoring.addNode(model, EsMovementNodes.OnMovementImpact.class,
                new Vector2f(0, 0));
        NodeModel lost = setFrom(model, "lostSpeed", entry, "lostSpeed", 300, 0);
        GraphAuthoring.wire(model, entry, "next", lost, "trigger");
        NodeModel landing = setFrom(model, "landing", entry, "landing", 600, 0);
        GraphAuthoring.wire(model, lost, "next", landing, "trigger");
        NodeModel mode = setFrom(model, "mode", entry, "mode", 900, 0);
        GraphAuthoring.wire(model, landing, "next", mode, "trigger");
        NodeModel normal = setFrom(model, "normal", entry, "normal", 1200, 0);
        GraphAuthoring.wire(model, mode, "next", normal, "trigger");

        // ⭐ count = count + 1. A variable holding the LAST impact cannot say whether a second one
        // happened, and "did this fire again" is the whole of the standing-still claim.
        var count = (VariableDeclarationModelBase) model.createVariable("count", float.class, 0f,
                com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var readCount = model.createVariableNode(count, new Vector2f(1200, -200), null, null);
        NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(1400, -200));
        model.createWire(GraphAuthoring.port(add, PortIds.in(1), true), readCount.getOutputPort());
        GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
        NodeModel setCount = setFrom(model, "count", add, "out", 1500, 0);
        GraphAuthoring.wire(model, normal, "next", setCount, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel setFrom(CustomGraphModelImpl model, String var, NodeModel from,
                                     String port, float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    /** One prefab: a mover and the script that answers its impacts, on the same root. */
    private record Library(CompoundTag script) implements PrefabAssets.Resolver {

        @Nullable
        @Override
        public ESObject prefabTemplate(ResourceLocation ref) {
            if (!PREFAB.equals(ref)) {
                return null;
            }
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            ScriptComponent component = new ScriptComponent();
            component.setScriptRef(SCRIPT_REF);
            root.addComponent(component);
            return root;
        }

        @Nullable
        @Override
        public CompoundTag script(String ref) {
            return SCRIPT_REF.equals(ref) ? script : null;
        }

        @Nullable
        @Override
        public Mesh mesh(String ref) {
            return null;
        }

        @Nullable
        @Override
        public MaterialData material(String ref) {
            return null;
        }

        @Nullable
        @Override
        public Clip clip(String ref) {
            return null;
        }

        @Nullable
        @Override
        public Skeleton skeleton(String ref) {
            return null;
        }

        @Nullable
        @Override
        public BlendSpace blendSpace(String ref) {
            return null;
        }

        @Nullable
        @Override
        public CompoundTag blueprintIr(String ref) {
            return null;
        }

        @Nullable
        @Override
        public CompoundTag blueprintEventGraph(String ref) {
            return null;
        }
    }

    private static StudioEntity body(GameTestHelper helper, int x, int z) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(x, 3, z));
        PrefabAssets.installServer(new Library(script()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        return entity;
    }

    private static ScriptComponent scriptOf(GameTestHelper helper, StudioEntity entity) {
        ScriptComponent component = ESEntityRuntime.find(entity, ScriptComponent.class);
        assertTrue(helper, "the tree built a script component", component != null);
        assertTrue(helper, "and its script resolved", component.runner() != null);
        return component;
    }

    private static float number(ScriptComponent script, String name) {
        Object value = script.runner().variable(name);
        return value instanceof Number n ? n.floatValue() : Float.NaN;
    }

    /**
     * ⭐⭐⭐ <b>The node is in the list the menu is built from.</b> A node an author cannot place is
     * the failure this suite keeps finding; behaviour and reachability are two properties and only
     * the registry answers the second.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theImpactEventCanActuallyBePlaced(GameTestHelper helper) {
        assertTrue(helper, "On Movement Impact is in the script graph's menu",
                EsScriptGraph.NODE_REGISTRY.getNodeClasses()
                        .contains(EsMovementNodes.OnMovementImpact.class));
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A body driven into a wall tells its script which way the wall pushed back.</b>
     *
     * <p>The wall is built rather than borrowed from the template's barrier: GameTest sizes its
     * barrier to the structure, so "ran into the edge of the test" would pass for the wrong reason
     * and would move if the template ever changed size.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void runningIntoAWallReachesTheScript(GameTestHelper helper) {
        StudioEntity entity = body(helper, 1, 1);
        ScriptComponent script = scriptOf(helper, entity);
        // a wall one block east of the body, two blocks tall so it cannot be stepped over
        helper.setBlock(new BlockPos(2, 3, 1), Blocks.STONE);
        helper.setBlock(new BlockPos(2, 4, 1), Blocks.STONE);

        var mover = entity.movement();
        for (int i = 0; i < 20; i++) {
            mover.addInputVector(1f, 0f, 0f);   // east, into it
            ESGameTestHelpers.tick(entity);
        }

        float lost = number(script, "lostSpeed");
        EntityStudio.LOGGER.info("[es] impact lost {} normal {}", lost,
                script.runner().variable("normal"));
        assertTrue(helper, "the script heard about the wall, lostSpeed was " + lost,
                lost > 0.5f);
        assertEq(helper, "and it was not a landing", false, script.runner().variable("landing"));
        assertEq(helper, "and it knows which mode was running", MovementModes.WALKING,
                script.runner().variable("mode"));
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>Standing on the floor raises nothing.</b>
     *
     * <p>Gravity pulls a standing body down every tick and the floor stops it every tick. Without
     * the grounded rule this fires twenty times a second, for every body in the world that is not
     * falling, and the useful events are lost in it.
     *
     * <p>⚠️ Counted rather than read, and settled first. A freshly spawned body has never been told
     * it is standing on anything, so its first tick <b>is</b> a landing and reports one — which is
     * correct, and is why the naive form of this test ("the variable is still zero") failed for a
     * reason that had nothing to do with what it was checking.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void standingStillRaisesNothing(GameTestHelper helper) {
        StudioEntity entity = body(helper, 1, 1);
        ScriptComponent script = scriptOf(helper, entity);

        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(entity);   // settle: land, and stop moving
        }
        float settled = number(script, "count");

        for (int i = 0; i < 40; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "two seconds of standing on a floor raises nothing at all", settled,
                number(script, "count"), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A switched-off script hears nothing</b> — the same gate the tick and the montage events
     * have.
     *
     * <p>Without it, switching a component off stops it ticking and leaves it answering events,
     * which is the half-off state that reads as "the switch does not work".
     *
     * <p>⚠️ The runner is captured while the component is still on: a disabled one is entitled to
     * drop its runner, and reading the count through {@code script.runner()} afterwards would
     * either throw or read a fresh zero — both of which would pass for the wrong reason.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aSwitchedOffScriptHearsNothing(GameTestHelper helper) {
        StudioEntity entity = body(helper, 1, 1);
        ScriptComponent script = scriptOf(helper, entity);
        EsScriptRunner runner = script.runner();
        helper.setBlock(new BlockPos(2, 3, 1), Blocks.STONE);
        helper.setBlock(new BlockPos(2, 4, 1), Blocks.STONE);
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(entity);   // settle: the landing is allowed to count
        }
        float settled = count(runner);

        script.setEnabled(false);
        var mover = entity.movement();
        for (int i = 0; i < 20; i++) {
            mover.addInputVector(1f, 0f, 0f);
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "twenty ticks of running into a wall reached a switched-off script",
                settled, count(runner), EPS);
        helper.succeed();
    }

    private static float count(EsScriptRunner runner) {
        Object value = runner.variable("count");
        return value instanceof Number n ? n.floatValue() : Float.NaN;
    }

    /**
     * And the tick a fall ends on <b>is</b> one: it is not grounded yet, which is what tells a
     * landing apart from standing.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void landingIsReportedAndSaysSo(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 8, 1));
        PrefabAssets.installServer(new Library(script()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        ScriptComponent script = scriptOf(helper, entity);

        for (int i = 0; i < 60; i++) {
            ESGameTestHelpers.tick(entity);
        }

        assertEq(helper, "the landing was reported as one", true,
                script.runner().variable("landing"));
        assertTrue(helper, "and it cost the speed the fall had built up",
                number(script, "lostSpeed") > 1f);
        assertEq(helper, "with the mode it landed out of", MovementModes.FALLING,
                script.runner().variable("mode"));
        helper.succeed();
    }
}
