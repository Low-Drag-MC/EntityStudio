package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.RigDebugger;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigEditorGraph;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

/**
 * A rig's graphs, read only, with a rig that something else is running shown on them: which nodes ran and what
 * each took, what each gave, where the rig is stopped, and under them the steps it runs. The rig editor's own
 * canvases and its Execution pane, not a second drawing of either, so whatever the editor shows of the rig in its
 * viewport this shows of the rig it is handed.
 *
 * <p>What the debugger shows of a body's rig in the world. Nothing here can change the rig's file: the document is
 * this view's own, opened not to be written, and the canvases are made read only before anything is loaded into
 * them. The rig that runs can be stopped after a node and stepped from here, as in the editor, for as long as this
 * is looking; let go of ({@link #letGo}), it runs as it did.
 *
 * <p>Whoever has this calls {@link #frame} after the rig has run, on the thread that reads it, and
 * {@link #letGo} when it stops being looked at.
 */
public final class RigRunView extends UIElement implements RigRunViewer {

    private final ControlRigDocument document;
    private final RigDebugSession debug;
    private final Map<RigEditorGraph, RigGraphEditorView> editors = new IdentityHashMap<>();
    /** This view's own panes, so nothing docks in and nothing leaves. */
    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private final ViewContainer graphContainer;

    /**
     * @param document   the rig's graphs as they are drawn: this view's own, to be looked at
     * @param running    the rig that is run, each time it is asked for; null from it for none
     * @param sameGraphs whether a rig runs the graphs the document draws: only whoever opened the document for a
     *                   rig can say
     */
    public RigRunView(ControlRigDocument document, Supplier<ControlRig> running, Predicate<ControlRig> sameGraphs) {
        this.document = document;
        this.debug = new RigDebugSession(document, running, sameGraphs);
        document.setRun(debug);
        layout(l -> l.widthPercent(100).heightPercent(100));

        SplittableWindow root = new SplittableWindow().setImmortal(true);
        root.layout(l -> l.widthPercent(100).heightPercent(100));
        root.setViewFilter(panes::contains);
        var rows = root.splitStyle(
                        style -> style.percentage(70).minPercentage(30).maxPercentage(92))
                .splitNew(YogaEdge.TOP);
        SplittableWindow graphs = rows.getFirst().setImmortal(true);
        SplittableWindow below = rows.getSecond().setImmortal(true);

        open(graphs, document.mainGraph(), () -> Component.translatable("es.control_rig.main_graph"));
        for (ControlRigDocument.FunctionDocument function : document.functionDocuments()) {
            open(graphs, function.graph(), () -> Component.literal(function.name()));
        }
        graphContainer = graphs.getViewContainer();
        RigGraphEditorView main = editors.get(document.mainGraph());
        if (graphContainer != null && main != null) {
            graphContainer.selectView(main);
        }
        View execution = new View("es.control_rig.execution.title", Icons.PLAY);
        execution.addChild(new RigExecutionPanel(this));
        dock(below, execution);
        addChild(root);
    }

    private void open(SplittableWindow window, RigEditorGraph graph, Supplier<Component> name) {
        RigGraphEditorView view = new RigGraphEditorView(document, name);
        // before the graph is loaded: the rows on its nodes are made as it loads and ask then whether they may be
        // typed in
        view.setReadOnly(true);
        view.setDynamicName(view::tabName);
        dock(window, view);
        view.loadGraph(graph, saved -> {});
        editors.put(graph, view);
    }

    private void dock(SplittableWindow window, View view) {
        ViewContainer container = window.getViewContainer();
        if (container != null) {
            container.addView(view);
            panes.add(view);
            DocumentPanes.confine(view);
        }
    }

    @Override
    public RigDebugSession debug() {
        return debug;
    }

    @Override
    public ControlRigDocument document() {
        return document;
    }

    /**
     * Takes in the frame the rig just ran, and follows a step to where it came to rest: into a function's graph,
     * or back out of one.
     */
    public void frame() {
        debug.frame();
        ControlRigDocument.Drawn landed = debug.takeStepLanding();
        if (landed != null) {
            reveal(landed.graph(), landed.node());
        }
    }

    /** Stops watching the rig: it runs as it does with nobody looking, until {@link #frame} is called again. */
    public void letGo() {
        debug.dispose();
    }

    @Override
    public void reveal(RigDebugger.Node node) {
        ControlRigDocument.Drawn at = document.drawnAt(node);
        if (at != null) {
            reveal(at.graph(), at.node());
        }
    }

    private void reveal(RigEditorGraph graph, UUID nodeId) {
        RigGraphEditorView editor = editors.get(graph);
        if (editor == null) {
            return;
        }
        if (graphContainer != null) {
            graphContainer.selectView(editor);
        }
        if (!(graph.graphModel.getModel(nodeId) instanceof AbstractNodeModel node)) {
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

    /** Lets go of the rig and of the graphs: this view is done with. */
    public void dispose() {
        letGo();
        document.setRun(null);
        for (RigGraphEditorView view : editors.values()) {
            view.clear();
        }
        editors.clear();
    }
}
