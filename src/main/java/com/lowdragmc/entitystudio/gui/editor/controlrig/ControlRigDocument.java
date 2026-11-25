package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigDebugger;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.rigvm.RigCompiler;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeKinds;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigEditorGraph;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphAuthoring;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphHost;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphNode;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphRun;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.gui.ui.utils.HistoryStack;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * A Control Rig open in the editor: the rig as it is authored ({@link ControlRigAsset}: its elements, variables
 * and settings) with its graphs in the form the graph editor edits, the main one and one for each function.
 *
 * <p>The file holds both forms ({@link #toPayload}): the four segments the game reads, the graphs among them as the
 * graph the game compiles ({@code ControlRigCodec}), and beside them under {@link #EDITOR} the graphs as they are
 * drawn. A file with only the game's four (a rig put together in Java and saved) is drawn when it is opened, node
 * by node ({@link RigGraphAuthoring}), so that anything that runs can also be looked at.
 *
 * <p>It is what its graphs belong to ({@link RigGraphHost}): a variable's node draws its pin from the variables
 * here, a call from the functions here, and a change in any graph compiles the whole rig again and says what is
 * wrong where it is wrong.
 */
public final class ControlRigDocument implements RigGraphHost {

    /** Where a file keeps what only the editor reads. */
    public static final String EDITOR = "editor";

    /** A function of the rig: what it takes and gives, and its body as the editor draws it. */
    public static final class FunctionDocument {
        private String name;
        private boolean pure;
        private final List<RigGraph.Parameter> inputs = new ArrayList<>();
        private final List<RigGraph.Parameter> outputs = new ArrayList<>();
        private final RigEditorGraph graph = new RigEditorGraph();

        private FunctionDocument(String name, boolean pure) {
            this.name = name;
            this.pure = pure;
        }

        public String name() {
            return name;
        }

        public boolean pure() {
            return pure;
        }

        public List<RigGraph.Parameter> inputs() {
            return inputs;
        }

        public List<RigGraph.Parameter> outputs() {
            return outputs;
        }

        public RigEditorGraph graph() {
            return graph;
        }

        /** The function as a graph names one, with {@code body} for what it does. */
        RigGraph.Function declared(RigGraph body) {
            return new RigGraph.Function(name, inputs, outputs, pure, body);
        }
    }

    /** One thing the rig's compiling said, and the node it said it of when that is known. */
    public record Message(boolean error, String text, @Nullable UUID node, @Nullable RigEditorGraph graph) {}

    private final ControlRigAsset asset;
    private final RigEditorGraph main = new RigEditorGraph();
    private final List<FunctionDocument> functions = new ArrayList<>();
    private final boolean writable;
    private PreviewSubject previewSubject = PreviewSubject.NONE;

    /** The animation the viewport plays under the rig, by reference; empty for the model's reference pose. */
    private String previewAnimation = "";

    private static final String PREVIEW_ANIMATION = "preview_animation";

    private List<Message> messages = List.of();
    private Map<UUID, NodeMessage> byNode = Map.of();
    private Map<UUID, RigDebugger.Node> runNames = Map.of();
    private Map<RigDebugger.Node, Drawn> drawnPlaces = Map.of();

    @Nullable
    private RigGraphRun run;

    @Nullable
    private ControlRigDefinition definition;

    /** Counts every compile, for whoever shows what it made to know there is something new. */
    private int compiled;

    private int revision;

    @Nullable
    private HistoryStack history;

    /** The last edit kept in {@link #history}, which one that goes on from it is made part of. */
    @Nullable
    private RigEdit lastEdit;

    @Nullable
    private Runnable onRestored;

    /** The rig as it was when {@link #beginEdit} opened an edit; null with none open. */
    @Nullable
    private CompoundTag openBefore;

    private boolean touched;

    /** The rig as something is running it, when something is: see {@link #hierarchy}. */
    @Nullable
    private Supplier<RigHierarchy> running;

    private ControlRigDocument(ControlRigAsset asset, boolean writable) {
        this.asset = asset;
        this.writable = writable;
        main.attach(this, "");
    }

    /** A new rig: no elements, no graph, its bones taken from what it is put on. */
    public static ControlRigDocument create() {
        return fromPayload(ControlRigContainer.newPayload(), true);
    }

    public static ControlRigDocument fromPayload(@Nullable CompoundTag payload, boolean writable) {
        CompoundTag tag = payload == null ? new CompoundTag() : payload;
        ControlRigAsset asset = ControlRigCodec.readAsset(tag);
        ControlRigDocument document = new ControlRigDocument(asset, writable);
        document.readGraphs(tag, asset.graph(), null);
        document.compile();
        return document;
    }

    /**
     * Makes the functions and the drawn graphs what a file says: a function the document already has of a name the
     * file has stays the same object with what the file says of it, so a tab open on it stays open on it.
     *
     * @param otherEnd for an undo or a redo, the rig at the other end of the edit: a graph that is drawn the same at
     *                 both ends is one the edit never touched, and it is left as it is now. Each graph's tab keeps
     *                 its own undo, and what was done in one since is not this edit's to take back. Null to read
     *                 every graph, as opening a file does.
     */
    private void readGraphs(CompoundTag tag, RigGraph saved, @Nullable CompoundTag otherEnd) {
        CompoundTag editor = tag.getCompound(EDITOR);
        previewSubject = PreviewSubject.read(editor);
        previewAnimation = editor.getString(PREVIEW_ANIMATION);
        // what each function takes and gives first: a call anywhere draws its pins from them
        List<FunctionDocument> kept = new ArrayList<>();
        Set<FunctionDocument> made = new HashSet<>();
        for (RigGraph.Function function : saved.functions().values()) {
            FunctionDocument entry = function(function.name());
            if (entry == null) {
                entry = new FunctionDocument(function.name(), function.pure());
                entry.graph.attach(this, function.name());
                made.add(entry);
            }
            entry.pure = function.pure();
            entry.inputs.clear();
            entry.inputs.addAll(function.inputs());
            entry.outputs.clear();
            entry.outputs.addAll(function.outputs());
            kept.add(entry);
        }
        functions.clear();
        functions.addAll(kept);
        Map<String, CompoundTag> drawn = drawnFunctions(editor);
        CompoundTag other = otherEnd == null ? null : otherEnd.getCompound(EDITOR);
        Map<String, CompoundTag> otherDrawn = other == null ? Map.of() : drawnFunctions(other);
        for (FunctionDocument entry : functions) {
            CompoundTag body = drawn.get(entry.name);
            if (other != null && !made.contains(entry) && body != null && body.equals(otherDrawn.get(entry.name))) {
                continue;
            }
            load(entry.graph, body, saved.functions().get(entry.name).body());
        }
        CompoundTag top = editor.contains("main") ? editor.getCompound("main") : null;
        if (other == null || top == null || !top.equals(other.getCompound("main"))) {
            load(main, top, saved);
        }
    }

    /** Each function's graph as a file has it drawn, by the function's name. */
    private static Map<String, CompoundTag> drawnFunctions(CompoundTag editor) {
        Map<String, CompoundTag> drawn = new HashMap<>();
        ListTag functionTags = editor.getList("functions", Tag.TAG_COMPOUND);
        for (int i = 0; i < functionTags.size(); i++) {
            drawn.put(
                    functionTags.getCompound(i).getString("name"),
                    functionTags.getCompound(i).getCompound("graph"));
        }
        return drawn;
    }

    /** A graph as it was drawn, or with no drawing of it, drawn now from the graph the game runs. */
    private static void load(RigEditorGraph graph, @Nullable CompoundTag drawn, RigGraph saved) {
        if (drawn != null) {
            graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), drawn);
        } else {
            RigGraphAuthoring.fill(graph, saved);
        }
    }

    /**
     * The whole file: the rig as the game reads it, its graphs made from the drawn ones, and the drawn ones beside
     * them.
     */
    public CompoundTag toPayload() {
        CompoundTag tag = ControlRigCodec.write(built());
        CompoundTag editor = new CompoundTag();
        editor.put("main", main.graphModel.serializeNBT(Platform.getFrozenRegistry()));
        ListTag functionTags = new ListTag();
        for (FunctionDocument function : functions) {
            CompoundTag entry = new CompoundTag();
            entry.putString("name", function.name);
            entry.put("graph", function.graph.graphModel.serializeNBT(Platform.getFrozenRegistry()));
            functionTags.add(entry);
        }
        editor.put("functions", functionTags);
        previewSubject.write(editor);
        if (!previewAnimation.isEmpty()) {
            editor.putString(PREVIEW_ANIMATION, previewAnimation);
        }
        tag.put(EDITOR, editor);
        return tag;
    }

    // ------------------------------------------------------------------------- edits that are not a graph's own

    /**
     * An edit of the rig made outside its graphs: an element added, a variable renamed, a setting changed. Undone
     * and done again by putting the whole rig back as it was before or after it, graphs included, since such an edit
     * may reach into them (a rename is followed by every node that named the thing).
     */
    private final class RigEdit implements EditAction {
        private final String name;

        @Nullable
        private final Object source;

        private final CompoundTag before;
        private CompoundTag after;

        RigEdit(String name, @Nullable Object source, CompoundTag before, CompoundTag after) {
            this.name = name;
            this.source = source;
            this.before = before;
            this.after = after;
        }

        @Override
        public void execute() {
            restore(after, before);
        }

        @Override
        public void undo() {
            restore(before, after);
        }
    }

    /**
     * Where the rig's own edits are kept for undoing: the main graph's history, so that Undo takes back an element
     * added and a node moved in the order they were made. Null keeps none.
     */
    public void setHistory(@Nullable HistoryStack history) {
        this.history = history;
        this.lastEdit = null;
    }

    /** Told after the whole rig has been put back by an undo or a redo: what is drawn of it is to be drawn again. */
    public void setOnRestored(@Nullable Runnable onRestored) {
        this.onRestored = onRestored;
    }

    /**
     * Makes an edit of the rig that is not an edit of one of its graphs, compiles the rig as it then stands, and
     * keeps the edit for undoing.
     *
     * @param name   the lang key of what the edit is called in the history
     * @param source what is being edited, for edits that come one after another on the same thing (a box typed in,
     *               a handle dragged) to be undone as one; null for an edit on its own
     */
    public void edit(String name, @Nullable Object source, Runnable change) {
        if (!writable) {
            return;
        }
        HistoryStack stack = history;
        RigEdit open = lastEdit;
        boolean continues = stack != null
                && source != null
                && open != null
                && source.equals(open.source)
                && name.equals(open.name)
                && stack.getCurrentHistory() != null
                && stack.getCurrentHistory().action() == open;
        CompoundTag before = stack == null || continues ? null : toPayload();
        change.run();
        compile();
        revision++;
        if (stack == null) {
            return;
        }
        CompoundTag after = toPayload();
        if (continues) {
            open.after = after;
            return;
        }
        if (after.equals(before)) {
            return;
        }
        RigEdit edit = new RigEdit(name, source, before, after);
        lastEdit = edit;
        stack.pushHistory(Component.translatable(name), edit, null, false);
    }

    /**
     * An edit of a function's graph made outside its canvas: a value typed in the Details pane on one of its nodes. Kept
     * in that function's tab's own history and, as the canvas's edits there are, undone and done again by putting the
     * graph back whole. Kept in the main graph's it would be lost by the tab's next undo or redo, which puts the graph
     * back from what the tab kept, and undoing it there would take back whatever the tab did since.
     */
    private static final class GraphEdit implements EditAction {
        private final RigEditorGraph graph;
        private final String name;

        @Nullable
        private final Object source;

        private final CompoundTag before;
        private CompoundTag after;
        private final Runnable redraw;

        GraphEdit(
                RigEditorGraph graph,
                String name,
                @Nullable Object source,
                CompoundTag before,
                CompoundTag after,
                Runnable redraw) {
            this.graph = graph;
            this.name = name;
            this.source = source;
            this.before = before;
            this.after = after;
            this.redraw = redraw;
        }

        @Override
        public void execute() {
            put(after);
        }

        @Override
        public void undo() {
            put(before);
        }

        private void put(CompoundTag drawn) {
            graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), drawn);
            redraw.run();
        }
    }

    /**
     * Makes an edit of one function's graph that is not made on its canvas, compiles the rig as it then stands, and
     * keeps the edit in {@code history}, the function's tab's own ({@link GraphEdit}). Edits that come one after
     * another on the same thing are one step, as in {@link #edit}.
     *
     * @param redraw draws the graph again once an undo or a redo has put it back
     */
    public void editGraph(
            RigEditorGraph graph,
            HistoryStack history,
            String name,
            @Nullable Object source,
            Runnable change,
            Runnable redraw) {
        if (!writable) {
            return;
        }
        var current = history.getCurrentHistory();
        // only at the top of the history: one under a redo would leave that redo putting back a graph without it
        GraphEdit open = source != null
                        && current != null
                        && history.getRedoStack().isEmpty()
                        && current.action() instanceof GraphEdit edit
                        && edit.graph == graph
                        && source.equals(edit.source)
                        && name.equals(edit.name)
                ? edit
                : null;
        CompoundTag before = open == null ? graph.graphModel.serializeNBT(Platform.getFrozenRegistry()) : null;
        change.run();
        compile();
        CompoundTag after = graph.graphModel.serializeNBT(Platform.getFrozenRegistry());
        if (open != null) {
            open.after = after;
        } else if (!after.equals(before)) {
            history.pushHistory(
                    Component.translatable(name),
                    new GraphEdit(graph, name, source, before, after, redraw),
                    null,
                    false);
        }
    }

    /**
     * Opens an edit made of many small changes that are one to the author: a handle being dragged. The changes are
     * then made to the rig directly, each followed by {@link #touch}, and {@link #commitEdit} closes it.
     */
    public void beginEdit() {
        openBefore = writable && history != null ? toPayload() : null;
    }

    /** Closes an edit {@link #beginEdit} opened, keeping it for undoing when anything changed. */
    public void commitEdit(String name) {
        CompoundTag before = openBefore;
        openBefore = null;
        compileIfTouched();
        HistoryStack stack = history;
        if (before == null || stack == null) {
            return;
        }
        CompoundTag after = toPayload();
        if (after.equals(before)) {
            return;
        }
        RigEdit edit = new RigEdit(name, null, before, after);
        lastEdit = edit;
        stack.pushHistory(Component.translatable(name), edit, null, false);
    }

    /**
     * Says an element of the rig was moved directly, inside {@link #beginEdit}: the rig is made anew from its
     * elements as they now are when it is next looked at.
     */
    public void touch() {
        touched = true;
    }

    /**
     * Makes the rig anew if an element was {@linkplain #touch moved} since it last was. Nothing is compiled: a
     * handle being dragged says so every frame, and what it changes is no part of what the graphs compile to
     * ({@link ControlRigDefinition#withHierarchy}).
     */
    public void compileIfTouched() {
        if (!touched) {
            return;
        }
        touched = false;
        ControlRigDefinition before = definition;
        if (before == null) {
            compile();
        } else {
            definition = before.withHierarchy(asset.hierarchy());
        }
        revision++;
    }

    /**
     * Puts the rig back as one end of an edit has it, keeping the objects the editor's panes hold: its elements,
     * variables and settings always, and of its graphs those the edit changed ({@link #readGraphs}).
     */
    private void restore(CompoundTag payload, CompoundTag otherEnd) {
        ControlRigAsset read = ControlRigCodec.readAsset(payload);
        asset.hierarchy().copyFrom(read.hierarchy());
        asset.variables().clear();
        asset.variables().addAll(read.variables());
        asset.setImportBonesOnBind(read.importBonesOnBind());
        asset.setProceduralElementLimit(read.proceduralElementLimit());
        readGraphs(payload, read.graph(), otherEnd);
        // every node drawn again, and the rig compiled: a graph left as it was may have nodes whose pins come
        // from what was just put back (a variable's type, a function's pins)
        redefineNodes();
        revision++;
        if (onRestored != null) {
            onRestored.run();
        }
    }

    /**
     * A number that changes with every change of the rig made outside its graphs, an undo of one included: what a
     * pane that lists the rig's elements or variables watches to know it is out of date.
     */
    public int revision() {
        return revision;
    }

    // ------------------------------------------------------------------------------------------- what it holds

    /** The rig's elements, variables and settings. Its graph is the one last built; edit the drawn ones. */
    public ControlRigAsset asset() {
        return asset;
    }

    public RigEditorGraph mainGraph() {
        return main;
    }

    public List<FunctionDocument> functionDocuments() {
        return functions;
    }

    public boolean writable() {
        return writable;
    }

    /** What the rig is tried on in the editor's viewport: a source model or a prefab, or nothing chosen. */
    public PreviewSubject previewSubject() {
        return previewSubject;
    }

    public void setPreviewSubject(@Nullable PreviewSubject subject) {
        previewSubject = subject == null ? PreviewSubject.NONE : subject;
    }

    /**
     * The animation the editor's viewport plays under the rig, so that the rig is seen working on a pose as it would
     * in a character rather than on the model's reference pose; by reference, empty for none. The editor's alone: the
     * rig that runs in the game is given the pose its blueprint gives it, and nothing of this.
     */
    public String previewAnimation() {
        return previewAnimation;
    }

    public void setPreviewAnimation(@Nullable String ref) {
        previewAnimation = ref == null ? "" : ref;
    }

    /**
     * The elements a pin may name: the rig's as it is running in the editor's viewport when it is, which has what
     * the rig takes from the model it is on and what its construction makes besides what is authored; else the
     * elements as authored.
     */
    @Override
    public RigHierarchy hierarchy() {
        RigHierarchy live = running == null ? null : running.get();
        return live != null ? live : asset.hierarchy();
    }

    /** Where to find the rig as it is being run, each time it is asked for; null, or null from it, for nowhere. */
    public void setRunning(@Nullable Supplier<RigHierarchy> running) {
        this.running = running;
    }

    /** Whether the rig as authored has an element: one it has not is the model's or the construction's. */
    public boolean isAuthored(RigElementKey key) {
        return asset.hierarchy().contains(key);
    }

    @Override
    public List<String> customEvents() {
        List<String> events = new ArrayList<>();
        for (var each : main.graphModel.getNodeModels()) {
            if (each instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode node
                    && node.kind().equals(RigNodeKinds.EVENT)
                    && !node.ref().isEmpty()
                    && !RigEvents.isBuiltIn(node.ref())
                    && !events.contains(node.ref())) {
                events.add(node.ref());
            }
        }
        return events;
    }

    @Override
    public List<RigVariables.Variable> variables() {
        return asset.variables();
    }

    @Override
    public List<RigGraph.Function> functions() {
        List<RigGraph.Function> declared = new ArrayList<>(functions.size());
        for (FunctionDocument function : functions) {
            declared.add(function.declared(RigGraph.EMPTY));
        }
        return declared;
    }

    @Nullable
    public FunctionDocument function(String name) {
        for (FunctionDocument function : functions) {
            if (function.name.equals(name)) {
                return function;
            }
        }
        return null;
    }

    /** Adds a function with nothing in it but where it starts and where it ends. */
    public FunctionDocument addFunction(String name, boolean pure) {
        FunctionDocument function = new FunctionDocument(uniqueFunctionName(name), pure);
        function.graph.attach(this, function.name);
        // one of the rig's functions before its two nodes are made: they draw their pins from the function they
        // are the entry and the return of, and made before it is one they have none until the rig is opened again
        functions.add(function);
        RigGraphAuthoring.add(function.graph, RigNodeKinds.FUNCTION_ENTRY, "", List.of(), 0, new Vector2f(0f, 0f));
        RigGraphAuthoring.add(function.graph, RigNodeKinds.FUNCTION_RETURN, "", List.of(), 0, new Vector2f(420f, 0f));
        return function;
    }

    public void removeFunction(FunctionDocument function) {
        functions.remove(function);
    }

    private String uniqueFunctionName(String wanted) {
        String base = wanted == null || wanted.isBlank() ? "Function" : wanted.strip();
        String name = base;
        for (int n = 2; function(name) != null; n++) {
            name = base + " " + n;
        }
        return name;
    }

    /**
     * Renames a function, and with it every call of it and its own body: a name is what a call finds its function
     * by.
     *
     * @return the name it now has, which is another than asked for when that one was taken or empty
     */
    public String renameFunction(FunctionDocument function, String wanted) {
        String before = function.name;
        if (wanted == null || wanted.isBlank() || wanted.strip().equals(before)) {
            return before;
        }
        function.name = "";
        String name = uniqueFunctionName(wanted);
        function.name = name;
        function.graph.attach(this, name);
        renameReferences(RigNodeKinds.CALL, before, name);
        return name;
    }

    /**
     * Renames one of a function's pins. A pin is found by its name, on the nodes that call the function and on its
     * body's entry or return, so the wires on it and what is typed on it are taken off the pin of the old name and
     * put on the pin of the new one.
     *
     * @param input whether it is one of what the function takes, rather than of what it gives
     * @return false when refused: no name, the name of another pin of the function, or of one of the execution pins
     *     its nodes have
     */
    public boolean renameParameter(FunctionDocument function, boolean input, int index, String wanted) {
        List<RigGraph.Parameter> list = input ? function.inputs : function.outputs;
        if (index < 0 || index >= list.size()) {
            return false;
        }
        String before = list.get(index).name();
        String name = wanted == null ? "" : wanted.strip();
        if (name.isEmpty() || name.equals(before) || !isFreePinName(function, name)) {
            return false;
        }
        // every wire on the pin, as the two nodes it joins and the ports' names once the pin is renamed
        record Held(CustomGraphModelImpl model, NodeModel from, String fromPort, NodeModel to, String toPort) {}
        List<Held> wires = new ArrayList<>();
        List<WireModel> taken = new ArrayList<>();
        Map<NodeModel, Object> typed = new HashMap<>();
        for (RigEditorGraph graph : graphs()) {
            CustomGraphModelImpl model = (CustomGraphModelImpl) graph.graphModel;
            // a copy, since wires are taken out below; not List.copyOf, which will not take the gaps the list has
            for (WireModel wire : new ArrayList<>(model.getWireModels())) {
                var from = wire == null ? null : wire.getFromPort();
                var to = wire == null ? null : wire.getToPort();
                if (from == null
                        || to == null
                        || !(from.getNodeModel() instanceof NodeModel source)
                        || !(to.getNodeModel() instanceof NodeModel target)) {
                    continue;
                }
                boolean out = RigGraphNode.pinName(from.getPortId()).equals(before)
                        && isPinOf(source, graph, function, input ? RigNodeKinds.FUNCTION_ENTRY : RigNodeKinds.CALL)
                        && (input ? graph == function.graph : true);
                boolean in = to.getPortId().equals(before)
                        && isPinOf(target, graph, function, input ? RigNodeKinds.CALL : RigNodeKinds.FUNCTION_RETURN)
                        && (input ? true : graph == function.graph);
                if (out || in) {
                    wires.add(
                            new Held(model, source, out ? name : from.getPortId(), target, in ? name : to.getPortId()));
                    taken.add(wire);
                }
            }
            // and what is typed on it where nothing is wired: on a call for a pin taken, on the return for one given
            for (var each : model.getNodeModels()) {
                if (each instanceof NodeModel node
                        && isPinOf(node, graph, function, input ? RigNodeKinds.CALL : RigNodeKinds.FUNCTION_RETURN)) {
                    Constant constant = node.getInputConstantsById().get(before);
                    Object value = null;
                    try {
                        value = constant == null
                                ? null
                                : constant.tryGetValue(Object.class).result().orElse(null);
                    } catch (RuntimeException e) {
                        // a pin that holds nothing
                    }
                    if (value != null) {
                        typed.put(node, value);
                    }
                }
            }
            model.deleteWires(taken);
            taken.clear();
        }
        list.set(index, new RigGraph.Parameter(name, list.get(index).type()));
        redefineNodes();
        typed.forEach((node, value) -> {
            Constant constant = node.getInputConstantsById().get(name);
            if (constant != null) {
                constant.trySetValue(value);
            }
        });
        for (Held held : wires) {
            try {
                GraphAuthoring.wire(held.model, held.from, held.fromPort, held.to, held.toPort);
            } catch (RuntimeException e) {
                // the other end was on a pin its node had lost already: there was nothing to keep
            }
        }
        compile();
        return true;
    }

    /** Whether a node is one that has the pins of {@code function}: a call of it, or its body's entry or return. */
    private static boolean isPinOf(NodeModel node, RigEditorGraph graph, FunctionDocument function, String kind) {
        if (!(node instanceof ICustomNodeModel custom) || !(custom.getNode() instanceof RigGraphNode rig)) {
            return false;
        }
        if (!rig.kind().equals(kind)) {
            return false;
        }
        return kind.equals(RigNodeKinds.CALL) ? rig.ref().equals(function.name) : graph == function.graph;
    }

    /**
     * Whether a name is free for a pin of a function: not another of its pins, taken or given (a call draws both
     * on one node), and not one of the execution pins a call or the function's own entry and return have.
     */
    public boolean isFreePinName(FunctionDocument function, String name) {
        for (RigGraph.Parameter other : function.inputs) {
            if (other.name().equals(name)) {
                return false;
            }
        }
        for (RigGraph.Parameter other : function.outputs) {
            if (other.name().equals(name)) {
                return false;
            }
        }
        return !name.equals(RigNodeKinds.EXECUTE) && !name.equals(RigNodeKinds.THEN) && !name.contains(".");
    }

    /** Whether a function only works values out, and so has no execution pins. Draws its calls and body again. */
    public void setFunctionPure(FunctionDocument function, boolean pure) {
        function.pure = pure;
        redefineNodes();
    }

    // ---------------------------------------------------------------------------------------------- variables

    /** Adds a number variable for the host to set, named so that no other has its name. */
    public int addVariable() {
        String name = "Variable";
        for (int n = 2; hasVariable(name); n++) {
            name = "Variable " + n;
        }
        asset.variables().add(new RigVariables.Variable(name, RigType.FLOAT, true, false, null));
        return asset.variables().size() - 1;
    }

    private boolean hasVariable(String name) {
        for (RigVariables.Variable variable : asset.variables()) {
            if (variable.name().equals(name)) {
                return true;
            }
        }
        return false;
    }

    public void removeVariable(int index) {
        if (index >= 0 && index < asset.variables().size()) {
            asset.variables().remove(index);
            redefineNodes();
        }
    }

    /**
     * Puts another declaration in a variable's place: its name, type, who may set it, what it starts at. A new name
     * is given to every node that read or set it by the old one; a name another variable has is refused.
     *
     * @return whether it was changed
     */
    public boolean setVariable(int index, RigVariables.Variable changed) {
        if (index < 0 || index >= asset.variables().size() || changed.name().isBlank()) {
            return false;
        }
        RigVariables.Variable before = asset.variables().get(index);
        if (!before.name().equals(changed.name()) && hasVariable(changed.name())) {
            return false;
        }
        asset.variables().set(index, changed);
        if (!before.name().equals(changed.name())) {
            renameReferences(RigNodeKinds.GET_VARIABLE, before.name(), changed.name());
            renameReferences(RigNodeKinds.SET_VARIABLE, before.name(), changed.name());
        } else {
            redefineNodes();
        }
        return true;
    }

    // ----------------------------------------------------------------------------------------------- elements

    /**
     * Renames an element, and with it every pin of every graph that named it: a pin names an element by its kind
     * and its name.
     *
     * @return the key it now has; the one it had when the name is refused (empty, or another element's)
     */
    public RigElementKey renameElement(RigElement element, String wanted) {
        RigElementKey before = element.key();
        RigElementKey after = asset.hierarchy().controller().renameElement(element, wanted);
        if (after == null || after.equals(before)) {
            return before;
        }
        // a variable that starts out naming it
        for (int i = 0; i < asset.variables().size(); i++) {
            RigVariables.Variable variable = asset.variables().get(i);
            if (before.equals(variable.defaultValue())) {
                asset.variables()
                        .set(
                                i,
                                new RigVariables.Variable(
                                        variable.name(),
                                        variable.type(),
                                        variable.isPublic(),
                                        variable.readOnly(),
                                        after));
            }
        }
        for (RigEditorGraph graph : graphs()) {
            for (var each : graph.graphModel.getNodeModels()) {
                if (!(each instanceof NodeModel node)) {
                    continue;
                }
                for (Constant constant : node.getInputConstantsById().values()) {
                    Object value;
                    try {
                        value = constant.tryGetValue(Object.class).result().orElse(null);
                    } catch (RuntimeException e) {
                        // a pin that holds nothing
                        continue;
                    }
                    if (before.equals(value)) {
                        constant.setValue(after);
                    }
                }
            }
        }
        return after;
    }

    /** Every graph of the rig: the main one and each function's body. */
    public List<RigEditorGraph> graphs() {
        List<RigEditorGraph> graphs = new ArrayList<>();
        graphs.add(main);
        for (FunctionDocument function : functions) {
            graphs.add(function.graph);
        }
        return graphs;
    }

    /** Gives every node of a kind that names {@code before} the name {@code after}, and draws all nodes again. */
    private void renameReferences(String kind, String before, String after) {
        for (RigEditorGraph graph : graphs()) {
            for (var each : graph.graphModel.getNodeModels()) {
                if (each instanceof NodeModel node
                        && each instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof RigGraphNode rigNode
                        && rigNode.kind().equals(kind)
                        && rigNode.ref().equals(before)) {
                    AnimEditorNode.setOptions(node, Map.of(RigGraphNode.REF, after));
                }
            }
        }
        redefineNodes();
    }

    /**
     * Draws every node of every graph again: after something a node's pins depend on that is not the node's own has
     * changed (a variable's type, a function's parameters). A wire on a pin that is still there stays.
     */
    public void redefineNodes() {
        for (RigEditorGraph graph : graphs()) {
            for (var each : graph.graphModel.getNodeModels()) {
                if (each instanceof NodeModel node) {
                    node.defineNode();
                }
            }
        }
        compile();
    }

    // ------------------------------------------------------------------------------------------------ compiling

    /** The rig as the game would be given it now: the asset with its graphs made from the drawn ones. */
    public ControlRigAsset built() {
        Map<String, RigGraph.Function> bodies = new LinkedHashMap<>();
        for (FunctionDocument function : functions) {
            bodies.put(
                    function.name,
                    function.declared(
                            RigGraphFrontend.translate(function.graph, Map.of()).graph()));
        }
        asset.setGraph(RigGraphFrontend.translate(main, bodies).graph());
        return asset;
    }

    /**
     * Compiles the rig as it now stands, and keeps what that said for the graphs' bars, the results list and the
     * marks on the nodes.
     */
    public void compile() {
        Map<String, RigGraph.Function> bodies = new LinkedHashMap<>();
        // where each function's nodes are drawn: something said of one is shown on it, in the function's own graph
        Map<String, RigGraphFrontend.Result> drawn = new HashMap<>();
        for (FunctionDocument function : functions) {
            RigGraphFrontend.Result body = RigGraphFrontend.translate(function.graph, Map.of());
            drawn.put(function.name, body);
            bodies.put(function.name, function.declared(body.graph()));
        }
        RigGraphFrontend.Result top = RigGraphFrontend.translate(main, bodies);
        asset.setGraph(top.graph());
        List<Message> said = new ArrayList<>();
        Map<UUID, NodeMessage> marks = new HashMap<>();
        ControlRigDefinition made = null;
        try {
            made = asset.define();
            Set<String> saidInside = new HashSet<>();
            for (RigCompiler.Message message : made.graphMessages()) {
                UUID call = top.nodes().get(message.node());
                FunctionDocument inside = message.function().isEmpty() ? null : function(message.function());
                RigGraphFrontend.Result body = inside == null ? null : drawn.get(inside.name);
                UUID inner = body == null ? null : body.nodes().get(message.inner());
                if (inner == null) {
                    said.add(new Message(message.error(), message.text(), call, call == null ? null : main));
                    mark(marks, call, message);
                    continue;
                }
                // Inside a function: said of the node in the function's own graph, and once, however many
                // places call the function. The node that calls it is marked as well, so that it is seen from
                // where the function is used.
                mark(marks, inner, message);
                mark(marks, call, message);
                if (saidInside.add(inside.name + '\n' + message.inner() + '\n' + message.text())) {
                    said.add(new Message(message.error(), message.text(), inner, inside.graph));
                }
            }
        } catch (RuntimeException e) {
            // two variables of one name, say: the rig cannot be made at all
            said.add(new Message(true, String.valueOf(e.getMessage()), null, null));
        }
        // A function is compiled where it is called: one nothing calls has had nothing looked at, and silence
        // about it would read as "nothing wrong".
        for (FunctionDocument function : functions) {
            if (!isCalled(function.name)) {
                said.add(new Message(
                        false,
                        Component.translatable("es.control_rig.function.not_called", function.name)
                                .getString(),
                        null,
                        function.graph));
            }
        }
        // how the compiled rig names each node drawn, for whoever watches it run: by the function whose graph it
        // is in and its number there
        Map<UUID, RigDebugger.Node> names = new HashMap<>();
        Map<RigDebugger.Node, Drawn> places = new HashMap<>();
        top.nodes().forEach((number, uid) -> {
            RigDebugger.Node name = new RigDebugger.Node("", number);
            names.put(uid, name);
            places.put(name, new Drawn(main, uid));
        });
        for (FunctionDocument function : functions) {
            RigGraphFrontend.Result body = drawn.get(function.name);
            body.nodes().forEach((number, uid) -> {
                RigDebugger.Node name = new RigDebugger.Node(function.name, number);
                names.put(uid, name);
                places.put(name, new Drawn(function.graph, uid));
            });
        }
        definition = made;
        messages = List.copyOf(said);
        byNode = marks;
        runNames = names;
        drawnPlaces = places;
        compiled++;
    }

    /** Where a node of the compiled rig is drawn: the graph, and the node in it. */
    public record Drawn(RigEditorGraph graph, UUID node) {}

    /** What the rig as last compiled calls a node drawn in one of its graphs, or null for one it has not got. */
    @Nullable
    public RigDebugger.Node runName(UUID node) {
        return runNames.get(node);
    }

    /** Where a node of the rig as last compiled is drawn, or null. */
    @Nullable
    public Drawn drawnAt(RigDebugger.Node node) {
        return drawnPlaces.get(node);
    }

    /** Whoever watches the rig run in this editor, for the graphs to draw from; null for nobody. */
    public void setRun(@Nullable RigGraphRun run) {
        this.run = run;
    }

    @Override
    @Nullable
    public RigGraphRun run() {
        return run;
    }

    private static void mark(Map<UUID, NodeMessage> marks, @Nullable UUID node, RigCompiler.Message message) {
        if (node == null) {
            return;
        }
        NodeMessage before = marks.get(node);
        if (before == null || (message.error() && !before.error())) {
            marks.put(node, new NodeMessage(message.error(), message.text()));
        }
    }

    /** Whether any node of any graph of the rig calls a function. */
    private boolean isCalled(String function) {
        for (RigEditorGraph graph : graphs()) {
            for (var each : graph.graphModel.getNodeModels()) {
                if (each instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof RigGraphNode node
                        && node.kind().equals(RigNodeKinds.CALL)
                        && node.ref().equals(function)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** What the last compile said, errors and warnings in the compiler's order. */
    public List<Message> messages() {
        return messages;
    }

    public boolean hasErrors() {
        for (Message message : messages) {
            if (message.error()) {
                return true;
            }
        }
        return false;
    }

    /** The rig the last compile made, or null when it could not be made at all. */
    @Nullable
    public ControlRigDefinition definition() {
        return definition;
    }

    /** A number that changes with every compile. */
    public int compileCount() {
        return compiled;
    }

    @Override
    public void graphChanged(RigEditorGraph graph, GraphLogger logger) {
        compile();
        for (Message message : messages) {
            // each graph's own bar says what is wrong in that graph; the main graph's says the rest as well
            if (message.graph() != graph && !(graph == main && message.graph() == null)) {
                continue;
            }
            var context = message.node() == null ? null : graph.graphModel.getModel(message.node());
            if (message.error()) {
                logger.error(Component.literal(message.text()), context);
            } else {
                logger.warning(Component.literal(message.text()), context);
            }
        }
    }

    @Override
    @Nullable
    public NodeMessage messageOf(UUID node) {
        return byNode.get(node);
    }
}
