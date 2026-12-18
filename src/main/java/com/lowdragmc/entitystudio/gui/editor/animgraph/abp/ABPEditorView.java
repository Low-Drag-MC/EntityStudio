package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.google.common.util.concurrent.Runnables;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayerBlend;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.DetailsRows;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.DocumentSave;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AbpRig;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimDebugSource;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendProfileOptions;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RigidBodyEditorNode;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.configurator.ReadOnlyRows;
import com.lowdragmc.entitystudio.gui.editor.prefab.RigidBodyGizmo;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRows;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewWind;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlueprintJavaUpdates;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.VarTypeRows;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

/**
 * The Animation Blueprint editor — Unreal Persona's three panes (design doc 14 §2.3):
 * <pre>
 * ┌──────────────┬────────────────────────────┬──────────────┐
 * │ Preview      │                            │              │
 * ├──────────────┤   Graph document           │  Inspector   │
 * │ Outliner     │   (breadcrumb / dives /    │  (selected   │
 * │  Main Graph  │    state machine canvas)   │   ABP item)  │
 * │  Variables   │                            │              │
 * └──────────────┴────────────────────────────┴──────────────┘
 * </pre>
 * Everything that belongs to the document rather than to one graph (variables, layers, the preview) lives in the left
 * column, once. The centre is the stock {@code GraphEditorView} stack embedded unchanged — the Main Anim Graph, the
 * Event Graph and each opened layer as tabs — so breadcrumbs, dives and the state machine canvas work as they are.
 *
 * <p>The right pane inspects ABP items only. Graph node selection still goes to the graph view's own inspector panel:
 * the framework fires it into {@code GraphView.inspector} from a protected per-element hook with no listener seam, so
 * unifying the two would mean subclassing the selection choke point — deferred (doc 14 Q17).
 */
public class ABPEditorView extends View implements AnimDebugSource, DocumentSave {

    private static final String VIEW_NAME = "es.view.abp";

    private final AnimationBlueprint blueprint;
    private final AbpGraphEditorView graphEditor;
    /**
     * The Event Graph, a sibling tab rather than loaded into the same view: {@code GraphView.loadGraph} clears the undo
     * stack, so swapping would throw away the history of the graph you just left.
     */
    private final AbpGraphEditorView eventGraphEditor;

    private final AnimPreviewPanel preview;
    private final AbpOutlinerPanel outliner;
    /** The rig this blueprint is authored against: its bones and its blend profiles, to name or drag. */
    private final AbpSkeletonPanel skeletonPanel;

    private final Inspector inspector = new Inspector();

    /** The centre container — each animation layer opens as another tab in here. */
    @Nullable
    private final ViewContainer graphContainer;
    /** The window those tabs dock into, kept so a layer tab can be added after construction. */
    @Nullable
    private final SplittableWindow graphWindow;
    /** One editor per animation layer, created the first time that layer is opened. */
    private final Map<AbpLayer, AbpGraphEditorView> layerEditors = new IdentityHashMap<>();
    /** See {@link #activeGraphEditor()}. */
    @Nullable
    private AbpGraphEditorView lastClickedGraph;
    /** The whole-document save handler, shared by every tab. */
    private final Consumer<CompoundTag> onSaved;

    private final boolean writable;
    /** The panes this editor owns, for the drag guard below. */
    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private IResourcePath assetPath;
    /** Set by an edit that changes the inspector's shape; applied on the next tick (see the constructor). */
    @Nullable
    private VariableDeclarationModelBase deferredInspect;
    /** True while this view is itself handing the Details pane a new configurable. */
    private boolean selfInspecting;

    public ABPEditorView(AnimationBlueprint blueprint, Consumer<CompoundTag> onSaved) {
        this(blueprint, onSaved, true);
    }

