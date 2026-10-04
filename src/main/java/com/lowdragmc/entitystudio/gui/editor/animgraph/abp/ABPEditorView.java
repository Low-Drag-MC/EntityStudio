package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults;
import com.lowdragmc.entitystudio.runtime.prefab.VarTypeRows;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode;
import com.google.common.util.concurrent.Runnables;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRows;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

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
 * Everything that belongs to the DOCUMENT rather than to a particular graph — variables and the
 * preview — lives in the left column, exactly once. The centre is the existing
 * {@code GraphEditorView} stack embedded unchanged, so breadcrumbs, subgraph dives and the
 * bespoke state machine canvas keep working with no changes at all.
 *
 * <p>The right pane inspects ABP items only. Graph node selection still goes to the graph view's
 * own inspector panel: the framework fires selection into {@code GraphView.inspector} from a
 * protected per-element hook with no external listener seam, so unifying the two would mean
 * subclassing the selection choke point — deferred (doc 14 Q17).
 */
public class ABPEditorView extends View implements com.lowdragmc.entitystudio.gui.editor.animgraph.AnimDebugSource {

    private static final String VIEW_NAME = "entitystudio.view.abp";

    private final AnimationBlueprint blueprint;
    private final AbpGraphEditorView graphEditor;
    /**
     * The Event Graph, a sibling tab rather than a second thing loaded into the same view:
     * {@code GraphView.loadGraph} clears the undo stack, so swapping would throw away the history
     * of whichever graph you just left.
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
    /** The viewport's window — kept so a test (or a user) can blow the preview up to full size. */
    @Nullable
    private SplittableWindow previewWindow;
    /** One editor per animation layer, created the first time that layer is opened. */
    private final java.util.Map<AbpLayer, AbpGraphEditorView> layerEditors = new IdentityHashMap<>();
    /** The whole-document save handler, shared by every tab. */
    private final Consumer<CompoundTag> onSaved;
    /** The panes this editor owns, for the drag guard below. */
    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private IResourcePath assetPath;
    /** Set by an edit that changes the inspector's SHAPE; applied on the next tick (see ctor). */
    @Nullable
    private VariableDeclarationModelBase deferredInspect;
    /** True while this view is itself handing the Details pane a new configurable. */
    private boolean selfInspecting;

