package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendProfileOptions;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode;
import com.lowdragmc.entitystudio.gui.editor.canvas.BoxElement;
import com.lowdragmc.entitystudio.gui.editor.canvas.BoxGraphCanvas;
import com.lowdragmc.entitystudio.gui.editor.configurator.BlendOptionSelector;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveFieldConfigurator;
import com.lowdragmc.entitystudio.gui.editor.curve.HeldCurve;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.ElementRenameColorCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.GraphCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.UndoableGraphCommand;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.WireCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.util.RenameColorConfigurableHelper;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.GraphElementModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The Unreal-style state machine canvas (design decision: option B) — the {@link BoxGraphCanvas} over a state machine's
 * graph model: states are its {@link StateNodeModel}s and the Entry pill, arrows its wires. The entry wire is a plain arrow;
 * every state-to-state wire is a transition marker on its pair's shared line. Click selects (properties land in the
 * blueprint's graph's own inspector panel), double-click on a marker dives into its rule graph and on a state into its
 * body, right-click opens its menu.
 *
 * <p>While the blueprint's preview runs, states glow by how much pose weight is flowing through them, and a crossfade in
 * flight lights its line, so the active state and any crossfade are visible on the graph (see {@link AnimGraphDebug}).
 */
public class StateMachineCanvas extends BoxGraphCanvas<AbstractNodeModel, WireModel> {

    private final ESAnimGraphView host;

    @Nullable
    private AnimStateMachineGraph graph;
    /** True while this canvas is itself handing the inspector a new configurable (see {@link #inspect}). */
    private boolean selfInspecting;
    /** The crossfades in flight this frame, read once before the arrows are drawn. */
    private List<AnimGraphDebug.LiveTransition> live = List.of();

    public StateMachineCanvas(ESAnimGraphView host) {
        this.host = host;
        addClass("es-sm-canvas");
    }

    public void load(AnimStateMachineGraph graph) {
        this.graph = graph;
        reloaded();
    }

    @Nullable
    private AnimStateMachineGraphModel model() {
        return graph == null ? null : (AnimStateMachineGraphModel) graph.graphModel;
    }

    // ---- the graph model, as boxes and arrows ----

    @Override
    protected boolean hasGraph() {
        return model() != null;
    }

    @Override
    protected List<AbstractNodeModel> nodes() {
        List<AbstractNodeModel> out = new ArrayList<>();
        var model = model();
        if (model == null) {
            return out;
        }
        for (AbstractNodeModel node : model.getNodeModels()) {
            if (node != null && (isState(node) || isEntryNode(node))) {
                out.add(node);
            }
        }
        return out;
    }

    @Override
    protected boolean isEntry(AbstractNodeModel node) {
        return isEntryNode(node);
    }

    @Override
    protected UUID idOf(AbstractNodeModel node) {
        return node.getUid();
    }

    @Override
    protected Vector2f positionOf(AbstractNodeModel node) {
        return node.getPosition();
    }

    @Override
    protected void setPositionOf(AbstractNodeModel node, Vector2f position) {
        node.setPosition(position);
    }

    @Override
    protected BoxElement<AbstractNodeModel> createBox(AbstractNodeModel node) {
        return new StateBoxElement(this, node, isEntryNode(node));
    }

    @Override
    protected List<WireModel> links() {
        List<WireModel> out = new ArrayList<>();
        var model = model();
        if (model == null) {
            return out;
        }
        for (WireModel wire : model.getWireModels()) {
            if (wire != null
                    && wire.getFromPort() != null
                    && wire.getToPort() != null
                    && isBox(wire.getFromPort().getNodeModel())
                    && isBox(wire.getToPort().getNodeModel())) {
                out.add(wire);
            }
        }
        return out;
    }

    @Override
    protected UUID idOfLink(WireModel wire) {
        return wire.getUid();
    }

    @Override
    protected AbstractNodeModel fromOf(WireModel wire) {
        return wire.getFromPort().getNodeModel();
    }

    @Override
    protected AbstractNodeModel toOf(WireModel wire) {
        return wire.getToPort().getNodeModel();
    }

