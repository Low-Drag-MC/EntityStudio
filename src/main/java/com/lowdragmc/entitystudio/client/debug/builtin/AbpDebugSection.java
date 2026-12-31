package com.lowdragmc.entitystudio.client.debug.builtin;

import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugLinesView;
import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimDebugSource;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpGraphEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.debug.DebugText;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.NodeElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

/**
 * An animation blueprint, debugged: the blueprint editor's graphs, read only, bound to a body in the world instead of
 * the editor's preview, beside the live values of its variables.
 *
 * <pre>
 * ┌ Live ───────────────┬ [Anim Graph] [Event Graph] [Upper Body] ┐
 * │ Instance: main ▾    │                                          │
 * │ State machines      │   (the graph — pose flow lit, states     │
 * │  Locomotion Walk 73%│    with their popups, crossfades,        │
 * │ Variables           │    playheads)                            │
 * │  Speed  4.32        │                                          │
 * └─────────────────────┴──────────────────────────────────────────┘
 * </pre>
 *
 * <p>The same graph elements as the blueprint editor, not a second rendering: every live overlay asks the
 * {@link AnimDebugSource} above it, and this section is one. Whatever the editor shows of its preview, this shows of
 * the body, and a fix to one is a fix to both.
 *
 * <p>Read only all the way down: the graph editors are made read-only before anything is loaded into them (the inline
 * editors read the flag as they are built), and what reads the flag was audited (doc 51). The document is this
 * section's own copy, read from the library; nothing here can reach the asset.
 *
 * <p>Costs only while it is looked at. Built empty, since a tab is built behind others as often as in front and
 * following the crosshair builds tabs by the dozen. The graphs are opened the first time the tab shows; the instance is
 * {@link AnimGraphInstance#acquireDebug acquired} while the tab shows and released when it goes behind, moved along
 * when the instance is rebuilt or another is picked; the graphs are reopened when the blueprint is recompiled
 * (re-saved), so they never describe a graph that is gone.
 */
public final class AbpDebugSection extends UIElement implements DebugSection, AnimDebugSource {

    /** The instance picker's entry for the blueprint's own instance, rather than a linked layer's. */
    private static final String MAIN = "";

    private final DebugContext<AnimationBlueprintComponent> context;
    private final DebugLinesView lines = new DebugLinesView();
    private final DebugLinesView noGraphs = new DebugLinesView();
    private final Selector<String> instancePicker = new Selector<>();
    private final SplittableWindow graphWindow;
    /** This section's own panes, so nothing docks in and nothing leaves. */
    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    private final List<AbpGraphEditorView> graphEditors = new ArrayList<>();
    /** The open layer graphs by layer name, for a Linked Anim Layer node's double-click. */
    private final Map<String, AbpGraphEditorView> layerViews = new HashMap<>();
    /** A layer a Linked Anim Layer node was double-clicked for, gone to on the next update. */
    @Nullable
    private String jumpToLayer;

    /** Which instance is shown: {@link #MAIN}, or a linked layer's blueprint ref. */
    private String picked = MAIN;

    private List<String> pickable = List.of(MAIN);
    private boolean shown;
    /** The instance debugging is switched on for; released when it changes, the tab hides, or this goes. */
    @Nullable
    private AnimGraphInstance acquired;
    /** What the graphs were opened for: the blueprint and the compile of it they describe. */
    @Nullable
    private String openedRef;

    @Nullable
    private CompiledAnimGraph openedFor;

    private boolean opened;

    @Nullable
    private AnimationBlueprint document;

