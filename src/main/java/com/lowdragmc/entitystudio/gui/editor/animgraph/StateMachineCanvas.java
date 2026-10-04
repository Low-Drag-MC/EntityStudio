package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendProfileOptions;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode;
import com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.texture.SDFRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.GraphView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.ElementRenameColorCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.GraphCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.WireCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.util.RenameColorConfigurableHelper;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.GraphElementModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Unreal-style state machine canvas (design decision: option B), built on the low-level
 * {@link com.lowdragmc.lowdraglib2.gui.ui.elements.GraphView} transform canvas — pan, wheel
 * zoom, grid and scissor clipping come from the base. States are real
 * {@link StateBoxElement}s (styled/classed, absolute-positioned in the contentRoot); only the
 * transition graphics are custom-drawn here, in {@code drawBackgroundAdditional} — which runs
 * before children render, so they naturally sit under the boxes.
 *
 * <p><b>Transitions.</b> Every pair of states shares ONE line, however many transitions run
 * between them, and each transition is a small round arrow marker placed beside that line —
 * pointing the way it travels, with the two directions on opposite sides (exactly Unreal's state
 * machine graph). The markers are the handles: click selects (properties land in the blueprint's
 * graph's own inspector panel), double-click dives into its rule graph, right-click opens its menu.
 * The previous one-line-per-transition layout became unreadable as soon as a pair had more than
 * a single rule.
 *
 * <p>While the blueprint's preview runs, states glow by how much pose weight is flowing through
 * them, so the active state and any crossfade are visible on the graph (see {@link AnimGraphDebug}).
 */
public class StateMachineCanvas extends GraphView {

    private static final float ENTRY_ARROW_OFFSET = 6;
    private static final float ARROW_HIT = 5;
    private static final int ARROW_COLOR = 0xFFB8B8B8;
    /** A crossfade running along the line — the state boxes' live green, so the two read as one thing. */
    private static final int ACTIVE_TRANSITION_COLOR = 0xFF50C878;
    private static final int ENTRY_ARROW_COLOR = 0xFF8A8A8A;
    private static final int SELECTED_COLOR = 0xFFFF8800;
    /** A transition that is switched off: dimmer than the entry arrow, which is already quiet. */
    private static final int DISABLED_COLOR = 0xFF5A5A5A;
    /** Public because the screenshot test counts pixels of exactly this fill. */
    public static final int DISABLED_FILL = 0xFF6E6E6E;
    /** Transition marker: radius, distance from the shared line, spacing between siblings. */
    private static final float MARKER_RADIUS = 7;
    private static final float MARKER_OFFSET = 11;
    private static final float MARKER_SPACING = 19;
    private static final int MARKER_FILL = 0xFFDCDCDC;
    private static final int MARKER_BORDER = 0xFF2A2A2A;
    private static final int MARKER_GLYPH = 0xFF202020;
    /** Stroke width of the transition lines and arrowheads, in world units. */
    private static final float LINE_THICKNESS = 1.8f;
    private static final float GLYPH_THICKNESS = 1.6f;
    /** Padding around the content when framing the graph on open, in world units. */
    private static final float FIT_PADDING = 24;
    /** Never frame below this zoom — a "fitted" graph whose nodes are unreadable is worse than
     *  one you have to pan. State boxes stop showing their inner body below roughly this. */
    private static final float FIT_MIN_SCALE = 0.8f;

    private record TransitionDrag(AbstractNodeModel fromNode) {
    }

    /** One transition marker: the wire it stands for, where it sits and which way it travels. */
    private record Marker(WireModel wire, Vector2f position, Vector2f direction) {
    }

    private final ESAnimGraphView host;
    private final SDFRectTexture markerTexture = new SDFRectTexture();
    @Nullable
    private AnimStateMachineGraph graph;
    private final Map<UUID, StateBoxElement> boxes = new HashMap<>();
    private String topologySignature = "";
    @Nullable
    private UUID selectedWire;
    @Nullable
    private AbstractNodeModel selectedState;
    @Nullable
    private TransitionDrag activeTransition;
    /** True while this canvas is itself handing the inspector a new configurable (see {@link #inspect}). */
    private boolean selfInspecting;
    private float ghostWorldX, ghostWorldY;
    /** Frame the graph once, on the first tick after load where the boxes actually have a size. */
    private boolean pendingFit;

    public StateMachineCanvas(ESAnimGraphView host) {
        this.host = host;
        addClass("es-sm-canvas");
        Style.defaultPipeline(getLayout(), l -> l.widthPercent(100).heightPercent(100));

        addEventListener(UIEvents.MOUSE_DOWN, this::onCanvasMouseDown);
        addEventListener(UIEvents.DOUBLE_CLICK, this::onCanvasDoubleClick);
        addEventListener(UIEvents.MOUSE_UP, this::onCanvasMouseUp);
        addEventListener(UIEvents.DRAG_SOURCE_UPDATE, this::onTransitionDragUpdate);
        addEventListener(UIEvents.DRAG_END, this::onTransitionDragEnd);
        addEventListener(UIEvents.DRAG_PERFORM, this::onCanvasDragPerform);
        addEventListener(UIEvents.TICK, e -> sync());
    }

    public void load(AnimStateMachineGraph graph) {
        this.graph = graph;
        this.selectedWire = null;
        this.selectedState = null;
        this.activeTransition = null;
        this.topologySignature = "";
        this.pendingFit = true;
        sync();
    }

    @Nullable
    private AnimStateMachineGraphModel model() {
        return graph == null ? null : (AnimStateMachineGraphModel) graph.graphModel;
    }

    // ---- coordinates: world (model space) ↔ canvas-local, via the base offset/scale

    public Vector2f mouseToWorld(UIEvent event) {
        Vector2f local = getLocalMouse(event.x, event.y);
        return new Vector2f(
                getOffsetX() + (local.x - getContentX()) / getScale(),
                getOffsetY() + (local.y - getContentY()) / getScale());
    }

    private float viewX(float worldX) {
        return getContentX() + (worldX - getOffsetX()) * getScale();
    }

    private float viewY(float worldY) {
        return getContentY() + (worldY - getOffsetY()) * getScale();
    }

    // ---- model → element sync (boxes are rebuilt on topology change; positions follow per tick)

    private void sync() {
        var model = model();
        if (model == null) {
            return;
        }
        StringBuilder signature = new StringBuilder();
        for (AbstractNodeModel node : model.getNodeModels()) {
            if (isState(node) || isEntry(node)) {
                signature.append(node.getUid()).append(';');
            }
        }
        if (!signature.toString().equals(topologySignature)) {
            topologySignature = signature.toString();
            rebuildBoxes(model);
        }
        for (StateBoxElement box : boxes.values()) {
            box.syncPosition();
        }
        // Entry sits at (-260, 0) while the canvas starts at offset (0,0) — i.e. off screen to the
        // left. Frame the content once, but only after layout has given the boxes a real size,
        // otherwise the fit collapses onto a zero-sized rect. Must happen before any pan/zoom:
        // fitToChildren reads on-screen positions and only agrees with world space at identity.
        if (pendingFit && !boxes.isEmpty()
                && boxes.values().stream().anyMatch(box -> box.getSizeWidth() > 0)) {
            pendingFit = false;
            fitToChildren(FIT_PADDING, FIT_MIN_SCALE);
        }
    }

    private void rebuildBoxes(AnimStateMachineGraphModel model) {
        clearAllContentChildren();
        boxes.clear();
        for (AbstractNodeModel node : model.getNodeModels()) {
            if (node == null) {
                continue;
            }
            boolean entry = isEntry(node);
            if (!entry && !isState(node)) {
                continue;
            }
            StateBoxElement box = new StateBoxElement(this, node, entry);
            boxes.put(node.getUid(), box);
            addContentChild(box);
        }
    }

    private static boolean isState(AbstractNodeModel node) {
        return node instanceof StateNodeModel;
    }

    private static boolean isEntry(AbstractNodeModel node) {
        return node instanceof ICustomNodeModel custom && custom.getNode() instanceof EntryEditorNode;
    }

    // ---- selection

    public boolean isSelected(AbstractNodeModel node) {
        return selectedState == node;
    }

    /** Whether a state or transition is currently selected — used by the autotest harness. */
    public boolean hasSelection() {
        return selectedState != null || selectedWire != null;
    }

    public void selectState(@Nullable AbstractNodeModel node) {
        if (node == null) {
            clearSelection();
            return;
        }
        inspect(RenameColorConfigurableHelper.build(node, host));
        // set AFTER inspecting: handing the inspector a new configurable runs the PREVIOUS
        // onClose, which is what drops the old selection
        selectedState = node;
        selectedWire = null;
    }

    private void selectTransition(WireModel wire) {
        IConfigurable configurable = transitionConfigurable(wire);
        inspect(configurable);
        selectedWire = wire.getUid();
        selectedState = null;
    }

    public void clearSelection() {
        selectedState = null;
        selectedWire = null;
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
            selectedState = null;
            selectedWire = null;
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
            group.addConfigurator(new NumberConfigurator("es.transition.duration",
                    () -> result.readFloatOption("duration", 0.2f),
                    value -> AnimEditorNode.writeOption(resultModel, "duration", value.floatValue()),
                    0.2f, false).setWheel(0.05f));
            group.addConfigurator(new BooleanConfigurator("es.transition.has_exit_time",
                    () -> result.readBoolOption("hasExitTime", false),
                    value -> AnimEditorNode.writeOption(resultModel, "hasExitTime", value),
                    false, false));
            group.addConfigurator(new NumberConfigurator("es.transition.exit_time",
                    () -> result.readFloatOption("exitTime", 0.9f),
                    value -> AnimEditorNode.writeOption(resultModel, "exitTime", value.floatValue()),
                    0.9f, false).setWheel(0.05f));
            // Unreal's BlendMode (AnimStateTransitionNode.h:45-46) — the shape of the crossfade.
            // ⚠️ Before this row existed every transition was linear, including the ones authored
            // expecting Unreal's default, which is HermiteCubic.
            //
            // The rows under it are the chosen mode's own — Custom's curve, under Custom only — and
            // every entry is drawn as its shape: see BlendCurveConfigurator.optionSelector.
            var blendMode = BlendCurveConfigurator.optionSelector("es.transition.blend_mode",
                    () -> AlphaBlendOption.parse(
                            result.readStringOption("blendMode", AlphaBlendOption.DEFAULT.name()),
                            AlphaBlendOption.DEFAULT),
                    value -> AnimEditorNode.writeOption(resultModel, "blendMode", value.name()),
                    AlphaBlendOption.DEFAULT, false, EnumAccessor::getEnumDisplayKey, () -> readCurve(result),
                    () -> {
                        // Unreal's CustomBlendCurve slot (AnimStateTransitionNode.h:48-49)
                        var editor = new BlendCurveConfigurator("es.transition.blend_curve",
                                () -> readCurve(result),
                                curve -> writeCurve(resultModel, curve)).withInterpolation();
                        editor.plot.setId("es_transition_blend_curve");
                        editor.interpolation.selector.setId("es_transition_curve_interp");
                        editor.setTips("es.transition.blend_curve.tips");
                        return editor;
                    });
            blendMode.selector.setId("es_transition_blend_mode");
            blendMode.setTips("es.transition.blend_mode.tips");
            group.addConfigurator(blendMode);
            // Unreal's per-bone transition (AnimNode_StateMachine.h:68). Blank = the ordinary
            // whole-skeleton crossfade, which is what every transition did before this existed.
            var blendProfile = BlendProfileOptions.selector("es.transition.blend_profile", result,
                            () -> result.readStringOption("blendProfile", ""),
                            name -> AnimEditorNode.writeOption(resultModel, "blendProfile", name),
                            BlendProfileMode.TIME_FACTOR);
            blendProfile.selector.setId("es_transition_blend_profile");
            group.addConfigurator(blendProfile);
            group.addConfigurator(new NumberConfigurator("es.transition.priority",
                    () -> result.readIntOption("priority", 0),
                    value -> AnimEditorNode.writeOption(resultModel, "priority", value.intValue()),
                    0, false).setWheel(1));
            // when this transition may fire at all
            // Unreal's bDisabled (AnimStateTransitionNode.h:103-104): not compiled at all
            var disabled = new BooleanConfigurator("es.transition.disabled",
                    () -> result.readBoolOption("disabled", false),
                    value -> AnimEditorNode.writeOption(resultModel, "disabled", value),
                    false, false);
            disabled.toggle.setId("es_transition_disabled");
            disabled.setTips("es.transition.disabled.tips");
            // Unreal's MinTimeBeforeReentry (AnimStateTransitionNode.h:73-74): negative = off
            var reentry = new NumberConfigurator("es.transition.min_time_before_reentry",
                    () -> result.readFloatOption("minTimeBeforeReentry", -1f),
                    value -> AnimEditorNode.writeOption(resultModel, "minTimeBeforeReentry",
                            value.floatValue()),
                    -1f, false).setWheel(0.05f);
            reentry.textField.setId("es_transition_min_time_before_reentry");
            reentry.setTips("es.transition.min_time_before_reentry.tips");
            group.addConfigurator(collapsed("es.transition.rules", disabled, reentry));
            // Unreal's TransitionStart / TransitionEnd / TransitionInterrupt
            // (AnimStateTransitionNode.h:81-92): a notify name, delivered to the Event Graph's
            // On Anim Notify exactly as a clip's named notify
            var startNotify = new StringConfigurator("es.transition.start_notify",
                    () -> result.readStringOption("startNotify", ""),
                    value -> AnimEditorNode.writeOption(resultModel, "startNotify", value),
                    "", false);
            startNotify.textField.setId("es_transition_start_notify");
            startNotify.setTips("es.transition.start_notify.tips");
            var endNotify = new StringConfigurator("es.transition.end_notify",
                    () -> result.readStringOption("endNotify", ""),
                    value -> AnimEditorNode.writeOption(resultModel, "endNotify", value),
                    "", false);
            endNotify.textField.setId("es_transition_end_notify");
            endNotify.setTips("es.transition.end_notify.tips");
            var interruptNotify = new StringConfigurator("es.transition.interrupt_notify",
                    () -> result.readStringOption("interruptNotify", ""),
                    value -> AnimEditorNode.writeOption(resultModel, "interruptNotify", value),
                    "", false);
            interruptNotify.textField.setId("es_transition_interrupt_notify");
            interruptNotify.setTips("es.transition.interrupt_notify.tips");
            group.addConfigurator(collapsed("es.transition.notifies", startNotify, endNotify,
                    interruptNotify));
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
    private static ConfiguratorGroup collapsed(String nameKey,
                                               com.lowdragmc.lowdraglib2.configurator.ui.Configurator... rows) {
        ConfiguratorGroup group = new ConfiguratorGroup(nameKey, true);
        // ⚠️ the "_group" suffix, not the bare key: the row inside a one-row group is named after
        // the same thing, and two elements answering one selector is a query that picks either
        group.setId(nameKey.replace('.', '_') + "_group");
        group.addConfigurators(rows);
        return group;
    }

    /** The Custom curve as it is stored: one packed String on the Result node. */
    private static BlendCurve readCurve(RuleResultEditorNode result) {
        return BlendCurve.parse(result.readStringOption("curve", ""), BlendCurve.LINEAR);
    }

    private static void writeCurve(NodeModel resultModel, BlendCurve curve) {
        AnimEditorNode.writeOption(resultModel, "curve", curve.encode());
    }

    @Nullable
    private static NodeModel findRuleResult(GraphModel rule) {
        for (AbstractNodeModel node : rule.getNodeModels()) {
            if (node instanceof NodeModel nodeModel && node instanceof ICustomNodeModel custom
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

    // ---- interaction: dives, transition drag, drops, menus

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

    /**
     * Whether the graph may not be changed from here — the graph view's flag, which this canvas (a plain
     * canvas, not the framework's graph view) does not carry itself. Every gesture below that would edit
     * asks it: the framework refuses commands, but a state's position and a created state are written
     * straight to the model.
     */
    public boolean isReadOnly() {
        return host.isReadOnly();
    }

    public void beginTransitionDrag(AbstractNodeModel fromNode, UIEvent event) {
        if (isReadOnly()) {
            return;   // the ghost line would promise a transition the command will never make
        }
        activeTransition = new TransitionDrag(fromNode);
        Vector2f world = mouseToWorld(event);
        ghostWorldX = world.x;
        ghostWorldY = world.y;
        startDrag(activeTransition, null);
    }

    private void onTransitionDragUpdate(UIEvent event) {
        if (activeTransition == null || event.dragHandler.getDraggingObject() != activeTransition) {
            return;
        }
        Vector2f world = mouseToWorld(event);
        ghostWorldX = world.x;
        ghostWorldY = world.y;
    }

    private void onTransitionDragEnd(UIEvent event) {
        TransitionDrag drag = activeTransition;
        activeTransition = null;
        if (drag == null || event.dragHandler.getDraggingObject() != drag) {
            return;
        }
        Vector2f world = mouseToWorld(event);
        BoxHit target = boxAt(world.x, world.y);
        if (target == null || target.entry || target.node == drag.fromNode) {
            return;
        }
        createTransition(drag.fromNode, target.node);
    }

    /**
     * Dropping an animation clip here creates a state that plays it — the state machine level's
     * form of "drag an animation into the graph" (a state machine holds no pose nodes itself).
     */
    private void onCanvasDragPerform(UIEvent event) {
        var model = model();
        if (model == null || event.dragHandler == null || isReadOnly()) {
            return;
        }
        Object payload = event.dragHandler.getDraggingObject();
        String ref = AnimAssetNodes.clipRefOf(payload);
        boolean blendSpace = false;
        if (ref == null) {
            ref = AnimAssetNodes.blendSpaceRefOf(payload);
            blendSpace = ref != null;
        }
        if (ref == null) {
            return;
        }
        Vector2f world = mouseToWorld(event);
        AnimAssetNodes.createStateForAsset(model, ref,
                new Vector2f(world.x - StateBoxElement.STATE_W / 2, world.y - StateBoxElement.STATE_H / 2),
                blendSpace);
        event.stopPropagation();
    }

    private void onCanvasMouseDown(UIEvent event) {
        if (graph == null || event.button != 0) {
            return;
        }
        // box clicks never reach here (StateBoxElement stops propagation) — markers or empty space
        Vector2f world = mouseToWorld(event);
        Marker marker = markerAt(world.x, world.y);
        if (marker != null) {
            selectTransition(marker.wire);
            event.stopPropagation(); // no pan while selecting a transition
        } else {
            clearSelection();
            // base class handles the pan drag
        }
    }

    private void onCanvasDoubleClick(UIEvent event) {
        if (graph == null) {
            return;
        }
        Vector2f world = mouseToWorld(event);
        Marker marker = markerAt(world.x, world.y);
        if (marker != null) {
            host.diveIntoRule(marker.wire);
            event.stopPropagation();
        }
    }

    private void onCanvasMouseUp(UIEvent event) {
        if (graph == null || event.button != 1) {
            return;
        }
        var mui = getModularUI();
        if (mui == null
                || new Vector2f(event.x, event.y).sub(mui.getLastMouseDownX(), mui.getLastMouseDownY()).lengthSquared() >= 1f) {
            return;
        }
        Vector2f world = mouseToWorld(event);
        Marker marker = markerAt(world.x, world.y);
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        if (marker != null) {
            WireModel target = marker.wire;
            // read-only still looks at a rule; it only offers nothing that would change one
            menu.leaf("es.menu.edit_rule", () -> host.diveIntoRule(target));
            if (!isReadOnly()) {
                menu.leaf("es.menu.delete_transition", () ->
                        host.dispatchCommand(new GraphCommands.DeleteElementsCommand(List.of(target))));
            }
        } else if (!isReadOnly() && boxAt(world.x, world.y) == null) {
            float wx = world.x, wy = world.y;
            menu.leaf("es.menu.add_state", () -> host.addStateAt(new Vector2f(wx, wy)));
        }
        if (!menu.isEmpty()) {
            showMenu(menu, event);
            event.stopPropagation();
        }
    }

    public void showStateMenu(AbstractNodeModel node, UIEvent event) {
        if (isReadOnly()) {
            return;   // rename and delete, both of which a read-only graph refuses
        }
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.leaf("es.menu.rename_state", () -> renameState(node));
        menu.leaf("es.menu.delete_state", () ->
                host.dispatchCommand(new GraphCommands.DeleteElementsCommand(List.of(node))));
        showMenu(menu, event);
    }

    private void showMenu(TreeBuilder.Menu menu, UIEvent event) {
        var mui = getModularUI();
        if (mui == null) {
            return;
        }
        var layoutOffset = mui.ui.rootElement.worldToLocalLayoutOffset(new Vector2f(event.x, event.y));
        var contextMenu = new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle);
        contextMenu.addClass("__node-graph-view_context-menu__");
        Style.importantPipeline(contextMenu.getLayout(), l -> l.left(layoutOffset.x).top(layoutOffset.y));
        mui.ui.rootElement.addChild(contextMenu);
    }

    private void renameState(AbstractNodeModel node) {
        String current = node.getTitle() == null ? "State" : node.getTitle().getString();
        Dialog.stringEditorDialog("es.menu.rename_state", current,
                        name -> name != null && !name.isBlank(),
                        name -> host.dispatchCommand(
                                new ElementRenameColorCommands.RenameElementCommand(node, name.trim())))
                .show(this);
    }

    // ---- structural edits

    private void createTransition(AbstractNodeModel fromNode, AbstractNodeModel toNode) {
        PortModel fromPort = findPort(fromNode, "out", false);
        PortModel toPort = findPort(toNode, "in", true);
        if (fromPort == null || toPort == null) {
            return;
        }
        if (isEntry(fromNode)) {
            // Entry has exactly one target: retarget by dropping its previous wires first
            List<GraphElementModel> stale = new ArrayList<>();
            for (WireModel wire : wires()) {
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

    // ---- geometry (from the model + box constants; boxes and transitions share it)

    private record BoxHit(AbstractNodeModel node, float x, float y, float w, float h, boolean entry) {
        boolean contains(float px, float py) {
            return px >= x && px <= x + w && py >= y && py <= y + h;
        }

        Vector2f center() {
            return new Vector2f(x + w / 2, y + h / 2);
        }
    }

    private List<BoxHit> boxHits() {
        List<BoxHit> out = new ArrayList<>();
        var model = model();
        if (model == null) {
            return out;
        }
        for (AbstractNodeModel node : model.getNodeModels()) {
            if (node == null) {
                continue;
            }
            boolean entry = isEntry(node);
            if (!entry && !isState(node)) {
                continue;
            }
            Vector2f pos = node.getPosition();
            float w = entry ? StateBoxElement.ENTRY_W : StateBoxElement.STATE_W;
            float h = entry ? StateBoxElement.ENTRY_H : StateBoxElement.STATE_H;
            out.add(new BoxHit(node, pos.x, pos.y, w, h, entry));
        }
        return out;
    }

    @Nullable
    private BoxHit boxAt(float worldX, float worldY) {
        List<BoxHit> all = boxHits();
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).contains(worldX, worldY)) {
                return all.get(i);
            }
        }
        return null;
    }

    @Nullable
    private BoxHit boxOf(AbstractNodeModel node) {
        for (BoxHit box : boxHits()) {
            if (box.node == node) {
                return box;
            }
        }
        return null;
    }

    private List<WireModel> wires() {
        List<WireModel> out = new ArrayList<>();
        var model = model();
        if (model == null) {
            return out;
        }
        for (WireModel wire : model.getWireModels()) {
            if (wire != null && wire.getFromPort() != null && wire.getToPort() != null) {
                out.add(wire);
            }
        }
        return out;
    }

    private static boolean isTransition(WireModel wire) {
        return wire.getFromPort().getNodeModel() instanceof StateNodeModel
                && wire.getToPort().getNodeModel() instanceof StateNodeModel;
    }

    /**
     * State→state wires grouped by the unordered pair they connect, keyed so both directions land
     * in the same bucket. This grouping IS the feature: one line per pair, markers per transition.
     */
    private Map<String, List<WireModel>> transitionPairs() {
        Map<String, List<WireModel>> pairs = new LinkedHashMap<>();
        for (WireModel wire : wires()) {
            if (!isTransition(wire)) {
                continue;
            }
            pairs.computeIfAbsent(pairKey(wire), key -> new ArrayList<>()).add(wire);
        }
        return pairs;
    }

    private static String pairKey(WireModel wire) {
        UUID from = wire.getFromPort().getNodeModel().getUid();
        UUID to = wire.getToPort().getNodeModel().getUid();
        return from.compareTo(to) <= 0 ? from + "|" + to : to + "|" + from;
    }

    /** The shared border-to-border line of a pair, or null when a box is missing. */
    @Nullable
    private Vector2f[] pairLine(WireModel anyWireOfPair) {
        BoxHit from = boxOf(anyWireOfPair.getFromPort().getNodeModel());
        BoxHit to = boxOf(anyWireOfPair.getToPort().getNodeModel());
        if (from == null || to == null) {
            return null;
        }
        Vector2f a = from.center();
        Vector2f b = to.center();
        Vector2f dir = new Vector2f(b).sub(a);
        if (dir.lengthSquared() < 1e-4f) {
            dir.set(1, 0);
        }
        dir.normalize();
        return new Vector2f[]{
                rectEdgePoint(from, dir),
                rectEdgePoint(to, new Vector2f(dir).negate())};
    }

    /**
     * Marker placements for one pair. Direction decides the side of the line (so opposing
     * transitions never overlap) and siblings step along it.
     */
    private List<Marker> markersOf(List<WireModel> pair) {
        List<Marker> markers = new ArrayList<>();
        if (pair.isEmpty()) {
            return markers;
        }
        Vector2f[] line = pairLine(pair.getFirst());
        if (line == null) {
            return markers;
        }
        // reference direction = the first wire's; the opposite direction mirrors across the line
        AbstractNodeModel referenceFrom = pair.getFirst().getFromPort().getNodeModel();
        Vector2f dir = new Vector2f(line[1]).sub(line[0]);
        if (dir.lengthSquared() < 1e-4f) {
            dir.set(1, 0);
        }
        dir.normalize();
        Vector2f perp = new Vector2f(-dir.y, dir.x);
        Vector2f mid = new Vector2f(line[0]).add(line[1]).mul(0.5f);

        List<WireModel> forward = new ArrayList<>();
        List<WireModel> backward = new ArrayList<>();
        for (WireModel wire : pair) {
            (wire.getFromPort().getNodeModel() == referenceFrom ? forward : backward).add(wire);
        }
        addDirection(markers, forward, mid, dir, perp, 1f);
        addDirection(markers, backward, mid, dir, perp, -1f);
        return markers;
    }

    private static void addDirection(List<Marker> out, List<WireModel> wires, Vector2f mid,
                                     Vector2f dir, Vector2f perp, float side) {
        for (int i = 0; i < wires.size(); i++) {
            float along = (i - (wires.size() - 1) / 2f) * MARKER_SPACING;
            Vector2f position = new Vector2f(mid)
                    .add(dir.x * along, dir.y * along)
                    .add(perp.x * MARKER_OFFSET * side, perp.y * MARKER_OFFSET * side);
            Vector2f travel = side > 0 ? new Vector2f(dir) : new Vector2f(dir).negate();
            out.add(new Marker(wires.get(i), position, travel));
        }
    }

    private static Vector2f rectEdgePoint(BoxHit box, Vector2f dir) {
        Vector2f center = box.center();
        float hw = box.w / 2, hh = box.h / 2;
        float tx = Math.abs(dir.x) < 1e-5f ? Float.MAX_VALUE : hw / Math.abs(dir.x);
        float ty = Math.abs(dir.y) < 1e-5f ? Float.MAX_VALUE : hh / Math.abs(dir.y);
        float t = Math.min(tx, ty);
        return new Vector2f(center.x + dir.x * t, center.y + dir.y * t);
    }

    @Nullable
    private Marker markerAt(float worldX, float worldY) {
        float reach = Math.max(MARKER_RADIUS, ARROW_HIT / getScale());
        for (List<WireModel> pair : transitionPairs().values()) {
            for (Marker marker : markersOf(pair)) {
                if (marker.position.distance(worldX, worldY) <= reach) {
                    return marker;
                }
            }
        }
        return null;
    }

    // ---- drawing (runs before children render → transitions sit under the boxes; base draws the grid)

    @Override
    public void drawBackgroundAdditional(GUIContext guiContext) {
        super.drawBackgroundAdditional(guiContext);
        if (model() == null) {
            return;
        }
        GuiGraphics graphics = guiContext.graphics;
        // read once a frame, not per pair: the same answer for every line on the canvas
        List<AnimGraphDebug.LiveTransition> live = liveTransitions();
        for (List<WireModel> pair : transitionPairs().values()) {
            drawPair(graphics, pair, live);
        }
        for (WireModel wire : wires()) {
            if (!isTransition(wire)) {
                drawEntryArrow(graphics, wire);
            }
        }
        if (activeTransition != null) {
            BoxHit from = boxOf(activeTransition.fromNode);
            if (from != null) {
                Vector2f center = from.center();
                drawLine(graphics, center.x, center.y, ghostWorldX, ghostWorldY, SELECTED_COLOR);
            }
        }
    }

    /**
     * One shared line for the pair, an arrowhead per travelled direction, a marker per transition — and,
     * while a crossfade along it runs, Unreal's active-transition highlight
     * ({@code SGraphNodeAnimTransition.cpp:366-417}) with a dot at how far it has got.
     */
    private void drawPair(GuiGraphics graphics, List<WireModel> pair, List<AnimGraphDebug.LiveTransition> live) {
        Vector2f[] line = pairLine(pair.getFirst());
        if (line == null) {
            return;
        }
        // ⚠️ The LINE only dims when every transition on it is off, because the line belongs to the
        // pair rather than to a transition: with one of three disabled, the pair is still a way
        // through, and the marker that is off says so itself.
        boolean allDisabled = true;
        for (WireModel wire : pair) {
            allDisabled &= isDisabled(wire);
        }
        int lineColor = allDisabled ? DISABLED_COLOR : ARROW_COLOR;
        // The shared line stays neutral even when one of its transitions is selected: the pair is
        // not the selection, one marker on it is, and the marker's ring already says which.
        drawLine(graphics, line[0].x, line[0].y, line[1].x, line[1].y, lineColor);
        // an arrowhead per travelled direction, so the line reads as directional on its own;
        // line[0] is on the first wire's SOURCE box, so "forward" points at line[1]
        int forwardCount = countForward(pair);
        Vector2f dir = new Vector2f(line[1]).sub(line[0]).normalize();
        if (forwardCount > 0) {
            drawArrowHead(graphics, line[1], dir, lineColor);
        }
        if (forwardCount < pair.size()) {
            drawArrowHead(graphics, line[0], new Vector2f(dir).negate(), lineColor);
        }
        // over the neutral line, under the markers: a crossfade in flight is the line lit along its
        // direction, with a dot at how far it has got
        for (WireModel wire : pair) {
            float alpha = liveAlpha(wire, live);
            if (alpha < 0f) {
                continue;
            }
            // line[0] sits on the pair's first wire's source; a wire the other way runs line[1] → line[0]
            boolean forward = wire.getFromPort().getNodeModel() == pair.getFirst().getFromPort().getNodeModel();
            Vector2f start = forward ? line[0] : line[1];
            Vector2f end = forward ? line[1] : line[0];
            drawLine(graphics, start.x, start.y, end.x, end.y, ACTIVE_TRANSITION_COLOR, LINE_THICKNESS * 2.5f);
            float px = start.x + (end.x - start.x) * alpha;
            float py = start.y + (end.y - start.y) * alpha;
            float radius = MARKER_RADIUS * 0.45f * getScale();
            drawCircle(graphics, viewX(px), viewY(py), radius, ACTIVE_TRANSITION_COLOR, 0, 0);
        }
        for (Marker marker : markersOf(pair)) {
            drawMarker(graphics, marker);
        }
    }

    private static int countForward(List<WireModel> pair) {
        AbstractNodeModel reference = pair.getFirst().getFromPort().getNodeModel();
        int count = 0;
        for (WireModel wire : pair) {
            if (wire.getFromPort().getNodeModel() == reference) {
                count++;
            }
        }
        return count;
    }

    /** Entry → first state: a single line with a mid arrow, unchanged (Entry has one wire). */
    private void drawEntryArrow(GuiGraphics graphics, WireModel wire) {
        BoxHit from = boxOf(wire.getFromPort().getNodeModel());
        BoxHit to = boxOf(wire.getToPort().getNodeModel());
        if (from == null || to == null) {
            return;
        }
        Vector2f a = from.center();
        Vector2f b = to.center();
        Vector2f dir = new Vector2f(b).sub(a);
        if (dir.lengthSquared() < 1e-4f) {
            dir.set(1, 0);
        }
        dir.normalize();
        Vector2f perp = new Vector2f(-dir.y, dir.x);
        Vector2f start = rectEdgePoint(from, dir).add(new Vector2f(perp).mul(ENTRY_ARROW_OFFSET));
        Vector2f end = rectEdgePoint(to, new Vector2f(dir).negate()).add(new Vector2f(perp).mul(ENTRY_ARROW_OFFSET));
        drawLine(graphics, start.x, start.y, end.x, end.y, ENTRY_ARROW_COLOR);
        Vector2f mid = new Vector2f(start).add(end).mul(0.5f);
        drawArrowHead(graphics, mid, dir, ENTRY_ARROW_COLOR);
    }

    /**
     * Whether this transition is switched off — the {@code disabled} option on its rule graph's
     * Result node, the one the compiler refuses to bake.
     *
     * <p>Read per frame rather than cached: the switch is a row in the inspector, and a graph that
     * went on drawing a live transition until something else invalidated it would be worse than
     * the two map lookups this costs.
     */
    public boolean isDisabled(WireModel wire) {
        var model = model();
        GraphModel rule = model == null ? null : model.ruleGraphFor(wire.getUid());
        NodeModel resultModel = rule == null ? null : findRuleResult(rule);
        return resultModel instanceof ICustomNodeModel custom
                && custom.getNode() instanceof RuleResultEditorNode result
                && result.readBoolOption("disabled", false);
    }

    /** How many transitions are drawn switched off — what a test asks instead of reading pixels. */
    public int disabledTransitionCount() {
        int count = 0;
        for (List<WireModel> pair : transitionPairs().values()) {
            for (WireModel wire : pair) {
                if (isDisabled(wire)) {
                    count++;
                }
            }
        }
        return count;
    }

    /** A "V" opening backwards from {@code tip}, pointing along {@code dir}. */
    private void drawArrowHead(GuiGraphics graphics, Vector2f tip, Vector2f dir, int color) {
        Vector2f perp = new Vector2f(-dir.y, dir.x);
        float bx = tip.x - dir.x * 8, by = tip.y - dir.y * 8;
        drawLine(graphics, tip.x, tip.y, bx + perp.x * 5, by + perp.y * 5, color);
        drawLine(graphics, tip.x, tip.y, bx - perp.x * 5, by - perp.y * 5, color);
    }

    /** The transition handle: a round chip carrying a small arrow that shows which way it goes. */
    private void drawMarker(GuiGraphics graphics, Marker marker) {
        boolean selected = marker.wire.getUid().equals(selectedWire);
        // ⚠️ A disabled transition is not compiled at all, so it is not a transition that rarely
        // fires — it is one that cannot. Drawn greyed out for the same reason Unreal greys it: the
        // switch is three groups down the details panel, and the graph is where you are looking.
        boolean off = isDisabled(marker.wire);
        float radius = MARKER_RADIUS * getScale();
        float cx = viewX(marker.position.x);
        float cy = viewY(marker.position.y);
        if (selected) {
            drawCircle(graphics, cx, cy, radius + 2.5f * getScale(), SELECTED_COLOR, 0, 0);
        }
        drawCircle(graphics, cx, cy, radius, off ? DISABLED_FILL : MARKER_FILL,
                off ? DISABLED_COLOR : MARKER_BORDER, Math.max(1f, getScale()));
        // glyph, in world space so it scales with the canvas like everything else
        Vector2f dir = marker.direction;
        Vector2f perp = new Vector2f(-dir.y, dir.x);
        Vector2f tip = new Vector2f(marker.position).add(dir.x * MARKER_RADIUS * 0.5f, dir.y * MARKER_RADIUS * 0.5f);
        Vector2f tail = new Vector2f(marker.position).sub(dir.x * MARKER_RADIUS * 0.35f, dir.y * MARKER_RADIUS * 0.35f);
        drawLine(graphics, tip.x, tip.y, tail.x + perp.x * MARKER_RADIUS * 0.45f,
                tail.y + perp.y * MARKER_RADIUS * 0.45f, MARKER_GLYPH, GLYPH_THICKNESS);
        drawLine(graphics, tip.x, tip.y, tail.x - perp.x * MARKER_RADIUS * 0.45f,
                tail.y - perp.y * MARKER_RADIUS * 0.45f, MARKER_GLYPH, GLYPH_THICKNESS);
    }

    private void drawCircle(GuiGraphics graphics, float centerX, float centerY, float radius,
                            int fill, int border, float stroke) {
        markerTexture.rotate(0f);
        markerTexture.setColor(fill).setBorderColor(border).setStroke(stroke).setRadius(radius);
        markerTexture.draw(graphics, 0, 0, centerX - radius, centerY - radius, radius * 2, radius * 2, 0);
    }

    private void drawLine(GuiGraphics graphics, float worldX1, float worldY1, float worldX2, float worldY2, int color) {
        drawLine(graphics, worldX1, worldY1, worldX2, worldY2, color, LINE_THICKNESS);
    }

    /**
     * One stroke, drawn as a rotated rounded rect — an SDF capsule rather than a quad strip.
     * Quad-strip lines are hard-edged and visibly stair-stepped on the diagonals a state machine is
     * made of; the signed-distance shader anti-aliases the edge and rounds the caps, so strokes
     * join cleanly and the arrowheads stop looking like two glued rectangles.
     */
    private void drawLine(GuiGraphics graphics, float worldX1, float worldY1, float worldX2, float worldY2,
                          int color, float worldThickness) {
        float x1 = viewX(worldX1), y1 = viewY(worldY1);
        float x2 = viewX(worldX2), y2 = viewY(worldY2);
        float dx = x2 - x1, dy = y2 - y1;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        float thickness = Math.max(1f, worldThickness * getScale());
        if (length < 1e-3f) {
            return;
        }
        // the capsule is drawn axis-aligned around the midpoint and rotated into place (Transform2D
        // pivots on the centre), with the corner radius at half the thickness = round caps
        markerTexture.rotate((float) Math.toDegrees(Math.atan2(dy, dx)));
        markerTexture.setColor(color).setStroke(0f).setRadius(thickness / 2f);
        markerTexture.draw(graphics, 0, 0,
                (x1 + x2) / 2f - length / 2f, (y1 + y2) / 2f - thickness / 2f, length, thickness, 0);
        markerTexture.rotate(0f);
    }

    /**
     * The box element of the first state on the canvas, and screen points inside its two
     * interaction zones — used by the client autotest harness to check that the drawn frame really
     * is the transition-drag zone. Zone points go through the same {@code viewX/viewY} projection as
     * the markers, so they are honest screen coordinates on a panned/zoomed canvas.
     */
    @Nullable
    public StateBoxElement firstStateBox() {
        for (BoxHit box : boxHits()) {
            if (!box.entry) {
                return boxes.get(box.node.getUid());
            }
        }
        return null;
    }

    /** A point on that state's outer frame band — where dragging pulls a transition. */
    @Nullable
    public Vector2f frameZonePoint() {
        for (BoxHit box : boxHits()) {
            if (!box.entry) {
                // middle of the band, not its edge: it is only a handful of screen pixels wide
                return new Vector2f(viewX(box.x + StateBoxElement.FRAME_INSET / 2f),
                        viewY(box.y + box.h / 2f));
            }
        }
        return null;
    }

    /** A point inside that state's body — where dragging moves the state. */
    @Nullable
    public Vector2f bodyZonePoint() {
        for (BoxHit box : boxHits()) {
            if (!box.entry) {
                Vector2f centre = box.center();
                return new Vector2f(viewX(centre.x), viewY(centre.y));
            }
        }
        return null;
    }

    /**
     * Transition marker centres in screen coordinates, in draw order — used by the client autotest
     * harness to click a marker for real (the markers are drawn, not laid out, so they have no
     * element the harness could target).
     */
    public List<Vector2f> markerScreenPositions() {
        List<Vector2f> positions = new ArrayList<>();
        for (List<WireModel> pair : transitionPairs().values()) {
            for (Marker marker : markersOf(pair)) {
                positions.add(new Vector2f(viewX(marker.position.x), viewY(marker.position.y)));
            }
        }
        return positions;
    }

    // ---- live preview feedback (states glow with the pose weight flowing through them)

    /** Every state's box on the canvas — for a test reading their popups. */
    public java.util.Collection<StateBoxElement> stateBoxesForTests() {
        return java.util.List.copyOf(boxes.values());
    }

    /** A state's share of its machine and how long it has run, or null — what its popup says. */
    @Nullable
    public AnimGraphDebug.LiveState liveState(AbstractNodeModel node) {
        return AnimGraphDebug.stateOf(AnimGraphDebug.instanceOf(this), node.getUid());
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
        for (BoxHit box : boxHits()) {
            if (!box.entry) {
                return AnimGraphDebug.transitionsOf(instance, box.node.getUid());
            }
        }
        return List.of();
    }

    /**
     * How far a transition wire's crossfade has got, or {@code -1} when it is not running — matched by
     * the two states it joins and its direction, so two transitions between the same pair the same way
     * light up together (Unreal lights the one transition node; we draw the pair as one line).
     */
    private float liveAlpha(WireModel wire, List<AnimGraphDebug.LiveTransition> live) {
        return liveAlpha(wire.getFromPort().getNodeModel().getUid(), wire.getToPort().getNodeModel().getUid(), live);
    }

    /** {@link #liveAlpha(WireModel, List)} for the line from one state to another — what a test asks of it. */
    public float liveAlphaForTests(AbstractNodeModel from, AbstractNodeModel to) {
        return liveAlpha(from.getUid(), to.getUid(), liveTransitions());
    }

    private static float liveAlpha(java.util.UUID from, java.util.UUID to, List<AnimGraphDebug.LiveTransition> live) {
        if (live.isEmpty()) {
            return -1f;
        }
        float alpha = -1f;
        for (AnimGraphDebug.LiveTransition transition : live) {
            if (transition.from().equals(from) && transition.to().equals(to)) {
                alpha = Math.max(alpha, transition.alpha());
            }
        }
        return alpha;
    }
}