    /** Entry → first state: a single line with a mid arrow (Entry has one wire). */
    @Override
    protected boolean isPlainArrow(WireModel wire) {
        return !(isState(fromOf(wire)) && isState(toOf(wire)));
    }

    private static boolean isBox(@Nullable AbstractNodeModel node) {
        return node != null && (isState(node) || isEntryNode(node));
    }

    private static boolean isState(AbstractNodeModel node) {
        return node instanceof StateNodeModel;
    }

    private static boolean isEntryNode(AbstractNodeModel node) {
        return node instanceof ICustomNodeModel custom && custom.getNode() instanceof EntryEditorNode;
    }

    // ---- selection ----

    public void selectState(@Nullable AbstractNodeModel node) {
        selectNode(node);
    }

    @Override
    protected void showNode(AbstractNodeModel node) {
        IConfigurable named = RenameColorConfigurableHelper.build(node, host);
        inspect(
                node instanceof StateNodeModel state
                        ? IConfigurable.create(father -> {
                            named.buildConfigurator(father);
                            father.addConfigurator(stateNotifies(state));
                        })
                        : named);
    }

    /** Unreal's state node's Events: StateEntered, StateLeft, StateFullyBlended — a notify name each. */
    private ConfiguratorGroup stateNotifies(StateNodeModel state) {
        return collapsed(
                "es.state.notifies",
                stateNotify(
                        state,
                        "es.state.entered_notify",
                        StateNodeModel::enteredNotify,
                        StateNodeModel::setEnteredNotify),
                stateNotify(state, "es.state.left_notify", StateNodeModel::leftNotify, StateNodeModel::setLeftNotify),
                stateNotify(
                        state,
                        "es.state.fully_blended_notify",
                        StateNodeModel::fullyBlendedNotify,
                        StateNodeModel::setFullyBlendedNotify));
    }

    private StringConfigurator stateNotify(
            StateNodeModel state,
            String key,
            Function<StateNodeModel, String> read,
            BiConsumer<StateNodeModel, String> write) {
        UUID uid = state.getUid();
        var row = new StringConfigurator(
                key,
                () -> read.apply(state),
                name -> host.dispatchCommand(new SetStateNotifyCommand(uid, write, name)),
                "",
                false);
        row.textField.setId(key.replace('.', '_'));
        row.setTips(key + ".tips");
        return row;
    }

    /** One of a state's notify names, undoable as a rename is — by the state's id, as undo rebuilds the model. */
    private static final class SetStateNotifyCommand extends UndoableGraphCommand {
        private static final Component NAME = Component.translatable("es.state.notifies");
        private final UUID state;
        private final BiConsumer<StateNodeModel, String> write;
        private final String name;

        SetStateNotifyCommand(UUID state, BiConsumer<StateNodeModel, String> write, String name) {
            this.state = state;
            this.write = write;
            this.name = name;
        }

        @Override
        public Component getCommandName() {
            return NAME;
        }

        @Override
        public void execute() {
            if (graphModel.getModel(state) instanceof StateNodeModel target) {
                write.accept(target, name);
            }
        }
    }

    @Override
    protected void showLink(WireModel wire) {
        inspect(transitionConfigurable(wire));
    }

    @Override
    protected void showNothing() {
        inspect(null);
    }

    /**
     * Routes an inspectable into the graph view's own inspector panel — the same one stock node
     * selection uses, so a state or transition is inspected exactly where a node would be, and the
     * blueprint's Details pane is left to the document (variables / basic settings / preview
     * values). Two panes taking turns owning one selection is what made this feel messy.
     *
     * <p>The {@code onClose} hook is the other half: whoever takes the inspector over next — or
     * clears it — drops our selection with it, so the canvas never keeps a highlight for something
     * the inspector is no longer showing. Our OWN switch between two states/transitions is exempt
     * ({@link #selfInspecting}); the new selection is written right after the call.
     */
    private void inspect(@Nullable IConfigurable configurable) {
        selfInspecting = true;
        try {
            if (configurable == null) {
                host.inspector.clear();
            } else {
                host.inspector.inspect(configurable, null, this::onInspectorTakenOver);
            }
        } finally {
            selfInspecting = false;
        }
    }

