package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.script.MemberLibrary;
import com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.DockSlot;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphPanel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.ModelElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.Model;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.SubgraphNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import dev.vfyjxf.taffy.style.TaffyDisplay;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The graph view for every animation graph type. Subgraph dives reuse the root view factory, so one class serves all
 * levels and dispatches on the loaded graph:
 *
 * <ul>
 *   <li>ANIMGRAPH / TRANSITION_RULE levels use the stock node canvas (plus an "Add State Machine" context item on
 *       ANIMGRAPH);
 *   <li>STATE_MACHINE levels swap the stock canvas for the Unreal-style {@link StateMachineCanvas}; the
 *       breadcrumb / save shell around it is untouched.
 * </ul>
 *
 * <p>A graph level deliberately owns neither the variable blackboard nor the 3D preview (design doc 14 §1): both are
 * blueprint-level and live once, in the ABP editor's left column. One per dive level is what made variables ambiguous.
 *
 * <p>Add-state / add-machine / drop-getter mutate the model outside the undo stack (the framework's subgraph creation
 * commands share this gap).
 */
public class ESAnimGraphView extends GraphView {

    @Nullable
    private StateMachineCanvas stateMachineCanvas;

    /**
     * No blackboard panel at any level: the Animation Blueprint owns the only variable table. Overriding the creation
     * hook (rather than unregistering afterwards) keeps the TOP_LEFT dock slot free and avoids the panel's un-removable
     * layout listener.
     */
    @Override
    protected void initPanels() {
        var inspectorPanel = new GraphPanel(this, inspector);
        // Taller than the stock 150: a transition's settings are nine rows, and rows past the fold are
        // out of reach, not just out of sight — an element scrolled out of a panel still has bounds, so a
        // gesture aimed at it (dragging a blend profile onto a transition's picker) lands on the canvas
        // behind. Default origin, so a size the user dragged to wins.
        Style.defaultPipeline(inspectorPanel.getLayout(), l -> l.height(240));
        var previewPanel = new GraphPanel(this, preview);
        // Larger than the framework's 150×150: every node's properties are edited here, and at the stock
        // size Anim Dynamics (eight categories) shows five rows and reads as unconfigurable. Default
        // origin, so the size the author drags to is the one the dock remembers.
        //
        // And no taller: this is docked TOP_RIGHT above the minimap, and a panel much past this reaches
        // under the minimap's title bar, where the list is still drawn but clicks go to the minimap (at
        // 340 a list's + button silently did nothing).
        Style.defaultPipeline(inspectorPanel.getLayout(), l -> l.width(200).height(260));
        getPanelLayer().addChildren(inspectorPanel, previewPanel);
        dockManager.register(inspectorPanel, DockSlot.TOP_RIGHT);
        dockManager.register(previewPanel, DockSlot.BOTTOM_RIGHT);
        // folded to its title: open, the two right-hand panels cover the Output Pose node on a narrow screen
        previewPanel.setCollapsed(true);
    }

    @Override
    public GraphView loadGraph(@Nullable Graph graph) {
        super.loadGraph(graph);
        // an Event Graph lists every script member, as a script's menu does and as Unreal's Event Graph offers
        // every function: one that may not leave the game thread keeps the graph off the workers
        // (EsEventGraph.unsafeNodeName), and the log says which
        if (graph instanceof EsEventGraph) {
            MemberLibrary.addTo(itemLibrary, graph.getClass());
        }
        boolean stateMachine = graph instanceof AnimStateMachineGraph;
        if (stateMachine) {
            if (stateMachineCanvas == null) {
                stateMachineCanvas = new StateMachineCanvas(this);
                // z-order: above the stock node canvas (index 0), below the dock panel layer —
                // adding it last would cover the inspector/minimap panels
                canvas.addChildAt(stateMachineCanvas, 1);
            }
            stateMachineCanvas.load((AnimStateMachineGraph) graph);
        }
        // swap presentation: stock node canvas ↔ bespoke state machine canvas
        graphView.setDisplay(stateMachine ? TaffyDisplay.NONE : TaffyDisplay.FLEX);
        if (stateMachineCanvas != null) {
            stateMachineCanvas.setDisplay(stateMachine ? TaffyDisplay.FLEX : TaffyDisplay.NONE);
        }
        // The inspector panel serves both canvases (StateMachineCanvas.inspect), so graph-element
        // selection stays in the graph and the blueprint's Details pane stays the document's. The
        // minimap mirrors the stock node canvas, which is hidden at state machine level.
        setDockPanelVisible(DockSlot.TOP_RIGHT, true);
        setDockPanelVisible(DockSlot.BOTTOM_RIGHT, !stateMachine);
        return this;
    }

