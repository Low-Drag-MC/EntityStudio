package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.script.ColorLibrary;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MathLibrary;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.HDRColorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.PortElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A script's colour pins, as an author meets them</b> (doc 49): a colour is its own pin with the HDR colour
 * picker on it, and a vector dragged onto one — or a colour onto a vector — is a wire the editor takes.
 *
 * <p>What the wire reads on arrival and the colour maths do is {@code ColorGameTest}'s; this is the gesture — the wire
 * dragged from one dot to the other, through the editor's own drop path, which asks the graph whether it may.
 */
@LDLRegisterClient(name = "es_color_pins", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ColorPinsScenario implements UIScenario {

    private static final String ASSET = "UiTestColorPins";
    /** A vector out: VInterp To's result. */
    private static final String VECTOR = "vInterpTo";
    /** Two colours in, a colour out. */
    private static final String LERP = "linearColorLerp";
    /** A colour out. */
    private static final String WHITE = "linearColorWhite";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "script").guiScale(2).scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("create and open a script holding VInterp To, Lerp (LinearColor) and White",
                        ctx -> EsUiTest.addAndOpen(ctx, ScriptResource.INSTANCE, ASSET, fixture()))
                .waitUntil("the graph editor is open on it", ctx -> scriptView(ctx) != null
                        && node(ctx, VECTOR) != null && node(ctx, LERP) != null && node(ctx, WHITE) != null);
        EsUiTest.collapseScene(s, ColorPinsScenario::scriptView);
        // into the visible canvas, clear of the panels in its corners — see ScriptEventParamsScenario
        s.step("bring the nodes into the visible canvas", ctx -> {
            GraphView view = scriptView(ctx).getCurrentView();
            var container = view.getContentViewContainer();
            node(ctx, VECTOR).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 380f, view.getPositionY() + 120f)));
            node(ctx, LERP).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 900f, view.getPositionY() + 120f)));
            node(ctx, WHITE).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 380f, view.getPositionY() + 420f)));
            view.clearAllSelected();
        }).settleMs(500);

        s.group("a colour is its own pin, with the HDR colour picker", g -> g
                .check("Lerp's two colour pins each draw the HDR picker on the node", ctx -> {
                    int pickers = 0;
                    for (HDRColorConfigurator picker : collect(scriptView(ctx), HDRColorConfigurator.class)) {
                        if (!inInspector(ctx, picker)) {
                            pickers++;
                        }
                    }
                    ctx.log("HDR pickers on the canvas: " + pickers);
                    return pickers >= 2;
                }));

        EsUiTest.drag(s, "drag VInterp To's result onto Lerp's A",
                ctx -> connector(ctx, node(ctx, VECTOR), MemberNodes.RESULT, true),
                ctx -> connector(ctx, node(ctx, LERP), "a", false));
        s.waitUntil("the vector is wired straight into the colour",
                        ctx -> fedBy(node(ctx, LERP).getInputsById().get("a"), node(ctx, VECTOR)))
                .screenshot("color_pins_vector_into_colour");

        EsUiTest.drag(s, "drag White's result onto VInterp To's Current",
                ctx -> connector(ctx, node(ctx, WHITE), MemberNodes.RESULT, true),
                ctx -> connector(ctx, node(ctx, VECTOR), "current", false));
        s.waitUntil("a colour is wired straight into a vector",
                ctx -> fedBy(node(ctx, VECTOR).getInputsById().get("current"), node(ctx, WHITE)));

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the script back out of the library", ctx -> {
            var provider = EsUiTest.fileProvider(ScriptResource.INSTANCE);
            if (provider == null) {
                return;
            }
            List<IResourcePath> doomed = new ArrayList<>();
            for (var entry : provider) {
                if (ASSET.equals(provider.getResourceName(entry.getKey()))) {
                    doomed.add(entry.getKey());
                }
            }
            doomed.forEach(provider::removeResource);
        });
    }

    private static CompoundTag fixture() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        GraphAuthoring.addFunction(model, MathLibrary.class, VECTOR, new Vector2f(0, 0));
        GraphAuthoring.addFunction(model, ColorLibrary.class, LERP, new Vector2f(500, 0));
        GraphAuthoring.addFunction(model, ColorLibrary.class, WHITE, new Vector2f(0, 400));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** The dot a wire is dragged from or dropped on, for one of a node's ports. */
    private static float[] connector(TestContext ctx, NodeModel node, String port, boolean output) {
        PortModel model = output ? node.getOutputsById().get(port) : node.getInputsById().get(port);
        for (PortElement element : collect(scriptView(ctx).getCurrentView(), PortElement.class)) {
            if (element.getModel() == model) {
                return ScriptMembersScenario.centre(element.getConnector().getWireDragParts().findFirst().orElseThrow());
            }
        }
        ctx.require(port + " is drawn", false);
        throw new IllegalStateException();
    }

    /** Whether the wire into {@code port} comes from {@code from}. */
    private static boolean fedBy(@Nullable PortModel port, @Nullable NodeModel from) {
        if (port == null || from == null) {
            return false;
        }
        for (WireModel wire : port.getConnectedWires()) {
            if (wire.getFromPort() != null && wire.getFromPort().getNodeModel() == from) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static GraphEditorView scriptView(TestContext ctx) {
        for (var view : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof GraphEditorView graph && graph.getGraph() instanceof EsScriptGraph) {
                return graph;
            }
        }
        return null;
    }

    /** The member function called {@code name}, on the canvas. */
    @Nullable
    private static NodeModel node(TestContext ctx, String name) {
        GraphEditorView view = scriptView(ctx);
        if (view == null) {
            return null;
        }
        for (var node : view.getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof MemberNodes.CallFunction call
                    && call.member() != null && name.equals(call.member().name()) && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    /** Whether {@code element} sits in the graph's floating Inspector rather than on a node's body. */
    private static boolean inInspector(TestContext ctx, UIElement element) {
        GraphView view = scriptView(ctx).getCurrentView();
        for (UIElement up = element; up != null; up = up.getParent()) {
            if (up == view.inspector) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> collect(@Nullable UIElement root, Class<T> type) {
        List<T> out = new ArrayList<>();
        if (root != null) {
            for (UIElement child : root.getChildren()) {
                if (type.isInstance(child)) {
                    out.add((T) child);
                }
                out.addAll(collect(child, type));
            }
        }
        return out;
    }
}