    private void onInspectorTakenOver() {
        if (!selfInspecting) {
            dropSelection();
        }
    }

    /**
     * The transition's properties, which live as options on its rule graph's fixed Result node
     * (design doc 06 §6.1) — the wire itself carries no model of its own.
     */
    @Nullable
    private IConfigurable transitionConfigurable(WireModel wire) {
        var model = model();
        GraphModel rule = model == null ? null : model.ruleGraphFor(wire.getUid());
        NodeModel resultModel = rule == null ? null : findRuleResult(rule);
        if (resultModel == null
                || !(((ICustomNodeModel) resultModel).getNode() instanceof RuleResultEditorNode result)) {
            return null;
        }
        String title = stateName(wire.getFromPort()) + " → " + stateName(wire.getToPort());
        return IConfigurable.create(father -> {
            ConfiguratorGroup group = new ConfiguratorGroup(title, false);
            group.addConfigurator(new NumberConfigurator(
                            "es.transition.duration",
                            () -> result.readFloatOption("duration", 0.2f),
                            value -> AnimEditorNode.writeOption(resultModel, "duration", value.floatValue()),
                            0.2f,
                            false)
                    .setWheel(0.05f));
            group.addConfigurator(new BooleanConfigurator(
                    "es.transition.has_exit_time",
                    () -> result.readBoolOption("hasExitTime", false),
                    value -> AnimEditorNode.writeOption(resultModel, "hasExitTime", value),
                    false,
                    false));
            group.addConfigurator(new NumberConfigurator(
                            "es.transition.exit_time",
                            () -> result.readFloatOption("exitTime", 0.9f),
                            value -> AnimEditorNode.writeOption(resultModel, "exitTime", value.floatValue()),
                            0.9f,
                            false)
                    .setWheel(0.05f));
            // Unreal's BlendMode (AnimStateTransitionNode.h:45-46) — the shape of the crossfade.
            // ⚠️ Before this row existed every transition was linear, including the ones authored
            // expecting Unreal's default, which is HermiteCubic.
            //
            // The rows under it are the chosen mode's own — Custom's curve, under Custom only — and
            // every entry is drawn as its shape: see BlendOptionSelector.
            // Unreal's CustomBlendCurve slot (AnimStateTransitionNode.h:48-49), held as its text on
            // the Result node (doc 53)
            HeldCurve blendCurve = HeldCurve.ofText(
                    () -> result.readStringOption("curve", ""),
                    text -> AnimEditorNode.writeOption(resultModel, "curve", text));
            var blendMode = BlendOptionSelector.create(
                    "es.transition.blend_mode",
                    () -> AlphaBlendOption.parse(
                            result.readStringOption("blendMode", AlphaBlendOption.DEFAULT.name()),
                            AlphaBlendOption.DEFAULT),
                    value -> AnimEditorNode.writeOption(resultModel, "blendMode", value.name()),
                    AlphaBlendOption.DEFAULT,
                    false,
                    EnumAccessor::getEnumDisplayKey,
                    blendCurve,
                    () -> {
                        var editor = new CurveFieldConfigurator(
                                "es.transition.blend_curve", blendCurve::get, blendCurve::set);
                        editor.setId("es_transition_blend_curve");
                        editor.setTips("es.transition.blend_curve.tips");
                        return editor;
                    });
            blendMode.selector.setId("es_transition_blend_mode");
            blendMode.setTips("es.transition.blend_mode.tips");
            group.addConfigurator(blendMode);
            // Unreal's per-bone transition (AnimNode_StateMachine.h:68). Blank = the ordinary
            // whole-skeleton crossfade, which is what every transition did before this existed.
            var blendProfile = BlendProfileOptions.selector(
                    "es.transition.blend_profile",
                    result,
                    () -> result.readStringOption("blendProfile", ""),
                    name -> AnimEditorNode.writeOption(resultModel, "blendProfile", name),
                    BlendProfileMode.TIME_FACTOR);
            blendProfile.selector.setId("es_transition_blend_profile");
            group.addConfigurator(blendProfile);
            group.addConfigurator(new NumberConfigurator(
                            "es.transition.priority",
                            () -> result.readIntOption("priority", 0),
                            value -> AnimEditorNode.writeOption(resultModel, "priority", value.intValue()),
                            0,
                            false)
                    .setWheel(1));
            // when this transition may fire at all
            // Unreal's bDisabled (AnimStateTransitionNode.h:103-104): not compiled at all
            var disabled = new BooleanConfigurator(
                    "es.transition.disabled",
                    () -> result.readBoolOption("disabled", false),
                    value -> AnimEditorNode.writeOption(resultModel, "disabled", value),
                    false,
                    false);
            disabled.toggle.setId("es_transition_disabled");
            disabled.setTips("es.transition.disabled.tips");
            // Unreal's MinTimeBeforeReentry (AnimStateTransitionNode.h:73-74): negative = off
            var reentry = new NumberConfigurator(
                            "es.transition.min_time_before_reentry",
                            () -> result.readFloatOption("minTimeBeforeReentry", -1f),
                            value ->
                                    AnimEditorNode.writeOption(resultModel, "minTimeBeforeReentry", value.floatValue()),
                            -1f,
                            false)
                    .setWheel(0.05f);
            reentry.textField.setId("es_transition_min_time_before_reentry");
            reentry.setTips("es.transition.min_time_before_reentry.tips");
            group.addConfigurator(collapsed("es.transition.rules", disabled, reentry));
            // Unreal's TransitionStart / TransitionEnd / TransitionInterrupt
            // (AnimStateTransitionNode.h:81-92): a notify name, delivered to the Event Graph's
            // On Anim Notify exactly as a clip's named notify
            var startNotify = new StringConfigurator(
                    "es.transition.start_notify",
                    () -> result.readStringOption("startNotify", ""),
                    value -> AnimEditorNode.writeOption(resultModel, "startNotify", value),
                    "",
                    false);
            startNotify.textField.setId("es_transition_start_notify");
            startNotify.setTips("es.transition.start_notify.tips");
            var endNotify = new StringConfigurator(
                    "es.transition.end_notify",
                    () -> result.readStringOption("endNotify", ""),
                    value -> AnimEditorNode.writeOption(resultModel, "endNotify", value),
                    "",
                    false);
            endNotify.textField.setId("es_transition_end_notify");
            endNotify.setTips("es.transition.end_notify.tips");
            var interruptNotify = new StringConfigurator(
                    "es.transition.interrupt_notify",
                    () -> result.readStringOption("interruptNotify", ""),
                    value -> AnimEditorNode.writeOption(resultModel, "interruptNotify", value),
                    "",
                    false);
            interruptNotify.textField.setId("es_transition_interrupt_notify");
            interruptNotify.setTips("es.transition.interrupt_notify.tips");
            group.addConfigurator(collapsed("es.transition.notifies", startNotify, endNotify, interruptNotify));
            father.addConfigurator(group);
        });
    }

