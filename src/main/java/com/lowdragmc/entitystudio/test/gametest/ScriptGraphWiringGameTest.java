package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.kilagraph.blueprint.nodes.math.RandomIntNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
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

    private ScriptGraphWiringGameTest() {
    }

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
        assertAccepts(helper, model, target, GraphAuthoring.port(make2, "out", false),
                "a Vector2 into Break Vector");
        assertAccepts(helper, model, target, GraphAuthoring.port(make3, "out", false),
                "a Vector3 into Break Vector");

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

        assertAccepts(helper, model, GraphAuthoring.port(scale, "scale", true),
                GraphAuthoring.port(counter, "out", false), "a number into a float pin");
        helper.succeed();
    }

    private static void assertAccepts(GameTestHelper helper, CustomGraphModelImpl model,
                                      PortModel destination, PortModel source, String what) {
        if (!model.canAssignTo(destination, source)) {
            helper.fail(what + " was refused — the script graph is not using KilaGraph's wire rules "
                    + "(" + source.getDataTypeHandle() + " -> " + destination.getDataTypeHandle()
                    + ", model is " + model.getClass().getSimpleName() + ")");
        }
    }
}
