package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.RandomIntNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>A script graph accepts the wires KilaGraph's own nodes are built to accept.</b>
 *
 * <h2>⚠️ Why: composing a node library does not compose its typing rules</h2>
 *
 * <p>{@code EsScriptGraph} offers KilaGraph's whole blueprint library alongside its own nodes, and
 * for a while it did that while leaving {@code createGraphModel()} at LDLib2's default. Every rule
 * that makes those nodes connectable lives in {@code KGGraphModel.canAssignTo} — <b>not in the
 * nodes</b> — so the editor offered them and then refused to wire them:
 *
 * <ul>
 *   <li>Break Vector's {@code in} is the any-width {@code VECTOR}; a {@code Vector2f} would not go
 *       in. Reported as "vector2/vector3 nodes cannot connect to break vector".</li>
 *   <li>An int output would not go into a float input.</li>
 * </ul>
 *
 * <p>Nothing logged and nothing failed. The graph loaded, the library was full, and the wires simply
 * did not take — which reads as KilaGraph being broken rather than as one absent override.
 *
 * <p><b>Asserted through {@code canAssignTo}, which is what the editor asks</b> before it draws a
 * wire, rather than by checking that the model is a {@code KGGraphModel}. A class-identity check
 * would pass against a subclass that overrode the rules back to strict, and it would say nothing
 * about which wires an author can actually make.
 *
 * <p>A GameTest rather than a unit test because building a graph model resolves type handles through
 * the registries, and those exist once the game does.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ScriptGraphWiringGameTest {

    private ScriptGraphWiringGameTest() {}

    /**
     * The reported one: a 2D vector into the any-width pin of Break Vector.
     *
     * <p>Both widths, because {@code VEC3} into {@code VECTOR} happens to satisfy plain assignability
     * in a way {@code VEC2} does not — so a test that only tried the 3D case would have passed
     * against the broken model and said the feature worked.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyVectorWidthGoesIntoTheBreakNode(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel make2 = GraphAuthoring.addNode(model, VectorNodes.Make2.class, new Vector2f(0, 0));
        NodeModel make3 = GraphAuthoring.addNode(model, VectorNodes.Make.class, new Vector2f(0, 120));
        NodeModel break3 = GraphAuthoring.addNode(model, VectorNodes.Break.class, new Vector2f(300, 0));

        PortModel target = GraphAuthoring.port(break3, "in", true);
        assertAccepts(helper, model, target, GraphAuthoring.port(make2, "out", false), "a Vector2 into Break Vector");
        assertAccepts(helper, model, target, GraphAuthoring.port(make3, "out", false), "a Vector3 into Break Vector");

        // and the wire really forms, not merely "the editor would have allowed it"
        GraphAuthoring.wire(model, make2, "out", break3, "in");
        helper.succeed();
    }

    /**
     * The other half of the same omission, and the one nobody would have connected to it.
     *
     * <p>KilaGraph relaxes any {@code Number} into any other, because its nodes coerce at evaluate
     * time ({@code EvalContext.coerce}). Without the model that says so, an {@code int} output was
     * refused by a {@code float} input inside a script — in a graph whose whole arithmetic library
     * is KilaGraph's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anIntGoesIntoAFloat(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel counter = GraphAuthoring.addNode(model, RandomIntNode.class, new Vector2f(0, 0));
        NodeModel scale = GraphAuthoring.addNode(model, VectorNodes.Scale.class, new Vector2f(300, 0));

        assertAccepts(
                helper,
                model,
                GraphAuthoring.port(scale, "scale", true),
                GraphAuthoring.port(counter, "out", false),
                "a number into a float pin");
        helper.succeed();
    }

    /**
     * The target pins: typed {@code ES Target}, which is the supertype of an object and a component,
     * so both go in — and nothing else does. An {@code Entity} is the one a script also has in hand
     * and must not be able to aim a transform at by accident; it is not an {@code ESTarget}, so the
     * refusal is Java's, not a rule written twice.
     *
     * <p>⚠️ It used to be typed {@code ESObject} and this test asserted that a component is
     * <b>refused</b>. That was the reason the FX nodes carried a second pin and the montage nodes
     * could not be aimed at one exact blueprint: with one type per pin, refusing the component meant
     * every node needing one had to be handed its object and search for it. The rule inverted on
     * purpose; see {@link com.lowdragmc.entitystudio.runtime.prefab.ESTarget}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObjectOrAComponentGoesIntoATargetPinAndNothingElseDoes(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel owner = GraphAuthoring.addFunction(model, ScriptContext.class, "getOwner", new Vector2f(0, 0));
        NodeModel object = GraphAuthoring.addFunction(model, ESObject.class, "findObject", new Vector2f(0, 120));
        NodeModel component = GraphAuthoring.addFunction(model, ESObject.class, "getComponent", new Vector2f(0, 240));
        NodeModel host = GraphAuthoring.addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(0, 360));
        NodeModel play = GraphAuthoring.addFunction(model, ESTransform.class, "setLocalPosition", new Vector2f(300, 0));
        PortModel target = GraphAuthoring.port(play, ScriptTargets.PORT, true);
        if (!EsScriptTypeHandles.TARGET.equals(target.getDataTypeHandle())) {
            helper.fail("the target pin is not typed ES Target but " + target.getDataTypeHandle());
        }
        if (!EsScriptTypeHandles.COMPONENT.equals(
                GraphAuthoring.port(component, MemberNodes.RESULT, false).getDataTypeHandle())) {
            helper.fail("Get Component's output is not typed Component");
        }
        PortModel ownerOut = GraphAuthoring.port(owner, MemberNodes.RESULT, false);
        assertAccepts(helper, model, target, ownerOut, "Get Owner into a target pin");
        assertAccepts(
                helper,
                model,
                target,
                GraphAuthoring.port(object, MemberNodes.RESULT, false),
                "Find Object into a target pin");
        assertAccepts(
                helper,
                model,
                target,
                GraphAuthoring.port(component, MemberNodes.RESULT, false),
                "Get Component into a target pin");
        assertAccepts(
                helper,
                model,
                GraphAuthoring.port(object, ScriptTargets.PORT, true),
                ownerOut,
                "Get Owner into Find Object's target");
        assertAccepts(
                helper,
                model,
                GraphAuthoring.port(object, ScriptTargets.PORT, true),
                GraphAuthoring.port(component, MemberNodes.RESULT, false),
                "Get Component into Find Object's target");
        assertAccepts(
                helper,
                model,
                GraphAuthoring.port(component, ScriptTargets.PORT, true),
                GraphAuthoring.port(object, MemberNodes.RESULT, false),
                "Find Object into Get Component's target");
        assertRefuses(
                helper,
                model,
                target,
                GraphAuthoring.port(host, MemberNodes.RESULT, false),
                "an entity into a target pin");
        // and the other direction still refuses: a target is not narrow enough to BE a component — not even on a
        // member node, whose component pins take an object for the kind they name, since ESComponent names none
        assertRefuses(
                helper,
                model,
                GraphAuthoring.port(
                        GraphAuthoring.addFunction(
                                model, ESComponent.class, "isComponentEnabled", new Vector2f(300, 240)),
                        ScriptTargets.PORT,
                        true),
                ownerOut,
                "an object into an ESComponent pin");
        GraphAuthoring.wire(model, owner, MemberNodes.RESULT, play, ScriptTargets.PORT);
        helper.succeed();
    }

    /**
     * <b>Set Var writes a declaration, not a spelling.</b> Reading a variable has always been a node
     * that holds the declaration's uid, takes its pin type from it and follows a rename; writing one
     * held a bare string with an {@code UNKNOWN} pin, so the same variable was two different things
     * depending on the direction of the data.
     *
     * <p>Three things, which are one cause: the pin types itself from the declaration; a save records
     * which declaration that was, so a <b>rename</b> carries the write with it; and a load types the
     * pin from the mirror, because deserialization builds nodes before variables and a pin that came
     * back {@code UNKNOWN} would have dropped the constant and the wire on it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSetVarTakesItsTypeFromTheVariableAndFollowsItsRename(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var speed = model.createVariable("speed", float.class, 0f, VariableKind.LOCAL);
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(0, 0));
        // as an older save has it: the name alone, no uid — the path every existing graph takes
        GraphAuthoring.setOption(set, SetVarNode.NAME_OPTION, "speed");
        PortModel value = GraphAuthoring.port(set, "value", true);
        if (!TypeHandles.FLOAT.equals(value.getDataTypeHandle())) {
            helper.fail("Set Var's value pin is " + value.getDataTypeHandle() + ", not the variable's FLOAT");
        }

        // a save records the declaration behind the name...
        var provider = Platform.getFrozenRegistry();
        model.serializeNBT(provider);
        if (optionOf(set, SetVarNode.UID_OPTION).isEmpty()) {
            helper.fail("saving did not record which declaration Set Var writes");
        }
        // ...so renaming the variable carries the write with it
        ((VariableDeclarationModelBase) speed).setName("velocity");
        // ⚠️ Something ON the pin before the save. The claim is that a typed pin keeps what was on
        // it; with the pin coming back UNKNOWN the constant is dropped and the wire parked on a
        // placeholder, and an assertion on the pin's type alone cannot see either.
        GraphAuthoring.setInputConstant(set, "value", 2.5f);
        var saved = model.serializeNBT(provider);
        if (!"velocity".equals(optionOf(set, SetVarNode.NAME_OPTION))) {
            helper.fail("Set Var still writes '" + optionOf(set, SetVarNode.NAME_OPTION) + "' after the rename");
        }

        // and a load types the pin before the variables are back
        EsScriptGraph loadedGraph = new EsScriptGraph();
        loadedGraph.graphModel.deserializeNBT(provider, saved);
        NodeModel loaded = GraphAuthoring.require(loadedGraph.graphModel, SetVarNode.class);
        PortModel loadedValue = GraphAuthoring.port(loaded, "value", true);
        if (!TypeHandles.FLOAT.equals(loadedValue.getDataTypeHandle())) {
            helper.fail("a loaded Set Var's value pin is " + loadedValue.getDataTypeHandle() + ", not FLOAT");
        }
        var constant = loaded.getInputsById().get("value").getEmbeddedValue();
        if (constant == null || !(constant.getValue() instanceof Float kept) || Math.abs(kept - 2.5f) > 1e-6f) {
            helper.fail("a loaded Set Var lost the constant on its value pin: "
                    + (constant == null ? "no constant" : constant.getValue()));
        }
        // the mirror itself, so "typed from the mirror" is asserted and not merely consistent with
        if (!TypeHandles.FLOAT.getIdentification().equals(optionOf(loaded, SetVarNode.TYPE_OPTION))) {
            helper.fail("the Set Var wrote no type mirror: '" + optionOf(loaded, SetVarNode.TYPE_OPTION) + "'");
        }
        helper.succeed();
    }

    private static String optionOf(NodeModel node, String optionId) {
        for (var option : node.getNodeOptions()) {
            if (option.id.equals(optionId)) {
                var constant = node.getInputConstantsById().get(option.portModel.getUniqueName());
                return constant != null && constant.getValue() instanceof String s ? s : "";
            }
        }
        return "";
    }

    /**
     * <b>A node's declared pins come before the ones it defines dynamically</b> — {@code trigger} and
     * {@code next} at the top, an rpc's declared parameters under them.
     *
     * <p>⚠️ Asserted here because the order is <b>not</b> the order the code reads in.
     * {@code NodeMetadata.applyPorts} emits exec ports first and data ports second, but it left every
     * builder for {@code PortDefinitionContext.finish()} to close — and that runs <i>after</i>
     * {@code onDefineDynamicPorts}. A port takes its place when it is <b>built</b>, so every dynamic
     * pin landed above every declared one and the loop's whole purpose was thrown away. Fixed in
     * KilaGraph by building each one as it is applied; nothing in this repository can keep it fixed,
     * which is exactly why the assertion lives here.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void execPinsComeBeforeTheParametersAnEntryDeclares(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel entry = GraphAuthoring.addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(entry, "name", "hit");
        GraphAuthoring.setOption(
                entry,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param("damage", TypeHandles.INT))));
        NodeModel call = GraphAuthoring.addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(300, 0));
        GraphAuthoring.setOption(call, "name", "hit");

        assertBefore(
                helper, entry.getOutputsByDisplayOrder(), "next", EventParams.portId(0), "the entry's exec output");
        assertBefore(
                helper, call.getInputsByDisplayOrder(), "trigger", EventParams.portId(0), "the call node's exec input");
        helper.succeed();
    }

    private static void assertBefore(
            GameTestHelper helper, List<PortModel> ports, String first, String second, String what) {
        List<String> ids = ports.stream().map(PortModel::getPortId).toList();
        int a = ids.indexOf(first);
        int b = ids.indexOf(second);
        if (a < 0 || b < 0) {
            helper.fail(what + ": expected both '" + first + "' and '" + second + "' among " + ids);
        }
        if (a > b) {
            helper.fail(what + " '" + first + "' is drawn below '" + second + "' — " + ids);
        }
    }

    private static void assertRefuses(
            GameTestHelper helper, CustomGraphModelImpl model, PortModel destination, PortModel source, String what) {
        if (model.canAssignTo(destination, source)) {
            helper.fail(what + " was accepted (" + source.getDataTypeHandle() + " -> " + destination.getDataTypeHandle()
                    + ")");
        }
    }

    private static void assertAccepts(
            GameTestHelper helper, CustomGraphModelImpl model, PortModel destination, PortModel source, String what) {
        if (!model.canAssignTo(destination, source)) {
            helper.fail(what + " was refused — the script graph is not using KilaGraph's wire rules "
                    + "(" + source.getDataTypeHandle() + " -> " + destination.getDataTypeHandle()
                    + ", model is " + model.getClass().getSimpleName() + ")");
        }
    }
}