    /**
     * @param writable false for a blueprint that cannot be saved where it is (a built-in): its graphs open read only
     *                 and Save does nothing; it is changed by copying it into the project.
     */
    public ABPEditorView(AnimationBlueprint blueprint, Consumer<CompoundTag> onSaved, boolean writable) {
        super(VIEW_NAME, Icons.NODE);
        this.blueprint = blueprint;
        this.writable = writable;
        this.onSaved = writable ? onSaved : saved -> {};
        this.graphEditor = new AbpGraphEditorView(blueprint);
        this.eventGraphEditor = new AbpGraphEditorView(blueprint, "es.abp.event_graph");
        // before the graphs load: inline editors are built as a graph loads and read the flag as they go
        graphEditor.setReadOnly(!writable);
        eventGraphEditor.setReadOnly(!writable);
        this.preview = new AnimPreviewPanel(blueprint);
        this.outliner = new AbpOutlinerPanel(blueprint, this);
        this.skeletonPanel = new AbpSkeletonPanel(blueprint);
        inspector.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });

        // The editor shell's own docking primitives, one level down: each pane is a View with a tab, so
        // panes can be re-docked and animation layers are just extra tabs beside the Main Anim Graph.
        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        // Only our own panes may dock in here, or a pane from the surrounding editor (the Scene, say)
        // dropped in would be destroyed with the document. Set before splitting: windows split out of
        // this one inherit the filter.
        rootWindow.setViewFilter(panes::contains);
        var columns = rootWindow
                .splitStyle(style -> style.percentage(22).minPercentage(10).maxPercentage(60))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow leftColumn = columns.getFirst().setImmortal(true);
        var mainArea = columns.getSecond()
                .setImmortal(true)
                .splitStyle(style -> style.percentage(74).minPercentage(30).maxPercentage(95))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow graphWindow = mainArea.getFirst().setImmortal(true);
        SplittableWindow inspectorWindow = mainArea.getSecond().setImmortal(true);
        var leftRows = leftColumn
                .splitStyle(style -> style.percentage(45).minPercentage(15).maxPercentage(85))
                .splitNew(YogaEdge.TOP);
        SplittableWindow previewWindow = leftRows.getFirst().setImmortal(true);
        SplittableWindow outlinerWindow = leftRows.getSecond().setImmortal(true);

        dock(previewWindow, pane("es.abp.preview.title", Icons.MESH, preview));
        dock(outlinerWindow, pane("es.abp.outliner.title", Icons.MODEL, outliner));
        // A tab beside the outliner, not a fourth column: both answer "what can I name from here" (the
        // blueprint's variables and layers, the rig's bones and tables), and a column each would leave
        // the graph the narrowest thing on screen.
        dock(outlinerWindow, pane("es.abp.skeleton.title", Icons.MODEL, skeletonPanel));
        dock(inspectorWindow, pane("editor.view.inspector", Icons.SETTINGS, inspector));
        // the graph editor is a View already; it only needs a tab label
        graphEditor.setDynamicName(graphEditor::tabName);
        dock(graphWindow, graphEditor);
        eventGraphEditor.setDynamicName(eventGraphEditor::tabName);
        dock(graphWindow, eventGraphEditor);
        trackClicks(graphEditor);
        trackClicks(eventGraphEditor);
        this.graphContainer = graphWindow.getViewContainer();
        this.graphWindow = graphWindow;
        addChild(rootWindow);

        // On top of the viewFilter: a drop no inner window claims (over a tab header, say) keeps
        // bubbling, and the editor's own centre window would take our pane. Never let one escape.
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view && panes.contains(view)) {
                e.stopPropagation();
            }
        });

        // every graph tab serializes the whole document (see AbpGraphEditorView), so any tab's Save writes
        // everything and an edit in one dirties the others
        graphEditor.loadGraph(blueprint.mainGraph(), onSaved);
        eventGraphEditor.loadGraph(blueprint.eventGraph(), onSaved);
        if (graphContainer != null) {
            graphContainer.selectView(graphEditor);
        }
        setDynamicName(this::tabName);

        // Rebuilding the inspector from inside a configurator's own change event detaches the widget
        // still on the dispatch stack, and ModularUI keeps `focusedElement` pointing at it, silently
        // swallowing every later keystroke. So a re-inspect triggered by an edit waits for the next tick.
        addEventListener(UIEvents.TICK, e -> {
            VariableDeclarationModelBase pending = deferredInspect;
            if (pending != null) {
                deferredInspect = null;
                inspectVariable(pending);
            }
            chainFocus = selectedChainBone();
            reapplyPreviewValues();
        });
        // The viewport is told which chain is being looked at rather than asking: a gizmo reading the
        // editor's selection itself would answer the same into a second open document (the rule
        // GizmoContext states for `selected`).
        preview.setChainFocus(() -> chainFocus);
    }

    /** Wraps a plain panel as a dockable pane. */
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
            // and tell the shell to refuse it, so confinement holds in both directions
            DocumentPanes.confine(view);
        }
    }

    /** The document this view edits — used by the client autotest harness. */
    public AnimationBlueprint blueprint() {
        return blueprint;
    }

    /** Whether the right pane currently shows anything — used by the client autotest harness. */
    public boolean inspectorHasContent() {
        return inspector.getInspectedConfigurable() != null;
    }

    /**
     * The bound bone of the Anim Dynamics node the graph has selected ({@code RigidBodyGizmo.FOCUS} for a Rigid Body
     * node), or {@code ""} when none is. Never {@code null}: null means "this viewport has no notion of a focused
     * chain", which is what a prefab viewport passes ({@code GizmoContext.chainFocus}).
     */
    private String chainFocus = "";

    /** Polled on the tick rather than pushed: the graph framework owns selection, and this is one read. */
    private String selectedChainBone() {
        if (!(activeGraphEditor().getCurrentView() instanceof ESAnimGraphView view)) {
            return "";
        }
        for (var model : view.getSelected()) {
            if (model instanceof ICustomNodeModel custom && custom.getNode() instanceof AnimDynamicsEditorNode chain) {
                return chain.boundBone();
            }
            if (model instanceof ICustomNodeModel custom && custom.getNode() instanceof RigidBodyEditorNode) {
                return RigidBodyGizmo.FOCUS;
            }
        }
        return "";
    }

    /** The preview viewport's blueprint driver — used by the client autotest harness. */
    @Nullable
    public AnimationBlueprintComponent previewDriver() {
        return preview.driver();
    }

    /** The blueprint editor debugs its own preview — what every live overlay in its graphs reads. */
    @Nullable
    @Override
    public AnimationBlueprintComponent debugComponent() {
        return preview.driver();
    }

    /** The document's own instance: the driver's, or its live overlay's while previewed on a main blueprint. */
    @Nullable
    @Override
    public AnimGraphInstance debugInstance() {
        return preview.documentInstance();
    }

    /** The preview viewport itself — its root motion mode, transport and scene editor. */
    public AnimPreviewPanel previewPanel() {
        return preview;
    }

    /** The centre pane's graph editor — used by the client autotest harness to navigate. */
    public AbpGraphEditorView graphEditor() {
        return graphEditor;
    }

    /** Outliner row elements in display order — used by the client autotest harness. */
    public List<UIElement> outlinerRows() {
        return outliner.rowElements();
    }

    /** The library path this document was opened from; also what the preview matches targets against. */
    public void setAssetPath(@Nullable IResourcePath assetPath) {
        this.assetPath = assetPath;
    }

    private Component tabName() {
        // the asset's name, as every document tab says it, not the path (which carries the type suffix)
        String name =
                assetPath == null ? Component.translatable(VIEW_NAME).getString() : AssetLookup.displayName(assetPath);
        if (!writable) {
            return Component.translatable("es.abp.read_only_tab", name);
        }
        return Component.literal(graphEditor.isDirty() ? name + " *" : name);
    }

    public boolean isWritable() {
        return writable;
    }

    /** Every tab writes the whole blueprint, so the main graph's save is the document's. */
    @Override
    public boolean saveDocument() {
        if (!writable) {
            return false;
        }
        graphEditor.notifySaved();
        return true;
    }

    /**
     * Unsaved edits are the user's to keep: the graph editor's own save-before-close prompt is unreachable here (its
     * tab here cannot be closed), so it is mirrored on the blueprint tab. The global {@code SubgraphRegistry}
     * registration each tab makes on load is dropped by {@code GraphEditorView.onRemoved} when this view is removed,
     * for every tab: one in the back is still a child, only hidden.
     */
    @Override
    protected void onClose() {
        if (!writable || !isAnyEditorDirty()) {
            clearGraphEditors();
            removeSelf();
            return;
        }
        Dialog.showCancelableCheck(
                        "Dialog.notify",
                        "view.save_before_close.info",
                        save -> {
                            if (save) {
                                graphEditor.notifySaved();
                            }
                            clearGraphEditors();
                            removeSelf();
                        },
                        Runnables.doNothing())
                .show(getModularUI());
    }

    /**
     * Whether any tab has unsaved work. Every tab serializes the whole document, but the dirty check is a poll driven
     * by the view's own tick and a tab not in front is not ticked, so asking only the Main tab could close away a layer
     * tab's work without a prompt.
     */
    private boolean isAnyEditorDirty() {
        if (graphEditor.isDirty() || eventGraphEditor.isDirty()) {
            return true;
        }
        for (AbpGraphEditorView view : layerEditors.values()) {
            if (view.isDirty()) {
                return true;
            }
        }
        return false;
    }

    private void clearGraphEditors() {
        graphEditor.clear();
        for (AbpGraphEditorView view : layerEditors.values()) {
            view.clear();
        }
        // and the viewport's own object tree, which is told rather than dropped (AnimPreviewPanel.dispose)
        preview.dispose();
        for (View pane : panes) {
            DocumentPanes.release(pane);
        }
    }

    // ---- outliner callbacks

    /**
     * Navigates back to the Main Anim Graph by popping the dive stack rather than re-loading:
     * {@code getCurrentView()} is the topmost dive view, so loading into it would bind the main graph to the wrong
     * level while the breadcrumb still showed a subgraph, and {@code GraphView.loadGraph} clears the undo history even
     * for the graph already on screen. {@code popToLevel(0)} is a no-op at the root.
     */
    public void loadMainGraph() {
        graphEditor.popToLevel(0);
        if (graphContainer != null) {
            graphContainer.selectView(graphEditor);
        }
    }

    /** Brings the Event Graph tab to the front — the outliner row's double-click target. */
    public void loadEventGraph() {
        if (graphContainer != null) {
            graphContainer.selectView(eventGraphEditor);
        }
    }

    public AbpGraphEditorView eventGraphEditor() {
        return eventGraphEditor;
    }

    /**
     * Opens an animation layer's body as a sibling tab, created on first use.
     *
     * <p>A tab and not a dive: {@code enterExternalGraph} needs a resource path (a layer is a segment of one asset),
     * and {@code enterSubgraph} needs the calling node to own the inner model, which a layer must not be since its
     * implementation is swappable. Tabs also keep each layer's undo history, which {@code loadGraph} would clear.
     */
    public void loadLayerGraph(AbpLayer layer) {
        AbpGraphEditorView view = layerEditors.get(layer);
        if (view == null || view.getViewContainer() == null) {
            view = new AbpGraphEditorView(blueprint, () -> Component.literal(layer.name()));
            view.setDynamicName(view::tabName);
            // Closable and re-openable by double-clicking the outliner row, as in Unreal: layer tabs are
            // the ones an author accumulates.
            view.setCanRemove(true);
            trackClicks(view);
            AbpGraphEditorView closing = view;
            view.addEventListener(UIEvents.REMOVED, e -> {
                // so re-opening builds a fresh view rather than one no longer in any container
                if (layerEditors.get(layer) == closing) {
                    layerEditors.remove(layer);
                }
                if (lastClickedGraph == closing) {
                    lastClickedGraph = null;
                }
                panes.remove(closing);
                DocumentPanes.release(closing);
                closing.clear();
            });
            layerEditors.put(layer, view);
            if (graphWindow != null) {
                dock(graphWindow, view);
            }
            // the same whole-document save handler as the other tabs
            view.setReadOnly(!writable);
            view.loadGraph(layer.graph(), onSaved);
        }
        if (graphContainer != null) {
            graphContainer.selectView(view);
        }
    }

    /** Drops a deleted layer's tab, so a stale graph cannot be edited back into existence. */
    public void closeLayerGraph(AbpLayer layer) {
        AbpGraphEditorView view = layerEditors.remove(layer);
        if (view == null) {
            return;
        }
        panes.remove(view);
        view.clear();
        view.removeSelf();
        if (graphContainer != null) {
            graphContainer.selectView(graphEditor);
        }
    }

    /**
     * Re-runs the graph's compile diagnostics. Variable edits happen outside the graph model, so the framework's change
     * hook never fires for them, and an "unknown variable" error would linger after the variable was added.
     */
    public void revalidate() {
        // every tab, not the one in front: a renamed variable is read by all of them, and a tab in the back would
        // come forward still showing the old error
        graphEditor.getCurrentView().refreshGraphLogger();
        eventGraphEditor.getCurrentView().refreshGraphLogger();
        for (AbpGraphEditorView view : layerEditors.values()) {
            view.getCurrentView().refreshGraphLogger();
        }
    }

    /**
     * The graph tab the author is working in: the last one clicked if it is still in front of its window, else the
     * first in front. Tabs can be split side by side, so being in front alone can name more than one.
     */
    private AbpGraphEditorView activeGraphEditor() {
        if (lastClickedGraph != null && isInFront(lastClickedGraph)) {
            return lastClickedGraph;
        }
        if (isInFront(graphEditor)) {
            return graphEditor;
        }
        if (isInFront(eventGraphEditor)) {
            return eventGraphEditor;
        }
        for (AbpGraphEditorView view : layerEditors.values()) {
            if (isInFront(view)) {
                return view;
            }
        }
        return graphEditor;
    }

    private static boolean isInFront(View view) {
        ViewContainer container = view.getViewContainer();
        return container != null && container.isViewSelected(view);
    }

    private void trackClicks(AbpGraphEditorView view) {
        view.addEventListener(UIEvents.MOUSE_DOWN, e -> lastClickedGraph = view, true);
    }

    /**
     * A graph row is selected but has no properties of its own yet: an empty Details pane rather than
     * {@link #inspectNothing()}, which would drop the outliner's selection.
     */
    public void inspectGraph() {
        inspectDocument(IConfigurable.create(group -> {}));
    }

    public void inspectNothing() {
        selfInspecting = true;
        try {
            inspector.clear();
        } finally {
            selfInspecting = false;
        }
        outliner.clearSelection();
    }

    /**
     * Every document inspection goes through here so the Details pane and the outliner cannot disagree: whoever takes
     * the pane over next, or clears it, drops the outliner's row highlight. Our own switch from one row to another is
     * exempt, since the tree list has already moved its selection by the time it calls us.
     */
    private void inspectDocument(IConfigurable configurable) {
        inspectDocument(configurable, false);
    }

    /**
     * @param live rows that write into the running preview, not the document: they stay editable on a read-only
     *             document, since driving a built-in's preview is how it is looked at
     */
    private void inspectDocument(IConfigurable configurable, boolean live) {
        selfInspecting = true;
        try {
            var rows = inspector.inspect(configurable, null, () -> {
                if (!selfInspecting) {
                    outliner.clearSelection();
                }
            });
            if (!writable && !live && rows != null) {
                ReadOnlyRows.apply(rows);
            }
        } finally {
            selfInspecting = false;
        }
    }

    /**
     * Basic Settings — the blueprint's own class defaults (Unreal's Details panel on an ABP):
     *
     * <ul>
     *   <li>Preview Subject: what the preview viewport instantiates, a Source Model or a prefab ({@link PreviewRows}).
     *       Unreal keeps the Preview Mesh on the asset so the preview does not depend on what else is open.
     *   <li>Target Skeleton: the rig the preview plays on and the blend profile dropdowns read their names off —
     *       Unreal's {@code UAnimBlueprint::TargetSkeleton}; blank means the one the subject brings.
     *   <li>Preview Main Blueprint: the blueprint the preview runs this one on, as its overlay — Unreal's Preview
     *       Animation Blueprint ({@link AnimationBlueprint#previewMainBlueprint}).
     *   <li>Root Motion Mode: what the graph does with its clips' root motion; see {@link RootMotionMode}.
     * </ul>
     */
    public void inspectBasicSettings() {
        inspectDocument(IConfigurable.create(group -> {
            // one subject, one row (see PreviewRows)
            group.addConfigurator(PreviewRows.subjectRow(
                    "es.preview.subject", blueprint::previewSubject, blueprint::setPreviewSubject));
            group.addConfigurator(PreviewRows.skeletonRow(
                    "es.abp.target_skeleton", blueprint::targetSkeleton, blueprint::setTargetSkeleton));
            Configurator main = InspectorFields.assetRef(
                    "es.abp.preview_main",
                    ESAssetKinds.BLUEPRINT,
                    blueprint::previewMainBlueprint,
                    this::setPreviewMainBlueprint);
            main.setTips("es.abp.preview_main.tip");
            group.addConfigurator(main);
            SelectorConfigurator<RootMotionMode> mode = new SelectorConfigurator<>(
                    "es.abp.root_motion_mode",
                    blueprint::rootMotionMode,
                    blueprint::setRootMotionMode,
                    RootMotionMode.DEFAULT,
                    false,
                    List.of(RootMotionMode.values()),
                    EnumAccessor::getEnumDisplayKey);
            mode.selector.layout(l -> l.widthPercent(100));
            mode.setTips(Component.translatable("es.abp.root_motion_mode.tip"));
            group.addConfigurator(ConfiguratorLayouts.shrinkLabel(mode));
            group.addConfigurator(javaUpdatesRow());
            group.addConfigurator(DetailsRows.readOnlyRow("es.abp.java_updates.notes", this::javaUpdateNotes));
            group.addConfigurator(layerInterfacesRow());
        }));
    }

    private void setPreviewMainBlueprint(String ref) {
        // naming itself would run its saved copy with the open one linked over it
        boolean self =
                assetPath != null && assetPath.equals(AssetLookup.pathOf(AnimationBlueprintResource.INSTANCE, ref));
        blueprint.setPreviewMainBlueprint(self ? "" : ref);
    }

    /**
     * The animation layer interfaces this blueprint implements (doc 76) — Unreal's Implemented Interfaces in Class
     * Settings. Picking one declares its layers; they then keep their names and inputs while it is picked.
     */
    private Configurator layerInterfacesRow() {
        List<String> picked = new ArrayList<>(blueprint.layerInterfaces());
        ArrayConfiguratorGroup<String> rows = new ArrayConfiguratorGroup<>(
                "es.abp.layer_interfaces",
                false,
                () -> picked,
                (get, set) -> InspectorFields.assetRef("", ESAssetKinds.ANIM_LAYER_INTERFACE, get, set),
                true);
        rows.setTips("es.abp.layer_interfaces.tip");
        rows.setAddDefault(() -> "");
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(list -> {
            picked.clear();
            picked.addAll(list);
            // blanks are rows still being filled in; setLayerInterfaces drops them
            blueprint.setLayerInterfaces(list);
            revalidate();
        });
        return rows;
    }

    private Configurator javaUpdatesRow() {
        List<String> picked = new ArrayList<>(blueprint.javaUpdates());
        ArrayConfiguratorGroup<String> rows =
                new ArrayConfiguratorGroup<>("es.abp.java_updates", false, () -> picked, this::javaUpdatePicker, true);
        rows.setTips("es.abp.java_updates.tips");
        rows.setAddDefault(() -> "");
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(list -> {
            picked.clear();
            picked.addAll(list);
            // blanks are rows still being filled in; setJavaUpdates drops them
            blueprint.setJavaUpdates(list);
            revalidate();
        });
        return rows;
    }

    private Configurator javaUpdatePicker(Supplier<String> get, Consumer<String> set) {
        SearchComponentConfigurator<String> picker = new SearchComponentConfigurator<>(
                "",
                get,
                set,
                "",
                true,
                (word, found) -> {
                    String search = word.toLowerCase(Locale.ROOT);
                    for (BlueprintJavaUpdates.Update update : BlueprintJavaUpdates.all()) {
                        String id = update.id().toString();
                        if (id.contains(search)
                                || javaUpdateName(id).toLowerCase(Locale.ROOT).contains(search)) {
                            found.accept(id);
                        }
                    }
                },
                ABPEditorView::javaUpdateName,
                UIElementProvider.text(id -> Component.literal(javaUpdateName(id))));
        return ConfiguratorLayouts.shrinkLabel(picker);
    }

    private static String javaUpdateName(@Nullable String id) {
        if (id == null || id.isEmpty()) {
            return Component.translatable("es.abp.java_update.none").getString();
        }
        BlueprintJavaUpdates.Update update = BlueprintJavaUpdates.get(id);
        return update == null
                ? Component.translatable("es.abp.java_update.missing", id).getString()
                : Component.translatable(update.translationKey()).getString();
    }

    /** Problems with the picked updates as one line. Of two updates writing one variable, the later one wins. */
    private String javaUpdateNotes() {
        List<String> notes = new ArrayList<>();
        Map<String, String> writer = new HashMap<>();
        for (String id : blueprint.javaUpdates()) {
            BlueprintJavaUpdates.Update update = BlueprintJavaUpdates.get(id);
            if (update == null) {
                notes.add(
                        Component.translatable("es.abp.java_update.missing", id).getString());
                continue;
            }
            for (BlueprintJavaUpdates.Variable variable : update.variables()) {
                String earlier = writer.put(variable.name(), id);
                if (earlier != null) {
                    notes.add(Component.translatable(
                                    "es.abp.java_updates.overlap",
                                    variable.name(),
                                    javaUpdateName(earlier),
                                    javaUpdateName(id))
                            .getString());
                }
            }
        }
        for (AnimationBlueprint.WrongType wrong : blueprint.wrongTypes()) {
            notes.add(Component.translatable(
                            "es.abp.java_updates.wrong_type",
                            wrong.variable().getName(),
                            javaUpdateName(wrong.update().id().toString()),
                            wrong.wanted().displayName())
                    .getString());
        }
        return String.join("; ", notes);
    }

    /**
     * Live preview parameters — Unreal's split between an asset's Class Defaults and the values on the running preview
     * instance. These rows write straight into the preview's {@code AnimGraphInstance}, so dragging one drives the
     * state machine immediately and the document's variable defaults are untouched.
     */
    public void inspectPreviewValues() {
        // Rows come from the document's variable table, not the compiled instance: the preview recompiles
        // on every document change, and keying the pane's structure off an instance that is sometimes
        // missing blanked it at random. Values read and write the live instance and fall back to the
        // declared default while one is being built.
        inspectDocument(
                IConfigurable.create(group -> {
                    group.addConfigurator(previewWindRows());
                    for (VariableDeclarationModelBase variable : blueprint.variables()) {
                        VarType type = AnimationBlueprint.typeOf(variable);
                        // An asset reference gets a row too: a Clip variable driving a Sequence Player's pin decides
                        // what the preview plays. Runtime-only kinds (Entity, Level) get none: nothing here could name
                        // one.
                        if (type.isReference()) {
                            var kind = EsAssetTypeHandles.kindOf(variable.getDataTypeHandle());
                            if (kind != null) {
                                group.addConfigurator(InspectorFields.assetRef(
                                        variable.getName(),
                                        kind,
                                        () -> liveReference(variable),
                                        ref -> setLiveReference(variable, ref)));
                            }
                            continue;
                        }
                        VarTypeRows.build(
                                group,
                                variable.getName(),
                                type,
                                new VarTypeRows.Access() {
                                    @Override
                                    public float get(int component) {
                                        return liveComponent(variable, component);
                                    }

                                    @Override
                                    public void set(int component, float value) {
                                        setLiveComponent(variable, component, value);
                                    }
                                },
                                EsVariableDefaults.read(variable, type),
                                true);
                    }
                }),
                true);
    }

    /**
     * The preview's own wind: what its Anim Dynamics chains that feel the wind — and its cloths — are blown by, as a
     * level's wind sources blow them in the game. A view setting of this editor, not the blueprint's: no undo, no unsaved
     * mark, still air again when the editor is opened anew.
     *
     * @implNote Unreal's Wind Strength in the animation editor viewport's Clothing menu, which spawns a wind source
     *     into the preview scene ({@code AnimationEditorMenus.cpp:740-755}, {@code AnimationEditorPreviewScene.cpp:1121-1190});
     *     a number in the Preview Values here, as the viewport's options menu holds switches only, with the direction
     *     beside it in place of turning the wind's actor.
     */
    private Configurator previewWindRows() {
        PreviewWind wind = preview.previewWind();
        ConfiguratorGroup group = new ConfiguratorGroup("es.abp.preview_wind", false);
        group.setTips("es.abp.preview_wind.tips");
        group.addConfigurator(windNumber("speed", wind::speed, wind::setSpeed, 0, PreviewWind.MAX_SPEED, 0.5f));
        group.addConfigurator(windNumber("direction", wind::yaw, wind::setYaw, -180, 180, 15));
        return group;
    }

    private static Configurator windNumber(
            String name, Supplier<Float> get, Consumer<Float> set, float min, float max, float wheel) {
        NumberConfigurator row = new NumberConfigurator(
                "es.abp.preview_wind." + name, get::get, value -> set.accept(value.floatValue()), get.get(), true);
        row.setRange(min, max).setWheel(wheel).setType(ConfigNumber.Type.FLOAT);
        row.setTips("es.abp.preview_wind." + name + ".tips");
        row.textField.setId("es_abp_preview_wind_" + name);
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    /**
     * One component of a variable, read from the live preview instance. Widths come from the instance's own table, not
     * the document's: the two disagree until a retype recompiles, and trusting the document would read past the
     * variable into the next parameter or off the end of the block.
     */
    private float liveComponent(VariableDeclarationModelBase variable, int component) {
        var instance = preview.documentInstance();
        if (instance == null) {
            return declaredDefault(variable, component);
        }
        ParameterTable params = instance.binding().graph().params();
        int index = liveIndex(params, variable);
        if (index < 0 || component >= params.width(index)) {
            return declaredDefault(variable, component);
        }
        return instance.getParam(params.slotOf(index) + component);
    }

    /**
     * What the live preview's reference lane holds for this variable, falling back to what the blackboard declared
     * while no instance exists, as the numeric rows do.
     */
    private String liveReference(VariableDeclarationModelBase variable) {
        var instance = preview.documentInstance();
        String declared = EsVariableDefaults.readReference(variable);
        if (instance == null) {
            return declared == null ? "" : declared;
        }
        int lane = instance.refIndex(variable.getName());
        Object live = lane < 0 ? null : instance.getRef(lane);
        return live instanceof String ref ? ref : declared == null ? "" : declared;
    }

    private void setLiveReference(VariableDeclarationModelBase variable, String ref) {
        previewReferences.put(variable.getName(), ref == null ? "" : ref);
        var instance = preview.documentInstance();
        if (instance == null) {
            return;
        }
        int lane = instance.refIndex(variable.getName());
        if (lane >= 0) {
            instance.setRef(lane, ref == null || ref.isEmpty() ? null : ref);
        }
    }

    private static float declaredDefault(VariableDeclarationModelBase variable, int component) {
        float[] defaults = EsVariableDefaults.read(variable, AnimationBlueprint.typeOf(variable));
        return component >= 0 && component < defaults.length ? defaults[component] : 0f;
    }

    private void setLiveComponent(VariableDeclarationModelBase variable, int component, float value) {
        previewValues
                .computeIfAbsent(variable.getName(), name -> new HashMap<>())
                .put(component, value);
        var instance = preview.documentInstance();
        if (instance != null) {
            writeLiveComponent(instance, variable.getName(), component, value);
        }
    }

    private static void writeLiveComponent(AnimGraphInstance instance, String name, int component, float value) {
        ParameterTable params = instance.binding().graph().params();
        for (int v = 0; v < params.variableCount(); v++) {
            if (params.name(v).equals(name)) {
                if (component < params.width(v)) {
                    instance.setParamRaw(params.slotOf(v) + component, value);
                }
                return;
            }
        }
    }

    /**
     * What was typed into Preview Values, by variable name and component (and asset references by name), so it
     * survives the preview's instance: every edit to the graph builds a new one, which starts from the declared
     * defaults, and a Speed of 2 typed to watch the walk fell back to 0 at each wire. Written into each new instance
     * once; a variable renamed or deleted is simply not found.
     */
    private final Map<String, Map<Integer, Float>> previewValues = new HashMap<>();

    private final Map<String, String> previewReferences = new HashMap<>();

    @Nullable
    private AnimGraphInstance previewValuesWrittenTo;

    private void reapplyPreviewValues() {
        var instance = preview.documentInstance();
        if (instance == null || instance == previewValuesWrittenTo) {
            return;
        }
        previewValuesWrittenTo = instance;
        previewValues.forEach((name, components) ->
                components.forEach((component, value) -> writeLiveComponent(instance, name, component, value)));
        previewReferences.forEach((name, ref) -> {
            int lane = instance.refIndex(name);
            if (lane >= 0) {
                instance.setRef(lane, ref.isEmpty() ? null : ref);
            }
        });
    }

    private static int liveIndex(ParameterTable params, VariableDeclarationModelBase variable) {
        for (int v = 0; v < params.variableCount(); v++) {
            if (params.name(v).equals(variable.getName())) {
                return v;
            }
        }
        return -1;
    }

    /** Parameter slot for a variable in the live preview instance, or -1 when there is none. */
    private int liveSlot(VariableDeclarationModelBase variable) {
        var instance = preview.documentInstance();
        return instance == null ? -1 : instance.paramIndex(variable.getName());
    }

    private float liveParam(VariableDeclarationModelBase variable) {
        var instance = preview.documentInstance();
        int slot = liveSlot(variable);
        return instance == null || slot < 0 ? declaredDefault(variable, 0) : instance.getParam(slot);
    }

    private void setLiveParam(VariableDeclarationModelBase variable, float value) {
        var instance = preview.documentInstance();
        int slot = liveSlot(variable);
        if (instance != null && slot >= 0) {
            instance.setParamRaw(slot, value);
        }
    }

    /**
     * Right pane for a variable: name, type, scope, replication, default. Rebuilt (not merely refreshed) when the type
     * changes, because the default row's shape follows the type.
     *
     * <p>The default row is the declaration's own ({@code buildConfigurator}, through {@code ITypeConfigurable} or
     * LDLib2's accessor for the Java type), so it draws any type, and a type nothing has an editor for gets no row
     * rather than a broken one.
     */
    public void inspectVariable(VariableDeclarationModelBase variable) {
        inspectDocument(IConfigurable.create(group -> {
            // The text field commits on every keystroke, so intermediate text is routinely blank or
            // colliding. Reject it in the field's own validator (it turns red) rather than by rebuilding
            // the inspector — see the TICK note in the constructor.
            StringConfigurator nameRow = new StringConfigurator(
                    "es.abp.variable.name",
                    variable::getName,
                    name -> {
                        if (blueprint.renameVariable(variable, name)) {
                            revalidate();
                        }
                    },
                    variable.getName(),
                    false);
            nameRow.setTextValidator(name -> blueprint.canRename(variable, name));
            group.addConfigurator(nameRow);
            // A search box, not a drop-down: the type list is open (every type the Event Graph carries —
            // LDLib2's, every asset kind, anything a mod adds), and a menu of hundreds of entries does not
            // scale where typing three letters does.
            SearchComponentConfigurator<TypeHandle> typeRow = new SearchComponentConfigurator<>(
                    "es.abp.variable.type",
                    variable::getDataTypeHandle,
                    type -> {
                        // the row is read only for a held one; refused here too, whatever writes through it
                        if (type == null
                                || type.equals(variable.getDataTypeHandle())
                                || blueprint.requiredBy(variable) != null) {
                            return;
                        }
                        variable.setDataTypeHandle(type);
                        // the constant still holds a value of the old type; re-seed it, or the
                        // default row would hand a Vector3f to a float accessor
                        variable.createInitializationValue();
                        // every getter and setter referencing it now has the wrong pin type
                        blueprint.refreshVariableTypedNodes();
                        // the default row's shape follows the type, so the panel has to be rebuilt
                        deferredInspect = variable;
                        revalidate();
                    },
                    variable.getDataTypeHandle(),
                    false,
                    (word, handler) -> {
                        String search = word.toLowerCase(Locale.ROOT);
                        // whatever the Event Graph carries: a mod's type is selectable with no change
                        // here and no registration with the animation system
                        for (TypeHandle type : blueprint.eventGraph().graphModel.getVariableSupportTypes()) {
                            if (Thread.currentThread().isInterrupted()) {
                                return; // the search runs off-thread; cancelled as the query moves
                            }
                            if (type.getFriendlyName().toLowerCase(Locale.ROOT).contains(search)) {
                                handler.accept(type);
                            }
                        }
                    },
                    TypeHandle::getFriendlyName,
                    UIElementProvider.text(type -> Component.literal(type == null ? "---" : type.getFriendlyName())));
            group.addConfigurator(typeRow);
            BlueprintJavaUpdates.Update writer = blueprint.requiredBy(variable);
            if (writer != null) {
                ReadOnlyRows.apply(nameRow);
                ReadOnlyRows.apply(typeRow);
                group.addConfigurator(DetailsRows.readOnlyRow(
                        "es.abp.variable.written_by",
                        () -> Component.translatable(writer.translationKey()).getString()));
            }
            // Public / private in Unreal's sense: EXPOSED is what an AnimationBlueprintComponent may override
            // on the instance, LOCAL is the graph's own business. Rebuilt afterwards like the type row: scope
            // decides whether components carrying this blueprint offer an override row, and a setter that
            // only wrote the field left that panel showing the old answer, as if the scope had not taken.
            group.addConfigurator(new SelectorConfigurator<>(
                    "es.abp.variable.scope",
                    variable::getScope,
                    scope -> {
                        variable.setScope(scope);
                        deferredInspect = variable;
                        revalidate();
                    },
                    variable.getScope(),
                    false,
                    List.of(VariableScope.EXPOSED, VariableScope.LOCAL),
                    EnumAccessor::getEnumDisplayKey));
            // Offered whenever the type can carry a value across (doc 39 §7), and not gated on the scope.
            // Offering it for EXPOSED only, on the reasoning that a local variable is written by the Event
            // Graph and a server runs none, was a bug: a LOCAL variable can be written by a server-side script
            // and read by the pose graph, and then it must reach the other clients. Scope says who may set a
            // variable; replication says who needs to be told.
            if (EsVarTypes.canReplicate(variable.getDataTypeHandle()) && writer == null) {
                group.addConfigurator(new BooleanConfigurator(
                                "es.abp.variable.replicate",
                                () -> blueprint.isReplicated(variable),
                                value -> {
                                    blueprint.setReplicated(variable, value);
                                    // as for the scope row: other panels read the tick, so rebuild
                                    deferredInspect = variable;
                                    revalidate();
                                },
                                false,
                                false)
                        .setTips(Component.translatable("es.abp.variable.replicate.tip")));
            }
            variable.buildConfigurator(group);
        }));
    }

    /**
     * Right pane for an animation layer: its name and input pose list — together the signature another blueprint has to
     * match to override this layer at runtime.
     *
     * <p>The inputs are one comma-separated row rather than a list widget with buttons: a layer has one input pose in
     * almost every real case, so a row that usually reads {@code In Pose} is the honest size for it. The commit is
     * positional, so editing a name is a rename and the nodes referencing it follow.
     */
    public void inspectLayer(AbpLayer layer) {
        String from = blueprint.interfaceOf(layer);
        if (from != null) {
            // an implemented interface's: its name and inputs are the interface's, and only its body is this one's
            inspectDocument(IConfigurable.create(group -> {
                group.addConfigurator(DetailsRows.readOnlyRow("es.abp.layer.name", layer::name));
                group.addConfigurator(
                        DetailsRows.readOnlyRow("es.abp.layer.inputs", () -> String.join(", ", layer.inputs())));
                group.addConfigurator(DetailsRows.readOnlyRow(
                        "es.abp.layer.from_interface",
                        () -> InspectorFields.assetName(ESAssetKinds.ANIM_LAYER_INTERFACE, from)));
                // the fades are this implementation's own, so they stay editable here
                group.addConfigurator(layerBlendRows(layer));
            }));
            return;
        }
        inspectDocument(IConfigurable.create(group -> {
            StringConfigurator nameRow = new StringConfigurator(
                    "es.abp.layer.name",
                    layer::name,
                    name -> {
                        if (blueprint.renameLayer(layer, name)) {
                            revalidate();
                        }
                    },
                    layer.name(),
                    false);
            nameRow.setTextValidator(name -> blueprint.canRenameLayer(layer, name));
            group.addConfigurator(nameRow);
            StringConfigurator inputsRow = new StringConfigurator(
                    "es.abp.layer.inputs",
                    () -> String.join(", ", layer.inputs()),
                    text -> {
                        if (blueprint.setLayerInputs(layer, List.of(text.split(",")))) {
                            revalidate();
                        }
                    },
                    String.join(", ", layer.inputs()),
                    false);
            inputsRow.setTips(Component.translatable("es.abp.layer.inputs.tip"));
            group.addConfigurator(inputsRow);
            group.addConfigurator(layerBlendRows(layer));
        }));
    }

    /** What a fade time starts at when its switch is first turned on. */
    static final float DEFAULT_LAYER_BLEND_TIME = 0.2f;

    /**
     * How this blueprint's implementation of the layer fades in and out when a call site switches to it or away
     * (design doc 92): a time for each side and a blend profile for each, picked off the preview rig.
     */
    private Configurator layerBlendRows(AbpLayer layer) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.abp.layer.blend", false);
        group.setTips("es.abp.layer.blend.tips");
        group.addConfigurator(layerBlendTime(layer, true));
        group.addConfigurator(layerBlendProfile(layer, true));
        group.addConfigurator(layerBlendTime(layer, false));
        group.addConfigurator(layerBlendProfile(layer, false));
        return group;
    }

    /**
     * One side's time: a switch beside a number, the number shown while the switch is on. Off is unset, the other
     * side's time decides — what a number alone could only say with a magic value nobody should have to type.
     */
    private Configurator layerBlendTime(AbpLayer layer, boolean in) {
        String key = in ? "es.abp.layer.blend_in_time" : "es.abp.layer.blend_out_time";
        Supplier<Float> time =
                () -> in ? layer.blend().blendInTime() : layer.blend().blendOutTime();
        NumberConfigurator row = new NumberConfigurator(
                key,
                () -> time.get() < 0f ? DEFAULT_LAYER_BLEND_TIME : time.get(),
                value -> setLayerBlendTime(layer, in, Math.max(0f, value.floatValue())),
                DEFAULT_LAYER_BLEND_TIME,
                true);
        row.setRange(0, 10).setWheel(0.05f).setType(ConfigNumber.Type.FLOAT);
        row.setTips(key + ".tips");
        String id = in ? "es_abp_layer_blend_in" : "es_abp_layer_blend_out";
        row.textField.setId(id + "_time");

        // grey like a read-only row's value, centred beside the name; in a narrow pane it rolls on hover, as the
        // outliner's names do, rather than running under the switch
        Label follow = new Label();
        follow.setText(Component.translatable("es.abp.layer.blend_follow"));
        follow.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color)
                .adaptiveWidth(false)
                .textWrap(TextWrap.HOVER_ROLL)
                .textAlignVertical(Vertical.CENTER));
        follow.setOverflowVisible(false);
        follow.layout(layout -> {
            layout.flex(1);
            layout.minWidth(0);
            layout.height(14);
        });
        int at = row.lineContainer.getChildren().indexOf(row.inlineContainer);
        row.lineContainer.addChildAt(follow, at + 1);

        Toggle toggle = new Toggle();
        toggle.noText();
        toggle.setId(id + "_set");
        toggle.layout(layout -> {
            layout.width(14);
            layout.height(14);
        });
        toggle.style(style -> style.appendTooltips(
                Component.translatable("es.abp.layer.blend_set"),
                Component.translatable("es.abp.layer.blend_set.tips")));
        boolean set = time.get() >= 0f;
        toggle.setOn(set, false);
        int before = row.lineContainer.getChildren().indexOf(row.tip);
        if (before < 0) {
            row.lineContainer.addChild(toggle);
        } else {
            row.lineContainer.addChildAt(toggle, before);
        }
        Consumer<Boolean> show = on -> {
            row.inlineContainer.setDisplay(on);
            follow.setDisplay(!on);
        };
        toggle.setOnToggleChanged(on -> {
            // the row reads the layer back (forceUpdate), so it shows the time just set
            setLayerBlendTime(layer, in, on ? DEFAULT_LAYER_BLEND_TIME : -1f);
            show.accept(on);
        });
        show.accept(set);
        return row;
    }

    private void setLayerBlendTime(AbpLayer layer, boolean in, float time) {
        IRLayerBlend blend = layer.blend();
        blueprint.setLayerBlend(
                layer,
                in
                        ? blend.withBlendIn(time, blend.blendInProfile())
                        : blend.withBlendOut(time, blend.blendOutProfile()));
    }

    private Configurator layerBlendProfile(AbpLayer layer, boolean in) {
        String key = in ? "es.abp.layer.blend_in_profile" : "es.abp.layer.blend_out_profile";
        var row = BlendProfileOptions.selector(
                key,
                AbpRig.of(blueprint),
                () -> in ? layer.blend().blendInProfile() : layer.blend().blendOutProfile(),
                name -> {
                    IRLayerBlend blend = layer.blend();
                    blueprint.setLayerBlend(
                            layer,
                            in
                                    ? blend.withBlendIn(blend.blendInTime(), name)
                                    : blend.withBlendOut(blend.blendOutTime(), name));
                },
                BlendProfileMode.TIME_FACTOR);
        row.setTips(key + ".tips");
        return row;
    }

    /**
     * Fallback for "variable → getter node": drops one in the middle of the current level of the graph tab in front.
     * The primary route is dragging the row onto a canvas ({@code ESAnimGraphView.onGraphViewDragPerform}).
     */
    public void createGetterAtViewCenter(VariableDeclarationModelBase variable) {
        if (activeGraphEditor().getCurrentView() instanceof ESAnimGraphView view) {
            view.createGetterAtCenter(variable);
        }
    }
}
