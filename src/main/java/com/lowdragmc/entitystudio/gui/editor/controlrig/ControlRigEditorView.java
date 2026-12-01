package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.google.common.util.concurrent.Runnables;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.RigDebugger;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.DocumentSave;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigEditorGraph;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphNode;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphView;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

/**
 * The Control Rig editor (doc 70 §6.14), laid out as the Animation Blueprint editor is:
 *
 * <pre>
 * ┌──────────────┬────────────────────────────┬──────────────┐
 * │ Preview      │   Graph                    │              │
 * │ (the rig run │   (the main graph and each │   Details    │
 * │  on a model) │    function, as tabs)      │  (what is    │
 * ├──────────────┤                            │   selected   │
 * │ Hierarchy |  ├────────────────────────────┤   at left)   │
 * │ Rig          │   Compiler Results         │              │
 * └──────────────┴────────────────────────────┴──────────────┘
 * </pre>
 *
 * What belongs to the rig and not to one of its graphs is at the left, once: the viewport that runs it, and under
 * that two tabs, its elements as a tree and the rest of it (settings, graphs, functions, variables). The centre is
 * the stock graph editor, a tab for the main graph and one for each function opened; under it, what the rig's last
 * compiling said. The right pane shows the properties of whatever is selected at the left or picked in the viewport.
 * A node selected in a graph is shown by that graph's own panel, as in every graph editor here.
 *
 * <p>One element is selected at a time, for the three panes that show it: the tree, the viewport and the Details.
 *
 * <p>Saving is the stock graph editor's, made to save the whole rig ({@link RigGraphEditorView}): any tab's Save
 * writes everything, and a change anywhere makes every tab unsaved. Undo is the main graph's, which keeps the rig's
 * own edits (an element added, a variable renamed) beside its own ({@link ControlRigDocument#edit}); a function's tab
 * keeps its own, a value typed in Details on one of its nodes among them ({@link ControlRigDocument#editGraph}).
 */
public class ControlRigEditorView extends View implements RigRunViewer, DocumentSave {

    private static final String VIEW_NAME = "es.view.control_rig";

    private final ControlRigDocument document;
    private final Consumer<CompoundTag> onSaved;
    private final RigGraphEditorView mainEditor;
    private final Map<ControlRigDocument.FunctionDocument, RigGraphEditorView> functionEditors =
            new IdentityHashMap<>();
    private final RigOutlinerPanel outliner;
    private final RigHierarchyPanel hierarchy;
    private final RigPreviewPanel preview;
    private final RigDebugSession debug;
    private final Inspector inspector = new Inspector();

    private final View outlinerPane;
    private final View executionPane;

    @Nullable
    private final ViewContainer listsContainer;

    @Nullable
    private final ViewContainer resultsContainer;

    /** The element the tree, the viewport and the Details pane are on; null for none. */
    @Nullable
    private RigElementKey selectedElement;

    /** Whether the selected element was the rig's own when last looked at; see {@link #isGone}. */
    private boolean selectedWasAuthored;

    @Nullable
    private final ViewContainer graphContainer;

    @Nullable
    private final SplittableWindow graphWindow;

    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private IResourcePath assetPath;

    /** Set by an edit that changes the Details pane's shape, and applied on the next tick. */
    @Nullable
    private Runnable deferredInspect;

    /** The graph node the Details pane shows now ({@link #describe}); null while it shows anything else. */
    @Nullable
    private RigGraphNode describing;

    /** The canvas {@link #describing} is selected on. */
    @Nullable
    private RigGraphView describingOn;

    private boolean selfInspecting;

