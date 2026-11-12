package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes;
import com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem;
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
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.SubgraphNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import dev.vfyjxf.taffy.style.TaffyDisplay;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The graph view for every animation graph type — subgraph dives reuse the root view factory,
 * so one class serves all levels and dispatches on the loaded graph:
 * <ul>
 *   <li>ANIMGRAPH / TRANSITION_RULE levels use the stock node canvas (plus an
 *       "Add State Machine" context item on ANIMGRAPH);</li>
 *   <li>STATE_MACHINE levels swap the stock canvas for the bespoke Unreal-style
 *       {@link StateMachineCanvas} — the breadcrumb/save shell around it is untouched.</li>
 * </ul>
 * Two things a graph level deliberately does NOT own any more (design doc 14 §1): the variable
 * blackboard and the 3D preview. Both are blueprint-level and live once, in the ABP editor's
 * left column — having one per dive level was the whole reason variables felt ambiguous.
 *
 * <p>Note: add-state/add-machine/drop-getter creation mutates the model outside the undo stack
 * for now (framework subgraph creation commands share this v1a gap).
 */
public class ESAnimGraphView extends GraphView {

    @Nullable
    private StateMachineCanvas stateMachineCanvas;

    /**
     * No blackboard panel at any level: the Animation Blueprint owns the only variable table.
     * Overriding the creation hook (rather than unregistering afterwards) is what keeps the
     * TOP_LEFT dock slot genuinely free and avoids the panel's un-removable layout listener.
     */
    @Override
    protected void initPanels() {
        var inspectorPanel = new GraphPanel(this, inspector);
        // ⚠️⚠️ Taller than the stock 150. A transition's settings are nine rows and the stock panel
        // shows six — and the ones past the fold are not merely out of sight but out of REACH: an
        // element scrolled out of a panel still HAS bounds, so a gesture aimed at it lands on the
        // canvas behind. That is how dragging a blend profile onto a transition's picker came to
        // drop it on the graph and do nothing at all, with nothing anywhere looking wrong.
        // Default origin, so a panel the user has resized keeps their size.
        com.lowdragmc.lowdraglib2.gui.ui.Style.defaultPipeline(inspectorPanel.getLayout(), l -> l.height(240));
        var previewPanel = new GraphPanel(this, preview);
        // ⚠️ Taller and wider than the framework's 150×150. This panel is where EVERY node's
        // properties are edited, and our richest node — Anim Dynamics — has eight categories in it;
        // at the stock size five rows are visible and the thing reads as unconfigurable, which is
        // how it was reported. DEFAULT origin, so dragging the panel's edge still wins and the size
        // the author settles on is the one the dock remembers.
        //
        // ⚠️⚠️ And no taller: this is docked TOP_RIGHT and the minimap is docked BOTTOM_RIGHT, so a
        // panel much past this reaches under the minimap's title bar — where the bottom of the list
        // is still drawn but every click on it goes to the minimap instead. At 340 the scenario's
        // press of the limit list's + button silently did nothing.
        com.lowdragmc.lowdraglib2.gui.ui.Style.defaultPipeline(
                inspectorPanel.getLayout(), l -> l.width(200).height(260));
        getPanelLayer().addChildren(inspectorPanel, previewPanel);
        dockManager.register(inspectorPanel, DockSlot.TOP_RIGHT);
        dockManager.register(previewPanel, DockSlot.BOTTOM_RIGHT);
    }