    AbpDebugSection(DebugContext<AnimationBlueprintComponent> context) {
        this.context = context;
        layout(l -> l.widthPercent(100).flex(1).flexDirection(FlexDirection.COLUMN));

        SplittableWindow root = new SplittableWindow().setImmortal(true);
        root.layout(l -> l.widthPercent(100).flex(1));
        root.setViewFilter(panes::contains);
        var columns = root.splitStyle(
                        style -> style.percentage(30).minPercentage(12).maxPercentage(70))
                .splitNew(YogaEdge.LEFT);

        instancePicker.setCandidateUIProvider(UIElementProvider.text(AbpDebugSection::instanceLabel));
        instancePicker.setCandidates(pickable);
        instancePicker.setSelected(MAIN, false);
        instancePicker.setOnValueChanged(value -> pick(value == null ? MAIN : value));
        instancePicker.layout(l -> l.widthPercent(100).height(14));
        instancePicker.setDisplay(false);
        UIElement live = new UIElement();
        live.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN).gapAll(2));
        live.addChildren(instancePicker, lines);
        ScrollerView scroller = new ScrollerView();
        scroller.layout(l -> l.widthPercent(100).heightPercent(100));
        scroller.addScrollViewChild(live);
        dock(columns.getFirst().setImmortal(true), pane("es.debugger.abp.live", scroller));

        graphWindow = columns.getSecond().setImmortal(true);
        addChild(root);
    }

    /** Takes {@code null} too: the selector draws its value before one is chosen, while it is being set up. */
    private static Component instanceLabel(@Nullable String ref) {
        return ref == null || ref.isEmpty()
                ? Component.translatable("es.debugger.abp.main_instance")
                : Component.literal(DebugText.shortId(ref));
    }

    private static View pane(String name, UIElement content) {
        View view = new View(name, Icons.INFORMATION);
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

    // ------------------------------------------------------------------------------- AnimDebugSource

    @Nullable
    @Override
    public AnimationBlueprintComponent debugComponent() {
        return context.local();
    }

    @Nullable
    @Override
    public AnimGraphInstance debugInstance() {
        AnimationBlueprintComponent component = context.local();
        if (component == null) {
            return null;
        }
        return picked.isEmpty()
                ? component.instance()
                : component.linkedInstances().get(picked);
    }

    // ---------------------------------------------------------------------------------- DebugSection

    @Override
    public UIElement element() {
        return this;
    }

    @Override
    public boolean fills() {
        return true;
    }

    @Override
    public void onShown() {
        shown = true;
    }

    @Override
    public void onHidden() {
        shown = false;
        release();
    }

    @Override
    public void update() {
        AnimationBlueprintComponent component = context.local();
        refreshPickable(component);
        AnimGraphInstance instance = debugInstance();
        // follows the instance, not just the component: a blueprint rebuilds its instance when an
        // asset is re-saved, and recording switched on for the old one would leave the new one dark
        if (instance != acquired) {
            release();
            acquired = instance;
            if (instance != null) {
                instance.acquireDebug();
            }
        }
        String ref = component == null ? null : picked.isEmpty() ? component.blueprintRef() : picked;
        CompiledAnimGraph compiled =
                instance == null ? null : instance.binding().graph();
        // reopened for another blueprint, and for a new compile of the same one — a re-saved blueprint's
        // old graphs would light nodes that are gone and leave the new ones dark
        if (!opened || !Objects.equals(ref, openedRef) || (compiled != null && compiled != openedFor)) {
            openGraphs(component, ref, compiled);
        }
        List<DebugLine> text = new ArrayList<>();
        if (component != null) {
            AnimationBlueprintDebugger.lines(component, instance, ref, text);
        }
        lines.show(text);
        String layer = jumpToLayer;
        if (layer != null) {
            jumpToLayer = null;
            jump(layer);
        }
    }

    private void release() {
        if (acquired != null) {
            acquired.releaseDebug();
            acquired = null;
        }
    }

    /** The picker offers the blueprint's own instance and each linked layer's, as they come and go. */
    private void refreshPickable(@Nullable AnimationBlueprintComponent component) {
        List<String> now = new ArrayList<>();
        now.add(MAIN);
        if (component != null) {
            now.addAll(component.linkedInstances().keySet());
        }
        if (!now.equals(pickable)) {
            pickable = List.copyOf(now);
            instancePicker.setCandidates(pickable);
            if (!pickable.contains(picked)) {
                picked = MAIN; // set, not pick(): this is inside an update already
            }
            instancePicker.setSelected(picked, false);
        }
        boolean several = pickable.size() > 1;
        if (several != instancePicker.isDisplayed()) {
            instancePicker.setDisplay(several);
        }
    }

    private void pick(String ref) {
        if (!ref.equals(picked)) {
            picked = ref;
            if (shown) {
                update();
            }
        }
    }

    /**
     * Opens the graphs of {@code ref}'s document, read only — a tab for the Anim Graph, the Event Graph and
     * each layer, as the blueprint editor has.
     *
     * <p>Remembered as opened even when it failed, against the compile it was for: a document that cannot be read
     * is not read again every tick, and is tried again when the blueprint is recompiled.
     */
    private void openGraphs(
            @Nullable AnimationBlueprintComponent component,
            @Nullable String ref,
            @Nullable CompiledAnimGraph compiled) {
        clearGraphs();
        opened = true;
        openedRef = ref;
        openedFor = compiled;
        String unavailable;
        try {
            document = component == null || ref == null || ref.isEmpty() ? null : loadDocument(component, ref);
            unavailable = document == null
                    ? (ref == null || ref.isEmpty()
                            ? "no blueprint"
                            : "this blueprint's graphs are not in this client's library")
                    : null;
        } catch (RuntimeException e) {
            WarnOnce.warn("debug-abp-open-" + ref, "the debugger could not open the graphs of {}: {}", ref, e);
            document = null;
            unavailable = "its graphs could not be opened: " + e;
        }
        if (document == null) {
            // a blueprint written in Java, or one this client's library has only the runtime half of:
            // its numbers on the left are still live, there is just no graph to draw them on
            noGraphs.show(List.of(new DebugLine("  no graph to show — " + unavailable, DebugLine.DIM)));
            dock(graphWindow, pane("es.debugger.abp.graphs", noGraphs));
            return;
        }
        AnimDebugSource.register(document, this);
        open(document.mainGraph(), () -> Component.translatable("es.abp.main_graph"));
        open(document.eventGraph(), () -> Component.translatable("es.abp.event_graph"));
        for (AbpLayer layer : document.layers()) {
            layerViews.put(layer.name(), open(layer.graph(), () -> Component.literal(layer.name())));
        }
        ViewContainer container = graphWindow.getViewContainer();
        if (container != null && !graphEditors.isEmpty()) {
            container.selectView(graphEditors.getFirst());
        }
    }

    /**
     * A Linked Anim Layer node double-clicked: to the layer's graph in whichever instance runs it now — an overlay's,
     * picked in the instance picker, or this one's own.
     *
     * @implNote Unreal's {@code UAnimGraphNode_LinkedAnimLayer::JumpToDefinition}, which opens the layer graph of the
     *     class linked at run time and debugs the linked instance.
     */
    private void onDoubleClick(UIEvent event) {
        NodeElement node = event.target instanceof NodeElement element
                ? element
                : event.target == null ? null : event.target.getFirstAncestorOfType(NodeElement.class);
        if (node == null
                || !(node.getModel() instanceof ICustomNodeModel custom)
                || !(custom.getNode() instanceof LinkedAnimLayerEditorNode call)) {
            return;
        }
        event.stopPropagation();
        // on the next update: picking another instance reopens the graphs, the one clicked in among them
        jumpToLayer = call.layerName();
    }

    private void jump(String layer) {
        AnimGraphInstance running = debugInstance();
        AnimGraphInstance runner = running == null ? null : running.linkedImplementation(layer);
        AnimationBlueprintComponent component = context.local();
        if (runner != null && component != null) {
            for (var entry : component.linkedInstances().entrySet()) {
                if (entry.getValue() == runner) {
                    instancePicker.setSelected(entry.getKey(), false);
                    pick(entry.getKey());
                    break;
                }
            }
        }
        AbpGraphEditorView view = layerViews.get(layer);
        ViewContainer container = graphWindow.getViewContainer();
        if (view != null && container != null) {
            container.selectView(view);
        }
    }

    private AbpGraphEditorView open(Graph graph, Supplier<Component> name) {
        // Details folded at every level: a debugger is for watching the graph, and the panel would cover a
        // third of it — one click on its arrow opens it (read only, like the rest)
        AbpGraphEditorView view = new AbpGraphEditorView(document, name, () -> new ESAnimGraphView() {
            @Override
            public GraphView loadGraph(@Nullable Graph graph) {
                boolean first = getGraph() == null;
                super.loadGraph(graph);
                // After the load, which puts the panels as they were left in the editor. Once: docked anew, the graph
                // loads again.
                if (first) {
                    setInspectorCollapsed(true);
                }
                return this;
            }
        });
        // before loadGraph: the inline editors are built as the graph loads and read the flag as
        // they go, so set afterwards it would leave the ones already on screen editable
        view.setReadOnly(true);
        view.setDynamicName(view::tabName);
        view.addEventListener(UIEvents.DOUBLE_CLICK, this::onDoubleClick);
        dock(graphWindow, view);
        view.loadGraph(graph, saved -> {});
        graphEditors.add(view);
        return view;
    }

    /** The blueprint's document, from the library this body's prefab resolves against. */
    @Nullable
    private static AnimationBlueprint loadDocument(AnimationBlueprintComponent component, String ref) {
        var owner = component.owner();
        var tree = owner == null ? null : owner.tree();
        CompoundTag tag = tree == null ? null : tree.assets().get(ESAssetKinds.BLUEPRINT, ref);
        // read from a file, a blueprint keeps only what runs — no node models, nothing to draw
        if (tag == null || !tag.contains(AnimationBlueprint.MAIN_TAG)) {
            return null;
        }
        return AnimationBlueprintResource.INSTANCE.deserializeBlueprint(tag);
    }

    private void clearGraphs() {
        if (document != null) {
            AnimDebugSource.unregister(document, this);
        }
        for (AbpGraphEditorView view : graphEditors) {
            view.clear();
        }
        graphEditors.clear();
        layerViews.clear();
        ViewContainer container = graphWindow.getViewContainer();
        if (container != null) {
            for (View view : new ArrayList<>(container.getAllViews())) {
                panes.remove(view);
                view.removeSelf();
            }
        }
        document = null;
    }

    @Override
    public void dispose() {
        release();
        clearGraphs();
        opened = false;
    }
}
