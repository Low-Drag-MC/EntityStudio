package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.tags.GameplayTagLibrary;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilityEditorView;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.script.ScriptGraphView;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.ItemLibraryItem;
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
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>An ability's own Can Activate Ability, as an author meets it</b> (doc 33 §35.28 K): the entry is in the ability
 * canvas's menu, it draws its Handle, and the Return Node it answers with draws Relevant Tags as every tag container is
 * drawn — the picker on the node — and takes a tag container wired into it.
 *
 * <p>What the answer does is {@code AbilityActivationApiGameTest}'s; this is the editor: the pin's type, which the node
 * declares itself rather than through its Java field, is the tag container's, picker and wire alike.
 */
@LDLRegisterClient(name = "es_ability_can_activate", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AbilityCanActivateScenario implements UIScenario {

    private static final String ASSET = "UiTestCanActivate";
    /** A tag container out: Make Literal Gameplay Tag Container's result. */
    private static final String LITERAL = "makeLiteralGameplayTagContainer";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "ability").guiScale(2).scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("write an ability that answers Can Activate Ability, and open it", ctx -> EsUiTest.addAndOpen(
                        ctx, AbilityResource.INSTANCE, ASSET, AbilityCodec.write(AbilityDef.of("", fixture()))))
                .waitUntil("the ability editor is open on it", ctx -> canvas(ctx) != null
                        && node(ctx, EsAbilityGraphNodes.CanActivateAbility.class) != null
                        && node(ctx, EsAbilityGraphNodes.ReturnNode.class) != null && literal(ctx) != null);
        EsUiTest.collapseScene(s, AbilityCanActivateScenario::view);
        // into the visible canvas, clear of the panels in its corners — see ScriptEventParamsScenario
        s.step("bring the nodes into the visible canvas", ctx -> {
            GraphView view = canvas(ctx);
            var container = view.getContentViewContainer();
            node(ctx, EsAbilityGraphNodes.CanActivateAbility.class).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 380f, view.getPositionY() + 120f)));
            node(ctx, EsAbilityGraphNodes.ReturnNode.class).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 900f, view.getPositionY() + 120f)));
            literal(ctx).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 380f, view.getPositionY() + 420f)));
            view.clearAllSelected();
        }).settleMs(500);

        s.check("the canvas's menu offers Can Activate Ability", ctx -> {
            if (!(canvas(ctx) instanceof ScriptGraphView menu) || menu.itemLibrary.nodeTree.getRoot() == null) {
                ctx.log("the ability's canvas is not the script canvas");
                return false;
            }
            String title = Component.translatable("es_ability_can_activate").getString();
            TreeNode<ItemLibraryItem, Void> root = menu.itemLibrary.nodeTree.getRoot();
            for (ITreeNode<ItemLibraryItem, Void> entry : root.flatten()) {
                if (entry.getKey() != null && title.equals(entry.getKey().getDisplayName().getString())) {
                    return true;
                }
            }
            ctx.log("no '" + title + "' in the menu");
            return false;
        });
        s.check("the entry draws its Handle", ctx ->
                portElement(ctx, node(ctx, EsAbilityGraphNodes.CanActivateAbility.class), "handle", true) != null);
        s.check("⭐ Relevant Tags draws the tag container's picker on the Return Node", ctx -> {
            PortElement pin = portElement(ctx, node(ctx, EsAbilityGraphNodes.ReturnNode.class),
                    EsAbilityGraphNodes.ReturnNode.RELEVANT_TAGS, false);
            int pickers = pin == null ? 0 : collect(pin, GameplayTagContainerConfigurator.class).size();
            ctx.log("tag container pickers on the pin: " + pickers);
            return pickers == 1;
        }).screenshot("ability_can_activate_return_node");

        EsUiTest.drag(s, "drag Make Literal Gameplay Tag Container's result onto Relevant Tags",
                ctx -> connector(ctx, literal(ctx), MemberNodes.RESULT, true),
                ctx -> connector(ctx, node(ctx, EsAbilityGraphNodes.ReturnNode.class),
                        EsAbilityGraphNodes.ReturnNode.RELEVANT_TAGS, false));
        s.waitUntil("⭐ a tag container is wired into Relevant Tags", ctx -> fedBy(
                        node(ctx, EsAbilityGraphNodes.ReturnNode.class).getInputsById()
                                .get(EsAbilityGraphNodes.ReturnNode.RELEVANT_TAGS), literal(ctx)))
                .screenshot("ability_can_activate_wired");

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the ability back out of the library", ctx -> {
            var provider = EsUiTest.fileProvider(AbilityResource.INSTANCE);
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

    /**
     * <pre>
     *   [Activate Ability]
     *   [Can Activate Ability] → Return Node          Make Literal Gameplay Tag Container
     * </pre>
     */
    private static CompoundTag fixture() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel asked = GraphAuthoring.addNode(model, EsAbilityGraphNodes.CanActivateAbility.class, new Vector2f(0, 300));
        NodeModel answer = GraphAuthoring.addNode(model, EsAbilityGraphNodes.ReturnNode.class, new Vector2f(400, 300));
        GraphAuthoring.wire(model, asked, "next", answer, "trigger");
        GraphAuthoring.addFunction(model, GameplayTagLibrary.class, LITERAL, new Vector2f(0, 600));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    @Nullable
    private static AbilityEditorView view(TestContext ctx) {
        var editor = EsUiTest.editor(ctx);
        if (editor == null) {
            return null;
        }
        for (var view : editor.rootWindow.getAllViews()) {
            if (view instanceof AbilityEditorView ability) {
                return ability;
            }
        }
        return null;
    }

    @Nullable
    private static GraphView canvas(TestContext ctx) {
        AbilityEditorView view = view(ctx);
        return view == null ? null : view.graphEditor().getCurrentView();
    }

    /** The node of this class on the canvas. */
    @Nullable
    private static NodeModel node(TestContext ctx, Class<?> type) {
        GraphView canvas = canvas(ctx);
        if (canvas == null) {
            return null;
        }
        for (var node : canvas.getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && type.isInstance(custom.getNode())
                    && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    /** Make Literal Gameplay Tag Container, on the canvas. */
    @Nullable
    private static NodeModel literal(TestContext ctx) {
        GraphView canvas = canvas(ctx);
        if (canvas == null) {
            return null;
        }
        for (var node : canvas.getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof MemberNodes.CallFunction call
                    && call.member() != null && LITERAL.equals(call.member().name()) && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    /** The drawn port of a node, or null. */
    @Nullable
    private static PortElement portElement(TestContext ctx, @Nullable NodeModel node, String port, boolean output) {
        GraphView canvas = canvas(ctx);
        if (canvas == null || node == null) {
            return null;
        }
        PortModel model = output ? node.getOutputsById().get(port) : node.getInputsById().get(port);
        for (PortElement element : collect(canvas, PortElement.class)) {
            if (model != null && element.getModel() == model) {
                return element;
            }
        }
        return null;
    }

    /** The dot a wire is dragged from or dropped on, for one of a node's ports. */
    private static float[] connector(TestContext ctx, NodeModel node, String port, boolean output) {
        PortElement element = portElement(ctx, node, port, output);
        ctx.require(port + " is drawn", element != null);
        return ScriptMembersScenario.centre(element.getConnector().getWireDragParts().findFirst().orElseThrow());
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