    public ABPEditorView(AnimationBlueprint blueprint, Consumer<CompoundTag> onSaved) {
        super(VIEW_NAME, Icons.NODE);
        this.blueprint = blueprint;
        this.onSaved = onSaved;
        this.graphEditor = new AbpGraphEditorView(blueprint);
        this.eventGraphEditor = new AbpGraphEditorView(blueprint, "es.abp.event_graph");
        this.preview = new AnimPreviewPanel(blueprint);
        this.outliner = new AbpOutlinerPanel(blueprint, this);
        this.skeletonPanel = new AbpSkeletonPanel(blueprint);
        inspector.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });

        // Same docking primitives the editor shell itself is built from, one level down: each pane
        // is a real View with a tab, so panes can be re-docked and — the reason this matters —
        // Animation Layers can simply be extra tabs alongside the Main Anim Graph.
        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        // Only our own panes may dock in here. Without the gate a pane from the surrounding
        // editor (the Scene, say) could be dropped into the blueprint editor and would then be
        // destroyed along with it when the document is closed. Set before splitting: the filter
        // is inherited by every window split out of this one.
        rootWindow.setViewFilter(panes::contains);
        var columns = rootWindow
                .splitStyle(style -> style.percentage(22).minPercentage(10).maxPercentage(60))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow leftColumn = columns.getFirst().setImmortal(true);
        var mainArea = columns.getSecond().setImmortal(true)
                .splitStyle(style -> style.percentage(74).minPercentage(30).maxPercentage(95))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow graphWindow = mainArea.getFirst().setImmortal(true);
        SplittableWindow inspectorWindow = mainArea.getSecond().setImmortal(true);
        var leftRows = leftColumn
                .splitStyle(style -> style.percentage(45).minPercentage(15).maxPercentage(85))
                .splitNew(YogaEdge.TOP);
        SplittableWindow previewWindow = leftRows.getFirst().setImmortal(true);
        SplittableWindow outlinerWindow = leftRows.getSecond().setImmortal(true);

        this.previewWindow = previewWindow;
        dock(previewWindow, pane("es.abp.preview.title", Icons.MESH, preview));
        dock(outlinerWindow, pane("es.abp.outliner.title", Icons.MODEL, outliner));
        // ⚠️ A tab BESIDE the outliner, not a fourth column. Both answer "what can I name from
        // here" — one the blueprint's own variables and layers, the other the rig's bones and
        // tables — and a graph editor that gave each of them a permanent column would leave the
        // graph itself the narrowest thing on screen.
        dock(outlinerWindow, pane("es.abp.skeleton.title", Icons.MODEL, skeletonPanel));
        dock(inspectorWindow, pane("editor.view.inspector", Icons.SETTINGS, inspector));
        // the graph editor IS a View already — it just needs a tab label of its own
        graphEditor.setDynamicName(graphEditor::tabName);
        dock(graphWindow, graphEditor);
        eventGraphEditor.setDynamicName(eventGraphEditor::tabName);
        dock(graphWindow, eventGraphEditor);
        this.graphContainer = graphWindow.getViewContainer();
        this.graphWindow = graphWindow;
        addChild(rootWindow);

        // Belt and braces on top of the viewFilter. A consumed drop is stopped by
        // SplittableWindow itself, but a drop that no inner window claims (over a tab header, say)
        // keeps bubbling — and the editor's own centre window would happily take our pane. Never
        // let one of our panes escape this boundary.
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view
                    && panes.contains(view)) {
                e.stopPropagation();
            }
        });

        // the graph editor owns save + dirty detection for the WHOLE document (see AbpGraphEditorView)
        graphEditor.loadGraph(blueprint.mainGraph(), onSaved);
        // both views serialize the WHOLE document, so either tab's Save writes everything and an
        // edit in one dirties the other — which is what "one document, two graphs" should feel like
        eventGraphEditor.loadGraph(blueprint.eventGraph(), onSaved);
        if (graphContainer != null) {
            graphContainer.selectView(graphEditor);
        }
        setDynamicName(this::tabName);

        // Rebuilding the inspector from inside a configurator's own change event detaches the
        // widget that is still on the dispatch stack — and ModularUI keeps `focusedElement`
        // pointing at the detached one, silently swallowing every later keystroke. So any
        // re-inspect triggered by an edit is deferred to the next tick.
        addEventListener(UIEvents.TICK, e -> {
            VariableDeclarationModelBase pending = deferredInspect;
            if (pending != null) {
                deferredInspect = null;
                inspectVariable(pending);
            }
            chainFocus = selectedChainBone();
        });
        // ⚠️ The viewport is told which chain is being looked at rather than going and asking: a
        // gizmo that read the editor's selection itself would answer the same thing into a second
        // open document (GizmoContext says so about `selected`, and this is the same rule).
        preview.setChainFocus(() -> chainFocus);
    }

    /** Wraps a plain panel as a dockable pane. */
    private static View pane(String name, com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture icon,
                             com.lowdragmc.lowdraglib2.gui.ui.UIElement content) {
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
            com.lowdragmc.entitystudio.gui.editor.DocumentPanes.confine(view);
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
     * Blows the viewport up to fill the blueprint editor, or puts it back. The same maximize the
     * pane's own tab menu offers — exposed because "look at the animation" is a thing both a user
     * and a screenshot test want, and a 22%-wide pane is not a good look at anything.
     */
    public void toggleMaximizedPreview() {
        if (previewWindow != null) {
            if (previewWindow.isMaximized()) {
                previewWindow.restoreMaximized();
            } else {
                previewWindow.maximize();
            }
        }
    }

    /**
     * The bound bone of the Anim Dynamics node the graph has selected, or {@code ""} when none is.
     *
     * <p>⚠️ Never {@code null}: null means "this viewport has no notion of a focused chain", which is
     * what a prefab viewport passes ({@code GizmoContext.chainFocus}). This editor always has the
     * notion, even while nothing is picked.
     */
    private String chainFocus = "";

    /** Polled on the tick rather than pushed: the graph framework owns selection, and this is one read. */
    private String selectedChainBone() {
        if (!(graphEditor.getCurrentView() instanceof ESAnimGraphView view)) {
            return "";
        }
        for (var model : view.getSelected()) {
            if (model instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof AnimDynamicsEditorNode chain) {
                return chain.boundBone();
            }
        }
        return "";
    }

    /** The preview viewport's blueprint driver — used by the client autotest harness. */
    @Nullable
    public com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent previewDriver() {
        return preview.driver();
    }

    /** The blueprint editor debugs its own preview — what every live overlay in its graphs reads. */
    @Nullable
    @Override
    public com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent debugComponent() {
        return preview.driver();
    }

    /** The preview viewport itself — its root motion mode, transport and scene editor. */
    public AnimPreviewPanel previewPanel() {
        return preview;
    }

    /** The centre pane's graph editor — used by the client autotest harness to navigate. */
    public AbpGraphEditorView graphEditor() {
        return graphEditor;
    }

    /** The rig pane: the bones and tables a node can name — used by the autotest harness. */
    public AbpSkeletonPanel skeletonPanel() {
        return skeletonPanel;
    }

    /**
     * Brings the Skeleton tab forward.
     *
     * <p>⚠️ It shares a window with the Outliner, so it is a <b>tab</b>, and a tab that is not in
     * front does not tick — which is how its first version came up empty in a test that never
     * selected it. The pane refreshes itself once it is on screen.
     */
    public void showSkeletonPane() {
        var view = skeletonPanel.getFirstAncestorOfType(View.class);
        var container = view == null ? null : view.getViewContainer();
        if (container != null) {
            container.selectView(view);
        }
        skeletonPanel.refresh();
    }

    /** Outliner row elements in display order — used by the client autotest harness. */
    public java.util.List<com.lowdragmc.lowdraglib2.gui.ui.UIElement> outlinerRows() {
        return outliner.rowElements();
    }

    /** The library path this document was opened from; also what the preview matches targets against. */
    public void setAssetPath(@Nullable IResourcePath assetPath) {
        this.assetPath = assetPath;
    }

    private Component tabName() {
        // the asset's name, as every document tab says it — the path's own spelling carried the type suffix
        String name = assetPath == null ? Component.translatable(VIEW_NAME).getString()
                : com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.displayName(assetPath);
        return Component.literal(graphEditor.isDirty() ? name + " *" : name);
    }

    /**
     * Unsaved edits are the user's to keep — the graph editor's own save-before-close prompt is
     * unreachable here (it has no tab of its own), so it is mirrored on the blueprint tab.
     * {@code clear()} matters: the embedded editor registers itself with the global
     * {@code SubgraphRegistry} on load and only drops that registration here.
     */
    @Override
    protected void onClose() {
        if (!isAnyEditorDirty()) {
            clearGraphEditors();
            removeSelf();
            return;
        }
        Dialog.showCancelableCheck("Dialog.notify", "view.save_before_close.info",
                save -> {
                    if (save) {
                        graphEditor.notifySaved();
                    }
                    clearGraphEditors();
                    removeSelf();
                }, Runnables.doNothing()).show(getModularUI());
    }

    /**
     * Whether ANY tab has unsaved work.
     *
     * <p>Every tab serializes the whole document, so in principle they all notice every edit —
     * but the dirty check is a poll driven by the view's own tick, and a tab that is not in front
     * is not the one being ticked. Asking only the Main tab therefore risks throwing away work
     * done in a layer tab with no prompt, which is the one outcome a close prompt exists to
     * prevent. Asking all of them costs a boolean each.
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

    /** Every embedded editor registered itself with the global SubgraphRegistry on load. */
    private void clearGraphEditors() {
        graphEditor.clear();
        for (AbpGraphEditorView view : layerEditors.values()) {
            view.clear();
        }
        // and the viewport's own object tree, which is told rather than dropped — see
        // AnimPreviewPanel.dispose. Letting it become garbage frees nothing a component can notice.
        preview.dispose();
        for (View pane : panes) {
            com.lowdragmc.entitystudio.gui.editor.DocumentPanes.release(pane);
        }
    }

    // ---- outliner callbacks

    /**
     * Navigate back to the Main Anim Graph. This POPS the dive stack rather than re-loading:
     * {@code getCurrentView()} is the topmost dive view, so loading into it would bind the main
     * graph to the wrong level while the breadcrumb still claimed we were inside a subgraph —
     * and {@code GraphView.loadGraph} clears the undo history even when the graph is already the
     * one on screen. {@code popToLevel(0)} is a clean no-op when we are already at the root.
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
     * Opens an animation layer's body as a sibling tab, creating the tab on first use.
     *
     * <p>A tab and not a dive. The framework's two navigation primitives both refuse this shape:
     * {@code enterExternalGraph} needs a resource path (a layer is a segment of one asset, not an
     * asset), and {@code enterSubgraph} needs the calling node to OWN the inner model — which is
     * exactly what a layer must not be, since its implementation is swappable. Tabs also mean
     * every layer keeps its own undo history, which {@code loadGraph} would otherwise clear.
     */
    public void loadLayerGraph(AbpLayer layer) {
        AbpGraphEditorView view = layerEditors.get(layer);
        if (view == null || view.getViewContainer() == null) {
            view = new AbpGraphEditorView(blueprint, () -> Component.literal(layer.name()));
            view.setDynamicName(view::tabName);
            // Closable, and re-openable by double-clicking the outliner row — Unreal's behaviour
            // for exactly this. A layer tab is the one tab an author can accumulate a lot of, so
            // "you can open it but never put it away" is not a liveable answer.
            view.setCanRemove(true);
            AbpGraphEditorView closing = view;
            view.addEventListener(UIEvents.REMOVED, e -> {
                // drop it from the map so re-opening builds a fresh one rather than handing back
                // a view that is no longer in any container
                if (layerEditors.get(layer) == closing) {
                    layerEditors.remove(layer);
                }
                panes.remove(closing);
                com.lowdragmc.entitystudio.gui.editor.DocumentPanes.release(closing);
                closing.clear();
            });
            layerEditors.put(layer, view);
            if (graphWindow != null) {
                dock(graphWindow, view);
            }
            // the same whole-document save handler as the other tabs: one document, N graphs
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

    /** Open layer tabs by layer — used by the client autotest harness. */
    public java.util.Map<AbpLayer, AbpGraphEditorView> layerEditors() {
        return Collections.unmodifiableMap(layerEditors);
    }

    /**
     * Re-runs the graph's compile diagnostics. Variable edits happen outside the graph model, so
     * the framework's own change hook never fires for them — without this an "unknown variable"
     * error would linger on screen after the user just added that variable.
     */
    public void revalidate() {
        graphEditor.getCurrentView().refreshGraphLogger();
    }

    /**
     * A graph row is selected but has no properties of its own yet.
     *
     * <p>Deliberately an empty Details pane rather than {@link #inspectNothing()}: the difference
     * is that this keeps the outliner's selection. It is also where graph-level settings will hang
     * when there are any — the row has to be selectable before it can own anything.
     */
    public void inspectGraph() {
        inspectDocument(IConfigurable.create(group -> {
        }));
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
     * Every document inspection goes through here so the Details pane and the outliner can never
     * disagree: whoever takes the pane over next — or clears it — drops the outliner's row
     * highlight with it. Our own switch from one row to another is exempt, since the tree list has
     * already moved its selection by the time it calls us.
     */
    private void inspectDocument(IConfigurable configurable) {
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

    /**
     * Basic Settings — the blueprint's own class defaults (Unreal's Details panel on an ABP):
     * <ul>
     *   <li><b>Preview Subject</b>: what the preview viewport instantiates — a Source Model or a
     *       prefab, see {@link PreviewRows}. Unreal keeps the Preview Mesh on the asset for exactly
     *       this reason: the preview must not depend on what else the user happens to have open.</li>
     *   <li><b>Target Skeleton</b>: which rig the preview plays on and the blend profile dropdowns
     *       read their names off. Unreal's {@code UAnimBlueprint::TargetSkeleton}; blank means the
     *       one the subject brings.</li>
     *   <li><b>Root Motion Mode</b>: stored on the document; see {@link RootMotionMode} for why
     *       nothing evaluates it yet.</li>
     * </ul>
     */
    public void inspectBasicSettings() {
        inspectDocument(IConfigurable.create(group -> {
            // one subject, one row — see PreviewRows for why it was two
            group.addConfigurator(PreviewRows.subjectRow("es.preview.subject",
                    blueprint::previewSubject, blueprint::setPreviewSubject));
            group.addConfigurator(PreviewRows.skeletonRow("es.abp.target_skeleton",
                    blueprint::targetSkeleton, blueprint::setTargetSkeleton));
            SelectorConfigurator<RootMotionMode> mode = new SelectorConfigurator<>("es.abp.root_motion_mode",
                    blueprint::rootMotionMode,
                    blueprint::setRootMotionMode,
                    RootMotionMode.DEFAULT, false,
                    List.of(RootMotionMode.values()), RootMotionMode::displayName);
            mode.selector.layout(l -> l.widthPercent(100));
            mode.setTips(Component.translatable("es.abp.root_motion_mode.tip"));
            group.addConfigurator(ConfiguratorLayouts.shrinkLabel(mode));
        }));
    }

    /**
     * Live preview parameters — Unreal's split between an asset's <b>Class Defaults</b> and the
     * values on the running preview instance. These rows write straight into the preview's
     * {@code AnimGraphInstance}, so dragging one drives the state machine immediately and nothing
     * touches the variable defaults stored in the document.
     */
    public void inspectPreviewValues() {
        // Rows come from the DOCUMENT's variable table, not from the compiled instance. The
        // preview recompiles itself whenever the document changes, so there are windows where no
        // instance exists — keying the panel's structure off it made the whole pane blank at
        // random. Values still read and write the live instance; they simply degrade to the
        // declared default while one is being built.
        inspectDocument(IConfigurable.create(group -> {
            for (VariableDeclarationModelBase variable : blueprint.variables()) {
                VarType type = AnimationBlueprint.typeOf(variable);
                // ⚠️⚠️ An ASSET reference gets a row too: a Clip variable drives a Sequence Player's
                // pin, so it decides what the preview plays, and this is where values are tried out.
                // The runtime-only kinds (Entity, Level) still get none — nothing here could name one.
                if (type.isReference()) {
                    var kind = com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles
                            .kindOf(variable.getDataTypeHandle());
                    if (kind != null) {
                        group.addConfigurator(com.lowdragmc.entitystudio.runtime.prefab
                                .InspectorFields.assetRef(variable.getName(), kind,
                                        () -> liveReference(variable),
                                        ref -> setLiveReference(variable, ref)));
                    }
                    continue;
                }
                VarTypeRows.build(group, variable.getName(), type,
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
                        EsVariableDefaults.read(variable, type), true);
            }
        }));
    }

    /**
     * One component of a variable, read from the LIVE preview instance.
     *
     * <p>Widths are taken from the instance's own table rather than the document's: the two
     * disagree for as long as it takes a retype to recompile, and trusting the document there reads
     * past the variable — quietly showing the neighbouring parameter's value, or running off the
     * end of the block.
     */
    private float liveComponent(VariableDeclarationModelBase variable, int component) {
        var driver = preview.driver();
        var instance = driver == null ? null : driver.instance();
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
     * What the live preview's reference lane holds for this variable, falling back to what the
     * blackboard declared while no instance exists — the same arrangement the numeric rows use.
     */
    private String liveReference(VariableDeclarationModelBase variable) {
        var driver = preview.driver();
        var instance = driver == null ? null : driver.instance();
        String declared = com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults
                .readReference(variable);
        if (instance == null) {
            return declared == null ? "" : declared;
        }
        int lane = instance.refIndex(variable.getName());
        Object live = lane < 0 ? null : instance.getRef(lane);
        return live instanceof String ref ? ref : declared == null ? "" : declared;
    }

    private void setLiveReference(VariableDeclarationModelBase variable, String ref) {
        var driver = preview.driver();
        var instance = driver == null ? null : driver.instance();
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
        var driver = preview.driver();
        var instance = driver == null ? null : driver.instance();
        if (instance == null) {
            return;
        }
        ParameterTable params = instance.binding().graph().params();
        int index = liveIndex(params, variable);
        if (index >= 0 && component < params.width(index)) {
            instance.setParamRaw(params.slotOf(index) + component, value);
        }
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
        var component = preview.driver();
        var instance = component == null ? null : component.instance();
        return instance == null ? -1 : instance.paramIndex(variable.getName());
    }

    private float liveParam(VariableDeclarationModelBase variable) {
        var component = preview.driver();
        var instance = component == null ? null : component.instance();
        int slot = liveSlot(variable);
        return instance == null || slot < 0 ? declaredDefault(variable, 0) : instance.getParam(slot);
    }

    private void setLiveParam(VariableDeclarationModelBase variable, float value) {
        var component = preview.driver();
        var instance = component == null ? null : component.instance();
        int slot = liveSlot(variable);
        if (instance != null && slot >= 0) {
            instance.setParamRaw(slot, value);
        }
    }

    /**
     * Right pane for a variable: name / type / scope / default. Rebuilt (not merely refreshed) when
     * the type changes, because the default row's shape follows the type.
     *
     * <p>⚠️ <b>The default row is the declaration's own</b> ({@code buildConfigurator}, which goes
     * through {@code ITypeConfigurable} or LDLib2's accessor for the Java type). It used to be a
     * number field per float component, which is why a variable could only be one of four numeric
     * types — the row could not have drawn anything else. It draws anything now, and a type nothing
     * has an editor for simply gets no row rather than a broken one.
     */
    public void inspectVariable(VariableDeclarationModelBase variable) {
        inspectDocument(IConfigurable.create(group -> {
            // The text field commits on EVERY keystroke, so intermediate text is routinely blank
            // or colliding. Reject those in the field's own validator (it just turns red) rather
            // than by rebuilding the inspector — see the TICK note in the constructor.
            StringConfigurator nameRow = new StringConfigurator("es.abp.variable.name",
                    variable::getName,
                    name -> {
                        if (blueprint.renameVariable(variable, name)) {
                            revalidate();
                        }
                    },
                    variable.getName(), false);
            nameRow.setTextValidator(name -> blueprint.canRename(variable, name));
            group.addConfigurator(nameRow);
            // ⚠️⚠️ A SEARCH box, not a drop-down. The type list is open now — every type the Event
            // Graph carries, which is every type LDLib2 knows plus every asset kind and anything a
            // mod adds — so a menu of it is a scroll through hundreds of entries in no order anybody
            // asked for. Typing three letters is the only interaction that scales with that.
            group.addConfigurator(new SearchComponentConfigurator<>("es.abp.variable.type",
                    variable::getDataTypeHandle,
                    type -> {
                        if (type == null || type == variable.getDataTypeHandle()) {
                            return;
                        }
                        variable.setDataTypeHandle(type);
                        // the constant still holds a value of the OLD type; re-seed it, or the
                        // default row would hand a Vector3f to a float accessor
                        variable.createInitializationValue();
                        // every getter and setter referencing it now has the wrong pin type
                        blueprint.refreshVariableTypedNodes();
                        // the default row's shape follows the type, so the panel has to be rebuilt
                        deferredInspect = variable;
                        revalidate();
                    },
                    variable.getDataTypeHandle(), false,
                    (word, handler) -> {
                        String search = word.toLowerCase(java.util.Locale.ROOT);
                        // whatever the Event Graph carries — a mod's type is selectable with no
                        // change here, and no registration with the animation system either
                        for (TypeHandle type
                                : blueprint.eventGraph().graphModel.getVariableSupportTypes()) {
                            if (Thread.currentThread().isInterrupted()) {
                                return;   // the search runs off-thread; cancelled as the query moves
                            }
                            if (type.getFriendlyName().toLowerCase(java.util.Locale.ROOT)
                                    .contains(search)) {
                                handler.accept(type);
                            }
                        }
                    },
                    TypeHandle::getFriendlyName,
                    UIElementProvider.text(type ->
                            Component.literal(type == null ? "---" : type.getFriendlyName()))));
            // Public/private, in Unreal's sense: EXPOSED is what an AnimationBlueprintComponent may
            // override on the instance, LOCAL is the graph's own business.
            // ⚠️⚠️ Rebuilt afterwards, the same as the type row above. Scope decides whether every
            // component carrying this blueprint offers an override row for the variable, so changing
            // it changes another panel — and a setter that only writes the field left that panel
            // showing the old answer until the author clicked something else, which reads as the
            // scope not having taken.
            group.addConfigurator(new SelectorConfigurator<>("es.abp.variable.scope",
                    variable::getScope,
                    scope -> {
                        variable.setScope(scope);
                        deferredInspect = variable;
                        revalidate();
                    },
                    variable.getScope(), false,
                    List.of(VariableScope.EXPOSED, VariableScope.LOCAL), EnumAccessor::getEnumDisplayKey));
            // ⚠️ Offered whenever the type can actually carry a value across (doc 39 §7).
            //
            // ⚠️⚠️⚠️ <b>Not gated on the scope, and that gate was a real bug.</b> It used to be
            // offered for EXPOSED variables only, on the reasoning that a local one is written by
            // the Event Graph and a server runs no Event Graph. The reasoning is wrong and the
            // shipped examples disprove it: the sword's {@code Armed} is written by a server-side
            // script and read by the pose graph, so it is nobody's to edit from outside — LOCAL —
            // and it is the one variable that MUST reach the other client. Scope says who may set a
            // variable; replication says who needs to be told. They are different questions.
            if (EsVarTypes.canReplicate(variable.getDataTypeHandle())) {
                group.addConfigurator(new BooleanConfigurator("es.abp.variable.replicate",
                        () -> blueprint.isReplicated(variable),
                        value -> {
                            blueprint.setReplicated(variable, value);
                            // same reason as the scope row: the tick is written into the projection
                            // every component reads, so the panel showing it has to be rebuilt
                            deferredInspect = variable;
                            revalidate();
                        },
                        false, false)
                        .setTips(Component.translatable("es.abp.variable.replicate.tip")));
            }
            variable.buildConfigurator(group);
        }));
    }


    /**
     * Right pane for an animation layer: its name and its input pose list — together, the
     * signature another blueprint has to match to override this layer at runtime.
     *
     * <p>The inputs are one comma-separated row rather than a list widget with buttons. Two
     * reasons: the codebase already edits list-shaped node data this way (the layered blend's
     * branch filters), and a layer has one input pose in almost every real case, so a row that
     * usually reads {@code In Pose} is the honest size for it. The commit is positional, so
     * editing a name is a rename and the nodes referencing it follow.
     */
    public void inspectLayer(AbpLayer layer) {
        inspectDocument(IConfigurable.create(group -> {
            StringConfigurator nameRow = new StringConfigurator("es.abp.layer.name",
                    layer::name,
                    name -> {
                        if (blueprint.renameLayer(layer, name)) {
                            revalidate();
                        }
                    },
                    layer.name(), false);
            nameRow.setTextValidator(name -> blueprint.canRenameLayer(layer, name));
            group.addConfigurator(nameRow);
            StringConfigurator inputsRow = new StringConfigurator("es.abp.layer.inputs",
                    () -> String.join(", ", layer.inputs()),
                    text -> {
                        if (blueprint.setLayerInputs(layer, List.of(text.split(",")))) {
                            revalidate();
                        }
                    },
                    String.join(", ", layer.inputs()), false);
            inputsRow.setTips(Component.translatable("es.abp.layer.inputs.tip"));
            group.addConfigurator(inputsRow);
        }));
    }

    /**
     * Fallback path for "variable → getter node": drops one in the middle of whatever graph the
     * centre pane currently shows. The primary route is dragging the row onto the canvas
     * ({@code ESAnimGraphView.onGraphViewDragPerform}).
     */
    public void createGetterAtViewCenter(VariableDeclarationModelBase variable) {
        if (graphEditor.getCurrentView() instanceof ESAnimGraphView view) {
            view.createGetterAtCenter(variable);
        }
    }
}