    /**
     * A collapsed sub-header holding {@code rows} — one line until it is clicked open.
     *
     * <p>Unreal files the same settings under details categories; here it is also what keeps the
     * pane usable, since it is a corner overlay rather than a full-height details panel. The
     * header's id is the group's, so a test can click it open.
     */
    private static ConfiguratorGroup collapsed(
            String nameKey, com.lowdragmc.lowdraglib2.configurator.ui.Configurator... rows) {
        ConfiguratorGroup group = new ConfiguratorGroup(nameKey, true);
        // ⚠️ the "_group" suffix, not the bare key: the row inside a one-row group is named after
        // the same thing, and two elements answering one selector is a query that picks either
        group.setId(nameKey.replace('.', '_') + "_group");
        group.addConfigurators(rows);
        return group;
    }

    @Nullable
    private static NodeModel findRuleResult(GraphModel rule) {
        for (AbstractNodeModel node : rule.getNodeModels()) {
            if (node instanceof NodeModel nodeModel
                    && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RuleResultEditorNode) {
                return nodeModel;
            }
        }
        return null;
    }

    private static String stateName(@Nullable PortModel port) {
        var node = port == null ? null : port.getNodeModel();
        if (node == null) {
            return "?";
        }
        return node.getTitle() == null ? "State" : node.getTitle().getString();
    }