    /**
     * Wires get {@link AnimWireElement} so pose links can show live weight. The framework hard-codes
     * {@code new WireElement(this)} in {@code WireModel.createElementUI} and deserializes every wire as a plain
     * {@code WireModel}, so a custom wire model would not survive a reload; swapping the element here does, with public
     * API only.
     */
    @Override
    public ModelElement createAndAddModelElement(@Nullable Model model) {
        if (model instanceof WireModel wire) {
            ModelElement existing = getModelElements().get(model);
            if (existing != null) {
                return existing;
            }
            AnimWireElement element = new AnimWireElement(wire);
            if (addElement(element)) {
                element.doCompleteUpdate();
            }
            return element;
        }
        ModelElement element = super.createAndAddModelElement(model);
        // a player node shows where its playhead is while it is being debugged (see PlayheadTexture)
        if (element != null && model instanceof AbstractNodeModel node && isPlayer(node)) {
            UUID uid = node.getUid();
            element.style(style -> style.overlayTexture(
                    new PlayheadTexture(() -> AnimGraphDebug.playheadOf(AnimGraphDebug.instanceOf(element), uid))));
        }
        return element;
    }

    /** Whether a node plays an animation over time — a Sequence Player or a Blend Space Player. */
    private static boolean isPlayer(AbstractNodeModel node) {
        return node instanceof ICustomNodeModel custom
                && (custom.getNode() instanceof SequencePlayerEditorNode
                        || custom.getNode() instanceof BlendSpacePlayerEditorNode);
    }

    /** The bespoke state machine canvas, when this level is one — used by the autotest harness. */
    @Nullable
    public StateMachineCanvas stateMachineCanvas() {
        return stateMachineCanvas;
    }

    /**
     * Folds the Details panel down to its title bar, or opens it. Not through its arrow: what that does is remembered
     * for every graph of the type.
     */
    public void setInspectorCollapsed(boolean collapsed) {
        GraphPanel panel = dockManager.getCornerPanel(DockSlot.TOP_RIGHT);
        if (panel != null) {
            panel.setCollapsed(collapsed);
        }
    }

    /** Whether the Details panel is folded down to its title bar. */
    public boolean isInspectorCollapsed() {
        GraphPanel panel = dockManager.getCornerPanel(DockSlot.TOP_RIGHT);
        return panel != null && panel.isCollapsed();
    }

    private void setDockPanelVisible(DockSlot slot, boolean visible) {
        GraphPanel panel = dockManager.getCornerPanel(slot);
        if (panel != null) {
            panel.setDisplay(visible ? TaffyDisplay.FLEX : TaffyDisplay.NONE);
        }
    }

    @Override
    protected TreeBuilder.Menu createMenu(float mouseX, float mouseY) {
        TreeBuilder.Menu menu = super.createMenu(mouseX, mouseY);
        // Read-only is checked here too: the framework's menu comes back empty, and appending to it would
        // open a menu whose one entry edits the graph directly
        if (!isReadOnly() && getGraph() instanceof AnimGraph) {
            var localPosition =
                    snapPosition(getContentViewContainer().worldToLocalLayoutOffset(new Vector2f(mouseX, mouseY)));
            menu.leaf("es.menu.add_state_machine", () -> addStateMachine(localPosition));
        }
        return menu;
    }

