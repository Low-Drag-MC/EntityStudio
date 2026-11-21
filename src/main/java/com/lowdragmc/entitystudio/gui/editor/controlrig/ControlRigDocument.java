package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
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
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.gui.ui.utils.HistoryStack;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    private List<Message> messages = List.of();
    private Map<UUID, NodeMessage> byNode = Map.of();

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
        document.readGraphs(tag, asset.graph());
        document.compile();
        return document;
    }

    /**
     * Makes the functions and the drawn graphs what a file says: a function the document already has of a name the
     * file has stays the same object with what the file says of it, so a tab open on it stays open on it.
     */
    private void readGraphs(CompoundTag tag, RigGraph saved) {
        CompoundTag editor = tag.getCompound(EDITOR);
        previewSubject = PreviewSubject.read(editor);
        // what each function takes and gives first: a call anywhere draws its pins from them
        List<FunctionDocument> kept = new ArrayList<>();
        for (RigGraph.Function function : saved.functions().values()) {
            FunctionDocument entry = function(function.name());
            if (entry == null) {
                entry = new FunctionDocument(function.name(), function.pure());
                entry.graph.attach(this, function.name());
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
        Map<String, CompoundTag> drawn = new HashMap<>();
        ListTag functionTags = editor.getList("functions", Tag.TAG_COMPOUND);
        for (int i = 0; i < functionTags.size(); i++) {
            drawn.put(
                    functionTags.getCompound(i).getString("name"),
                    functionTags.getCompound(i).getCompound("graph"));
        }
        for (FunctionDocument entry : functions) {
            load(
                    entry.graph,
                    drawn.get(entry.name),
                    saved.functions().get(entry.name).body());
        }
        load(main, editor.contains("main") ? editor.getCompound("main") : null, saved);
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
            restore(after);
        }

        @Override
        public void undo() {
            restore(before);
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

    /** Says the rig was changed directly, inside {@link #beginEdit}: it is compiled again when next looked at. */
    public void touch() {
        touched = true;
    }

    /** Compiles the rig if it was {@linkplain #touch touched} since it last was. */
    public void compileIfTouched() {
        if (touched) {
            touched = false;
            compile();
            revision++;
        }
    }

    /** Puts the whole rig back as a file of it says, keeping the objects the editor's panes hold. */
    private void restore(CompoundTag payload) {
        ControlRigAsset read = ControlRigCodec.readAsset(payload);
        asset.hierarchy().copyFrom(read.hierarchy());
        asset.variables().clear();
        asset.variables().addAll(read.variables());
        asset.setImportBonesOnBind(read.importBonesOnBind());
        asset.setProceduralElementLimit(read.proceduralElementLimit());
        readGraphs(payload, read.graph());
        compile();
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
        RigGraphAuthoring.add(function.graph, RigNodeKinds.FUNCTION_ENTRY, "", List.of(), 0, new Vector2f(0f, 0f));
        RigGraphAuthoring.add(function.graph, RigNodeKinds.FUNCTION_RETURN, "", List.of(), 0, new Vector2f(420f, 0f));
        functions.add(function);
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
        for (FunctionDocument function : functions) {
            bodies.put(
                    function.name,
                    function.declared(
                            RigGraphFrontend.translate(function.graph, Map.of()).graph()));
        }
        RigGraphFrontend.Result top = RigGraphFrontend.translate(main, bodies);
        asset.setGraph(top.graph());
        List<Message> said = new ArrayList<>();
        Map<UUID, NodeMessage> marks = new HashMap<>();
        ControlRigDefinition made = null;
        try {
            made = asset.define();
            for (RigCompiler.Message message : made.graphMessages()) {
                // the compiler names a node of the main graph: for something wrong inside a function, the call
                UUID node = top.nodes().get(message.node());
                said.add(new Message(message.error(), message.text(), node, node == null ? null : main));
                if (node != null) {
                    NodeMessage before = marks.get(node);
                    if (before == null || (message.error() && !before.error())) {
                        marks.put(node, new NodeMessage(message.error(), message.text()));
                    }
                }
            }
        } catch (RuntimeException e) {
            // two variables of one name, say: the rig cannot be made at all
            said.add(new Message(true, String.valueOf(e.getMessage()), null, null));
        }
        definition = made;
        messages = List.copyOf(said);
        byNode = marks;
        compiled++;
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
