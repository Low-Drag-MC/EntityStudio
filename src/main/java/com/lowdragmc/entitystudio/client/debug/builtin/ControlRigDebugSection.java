package com.lowdragmc.entitystudio.client.debug.builtin;

import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugLinesView;
import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ControlRigNode;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigDebugger;
import com.lowdragmc.entitystudio.core.rigvm.RigProgram;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigDocument;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigRunView;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ControlRigResource;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

/**
 * The window's Control Rig section: on the left what each of the blueprint's rigs is and holds now, and on the right
 * the graphs of one of them with the rig the body is running shown on them, as the rig editor shows the rig its
 * viewport runs: which nodes ran and what each took, what each gave, where the rig is stopped, and under the graphs
 * the steps it runs. The rig can be stopped after a node and stepped from here, for as long as the section is in
 * sight; out of sight, it runs as it did and costs what it did.
 *
 * <pre>
 * ┌ Rig ─────────────────┬ [Main Graph] [function…] ──────────────┐
 * │ Rig: SpiderWalk ▾    │                                          │
 * │ 43 elements …        │   (the rig's graphs, read only, lit by   │
 * │ 4.1 µs a frame       │    the body's rig as it runs)            │
 * │ Variables …          ├ Execution ───────────────────────────────┤
 * │                      │   the steps, in order                    │
 * └──────────────────────┴──────────────────────────────────────────┘
 * </pre>
 *
 * <p>The graphs are this section's own copy of the rig's file, opened not to be written; a rig written in Java that
 * runs a graph is shown on that graph. A rig whose logic is Java code has no graph to show and says so.
 *
 * <p>The graphs are opened the first time the section shows, and again when the rig shown is another rig or the same
 * one saved again: they never describe a graph that is gone.
 */
public final class ControlRigDebugSection extends UIElement implements DebugSection {

    private final DebugContext<AnimationBlueprintComponent> context;
    private final DebugLinesView lines = new DebugLinesView();
    private final DebugLinesView noGraph = new DebugLinesView();
    private final Selector<Integer> rigPicker = new Selector<>();
    private final SplittableWindow graphWindow;
    /** This section's own panes, so nothing docks in and nothing leaves. */
    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    /** The rigs not shown on graphs, each watched for its times while the section is in sight. */
    private final Map<ControlRig, RigDebugger> watching = new IdentityHashMap<>();

    /** Which of the blueprint's Control Rig nodes is shown on graphs, by its place among them. */
    private int picked;

    private List<Integer> pickable = List.of(0);

    /** What the graphs on the right were opened for: the rig's definition, which a rig saved again replaces. */
    @Nullable
    private ControlRigDefinition openedFor;

    private boolean opened;

    @Nullable
    private RigRunView run;