    /**
     * Drops onto the canvas: a blueprint variable from the outliner spawns its getter (or, in an Event Graph, offers
     * get or set), an animation asset spawns its player. Handled here rather than on the ABP editor because every dive
     * level gets a fresh view from the factory, so the deepest state body accepts the drop like the main graph.
     */
    @Override
    protected void onGraphViewDragPerform(UIEvent event) {
        super.onGraphViewDragPerform(event);
        Object payload = event.dragHandler.getDraggingObject();
        Graph graph = getGraph();
        // every drop below creates nodes directly, not through a command the framework would refuse
        if (isReadOnly() || !graphView.isMouseOverContent(event.x, event.y)) {
            return;
        }
        // A bone or a table dropped on the canvas does nothing, deliberately. Hit-testing the node and
        // applying the drop to layer 0 put a bone released over the second layer's depth field into the
        // first layer without a word. The targets are the layer's header and bone rows, which know their
        // layer (see RigDrop).
        if (payload instanceof DraggedRigItem) {
            return;
        }
        if (payload instanceof AbpVariableNodes.DraggingAbpVariable dragged) {
            // in an Event Graph a variable can be read or written, so the drop asks which, as Unreal's does
            if (graph instanceof EsEventGraph) {
                Vector2f at = dropPosition(event);
                var menu = TreeBuilder.Menu.start()
                        .leaf(
                                Component.translatable(
                                        "es.abp.drop_get", dragged.variable().getName()),
                                () -> AbpVariableNodes.create(graph.graphModel, dragged.variable(), at, true))
                        .leaf(
                                Component.translatable(
                                        "es.abp.drop_set", dragged.variable().getName()),
                                () -> AbpVariableNodes.createSetter(graph.graphModel, dragged.variable(), at));
                var editor = getFirstAncestorOfType(Editor.class);
                if (editor != null) {
                    editor.openMenu(event.x, event.y, menu);
                }
                return;
            }
            // getters exist in pose graphs and in transition rules; a state machine level has no canvas
            if (graph instanceof AnimGraph || graph instanceof TransitionRuleGraph) {
                AbpVariableNodes.create(graph.graphModel, dragged.variable(), dropPosition(event), false);
            }
            return;
        }
        if (!(graph instanceof AnimGraph)) {
            return;
        }
        String clipRef = AnimAssetNodes.clipRefOf(payload);
        if (clipRef != null) {
            AnimAssetNodes.createSequencePlayer(graph.graphModel, clipRef, dropPosition(event));
            return;
        }
        // same gesture, other asset: Unreal drops a Blendspace Player for an es_blendspace
        String blendSpaceRef = AnimAssetNodes.blendSpaceRefOf(payload);
        if (blendSpaceRef != null) {
            AnimAssetNodes.createBlendSpacePlayer(graph.graphModel, blendSpaceRef, dropPosition(event));
            return;
        }
        // and a Control Rig a node that runs it
        String rigRef = AnimAssetNodes.controlRigRefOf(payload);
        if (rigRef != null) {
            AnimAssetNodes.createControlRig(graph.graphModel, rigRef, dropPosition(event));
        }
    }

    private Vector2f dropPosition(UIEvent event) {
        return snapPosition(getContentViewContainer().worldToLocalLayoutOffset(new Vector2f(event.x, event.y)));
    }

    /** The double-click fallback for the same operation: spawn the getter mid-canvas. */
    public void createGetterAtCenter(VariableDeclarationModelBase variable) {
        Graph graph = getGraph();
        boolean eventGraph = graph instanceof EsEventGraph;
        if (isReadOnly() || !(eventGraph || graph instanceof AnimGraph || graph instanceof TransitionRuleGraph)) {
            return;
        }
        var center = new Vector2f(
                graphView.getContentX() + graphView.getContentWidth() / 2f,
                graphView.getContentY() + graphView.getContentHeight() / 2f);
        var position = snapPosition(getContentViewContainer().worldToLocalLayoutOffset(center));
        AbpVariableNodes.create(graph.graphModel, variable, position, eventGraph);
    }

    private void addStateMachine(Vector2f position) {
        dispatchCommand(new AnimGraphEditCommand("es.menu.add_state_machine", model -> {
            AnimStateMachineGraph inner = new AnimStateMachineGraph(true);
            model.addLocalSubgraph(inner.graphModel);
            var node = model.createNodeWithType(
                    StateMachineNodeModel.class,
                    "State Machine",
                    position,
                    null,
                    n -> n.setLocalSubgraph(inner.graphModel),
                    SpawnFlags.DEFAULT);
            node.defineNode();
        }));
    }

    /** Creates a state (plus its ANIMGRAPH body) at the given canvas-world position, as one step of the history. */
    public void addStateAt(Vector2f position) {
        if (isReadOnly() || !(getGraph() instanceof AnimStateMachineGraph)) {
            return;
        }
        dispatchCommand(new AnimGraphEditCommand("es.menu.add_state", model -> {
            AnimGraph body = new AnimGraph(true);
            model.addLocalSubgraph(body.graphModel);
            var node = model.createNodeWithType(
                    StateNodeModel.class,
                    "State",
                    position,
                    null,
                    n -> n.setLocalSubgraph(body.graphModel),
                    SpawnFlags.DEFAULT);
            node.defineNode();
        }));
    }

    /** Rule graphs have no node of their own — dive through a synthetic subgraph handle. */
    public void diveIntoRule(WireModel wire) {
        if (!(getGraph() instanceof AnimStateMachineGraph)
                || !(getGraph().graphModel instanceof AnimStateMachineGraphModel smModel)) {
            return;
        }
        // read-only looks a rule up and never makes one: creating it would be an edit nobody asked for
        var ruleModel =
                isReadOnly() ? smModel.ruleGraphFor(wire.getUid()) : smModel.getOrCreateRuleGraph(wire.getUid());
        var editorView = getFirstAncestorOfType(GraphEditorView.class);
        if (editorView == null || ruleModel == null) {
            return;
        }
        SubgraphNodeModel handle = new SubgraphNodeModel();
        handle.setGraphModel(smModel);
        handle.setLocalSubgraph(ruleModel);
        editorView.enterSubgraph(handle);
    }
}