    // ---- interaction: dives, menus, drops ----

    @Override
    protected boolean openNode(AbstractNodeModel node) {
        return diveIntoState(node);
    }

    public boolean diveIntoState(AbstractNodeModel node) {
        if (!(node instanceof StateNodeModel state)) {
            return false;
        }
        GraphEditorView editorView = getFirstAncestorOfType(GraphEditorView.class);
        if (editorView == null) {
            return false;
        }
        editorView.enterSubgraph(state);
        return true;
    }

    @Override
    protected void openLink(WireModel wire) {
        host.diveIntoRule(wire);
    }

    /**
     * Whether the graph may not be changed from here — the graph view's flag, which this canvas (a plain
     * canvas, not the framework's graph view) does not carry itself. Every gesture that would edit asks
     * it: the framework refuses commands, but a state's position and a created state are written
     * straight to the model.
     */
    @Override
    public boolean isReadOnly() {
        return host.isReadOnly();
    }

    @Override
    protected void fillLinkMenu(TreeBuilder.Menu menu, WireModel target) {
        // read-only still looks at a rule; it only offers nothing that would change one
        menu.leaf("es.menu.edit_rule", () -> host.diveIntoRule(target));
        if (!isReadOnly()) {
            menu.leaf(
                    "es.menu.delete_transition",
                    () -> host.dispatchCommand(new GraphCommands.DeleteElementsCommand(List.of(target))));
        }
    }

    @Override
    protected void fillCanvasMenu(TreeBuilder.Menu menu, Vector2f world) {
        if (!isReadOnly()) {
            float wx = world.x, wy = world.y;
            menu.leaf("es.menu.add_state", () -> host.addStateAt(new Vector2f(wx, wy)));
        }
    }

    @Override
    protected void fillNodeMenu(TreeBuilder.Menu menu, AbstractNodeModel node) {
        if (isReadOnly()) {
            return; // rename and delete, both of which a read-only graph refuses
        }
        menu.leaf("es.menu.rename_state", () -> renameState(node));
        menu.leaf(
                "es.menu.delete_state",
                () -> host.dispatchCommand(new GraphCommands.DeleteElementsCommand(List.of(node))));
    }

    private void renameState(AbstractNodeModel node) {
        String current = node.getTitle() == null ? "State" : node.getTitle().getString();
        Dialog.stringEditorDialog(
                        "es.menu.rename_state",
                        current,
                        name -> name != null && !name.isBlank(),
                        name -> host.dispatchCommand(
                                new ElementRenameColorCommands.RenameElementCommand(node, name.trim())))
                .show(this);
    }

    /**
     * Dropping an animation clip here creates a state that plays it — the state machine level's
     * form of "drag an animation into the graph" (a state machine holds no pose nodes itself).
     */
    @Override
    protected boolean drop(Object payload, Vector2f world) {
        var model = model();
        String ref = AnimAssetNodes.clipRefOf(payload);
        boolean blendSpace = false;
        if (ref == null) {
            ref = AnimAssetNodes.blendSpaceRefOf(payload);
            blendSpace = ref != null;
        }
        if (model == null || ref == null) {
            return false;
        }
        AnimAssetNodes.createStateForAsset(
                model,
                ref,
                new Vector2f(world.x - BoxElement.STATE_W / 2, world.y - BoxElement.STATE_H / 2),
                blendSpace);
        return true;
    }

    // ---- structural edits ----