    ControlRigDebugSection(DebugContext<AnimationBlueprintComponent> context) {
        this.context = context;
        layout(l -> l.widthPercent(100).flex(1).minHeight(220).flexDirection(FlexDirection.COLUMN));

        SplittableWindow root = new SplittableWindow().setImmortal(true);
        root.layout(l -> l.widthPercent(100).flex(1));
        root.setViewFilter(panes::contains);
        var columns = root.splitStyle(
                        style -> style.percentage(28).minPercentage(12).maxPercentage(70))
                .splitNew(YogaEdge.LEFT);

        rigPicker.setCandidateUIProvider(UIElementProvider.text(this::rigLabel));
        rigPicker.setCandidates(pickable);
        rigPicker.setSelected(0, false);
        rigPicker.setOnValueChanged(value -> pick(value == null ? 0 : value));
        rigPicker.layout(l -> l.widthPercent(100).height(14));
        rigPicker.setDisplay(false);
        UIElement left = new UIElement();
        left.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN).gapAll(2));
        left.addChildren(rigPicker, lines);
        ScrollerView scroller = new ScrollerView();
        scroller.layout(l -> l.widthPercent(100).heightPercent(100));
        scroller.addScrollViewChild(left);
        dock(columns.getFirst().setImmortal(true), pane("es.debugger.control_rig.rig", scroller));

        graphWindow = columns.getSecond().setImmortal(true);
        addChild(root);
    }

    private Component rigLabel(@Nullable Integer index) {
        List<ControlRigNode> nodes = nodes();
        AnimGraphInstance instance = instance();
        if (index == null || index < 0 || index >= nodes.size() || instance == null) {
            return Component.literal("—");
        }
        return Component.literal(ControlRigDebugger.shortName(nodes.get(index).rigRef(instance)));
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

    @Nullable
    private AnimGraphInstance instance() {
        AnimationBlueprintComponent component = context.local();
        return component == null ? null : component.instance();
    }

    private List<ControlRigNode> nodes() {
        AnimGraphInstance instance = instance();
        return instance == null ? List.of() : instance.nodesOf(ControlRigNode.class);
    }

    /** The rig of the node picked, as the body runs it now; null for none. */
    @Nullable
    private ControlRig pickedRig() {
        List<ControlRigNode> nodes = nodes();
        AnimGraphInstance instance = instance();
        return instance == null || picked >= nodes.size()
                ? null
                : nodes.get(picked).rig(instance);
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
    public void update() {
        // a rig is told who watches it between its runs, and read after one: not while the workers are in it
        ESAnimParallel.await();
        refreshPickable();
        ControlRig shown = pickedRig();
        ControlRigDefinition definition = shown == null ? null : shown.definition();
        if (!opened || definition != openedFor) {
            openGraphs(shown);
        }
        RigRunView view = run;
        if (view != null) {
            view.frame();
        }
        // every other rig watched for its times, as long as it is in sight; the one on the graphs is watched there
        Map<ControlRig, String> rigs = ControlRigDebugger.rigsOf(context.local());
        RigDebugger onGraphs = view == null ? null : view.debug().debugger();
        watching.entrySet().removeIf(entry -> {
            if (rigs.containsKey(entry.getKey()) && (onGraphs == null || onGraphs.rig() != entry.getKey())) {
                return false;
            }
            entry.getValue().detach();
            return true;
        });
        for (ControlRig rig : rigs.keySet()) {
            if (onGraphs != null && onGraphs.rig() == rig) {
                continue;
            }
            RigDebugger debugger = watching.computeIfAbsent(rig, made -> new RigDebugger());
            if (debugger.rig() != rig) {
                debugger.attach(rig);
            }
            debugger.sample();
        }
        List<DebugLine> text = new ArrayList<>();
        ControlRigDebugger.lines(
                context.local(),
                rig -> onGraphs != null && onGraphs.rig() == rig ? onGraphs : watching.get(rig),
                false,
                text);
        lines.show(text);
    }

    @Override
    public void onHidden() {
        letGo();
    }

    @Override
    public void dispose() {
        letGo();
        closeGraphs();
        opened = false;
    }

    /** Out of sight: every rig runs as it does with nobody looking. The graphs stay open, dark. */
    private void letGo() {
        for (RigDebugger debugger : watching.values()) {
            debugger.detach();
        }
        watching.clear();
        RigRunView view = run;
        if (view != null) {
            view.letGo();
        }
    }

    /** The picker offers each of the blueprint's Control Rig nodes, and is shown only when there is a choice. */
    private void refreshPickable() {
        int count = nodes().size();
        List<Integer> now = new ArrayList<>();
        for (int i = 0; i < Math.max(1, count); i++) {
            now.add(i);
        }
        if (!now.equals(pickable)) {
            pickable = List.copyOf(now);
            rigPicker.setCandidates(pickable);
            if (picked >= pickable.size()) {
                picked = 0;
            }
            rigPicker.setSelected(picked, false);
        }
        boolean several = count > 1;
        if (several != rigPicker.isDisplayed()) {
            rigPicker.setDisplay(several);
        }
    }

    private void pick(int index) {
        if (index != picked) {
            picked = index;
            opened = false;
        }
    }

    // ---------------------------------------------------------------------------------------- the graphs

    /**
     * Opens the graphs of the rig shown: its file from the library this client has, or, for a rig written in Java
     * that runs a graph, that graph. Remembered as opened even when there are none, so nothing is tried again every
     * tick; tried again when the rig is another, or saved again.
     */
    private void openGraphs(@Nullable ControlRig rig) {
        closeGraphs();
        opened = true;
        openedFor = rig == null ? null : rig.definition();
        String unavailable;
        ControlRigDocument document = null;
        try {
            document = rig == null ? null : documentOf(rig);
            unavailable = rig == null
                    ? "no rig is running"
                    : document == null ? "its logic is written in Java: there is no graph to show" : null;
        } catch (RuntimeException e) {
            WarnOnce.warn("debug-rig-open", "the debugger could not open a rig's graphs: {}", e);
            unavailable = "its graphs could not be opened: " + e;
        }
        if (document == null) {
            noGraph.show(List.of(new DebugLine("  no graph to show — " + unavailable, DebugLine.DIM)));
            dock(graphWindow, pane("es.debugger.control_rig.graphs", noGraph));
            return;
        }
        RigProgram[] checked = {null};
        boolean[] same = {false};
        ControlRigDocument opened = document;
        // Whether the rig the body runs is the one these graphs compile to: the same steps, each for the same node.
        // Asked once for each program the rig has; a rig saved again is a new definition, and the graphs are
        // opened again for it above.
        RigRunView view = new RigRunView(document, this::pickedRig, running -> {
            RigProgram program = running.definition().program();
            if (program != checked[0]) {
                checked[0] = program;
                RigProgram drawn = opened.definition().program();
                same[0] = program != null && drawn != null && drawn.sameStepsAs(program);
            }
            return same[0];
        });
        View pane = new View("es.debugger.control_rig.graphs", Icons.INFORMATION);
        pane.addChild(view);
        dock(graphWindow, pane);
        run = view;
    }

    /**
     * The rig's graphs as a document: its file when the reference names one in this client's library, else the
     * graph a rig written in Java was put together from. Null for a rig with no graph.
     */
    @Nullable
    private ControlRigDocument documentOf(ControlRig rig) {
        AnimGraphInstance instance = instance();
        List<ControlRigNode> nodes = nodes();
        String ref = instance == null || picked >= nodes.size()
                ? ""
                : nodes.get(picked).rigRef(instance);
        CompoundTag file = ref.isEmpty() ? null : AssetLookup.findByRef(ControlRigResource.INSTANCE, ref);
        if (file != null) {
            return ControlRigDocument.fromPayload(file, false);
        }
        ControlRigAsset asset = ControlRigAsset.of(rig.definition());
        return asset == null ? null : ControlRigDocument.fromPayload(ControlRigCodec.write(asset), false);
    }

    /** What the lines on the left say: for a test. */
    public String linesForTests() {
        return lines.text();
    }

    /** The graphs on the right, with the rig shown on them; null while there are none: for a test. */
    @Nullable
    public RigRunView runViewForTests() {
        return run;
    }

    private void closeGraphs() {
        RigRunView view = run;
        if (view != null) {
            view.dispose();
        }
        run = null;
        ViewContainer container = graphWindow.getViewContainer();
        if (container != null) {
            for (View each : new ArrayList<>(container.getAllViews())) {
                panes.remove(each);
                each.removeSelf();
            }
        }
    }
}
