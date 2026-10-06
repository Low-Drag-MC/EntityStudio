package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilityEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.script.ScriptGraphView;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PlayAnimAndWaitTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.RepeatTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.SpawnActorTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.StartAbilityStateTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.VisualizeTargetingTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAttributeChangeRatioThresholdTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAttributeChangeThresholdTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitDelayTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagCountChangedTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagQueryTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitMovementModeChangeTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitVelocityChangeTask;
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
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * <b>The rest of an ability's Blueprint surface, as an author meets it</b> (doc 33 §35.35): Activate Ability From Event and
 * Edit Spec Values are entries in the ability canvas's menu, drawing the event and the spec they hand over; Is Locally
 * Controlled and Has Authority are branches — one wire in, True and False out — as Unreal's {@code ExpandBoolAsExecs} are;
 * Is Active's ability is a pin that, left unwired, is the ability asking; and the spec Edit Spec Values hands over wires
 * into what fills a spec in.
 *
 * <p>What they do is {@code AbilitySurfaceGameTest}'s; this is the editor.
 */
@LDLRegisterClient(name = "es_ability_surface_nodes", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AbilitySurfaceNodesScenario implements UIScenario {

    private static final String ASSET = "UiTestAbilitySurface";
    private static final String ASSIGN = ScriptMembers.ref(AbilitySystemLibrary.class, "assignTagSetByCallerMagnitude");
    private static final String IS_ACTIVE = ScriptMembers.ref(AbilitySystemLibrary.class, "isGameplayAbilityActive");
    private static final String END = ScriptMembers.ref(AbilityActivation.class, "endAbility");
    private static final String ACTOR_INFO = ScriptMembers.ref(AbilityActivation.class, "getActorInfo");
    private static final String SOURCE_OBJECT = ScriptMembers.ref(AbilityActivation.class, "getCurrentSourceObject");
    /**
     * The menu folder the ability's entries and its own members are in. ⚠️ Looked for there: a script's Is Locally
     * Controlled carries the same title, in its own folder.
     */
    private static final String ABILITY_FOLDER = "es_ability_graph";
    /** The menu folder the ability tasks are in. */
    private static final String TASK_FOLDER = "es_ability_task";
    /** The ability's End Ability State (doc 33 §37.5). */
    private static final String END_STATE = ScriptMembers.ref(AbilityActivation.class, "endAbilityState");
    /** The tasks doc 33 §37.1, §37.5 and §37.9 add (37a1, 37a2, 37a3). */
    private static final List<String> TASKS = List.of(
            ScriptMembers.ref(PlayAnimAndWaitTask.class, "playAnimAndWait"),
            ScriptMembers.ref(StartAbilityStateTask.class, "startAbilityState"),
            ScriptMembers.ref(SpawnActorTask.class, "spawnActor"),
            ScriptMembers.ref(VisualizeTargetingTask.class, "visualizeTargeting"),
            ScriptMembers.ref(VisualizeTargetingTask.class, "visualizeTargetingUsingActor"),
            ScriptMembers.ref(WaitDelayTask.class, "waitDelay"),
            ScriptMembers.ref(RepeatTask.class, "repeatAction"),
            ScriptMembers.ref(WaitAttributeChangeThresholdTask.class, "waitForAttributeChangeThreshold"),
            ScriptMembers.ref(WaitAttributeChangeRatioThresholdTask.class, "waitForAttributeChangeRatioThreshold"),
            ScriptMembers.ref(WaitGameplayTagCountChangedTask.class, "waitGameplayTagCountChange"),
            ScriptMembers.ref(WaitGameplayTagQueryTask.class, "waitGameplayTagQuery"),
            ScriptMembers.ref(WaitVelocityChangeTask.class, "createWaitVelocityChange"),
            ScriptMembers.ref(WaitMovementModeChangeTask.class, "createWaitMovementModeChange"));

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "ability").guiScale(2).scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("write an ability with the new entries and branches, and open it", ctx -> EsUiTest.addAndOpen(
                        ctx, AbilityResource.INSTANCE, ASSET, AbilityCodec.write(AbilityDef.of("", fixture()))))
                .waitUntil("the ability editor is open on it", ctx -> canvas(ctx) != null
                        && node(ctx, EsAbilityGraphNodes.OnActivateFromEvent.class) != null
                        && node(ctx, EsAbilityGraphNodes.EditSpecValues.class) != null
                        && node(ctx, EsAbilityGraphNodes.HasAuthority.class) != null && call(ctx, ASSIGN) != null
                        && call(ctx, END) != null && call(ctx, IS_ACTIVE) != null);
        EsUiTest.collapseScene(s, AbilitySurfaceNodesScenario::view);
        // into the visible canvas, clear of the panels in its corners — see ScriptEventParamsScenario. ⚠️ The ability editor's
        // canvas is narrow, the Details panel beside it: a right column at 860 lay under that panel, and the spec was
        // dropped on nothing. ⚠️ The settle is the wait after the step that follows it: half a second for the moved nodes
        // to lay out
        s.settleMs(500).step("bring the nodes into the visible canvas", ctx -> {
            GraphView view = canvas(ctx);
            place(view, node(ctx, EsAbilityGraphNodes.EditSpecValues.class), 200f, 60f);
            place(view, call(ctx, ASSIGN), 420f, 60f);
            place(view, node(ctx, EsAbilityGraphNodes.HasAuthority.class), 200f, 220f);
            place(view, call(ctx, END), 420f, 220f);
            place(view, node(ctx, EsAbilityGraphNodes.OnActivateFromEvent.class), 200f, 380f);
            place(view, call(ctx, IS_ACTIVE), 420f, 380f);
            view.clearAllSelected();
        });

        for (String entry : List.of("es_ability_activate_from_event", "es_ability_edit_spec_values",
                "es_ability_is_locally_controlled", "es_ability_has_authority")) {
            s.check("the canvas's menu offers " + entry, ctx -> inMenu(ctx,
                    Component.translatable(entry).getString()));
        }
        s.check("and the ability's own Get Actor Info", ctx -> inMenu(ctx,
                MemberDocs.title(ScriptMembers.function(ACTOR_INFO)).getString()));
        s.check("and its Get Current Source Object (doc 33 §36.1)", ctx -> inMenu(ctx,
                MemberDocs.title(ScriptMembers.function(SOURCE_OBJECT)).getString()));
        for (String task : TASKS) {
            s.check("and the task " + task + " (doc 33 §37)", ctx -> inMenu(ctx, TASK_FOLDER,
                    MemberDocs.title(ScriptMembers.function(task)).getString()));
        }
        s.check("and its End Ability State (doc 33 §37.5)", ctx -> inMenu(ctx,
                MemberDocs.title(ScriptMembers.function(END_STATE)).getString()));
        s.check("⭐ Activate Ability From Event draws the event it was started with", ctx ->
                portElement(ctx, node(ctx, EsAbilityGraphNodes.OnActivateFromEvent.class), "eventData", true) != null);
        s.check("⭐ Edit Spec Values draws the spec", ctx ->
                portElement(ctx, node(ctx, EsAbilityGraphNodes.EditSpecValues.class), "specHandle", true) != null);
        s.check("⭐ Has Authority is a branch: one wire in, True and False out", ctx -> {
            NodeModel branch = node(ctx, EsAbilityGraphNodes.HasAuthority.class);
            List<String> inputs = inputs(branch);
            Set<String> outputs = branch == null ? Set.of() : branch.getOutputsById().keySet();
            ctx.log("Has Authority: in " + inputs + ", out " + outputs);
            return inputs.equals(List.of("trigger")) && outputs.equals(Set.of("trueExec", "falseExec"))
                    && portElement(ctx, branch, "trueExec", true) != null
                    && portElement(ctx, branch, "falseExec", true) != null;
        });
        s.check("and Is Locally Controlled", ctx -> {
            NodeModel branch = node(ctx, EsAbilityGraphNodes.IsLocallyControlled.class);
            return inputs(branch).equals(List.of("trigger"))
                    && branch.getOutputsById().keySet().equals(Set.of("trueExec", "falseExec"));
        });
        s.check("⭐ Is Active takes the ability, and is pure", ctx -> {
            NodeModel active = call(ctx, IS_ACTIVE);
            ctx.log("Is Active: in " + inputs(active) + ", out " + active.getOutputsById().keySet());
            return inputs(active).equals(List.of("gameplayAbility"))
                    && portElement(ctx, active, "gameplayAbility", false) != null
                    && !active.getOutputsById().containsKey(MemberNodes.NEXT);
        }).screenshot("ability_surface_nodes");

        EsUiTest.drag(s, "drag Edit Spec Values' spec onto Assign Tag Set By Caller Magnitude's",
                ctx -> connector(ctx, node(ctx, EsAbilityGraphNodes.EditSpecValues.class), "specHandle", true),
                ctx -> connector(ctx, call(ctx, ASSIGN), "specHandle", false));
        s.waitUntil("⭐ the spec it hands over is wired into what fills it in", ctx -> fedBy(
                call(ctx, ASSIGN).getInputsById().get("specHandle"),
                node(ctx, EsAbilityGraphNodes.EditSpecValues.class)));
        EsUiTest.drag(s, "drag Has Authority's True onto End Ability",
                ctx -> connector(ctx, node(ctx, EsAbilityGraphNodes.HasAuthority.class), "trueExec", true),
                ctx -> connector(ctx, call(ctx, END), MemberNodes.TRIGGER, false));
        s.waitUntil("⭐ the server's run goes on to End Ability", ctx -> fedBy(
                        call(ctx, END).getInputsById().get(MemberNodes.TRIGGER),
                        node(ctx, EsAbilityGraphNodes.HasAuthority.class)))
                .screenshot("ability_surface_nodes_wired");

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
     *   [Activate Ability From Event]        Is Active
     *   [Edit Spec Values]                   Assign Tag Set By Caller Magnitude
     *   Is Locally Controlled   Has Authority   End Ability
     * </pre>
     */
    private static CompoundTag fixture() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        GraphAuthoring.addNode(model, EsAbilityGraphNodes.OnActivateFromEvent.class, new Vector2f(0, 0));
        GraphAuthoring.addNode(model, EsAbilityGraphNodes.EditSpecValues.class, new Vector2f(0, 300));
        GraphAuthoring.addNode(model, EsAbilityGraphNodes.IsLocallyControlled.class, new Vector2f(0, 600));
        GraphAuthoring.addNode(model, EsAbilityGraphNodes.HasAuthority.class, new Vector2f(300, 600));
        GraphAuthoring.addFunction(model, AbilitySystemLibrary.class, "assignTagSetByCallerMagnitude",
                new Vector2f(400, 300));
        GraphAuthoring.addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(600, 600));
        GraphAuthoring.addFunction(model, AbilitySystemLibrary.class, "isGameplayAbilityActive", new Vector2f(400, 0));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static void place(GraphView view, @Nullable NodeModel node, float x, float y) {
        if (node != null) {
            node.setPosition(view.getContentViewContainer().worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + x, view.getPositionY() + y)));
        }
    }

    /** Whether the menu has an entry of this title in the ability's own folder. */
    private static boolean inMenu(TestContext ctx, String title) {
        return inMenu(ctx, ABILITY_FOLDER, title);
    }

    private static boolean inMenu(TestContext ctx, String folderPath, String title) {
        if (!(canvas(ctx) instanceof ScriptGraphView menu) || menu.itemLibrary.nodeTree.getRoot() == null) {
            ctx.log("the ability's canvas is not the script canvas");
            return false;
        }
        TreeNode<ItemLibraryItem, Void> root = menu.itemLibrary.nodeTree.getRoot();
        for (ITreeNode<ItemLibraryItem, Void> entry : root.flatten()) {
            ITreeNode<ItemLibraryItem, Void> folder = entry.getParent();
            if (entry.getKey() != null && title.equals(entry.getKey().getDisplayName().getString()) && folder != null
                    && folder.getKey() != null && folderPath.equals(folder.getKey().getPath())) {
                return true;
            }
        }
        ctx.log("no '" + title + "' in the menu's folder " + folderPath);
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

    /** The node of the member {@code ref} names on the canvas. */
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