    @Override
    public GraphView loadGraph(@Nullable Graph graph) {
        super.loadGraph(graph);
        // an Event Graph calls script members — a mover's numbers, the maths — listed one by one, as a script's menu
        // lists them. All of them, as Unreal's Event Graph offers every function: one that may not leave the game
        // thread keeps the graph off the workers (EsEventGraph.unsafeNodeName), and the log says which
        if (graph instanceof com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph) {
            com.lowdragmc.entitystudio.gui.editor.script.MemberLibrary.addTo(itemLibrary, graph.getClass());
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
        // The inspector panel serves BOTH canvases: the state machine canvas inspects its states
        // and transitions into it (see StateMachineCanvas.inspect), which keeps graph-element
        // selection in the graph — the blueprint's Details pane stays the document's, so the two
        // no longer take turns overwriting each other. The minimap has nothing to mirror at state
        // machine level (it previews the stock node canvas, which is hidden here).
        setDockPanelVisible(DockSlot.TOP_RIGHT, true);
        setDockPanelVisible(DockSlot.BOTTOM_RIGHT, !stateMachine);
        return this;
    }

    /**
     * Wires get the EntityStudio element so pose links can show live weight (see
     * {@link AnimWireElement}). The framework hard-codes {@code new WireElement(this)} in
     * {@code WireModel.createElementUI} and deserializes every wire as a plain {@code WireModel},
     * so a custom wire MODEL would not survive a reload — swapping the element at creation time is
     * the seam that does, and it needs no upstream change (both calls below are public API).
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
        if (element != null
                && model instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel node
                && isPlayer(node)) {
            java.util.UUID uid = node.getUid();
            element.style(style -> style.overlayTexture(
                    new PlayheadTexture(() -> AnimGraphDebug.playheadOf(AnimGraphDebug.instanceOf(element), uid))));
        }
        return element;
    }

    /** Whether a node plays an animation over time — a Sequence Player or a Blend Space Player. */
    private static boolean isPlayer(com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel node) {
        return node instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel custom
                && (custom.getNode()
                                instanceof
                                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode
                        || custom.getNode()
                                instanceof
                                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode);
    }

    /** The bespoke state machine canvas, when this level is one — used by the autotest harness. */
    @Nullable
    public StateMachineCanvas stateMachineCanvas() {
        return stateMachineCanvas;
    }

    /** Folds the Details panel down to its title bar, or opens it, as its own arrow does. */
    public void setInspectorCollapsed(boolean collapsed) {
        GraphPanel panel = dockManager.getCornerPanel(DockSlot.TOP_RIGHT);
        if (panel != null) {
            panel.collapseToggle.setOn(collapsed, true);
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
        // ⚠️ Read-only is checked here as well as by the framework: the framework's menu comes back
        // empty, and appending to it would open a menu whose one entry edits the graph directly
        if (!isReadOnly() && getGraph() instanceof AnimGraph) {
            var localPosition =
                    snapPosition(getContentViewContainer().worldToLocalLayoutOffset(new Vector2f(mouseX, mouseY)));
            menu.leaf("es.menu.add_state_machine", () -> addStateMachine(localPosition));
        }
        return menu;
    }

    /**
     * Drops onto the canvas: a blueprint variable from the outliner spawns its getter, an
     * animation clip from a resource panel spawns a Sequence Player playing it. Handled here
     * rather than on the ABP editor because every dive level gets a fresh view from the factory —
     * this way the deepest state body accepts the drop just like the main graph.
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
        // ⚠️ A bone or a table dropped on the canvas does NOTHING here, deliberately. It used to
        // hit-test the node's rectangle and apply the drop to layer 0, so a bone released over the
        // second layer's depth field landed in the first layer without a word. The targets are the
        // layer's header and its bone rows now — controls you can see, each of which knows which
        // layer it is.
        if (payload instanceof DraggedRigItem) {
            return;
        }
        if (payload instanceof AbpVariableNodes.DraggingAbpVariable dragged) {
            // In an Event Graph a variable can be read OR written, so the drop asks which — the
            // same choice Unreal offers. Everywhere else there is only one sensible answer.
            if (graph instanceof com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph) {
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
                var editor = getFirstAncestorOfType(com.lowdragmc.lowdraglib2.editor.ui.Editor.class);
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
        }
    }

    private Vector2f dropPosition(UIEvent event) {
        return snapPosition(getContentViewContainer().worldToLocalLayoutOffset(new Vector2f(event.x, event.y)));
    }

    /** The double-click fallback for the same operation: spawn the getter mid-canvas. */
    public void createGetterAtCenter(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase variable) {
        Graph graph = getGraph();
        if (isReadOnly() || !(graph instanceof AnimGraph || graph instanceof TransitionRuleGraph)) {
            return;
        }
        var center = new Vector2f(
                graphView.getContentX() + graphView.getContentWidth() / 2f,
                graphView.getContentY() + graphView.getContentHeight() / 2f);
        var position = snapPosition(getContentViewContainer().worldToLocalLayoutOffset(center));
        // never an Event Graph: the guard above already narrowed this to a pose graph or a rule
        AbpVariableNodes.create(graph.graphModel, variable, position, false);
    }

    private void addStateMachine(Vector2f position) {
        var model = getGraph().graphModel;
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
    }

    /** Creates a state (plus its ANIMGRAPH body) at the given canvas-world position. */
    public void addStateAt(Vector2f position) {
        if (isReadOnly() || !(getGraph() instanceof AnimStateMachineGraph)) {
            return;
        }
        var model = getGraph().graphModel;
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
    }

    /** Rule graphs have no node of their own — dive through a synthetic subgraph handle. */
    public void diveIntoRule(WireModel wire) {
        if (!(getGraph() instanceof AnimStateMachineGraph)
                || !(getGraph().graphModel instanceof AnimStateMachineGraphModel smModel)) {
            return;
        }
        // ⚠️ read-only looks a rule up and never makes one: diving into a transition without a rule
        // used to give it one, an edit nobody asked for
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