    @Override
    protected void createLink(AbstractNodeModel fromNode, AbstractNodeModel toNode) {
        PortModel fromPort = findPort(fromNode, "out", false);
        PortModel toPort = findPort(toNode, "in", true);
        if (fromPort == null || toPort == null) {
            return;
        }
        if (isEntryNode(fromNode)) {
            // Entry has exactly one target: retarget by dropping its previous wires first
            List<GraphElementModel> stale = new ArrayList<>();
            for (WireModel wire : links()) {
                if (wire.getFromPort().getNodeModel() == fromNode) {
                    stale.add(wire);
                }
            }
            if (!stale.isEmpty()) {
                host.dispatchCommand(new GraphCommands.DeleteElementsCommand(stale));
            }
        }
        host.dispatchCommand(new WireCommands.CreateWireCommand(toPort, fromPort));
    }

    @Nullable
    private static PortModel findPort(AbstractNodeModel node, String portId, boolean input) {
        if (!(node instanceof NodeModel nodeModel)) {
            return null;
        }
        for (PortModel port : input ? nodeModel.getInputsByDisplayOrder() : nodeModel.getOutputsByDisplayOrder()) {
            if (portId.equals(port.getPortId())) {
                return port;
            }
        }
        return null;
    }

    /**
     * Whether this transition is switched off — the {@code disabled} option on its rule graph's
     * Result node, the one the compiler refuses to bake.
     *
     * <p>Read per frame rather than cached: the switch is a row in the inspector, and a graph that
     * went on drawing a live transition until something else invalidated it would be worse than
     * the two map lookups this costs.
     */
    @Override
    public boolean isLinkDisabled(WireModel wire) {
        var model = model();
        GraphModel rule = model == null ? null : model.ruleGraphFor(wire.getUid());
        NodeModel resultModel = rule == null ? null : findRuleResult(rule);
        return resultModel instanceof ICustomNodeModel custom
                && custom.getNode() instanceof RuleResultEditorNode result
                && result.readBoolOption("disabled", false);
    }

    public boolean isDisabled(WireModel wire) {
        return isLinkDisabled(wire);
    }

    /** How many transitions are drawn switched off — what a test asks instead of reading pixels. */
    public int disabledTransitionCount() {
        return disabledLinkCount();
    }

    /** The first state's box — what the screenshot test hovers to check the frame really is the transition-drag zone. */
    @Nullable
    public StateBoxElement firstStateBox() {
        return (StateBoxElement) firstBox();
    }

    // ---- live preview feedback (states glow with the pose weight flowing through them) ----

    /** A state's share of its machine and how long it has run, or null — what its popup says. */
    @Nullable
    public AnimGraphDebug.LiveState liveState(AbstractNodeModel node) {
        return AnimGraphDebug.stateOf(AnimGraphDebug.instanceOf(this), node.getUid());
    }

    /** Read once a frame, not per pair: the same answer for every line on the canvas. */
    @Override
    protected void beginDrawingLinks() {
        live = liveTransitions();
    }

    /**
     * The crossfades in flight in this machine, oldest first — read off any of its states, since the
     * compiled graph knows each state's machine.
     */
    public List<AnimGraphDebug.LiveTransition> liveTransitions() {
        AnimGraphInstance instance = AnimGraphDebug.instanceOf(this);
        if (instance == null || model() == null) {
            return List.of();
        }
        for (AbstractNodeModel node : nodes()) {
            if (isState(node)) {
                return AnimGraphDebug.transitionsOf(instance, node.getUid());
            }
        }
        return List.of();
    }

    /**
     * How far a transition wire's crossfade has got, or {@code -1} when it is not running — matched by
     * the two states it joins and its direction, so two transitions between the same pair the same way
     * light up together (Unreal lights the one transition node; we draw the pair as one line).
     */
    @Override
    protected float linkProgress(WireModel wire) {
        if (live.isEmpty()) {
            return -1f;
        }
        UUID from = wire.getFromPort().getNodeModel().getUid();
        UUID to = wire.getToPort().getNodeModel().getUid();
        float alpha = -1f;
        for (AnimGraphDebug.LiveTransition transition : live) {
            if (transition.from().equals(from) && transition.to().equals(to)) {
                alpha = Math.max(alpha, transition.alpha());
            }
        }
        return alpha;
    }
}
