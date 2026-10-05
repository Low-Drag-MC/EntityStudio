package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilityEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.script.ScriptGraphView;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PlayMontageAndWaitTask;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.MemberDocs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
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
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>An ability's own montage calls, as an author meets them</b> (doc 33 §35.31 C): Get Current Montage, Montage Jump To
 * Section, Montage Set Next Section Name and Montage Stop are in the ability canvas's menu; the three that act are the
 * run's own — no target pin, as an ability's End Ability has none; and what Get Current Montage hands back is a montage,
 * which wires into Play Montage And Wait's.
 *
 * <p>What they do is {@code AbilityMontageGameTest}'s; this is the editor.
 */
@LDLRegisterClient(name = "es_ability_montage_nodes", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AbilityMontageNodesScenario implements UIScenario {

    private static final String ASSET = "UiTestAbilityMontage";
    private static final String CURRENT = ScriptMembers.ref(AbilityActivation.class, "getCurrentMontage");
    private static final String JUMP = ScriptMembers.ref(AbilityActivation.class, "montageJumpToSection");
    private static final String NEXT = ScriptMembers.ref(AbilityActivation.class, "montageSetNextSectionName");
    private static final String STOP = ScriptMembers.ref(AbilityActivation.class, "montageStop");
    private static final String PLAY = ScriptMembers.ref(PlayMontageAndWaitTask.class, "playMontageAndWait");
    /**
     * The menu folder an ability's own members are in — its class's category. ⚠️ Looked for there: the animation
     * blueprint's Montage Jump To Section and Montage Stop carry the same titles, in its own folder.
     */
    private static final String ABILITY_FOLDER = "es_ability_graph";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "ability").guiScale(2).scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("write an ability that plays a montage and steers it, and open it", ctx -> EsUiTest.addAndOpen(
                        ctx, AbilityResource.INSTANCE, ASSET, AbilityCodec.write(AbilityDef.of("", fixture()))))
                .waitUntil("the ability editor is open on it", ctx -> canvas(ctx) != null && call(ctx, CURRENT) != null
                        && call(ctx, JUMP) != null && call(ctx, STOP) != null && call(ctx, PLAY) != null);
        EsUiTest.collapseScene(s, AbilityMontageNodesScenario::view);
        // into the visible canvas, clear of the panels in its corners — see ScriptEventParamsScenario. ⚠️ The settle is the
        // wait after the step that follows it: half a second for the moved nodes to lay out
        s.settleMs(500).step("bring the nodes into the visible canvas", ctx -> {
            GraphView view = canvas(ctx);
            var container = view.getContentViewContainer();
            call(ctx, CURRENT).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 380f, view.getPositionY() + 120f)));
            call(ctx, PLAY).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 900f, view.getPositionY() + 120f)));
            call(ctx, JUMP).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 380f, view.getPositionY() + 420f)));
            call(ctx, STOP).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 900f, view.getPositionY() + 520f)));
            view.clearAllSelected();
        });

        for (String member : List.of(CURRENT, JUMP, NEXT, STOP)) {
            s.check("the canvas's menu offers the ability's own " + member, ctx -> inMenu(ctx, member));
        }
        s.check("⭐ Montage Jump To Section is the run's own: the section, and no target", ctx -> {
            List<String> inputs = inputs(call(ctx, JUMP));
            ctx.log("Montage Jump To Section: " + inputs);
            return inputs.equals(List.of(MemberNodes.TRIGGER, "sectionName"));
        });
        s.check("and Montage Stop: its blend-out, and no target", ctx -> {
            List<String> inputs = inputs(call(ctx, STOP));
            ctx.log("Montage Stop: " + inputs);
            return inputs.equals(List.of(MemberNodes.TRIGGER, "overrideBlendOutTime"));
        });
        s.check("Get Current Montage is pure: a montage out, nothing to run", ctx -> {
            NodeModel current = call(ctx, CURRENT);
            ctx.log("Get Current Montage: in " + inputs(current) + ", out " + current.getOutputsById().keySet());
            return inputs(current).isEmpty() && current.getOutputsById().containsKey(MemberNodes.RESULT)
                    && !current.getOutputsById().containsKey(MemberNodes.NEXT);
        }).screenshot("ability_montage_nodes");

        EsUiTest.drag(s, "drag Get Current Montage's montage onto Play Montage And Wait's",
                ctx -> connector(ctx, call(ctx, CURRENT), MemberNodes.RESULT, true),
                ctx -> connector(ctx, call(ctx, PLAY), "montageToPlay", false));
        s.waitUntil("⭐ the ability's current montage is wired into what it plays", ctx -> fedBy(
                        call(ctx, PLAY).getInputsById().get("montageToPlay"), call(ctx, CURRENT)))
                .screenshot("ability_montage_nodes_wired");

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
     *   [Activate Ability] → Play Montage And Wait        Get Current Montage
     *   Montage Jump To Section                            Montage Stop
     * </pre>
     */
    private static CompoundTag fixture() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel play = GraphAuthoring.addFunction(model, PlayMontageAndWaitTask.class, "playMontageAndWait",
                new Vector2f(400, 0));
        GraphAuthoring.wire(model, activate, "next", play, "trigger");
        GraphAuthoring.addFunction(model, AbilityActivation.class, "getCurrentMontage", new Vector2f(0, 300));
        GraphAuthoring.addFunction(model, AbilityActivation.class, "montageJumpToSection", new Vector2f(0, 600));
        GraphAuthoring.addFunction(model, AbilityActivation.class, "montageStop", new Vector2f(400, 600));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Whether the menu has the ability's own member — by its title, in the ability's own folder. */
    private static boolean inMenu(TestContext ctx, String member) {
        if (!(canvas(ctx) instanceof ScriptGraphView menu) || menu.itemLibrary.nodeTree.getRoot() == null) {
            ctx.log("the ability's canvas is not the script canvas");
            return false;
        }
        String title = MemberDocs.title(ScriptMembers.function(member)).getString();
        TreeNode<ItemLibraryItem, Void> root = menu.itemLibrary.nodeTree.getRoot();
        for (ITreeNode<ItemLibraryItem, Void> entry : root.flatten()) {
            ITreeNode<ItemLibraryItem, Void> folder = entry.getParent();
            if (entry.getKey() != null && title.equals(entry.getKey().getDisplayName().getString()) && folder != null
                    && folder.getKey() != null && ABILITY_FOLDER.equals(folder.getKey().getPath())) {
                return true;
            }
        }
        ctx.log("no '" + title + "' in the ability's folder of the menu");
        return false;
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

    /** The node of the member {@code ref} names on the canvas — a call, or a task's. */
    @Nullable
    private static NodeModel call(TestContext ctx, String ref) {
        GraphView canvas = canvas(ctx);
        if (canvas == null) {
            return null;
        }
        for (var node : canvas.getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof MemberNodes.MemberNode<?> member
                    && ref.equals(member.memberRef()) && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    /** A node's inputs, in the order it draws them. */
    private static List<String> inputs(@Nullable NodeModel node) {
        List<String> ids = new ArrayList<>();
        if (node != null) {
            for (PortModel port : node.getInputsByDisplayOrder()) {
                ids.add(port.getPortId());
            }
        }
        return ids;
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