    public ControlRigEditorView(ControlRigDocument document, Consumer<CompoundTag> onSaved) {
        super(VIEW_NAME, ESIcons.CONTROL_RIG);
        this.document = document;
        this.onSaved = onSaved;
        this.mainEditor = new RigGraphEditorView(document, () -> Component.translatable("es.control_rig.main_graph"));
        this.outliner = new RigOutlinerPanel(document, this);
        this.preview = new RigPreviewPanel(document, this);
        this.debug = new RigDebugSession(document, preview::liveRig);
        document.setRun(debug);
        // before the tree is made: it lists the rig as the viewport runs it, when it does
        document.setRunning(() -> {
            ControlRig rig = preview.liveRig();
            return rig == null ? null : rig.hierarchy();
        });
        this.hierarchy = new RigHierarchyPanel(document, this);
        inspector.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });

        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        // only this editor's own panes dock in here: one of the surrounding editor's dropped in would be destroyed
        // with the document. Before splitting, so the windows split out of this one have the filter too
        rootWindow.setViewFilter(panes::contains);
        var columns = rootWindow
                .splitStyle(style -> style.percentage(24).minPercentage(10).maxPercentage(60))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow leftColumn = columns.getFirst().setImmortal(true);
        var leftRows = leftColumn
                .splitStyle(style -> style.percentage(45).minPercentage(15).maxPercentage(85))
                .splitNew(YogaEdge.TOP);
        SplittableWindow previewWindow = leftRows.getFirst().setImmortal(true);
        SplittableWindow listsWindow = leftRows.getSecond().setImmortal(true);
        var mainArea = columns.getSecond()
                .setImmortal(true)
                .splitStyle(style -> style.percentage(76).minPercentage(30).maxPercentage(95))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow centre = mainArea.getFirst().setImmortal(true);
        SplittableWindow inspectorWindow = mainArea.getSecond().setImmortal(true);
        var centreRows = centre.splitStyle(
                        style -> style.percentage(78).minPercentage(30).maxPercentage(95))
                .splitNew(YogaEdge.TOP);
        SplittableWindow graphs = centreRows.getFirst().setImmortal(true);
        SplittableWindow resultsWindow = centreRows.getSecond().setImmortal(true);

        dock(previewWindow, pane("es.control_rig.preview.title", Icons.MESH, preview));
        // two tabs and not two columns: both answer "what is this rig made of", and a column each would leave
        // the graph the narrowest thing on screen
        View hierarchyPane = pane("es.control_rig.hierarchy.title", Icons.MODEL, hierarchy);
        dock(listsWindow, hierarchyPane);
        this.outlinerPane = pane("es.control_rig.outliner.title", ESIcons.CONTROL_RIG, outliner);
        dock(listsWindow, outlinerPane);
        this.listsContainer = listsWindow.getViewContainer();
        if (listsContainer != null) {
            listsContainer.selectView(hierarchyPane);
        }
        dock(inspectorWindow, pane("editor.view.inspector", Icons.SETTINGS, inspector));
        View resultsPane = pane("es.control_rig.results.title", Icons.FILE, new RigCompilerResultsPanel(this));
        dock(resultsWindow, resultsPane);
        this.executionPane = pane("es.control_rig.execution.title", Icons.PLAY, new RigExecutionPanel(this));
        dock(resultsWindow, executionPane);
        this.resultsContainer = resultsWindow.getViewContainer();
        if (resultsContainer != null) {
            resultsContainer.selectView(resultsPane);
        }
        mainEditor.setDynamicName(mainEditor::tabName);
        dock(graphs, mainEditor);
        this.graphContainer = graphs.getViewContainer();
        this.graphWindow = graphs;
        addChild(rootWindow);

        // a drop no inner window claims keeps bubbling, and the surrounding editor would take one of our panes
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view && panes.contains(view)) {
                e.stopPropagation();
            }
        });

        mainEditor.loadGraph(document.mainGraph(), onSaved);
        if (graphContainer != null) {
            graphContainer.selectView(mainEditor);
        }
        if (!document.writable()) {
            mainEditor.setReadOnly(true);
        }
        setDynamicName(this::tabName);
        // after the graph is loaded: loading one starts its history over
        document.setHistory(mainEditor.getCurrentView().getHistoryStack());
        document.setOnRestored(this::onRestored);

        // Building the Details pane again from inside one of its own rows' change takes the row away while it is
        // still being listened to, and every later keystroke is lost: an edit that changes the pane's shape asks
        // for it here, and it is done on the next tick.
        addEventListener(UIEvents.TICK, e -> {
            Runnable pending = deferredInspect;
            if (pending != null) {
                deferredInspect = null;
                pending.run();
            }
            // an element that is gone (deleted, an undo took it back, the model was changed) is not selected any more
            if (selectedElement != null && isGone(selectedElement)) {
                selectElement(null, null);
            }
            // The tree lists the rig as the viewport runs it, which has an element a frame or two after the rig
            // itself does: the row of one just added is not there to be shown as selected until then.
            hierarchy.followSelection(selectedElement);
            // A step that lands on a node somewhere else (inside the function just called, back out of it) is
            // followed there: what a step did is where the rig now is.
            ControlRigDocument.Drawn landed = debug.takeStepLanding();
            if (landed != null) {
                reveal(landed.graph(), landed.node());
            }
        });
    }

    /** The rig's run as this editor watches it: for the panes that show it, and for a test to drive. */
    public RigDebugSession debug() {
        return debug;
    }

    /** Brings forward the tab that lists the rig's instructions as they run. */
    public void showExecution() {
        if (resultsContainer != null) {
            resultsContainer.selectView(executionPane);
        }
    }

    // ------------------------------------------------------------------------------------- what the panes ask

    /**
     * Makes one of the rig's own edits (an edit that is not a graph's), kept for undoing, and brings the graphs'
     * bars in line with what the rig's compiling then says.
     *
     * @see ControlRigDocument#edit
     */
    public void edit(String name, @Nullable Object source, Runnable change) {
        document.edit(name, source, change);
        revalidate();
    }

    @Nullable
    public RigElementKey selectedElement() {
        return selectedElement;
    }

    /**
     * Selects an element for all three panes that show one, or none.
     *
     * @param from the pane the choice was made in, which is not told what it already shows; null to tell all
     */
    public void selectElement(@Nullable RigElementKey key, @Nullable Object from) {
        selectedElement = key;
        selectedWasAuthored = key != null && document.isAuthored(key);
        if (from != hierarchy) {
            hierarchy.showSelected(key);
        }
        if (key == null) {
            inspectNothing();
        } else {
            outliner.clearSelection();
            inspectElement(key);
        }
    }

    /**
     * Whether the selected element is in the rig no more.
     *
     * <p>Two rigs are asked, and they are a frame or two apart: the rig as authored, and the rig the viewport runs,
     * which is made anew after the authored one changes. So an element that was the rig's own is gone the moment the
     * authored rig has it no more, whatever the running one still shows; and one that only the running rig has (a
     * bone of the model, something the construction made) is gone when a running rig that is of the rig as it now
     * stands has it no more, and not before.
     */
    private boolean isGone(RigElementKey key) {
        if (document.isAuthored(key)) {
            selectedWasAuthored = true;
            return false;
        }
        if (selectedWasAuthored) {
            return true;
        }
        ControlRig running = preview.liveRig();
        if (running == null) {
            return true;
        }
        return running.definition() == document.definition()
                && !running.hierarchy().contains(key);
    }

    private void inspectElement(RigElementKey key) {
        describing = null;
        describingOn = null;
        selfInspecting = true;
        try {
            inspector.inspect(RigElementDetails.of(this, key), null, () -> {
                if (!selfInspecting && key.equals(selectedElement)) {
                    selectedElement = null;
                    hierarchy.showSelected(null);
                }
            });
        } finally {
            selfInspecting = false;
        }
    }

    /** The skeleton of the model in the viewport, for its bones to be brought into the rig; null for none. */
    @Nullable
    public Skeleton previewSkeleton() {
        return preview.previewedSkeleton();
    }

    /** The viewport: for a test to look at and drive. */
    public RigPreviewPanel preview() {
        return preview;
    }

    /** Brings forward the tab that lists the rest of the rig: its settings, graphs, functions and variables. */
    public void showOutliner() {
        if (listsContainer != null) {
            listsContainer.selectView(outlinerPane);
        }
    }

    /** The elements' tree: for a test to click its rows. */
    public RigHierarchyPanel hierarchyPanel() {
        return hierarchy;
    }

    /** An undo or a redo put the whole rig back: every graph is drawn again from what it now is. */
    private void onRestored() {
        // A node's rows go with the rest below; the canvas it is selected on says it again once it has drawn it again.
        // Only that one: any other node still selected is not what the pane was showing.
        RigGraphView shownOn = describing != null ? describingOn : null;
        mainEditor.getCurrentView().rebuildGraphUI();
        for (var entry : List.copyOf(functionEditors.entrySet())) {
            if (document.functionDocuments().contains(entry.getKey())) {
                entry.getValue().getCurrentView().rebuildGraphUI();
            } else {
                // its function is not in the rig any more
                closeFunction(entry.getKey());
            }
        }
        revalidate();
        // The Details pane's rows were built for what was there before: a variable by its place in the list, a
        // function by an object that may be gone. Now, not on the next tick, which would ask those rows first.
        RigElementKey still = selectedElement != null && !isGone(selectedElement) ? selectedElement : null;
        selectElement(still, null);
        if (shownOn != null) {
            shownOn.describeAgain();
        }
    }

    private static View pane(String name, IGuiTexture icon, UIElement content) {
        View view = new View(name, icon);
        view.addChild(content);
        return view;
    }

    private void dock(SplittableWindow window, View view) {
        ViewContainer container = window.getViewContainer();
        if (container != null) {
            container.addView(view);
            panes.add(view);
            DocumentPanes.confine(view);
        }
    }

    public ControlRigDocument document() {
        return document;
    }

    /** The main graph's tab: for a test to look at and drive. */
    public RigGraphEditorView mainEditor() {
        return mainEditor;
    }

    /** The left pane: for a test to click its rows. */
    public RigOutlinerPanel outliner() {
        return outliner;
    }

    public boolean inspectorHasContent() {
        return inspector.getInspectedConfigurable() != null;
    }

    public void setAssetPath(@Nullable IResourcePath assetPath) {
        this.assetPath = assetPath;
    }

    private Component tabName() {
        String name =
                assetPath == null ? Component.translatable(VIEW_NAME).getString() : AssetLookup.displayName(assetPath);
        return Component.literal(isAnyEditorDirty() ? name + " *" : name);
    }

    // -------------------------------------------------------------------------------------------------- graphs

    /** Brings the main graph's tab forward. */
    public void showMainGraph() {
        mainEditor.popToLevel(0);
        if (graphContainer != null) {
            graphContainer.selectView(mainEditor);
        }
    }

    /**
     * Opens a function's body as a tab beside the main graph, made the first time it is asked for. A tab and not a
     * step down from the node that calls it: a function is called from many places and belongs to none of them, and
     * a tab keeps its own undo.
     */
    public void showFunction(ControlRigDocument.FunctionDocument function) {
        RigGraphEditorView view = functionEditors.get(function);
        if (view == null || view.getViewContainer() == null) {
            view = new RigGraphEditorView(document, () -> Component.literal(function.name()));
            view.setDynamicName(view::tabName);
            view.setCanRemove(true);
            RigGraphEditorView closing = view;
            view.addEventListener(UIEvents.REMOVED, e -> {
                if (functionEditors.get(function) == closing) {
                    functionEditors.remove(function);
                }
                panes.remove(closing);
                DocumentPanes.release(closing);
                forgetNodeOf(closing);
                closing.clear();
            });
            functionEditors.put(function, view);
            if (graphWindow != null) {
                dock(graphWindow, view);
            }
            view.loadGraph(function.graph(), onSaved);
            if (!document.writable()) {
                view.setReadOnly(true);
            }
        }
        if (graphContainer != null) {
            graphContainer.selectView(view);
        }
    }

    /** Closes the tab of a function that has been removed, so its graph cannot be edited back into the rig. */
    public void closeFunction(ControlRigDocument.FunctionDocument function) {
        RigGraphEditorView view = functionEditors.remove(function);
        if (view == null) {
            return;
        }
        panes.remove(view);
        forgetNodeOf(view);
        view.clear();
        view.removeSelf();
        showMainGraph();
    }

    /**
     * Clears the Details pane of a node of a tab being closed: a value typed there would have no tab's history to be
     * kept in.
     */
    private void forgetNodeOf(RigGraphEditorView tab) {
        if (describing != null && describingOn == tab.getCurrentView()) {
            inspectNothing();
        }
    }

    @Nullable
    private RigGraphEditorView editorOf(RigEditorGraph graph) {
        if (graph == document.mainGraph()) {
            return mainEditor;
        }
        for (var entry : functionEditors.entrySet()) {
            if (entry.getKey().graph() == graph) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * Shows every graph's bar what the rig's compiling says now. An edit made outside a graph (a variable renamed,
     * a function's parameters changed) reaches no graph's own notice of change.
     */
    public void revalidate() {
        mainEditor.getCurrentView().refreshGraphLogger();
        for (RigGraphEditorView view : functionEditors.values()) {
            view.getCurrentView().refreshGraphLogger();
        }
    }

    /** Brings the node a message is about into view, in its graph's tab, selected. */
    public void reveal(ControlRigDocument.Message message) {
        if (message.graph() != null) {
            reveal(message.graph(), message.node());
        }
    }

    /** Brings a node of the rig as it runs into view, where it is drawn; nothing for one that is drawn nowhere. */
    public void reveal(RigDebugger.Node node) {
        ControlRigDocument.Drawn at = document.drawnAt(node);
        if (at != null) {
            reveal(at.graph(), at.node());
        }
    }

    /** Brings a graph's tab forward, and a node of it into view, selected; the tab alone for no node. */
    public void reveal(RigEditorGraph graph, @Nullable UUID nodeId) {
        if (graph == document.mainGraph()) {
            showMainGraph();
        } else {
            for (ControlRigDocument.FunctionDocument function : document.functionDocuments()) {
                if (function.graph() == graph) {
                    showFunction(function);
                }
            }
        }
        RigGraphEditorView editor = editorOf(graph);
        // something said of a graph and of no node in it: its tab brought forward is all there is to show
        if (editor == null
                || nodeId == null
                || !(graph.graphModel.getModel(nodeId) instanceof AbstractNodeModel node)) {
            return;
        }
        var view = editor.getCurrentView();
        view.batchSelection(() -> {
            view.clearAllSelected();
            view.addSelected(node);
        });
        var at = node.getPosition();
        view.fitGraph(at.x - 220f, at.y - 160f, at.x + 440f, at.y + 320f, 20f);
    }

    // ------------------------------------------------------------------------------------------------- details

    /** Shows something's properties in the Details pane. */
    public void inspect(IConfigurable configurable) {
        describing = null;
        describingOn = null;
        if (selectedElement != null) {
            // the pane is another thing's now
            selectedElement = null;
            hierarchy.showSelected(null);
        }
        selfInspecting = true;
        try {
            inspector.inspect(configurable, null, () -> {
                if (!selfInspecting) {
                    outliner.clearSelection();
                }
            });
        } finally {
            selfInspecting = false;
        }
    }

    public static final String NODE_VALUES_ID = "es_rig_node_values";

    private static final String NODE_VALUE_EDIT = "es.control_rig.edit.node_value";

    /**
     * Shows a node of a graph in the Details pane: a row for each value typed on it, to change it there as on the
     * node; then what it is, what it does, and what each of its pins is for. A node with neither clears the pane of
     * another node.
     *
     * <p>A value typed there is kept for undoing; one pin typed in again and again is one step.
     *
     * @param canvas the canvas the node is selected on
     */
    public void describe(RigGraphNode node, RigGraphView canvas) {
        UUID uid = node.getNodeModel() == null ? null : node.getNodeModel().getUid();
        List<Configurator> rows =
                node.valueRows((pin, change) -> writeValue(canvas, uid == null ? null : List.of(uid, pin), change));
        UIElement described = node.createDescriptionUI();
        if (rows.isEmpty() && described == null) {
            if (describing != null) {
                inspectNothing();
            }
            return;
        }
        inspect(IConfigurable.create(group -> {
            if (!rows.isEmpty()) {
                ConfiguratorGroup values = new ConfiguratorGroup("es.control_rig.node.values", false);
                values.setTips("es.control_rig.node.values.tips");
                values.setId(NODE_VALUES_ID);
                rows.forEach(values::addConfigurator);
                // a rig that cannot be written: its values are read here, as its graphs are
                values.setActive(document.writable());
                group.addConfigurator(values);
            }
            if (described != null) {
                group.addConfigurator(new PanelConfigurator(described));
            }
        }));
        describing = node;
        describingOn = canvas;
    }

    /**
     * A value typed in the Details pane on a node, kept where the edits of the node's graph are kept: the main graph's
     * history, beside the rig's own edits ({@link #edit}); a function's tab's own history, beside its canvas's
     * ({@link ControlRigDocument#editGraph}).
     */
    private void writeValue(RigGraphView canvas, @Nullable Object source, Runnable change) {
        if (canvas.getGraph() instanceof RigEditorGraph graph && graph != document.mainGraph()) {
            document.editGraph(graph, canvas.getHistoryStack(), NODE_VALUE_EDIT, source, change, () -> {
                canvas.rebuildGraphUI();
                revalidate();
            });
            revalidate();
        } else {
            edit(NODE_VALUE_EDIT, source, change);
        }
    }

    /**
     * The node selected on a canvas drawn again as another node object (an undo, a redo): its rows are made again for
     * the new one if the pane shows the old one. A pane showing something picked since (an element) is left as it is.
     */
    public void redrawn(RigGraphNode was, RigGraphNode now, RigGraphView canvas) {
        if (describing == was) {
            describe(now, canvas);
        }
    }

    /**
     * Clears the Details pane if it is showing {@code node}: the node is not the one selected any more, or not in its
     * graph (deleted). Its rows would write to nothing.
     */
    public void undescribe(RigGraphNode node) {
        if (describing == node) {
            inspectNothing();
        }
    }

    /**
     * The one node selected in the graph tab in front, or null for none or several: whose workings the viewport draws
     * where the node's state can draw them.
     */
    @Nullable
    public UUID selectedNode() {
        for (RigGraphEditorView view : graphEditors()) {
            ViewContainer container = view.getViewContainer();
            if (container != null
                    && container.isViewSelected(view)
                    && view.getCurrentView() instanceof RigGraphView graph) {
                AbstractNodeModel node = graph.soleSelected();
                return node == null ? null : node.getUid();
            }
        }
        return null;
    }

    private List<RigGraphEditorView> graphEditors() {
        List<RigGraphEditorView> all = new ArrayList<>();
        all.add(mainEditor);
        all.addAll(functionEditors.values());
        return all;
    }

    /** Shows one of the rig's variables in the Details pane, as picking it in the list beside the graphs does. */
    public void inspectVariable(int index) {
        inspect(RigDetails.variable(this, index));
    }

    /** The Details pane: for a test to read. */
    public UIElement inspectorForTests() {
        return inspector;
    }

    /** The same on the next tick: for an edit made from a row of the pane itself that changes what rows it has. */
    public void inspectLater(Runnable inspect) {
        deferredInspect = inspect;
    }

    public void inspectNothing() {
        describing = null;
        describingOn = null;
        selfInspecting = true;
        try {
            inspector.clear();
        } finally {
            selfInspecting = false;
        }
        outliner.clearSelection();
    }

    // -------------------------------------------------------------------------------------------------- closing

    private boolean isAnyEditorDirty() {
        if (mainEditor.isDirty()) {
            return true;
        }
        for (RigGraphEditorView view : functionEditors.values()) {
            if (view.isDirty()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean saveDocument() {
        mainEditor.notifySaved();
        return true;
    }

    /**
     * Unsaved work is the author's to keep: the graph editor's own question before closing cannot be reached here
     * (its tab cannot be closed), so it is asked on the rig's tab.
     */
    @Override
    protected void onClose() {
        if (!isAnyEditorDirty() || !document.writable()) {
            clearEditors();
            removeSelf();
            return;
        }
        Dialog.showCancelableCheck(
                        "Dialog.notify",
                        "view.save_before_close.info",
                        save -> {
                            if (save) {
                                mainEditor.notifySaved();
                            }
                            clearEditors();
                            removeSelf();
                        },
                        Runnables.doNothing())
                .show(getModularUI());
    }

    private void clearEditors() {
        document.setHistory(null);
        document.setOnRestored(null);
        document.setRunning(null);
        document.setRun(null);
        debug.dispose();
        preview.dispose();
        mainEditor.clear();
        for (RigGraphEditorView view : functionEditors.values()) {
            view.clear();
        }
        for (View pane : panes) {
            DocumentPanes.release(pane);
        }
    }
}
