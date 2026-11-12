package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.runtime.script.EsAnimVariableNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * {@code Set Anim Variable} / {@code Get Anim Variable}: a script's way of telling its animation
 * blueprint a state and asking it back — the channel the sword example carries {@code Armed} on.
 *
 * <p>Three things, on a real entity: what the script writes reaches the blueprint's context and
 * the running graph's parameter (what a transition rule reads); the script reads its own write
 * back through the same blueprint; and a name the blueprint never declared is still stored in the
 * context (it is the context that replicates), while the graph, having no such parameter, ignores it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AnimVariableNodesGameTest {

    private static final String SCRIPT_REF = "estest:anim_variables";
    private static final String ARMED = "Armed";
    private static final String RATE = "Rate";
    private static final String UNDECLARED = "Nobody";

    private AnimVariableNodesGameTest() {}

    /**
     * Begin Play: Armed = true, Rate = 2.5, Nobody = 7.
     * Tick: armedBack = Get(Armed), rateBack = Get(Rate), nobodyBack = Get(Nobody), ok = Get(Armed).ok.
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel setArmed = setter(model, ARMED, EsAnimVariableNodes.VarKind.BOOL, true, 300, 0);
        GraphAuthoring.wire(model, begin, "next", setArmed, "trigger");
        NodeModel setRate = setter(model, RATE, EsAnimVariableNodes.VarKind.FLOAT, 2.5f, 600, 0);
        GraphAuthoring.wire(model, setArmed, "next", setRate, "trigger");
        NodeModel setNobody = setter(model, UNDECLARED, EsAnimVariableNodes.VarKind.INT, 7, 900, 0);
        GraphAuthoring.wire(model, setRate, "next", setNobody, "trigger");

        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 400));
        NodeModel getArmed = getter(model, ARMED, EsAnimVariableNodes.VarKind.BOOL, 300, 550);
        NodeModel armedBack = setFrom(model, "armedBack", getArmed, "value", 300, 400);
        GraphAuthoring.wire(model, tick, "next", armedBack, "trigger");
        NodeModel ok = setFrom(model, "ok", getArmed, "ok", 500, 400);
        GraphAuthoring.wire(model, armedBack, "next", ok, "trigger");
        NodeModel getRate = getter(model, RATE, EsAnimVariableNodes.VarKind.FLOAT, 700, 550);
        NodeModel rateBack = setFrom(model, "rateBack", getRate, "value", 700, 400);
        GraphAuthoring.wire(model, ok, "next", rateBack, "trigger");
        NodeModel getNobody = getter(model, UNDECLARED, EsAnimVariableNodes.VarKind.INT, 900, 550);
        NodeModel nobodyBack = setFrom(model, "nobodyBack", getNobody, "value", 900, 400);
        GraphAuthoring.wire(model, rateBack, "next", nobodyBack, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel setter(
            CustomGraphModelImpl model, String var, EsAnimVariableNodes.VarKind kind, Object value, float x, float y) {
        NodeModel node = GraphAuthoring.addNode(model, EsAnimVariableNodes.SetAnimVariable.class, new Vector2f(x, y));
        GraphAuthoring.setInputConstant(node, EsAnimVariableNodes.VAR_PIN, var);
        GraphAuthoring.setOption(node, EsAnimVariableNodes.TYPE_OPTION, kind);
        GraphAuthoring.setInputConstant(node, "value", value);
        return node;
    }

    private static NodeModel getter(
            CustomGraphModelImpl model, String var, EsAnimVariableNodes.VarKind kind, float x, float y) {
        NodeModel node = GraphAuthoring.addNode(model, EsAnimVariableNodes.GetAnimVariable.class, new Vector2f(x, y));
        GraphAuthoring.setInputConstant(node, EsAnimVariableNodes.VAR_PIN, var);
        GraphAuthoring.setOption(node, EsAnimVariableNodes.TYPE_OPTION, kind);
        return node;
    }

    private static NodeModel setFrom(
            CustomGraphModelImpl model, String var, NodeModel from, String port, float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    /** A clip player on {@code idle}, with the two variables the script names declared. */
    private static AnimationBlueprint blueprint() {
        AnimationBlueprint blueprint = clipBlueprint("idle");
        blueprint.renameVariable(blueprint.addVariable(VarType.BOOL), ARMED);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), RATE);
        blueprint.refreshVariableTypedNodes();
        return blueprint;
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptWritesTheBlueprintsVariablesAndReadsThemBack(GameTestHelper helper) {
        CompoundTag script = script();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                blueprint(),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true), ref -> SCRIPT_REF.equals(ref) ? script : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        assertTrue(helper, "the script rides beside the blueprint", scripted != null);

        // Begin Play on the first tick writes; the Tick after it reads back
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        EsScriptRunner runner = scripted.runner();
        assertTrue(helper, "the script ran", runner != null);

        var context = component.animContext();
        assertTrue(
                helper, "the write reached the blueprint's context", context != null && context.getBool(ARMED, false));
        assertEq(helper, "the float too", 2.5f, context.getFloat(RATE, 0f), 1e-6f);
        assertEq(
                helper,
                "and a name the blueprint never declared is stored all the same — the context is what replicates",
                7,
                context.getInt(UNDECLARED, 0));

        var instance = component.instance();
        assertTrue(
                helper,
                "the graph has the declared parameters",
                instance != null && instance.paramIndex(ARMED) >= 0 && instance.paramIndex(RATE) >= 0);
        assertEq(
                helper,
                "and the running graph's Armed parameter is 1 — what a transition rule would read",
                1f,
                instance.getParam(instance.paramIndex(ARMED)),
                1e-6f);
        assertEq(helper, "its Rate parameter 2.5", 2.5f, instance.getParam(instance.paramIndex(RATE)), 1e-6f);
        assertTrue(helper, "while the undeclared name made no parameter", instance.paramIndex(UNDECLARED) < 0);

        assertEq(helper, "Get Anim Variable read the bool back", true, runner.variable("armedBack"));
        assertEq(helper, "with ok true", true, runner.variable("ok"));
        assertEq(helper, "the float back", 2.5f, (Float) runner.variable("rateBack"), 1e-6f);
        assertEq(helper, "and the undeclared int back", 7, runner.variable("nobodyBack"));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    /**
     * The shape a server has: ticks and no frame, so the graph is never built. The variables are
     * the component's, not the animator's, so what the script writes is still there — which is
     * what the component replicates. ⚠️ When the context lived on the animator this wrote into
     * nothing, and no variable ever reached a proxy from the server.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCopyWithNoGraphStillKeepsWhatTheScriptWrote(GameTestHelper helper) {
        CompoundTag script = script();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = ESGameTestHelpers.giveBlueprintUnresolved(
                pig,
                blueprint(),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true), ref -> SCRIPT_REF.equals(ref) ? script : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        assertTrue(helper, "the script rides beside the blueprint", scripted != null);

        // ticks only — no frame, as on a server
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertTrue(helper, "no graph was ever built", component.instance() == null);
        var context = component.animContext();
        assertTrue(helper, "and yet the write is held by the component", context.getBool(ARMED, false));
        assertEq(helper, "the float too", 2.5f, context.getFloat(RATE, 0f), 1e-6f);
        assertTrue(helper, "as a change the component has counted, so it declares it", context.version() > 0);
        EsScriptRunner runner = scripted.runner();
        assertTrue(helper, "the script ran", runner != null);
        assertEq(helper, "and reads it back with nothing but the component to ask", true, runner.variable("armedBack"));
        assertEq(helper, "ok, since there is a component", true, runner.variable("ok"));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }
}
