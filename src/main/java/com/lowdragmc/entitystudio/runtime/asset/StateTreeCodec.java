package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeConditionBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorColor;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorEventDesc;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorPropertyBinding;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchema;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchemas;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ConditionEvaluationMode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ExpressionOperand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ReactivateRule;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TasksCompletion;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeUnknownNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeUnknownSchema;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import com.lowdragmc.lowdraglib2.syncdata.SyncValueHolder;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.DynamicOps;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import org.jetbrains.annotations.Nullable;

/**
 * <b>An {@code es_state_tree} on disk</b> — a tree as edited (Unreal's {@code UStateTreeEditorData}, doc 52 §3.4), which the
 * runtime compiles once per asset ({@code ESAssetKinds.COMPILED_STATE_TREE}). Defaults are left out:
 *
 * <pre>
 *   schema:      {type: "es:component", [data: {…its saved fields}]}
 *   parameters:  {id: uuid, [entries: [entry]]}           entry: {id: uuid, name, type: class, [container], [value]}
 *   [evaluators: [node]]  [globalTasks: [node]]  [globalTasksCompletion: "ALL"]
 *   [states: [state]]                                     (the top states — Unreal's SubTrees)
 *   [bindings: [{source: path, target: path, [output: 1b], [function: node]}]]
 *                                    path: {[struct: uuid], [path: "a.b[1]"], [ids: ["uuid" or "" for each segment]]}
 *   [colors: [{id, name, rgb}]]                           (the theme, when it is not just the default colour)
 *
 *   node:        {id, type: "es:delay", [name], [node: {…}], [data: {…}], [indent], [operand],
 *                 [enabled], [completion] (where they differ from the class's own), [evaluation]}
 *   state:       {id, name, parametersId, [description], [tag], [type], [selection], [completion], [subtree: link],
 *                 [asset: "type(path)"], [hasTickRate: 1b], [tickRate], [copyParametersOnTick: 1b], [parameters],
 *                 [overrides: ["uuid"]] (the parameters a Linked / Linked Asset state sets itself), [prerequisites: 0b],
 *                 [hasRequiredEvent: 1b], [requiredEvent: event], [weight], [enabled: 0b], [color: uuid], [expanded: 0b],
 *                 [enterConditions], [tasks], [considerations],
 *                 [singleTask: node], [transitions], [children]}
 *   transition:  {id, [trigger], [event], [to: link], [priority], [delay: 1b], [duration], [variance], [conditions],
 *                 [reactivate], [enabled: 0b]}
 *   link:        {[type: "GOTO_STATE"], [id], [name]}
 *   event:       {[tag], [payload: class], [consume: 0b]}
 * </pre>
 *
 * <p>A node's and a schema's own fields are saved as every other object's are — the {@code @Configurable} and
 * {@code @Persisted} ones ({@code PersistedParser}), what Unreal's {@code UPROPERTY} is; so are a node's instance data's,
 * but for a bag ({@code StateTreeNodeBase#getInstanceDataBag}), whose {@code data} is {@code {entries: [entry]}} as the
 * parameters', made its node's layout again as it is read.
 * A node or schema type this build does not have loads as a {@link StateTreeUnknownNode} / {@link StateTreeUnknownSchema}
 * and saves back as it was read. A parameter's value is saved by its class's serializer; one holding an object that lives
 * on its own (an entity — {@link StateTreeStructs#isObjectReference}) saves no value, as nothing in a file can point at one
 * (a class is saved). A field that does not read is said once and does not cost the rest of the tree ({@link #readFields}).
 *
 * <p>A Linked Asset state's tree is saved as the asset's reference ({@code asset}), found in the library each time the
 * tree is compiled and each time the state is entered (doc 52 §4.19.2).
 */
public final class StateTreeCodec {

    /** The resource type's name, which is also the folder and the file suffix. */
    public static final String TYPE = "es_state_tree";

    private StateTreeCodec() {}

    // =====================================================================================================================
    // write
    // =====================================================================================================================

    public static CompoundTag write(StateTreeEditorData data) {
        CompoundTag tag = new CompoundTag();
        tag.put("schema", writeSchema(data.schema));
        tag.put("parameters", writeBag(data.rootParametersId, data.rootParameters));
        putNodes(tag, "evaluators", data.evaluators);
        putNodes(tag, "globalTasks", data.globalTasks);
        if (data.globalTasksCompletion != TasksCompletion.ANY) {
            tag.putString("globalTasksCompletion", data.globalTasksCompletion.name());
        }
        ListTag states = new ListTag();
        for (StateTreeEditorState state : data.subTrees) {
            if (state != null) {
                states.add(writeState(state));
            }
        }
        if (!states.isEmpty()) {
            tag.put("states", states);
        }
        putBindings(tag, data.bindings);
        if (!data.colors.equals(List.of(StateTreeEditorColor.defaultColor()))) {
            ListTag colors = new ListTag();
            for (StateTreeEditorColor color : data.colors) {
                CompoundTag c = new CompoundTag();
                c.putUUID("id", color.id);
                c.putString("name", color.name);
                c.putInt("rgb", color.rgb);
                colors.add(c);
            }
            tag.put("colors", colors);
        }
        return tag;
    }

    private static void putBindings(CompoundTag tag, List<StateTreeEditorPropertyBinding> list) {
        ListTag bindings = new ListTag();
        for (StateTreeEditorPropertyBinding binding : list) {
            CompoundTag b = new CompoundTag();
            b.put("source", writePath(binding.sourcePath()));
            b.put("target", writePath(binding.targetPath()));
            if (binding.output()) {
                b.putBoolean("output", true);
            }
            if (binding.function() != null) {
                b.put("function", writeNode(binding.function()));
            }
            bindings.add(b);
        }
        if (!bindings.isEmpty()) {
            tag.put("bindings", bindings);
        }
    }

    private static void readBindings(CompoundTag tag, List<StateTreeEditorPropertyBinding> into) {
        for (Tag b : tag.getList("bindings", Tag.TAG_COMPOUND)) {
            CompoundTag binding = (CompoundTag) b;
            PropertyBindingPath source = readPath(binding.getCompound("source"));
            PropertyBindingPath target = readPath(binding.getCompound("target"));
            if (source != null && target != null) {
                StateTreeEditorNode<?> function = binding.contains("function", Tag.TAG_COMPOUND)
                        ? readNode(binding.getCompound("function"))
                        : null;
                into.add(new StateTreeEditorPropertyBinding(source, target, binding.getBoolean("output"), function));
            }
        }
    }

    // =====================================================================================================================
    // copied pieces — what the editor's clipboard holds
    // =====================================================================================================================

    /** What a copy of states carries: the states as written, with everything under them, and the bindings into them. */
    public record StatesFragment(List<StateTreeEditorState> states, List<StateTreeEditorPropertyBinding> bindings) {}

    /**
     * States, each with its subtree, and the bindings that go with them — Unreal's state clipboard (the states' text and a
     * hidden {@code UStateTreeClipboardBindings}, {@code StateTreeViewModel.cpp:76-124}). Read back with
     * {@link #readStates}: the same ids, for the editor to give new ones.
     */
    public static CompoundTag writeStates(
            List<StateTreeEditorState> states, List<StateTreeEditorPropertyBinding> bindings) {
        CompoundTag tag = new CompoundTag();
        tag.putString("kind", "states");
        ListTag list = new ListTag();
        for (StateTreeEditorState state : states) {
            list.add(writeState(state));
        }
        tag.put("states", list);
        putBindings(tag, bindings);
        return tag;
    }

    /**
     * What a copy of nodes or transitions carries — Unreal's {@code FClipboardEditorData}
     * ({@code StateTreeEditorDataClipboardHelpers.h:28-90}): the nodes, the transitions with their conditions, and the
     * bindings into them.
     */
    public record EditorDataFragment(
            List<StateTreeEditorNode<?>> nodes,
            List<StateTreeEditorTransition> transitions,
            List<StateTreeEditorPropertyBinding> bindings) {}

    /** Nodes and transitions and the bindings into them — what Unreal's node and transition menus copy. */
    public static CompoundTag writeEditorData(
            List<StateTreeEditorNode<?>> nodes,
            List<StateTreeEditorTransition> transitions,
            List<StateTreeEditorPropertyBinding> bindings) {
        CompoundTag tag = new CompoundTag();
        tag.putString("kind", "editor_data");
        ListTag nodeList = new ListTag();
        for (StateTreeEditorNode<?> node : nodes) {
            nodeList.add(writeNode(node));
        }
        tag.put("nodes", nodeList);
        ListTag transitionList = new ListTag();
        for (StateTreeEditorTransition transition : transitions) {
            transitionList.add(writeTransition(transition));
        }
        tag.put("transitions", transitionList);
        putBindings(tag, bindings);
        return tag;
    }

    /** {@link #writeEditorData} back, the same ids; null when {@code tag} is not such a copy. */
    @Nullable
    public static EditorDataFragment readEditorData(CompoundTag tag) {
        if (!"editor_data".equals(tag.getString("kind"))) {
            return null;
        }
        List<StateTreeEditorNode<?>> nodes = new ArrayList<>();
        readNodes(tag, "nodes", nodes);
        List<StateTreeEditorTransition> transitions = new ArrayList<>();
        for (Tag transition : tag.getList("transitions", Tag.TAG_COMPOUND)) {
            transitions.add(readTransition((CompoundTag) transition));
        }
        List<StateTreeEditorPropertyBinding> bindings = new ArrayList<>();
        readBindings(tag, bindings);
        return new EditorDataFragment(nodes, transitions, bindings);
    }

    /** {@link #writeStates} back; null when {@code tag} is not a copy of states. */
    @Nullable
    public static StatesFragment readStates(CompoundTag tag) {
        if (!"states".equals(tag.getString("kind"))) {
            return null;
        }
        List<StateTreeEditorState> states = new ArrayList<>();
        for (Tag state : tag.getList("states", Tag.TAG_COMPOUND)) {
            states.add(readState((CompoundTag) state));
        }
        List<StateTreeEditorPropertyBinding> bindings = new ArrayList<>();
        readBindings(tag, bindings);
        return new StatesFragment(states, bindings);
    }

    /** The clipboard's text as a copy of states; null for any other text — another kind of copy, or text that does not read. */
    @Nullable
    public static StatesFragment readStatesText(@Nullable String text) {
        CompoundTag tag = parseClipboard(text);
        try {
            return tag == null ? null : readStates(tag);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The clipboard's text as a copy of nodes and transitions; null for any other text. */
    @Nullable
    public static EditorDataFragment readEditorDataText(@Nullable String text) {
        CompoundTag tag = parseClipboard(text);
        try {
            return tag == null ? null : readEditorData(tag);
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Nullable
    private static CompoundTag parseClipboard(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return TagParser.parseTag(text);
        } catch (CommandSyntaxException e) {
            return null;
        }
    }

    private static CompoundTag writeSchema(@Nullable StateTreeSchema schema) {
        CompoundTag tag = new CompoundTag();
        if (schema instanceof StateTreeUnknownSchema unknown) {
            tag.putString("type", unknown.typeId());
            if (unknown.saved() instanceof CompoundTag saved && !saved.isEmpty()) {
                tag.put("data", saved.copy());
            }
            return tag;
        }
        if (schema == null) {
            return tag;
        }
        StateTreeSchemas.Type type = StateTreeSchemas.byClass(schema.getClass());
        if (type == null) {
            throw new IllegalStateException("the schema " + schema.getClass().getName()
                    + " is not registered (StateTreeSchemas.register) — it cannot be saved");
        }
        tag.putString("type", type.id());
        CompoundTag saved = PersistedParser.serializeNBT(schema, ESRegistries.lookup());
        if (!saved.isEmpty()) {
            tag.put("data", saved);
        }
        return tag;
    }

    private static void putNodes(CompoundTag into, String key, List<StateTreeEditorNode<?>> nodes) {
        ListTag list = new ListTag();
        for (StateTreeEditorNode<?> node : nodes) {
            if (node != null) {
                list.add(writeNode(node));
            }
        }
        if (!list.isEmpty()) {
            into.put(key, list);
        }
    }

    private static CompoundTag writeNode(StateTreeEditorNode<?> editorNode) {
        StateTreeNodeBase node = editorNode.getNode();
        if (node instanceof StateTreeUnknownNode unknown) {
            // what the file said, unchanged but for the id and the name the editor may have given it
            CompoundTag tag = unknown.saved() instanceof CompoundTag saved ? saved.copy() : new CompoundTag();
            tag.putUUID("id", editorNode.id);
            tag.putString("type", unknown.typeId());
            if (unknown.name == null || unknown.name.isEmpty()) {
                tag.remove("name");
            } else {
                tag.putString("name", unknown.name);
            }
            return tag;
        }
        StateTreeNodeTypes.Type type = StateTreeNodeTypes.byClass(node.getClass());
        if (type == null) {
            throw new IllegalStateException("the node class " + node.getClass().getName()
                    + " is not registered (StateTreeNodeTypes.register) — it cannot be saved");
        }
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", editorNode.id);
        tag.putString("type", type.id());
        if (!node.name.isEmpty()) {
            tag.putString("name", node.name);
        }
        CompoundTag own = PersistedParser.serializeNBT(node, ESRegistries.lookup());
        if (!own.isEmpty()) {
            tag.put("node", own);
        }
        Object instance = editorNode.instanceData();
        if (instance instanceof StateTreePropertyBag bag) {
            // what differs from the defaults it follows, as Unreal saves a Blueprint node's object: the rest is read as
            // they are then
            List<StateTreePropertyBag.Entry> changed = bag.changed();
            if (!changed.isEmpty()) {
                tag.put("data", writeBagEntries(changed));
            }
        } else if (instance != null) {
            CompoundTag data = PersistedParser.serializeNBT(instance, ESRegistries.lookup());
            if (!data.isEmpty()) {
                tag.put("data", data);
            }
        }
        if (editorNode.expressionIndent != 0) {
            tag.putInt("indent", editorNode.expressionIndent);
        }
        if (editorNode.expressionOperand != ExpressionOperand.AND) {
            tag.putString("operand", editorNode.expressionOperand.name());
        }
        // the flags as they differ from the class's own (Debug Text is not considered for completion by default; a node
        // written as a graph is as its graph says)
        StateTreeNodeBase defaults = type.create();
        if (node instanceof StateTreeTaskBase task && defaults instanceof StateTreeTaskBase base) {
            if (task.taskEnabled != base.taskEnabled) {
                tag.putBoolean("enabled", task.taskEnabled);
            }
            if (task.consideredForCompletion != task.defaultConsideredForCompletion()) {
                tag.putBoolean("completion", task.consideredForCompletion);
            }
        }
        if (node instanceof StateTreeConditionBase condition
                && condition.evaluationMode != ConditionEvaluationMode.EVALUATED) {
            tag.putString("evaluation", condition.evaluationMode.name());
        }
        return tag;
    }

    private static CompoundTag writeState(StateTreeEditorState state) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", state.id);
        tag.putString("name", state.name);
        tag.putUUID("parametersId", state.parametersId);
        if (!state.description.isEmpty()) {
            tag.putString("description", state.description);
        }
        if (state.tag.isValid()) {
            tag.putString("tag", state.tag.name());
        }
        if (state.type != StateType.STATE) {
            tag.putString("type", state.type.name());
        }
        if (state.selectionBehavior != SelectionBehavior.TRY_SELECT_CHILDREN_IN_ORDER) {
            tag.putString("selection", state.selectionBehavior.name());
        }
        if (state.tasksCompletion != TasksCompletion.ANY) {
            tag.putString("completion", state.tasksCompletion.name());
        }
        if (state.linkedSubtree.linkType != TransitionType.NONE) {
            tag.put("subtree", writeLink(state.linkedSubtree));
        }
        if (state.linkedAsset != null) {
            tag.putString("asset", state.linkedAsset);
        }
        // both kept, as Unreal's: the rate stays set while its switch is off
        if (state.hasCustomTickRate) {
            tag.putBoolean("hasTickRate", true);
        }
        if (state.customTickRate != 0f) {
            tag.putFloat("tickRate", state.customTickRate);
        }
        if (state.copyParameterBindingsOnTick) {
            tag.putBoolean("copyParametersOnTick", true);
        }
        if (state.parameters.size() > 0) {
            tag.put("parameters", writeBagEntries(state.parameters));
        }
        if (!state.parameterOverrides.isEmpty()) {
            ListTag overrides = new ListTag();
            for (UUID id : state.parameterOverrides) {
                overrides.add(StringTag.valueOf(id.toString()));
            }
            tag.put("overrides", overrides);
        }
        if (!state.checkPrerequisitesWhenActivatingChildDirectly) {
            tag.putBoolean("prerequisites", false);
        }
        if (state.hasRequiredEventToEnter) {
            tag.putBoolean("hasRequiredEvent", true);
        }
        CompoundTag event = writeEvent(state.requiredEventToEnter);
        if (!event.isEmpty()) {
            tag.put("requiredEvent", event);
        }
        if (state.weight != 1.0f) {
            tag.putFloat("weight", state.weight);
        }
        if (!state.enabled) {
            tag.putBoolean("enabled", false);
        }
        if (!state.colorRef.equals(StateTreeEditorColor.DEFAULT_ID)) {
            tag.putUUID("color", state.colorRef);
        }
        if (!state.expanded) {
            tag.putBoolean("expanded", false);
        }
        putNodes(tag, "enterConditions", state.enterConditions);
        putNodes(tag, "tasks", state.tasks);
        putNodes(tag, "considerations", state.considerations);
        if (state.singleTask != null) {
            tag.put("singleTask", writeNode(state.singleTask));
        }
        ListTag transitions = new ListTag();
        for (StateTreeEditorTransition transition : state.transitions) {
            if (transition != null) {
                transitions.add(writeTransition(transition));
            }
        }
        if (!transitions.isEmpty()) {
            tag.put("transitions", transitions);
        }
        ListTag children = new ListTag();
        for (StateTreeEditorState child : state.children) {
            if (child != null) {
                children.add(writeState(child));
            }
        }
        if (!children.isEmpty()) {
            tag.put("children", children);
        }
        return tag;
    }

    private static CompoundTag writeTransition(StateTreeEditorTransition transition) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", transition.id);
        if (transition.trigger != TransitionTrigger.ON_STATE_COMPLETED) {
            tag.putInt("trigger", transition.trigger);
        }
        CompoundTag event = writeEvent(transition.requiredEvent);
        if (!event.isEmpty()) {
            tag.put("event", event);
        }
        CompoundTag to = writeLink(transition.state);
        if (!to.isEmpty()) {
            tag.put("to", to);
        }
        if (transition.priority != TransitionPriority.NORMAL) {
            tag.putString("priority", transition.priority.name());
        }
        if (transition.delayTransition) {
            tag.putBoolean("delay", true);
        }
        if (transition.delayDuration != 0f) {
            tag.putFloat("duration", transition.delayDuration);
        }
        if (transition.delayRandomVariance != 0f) {
            tag.putFloat("variance", transition.delayRandomVariance);
        }
        putNodes(tag, "conditions", transition.conditions);
        if (transition.reactivateTargetState != ReactivateRule.DEFAULT) {
            tag.putString("reactivate", transition.reactivateTargetState.name());
        }
        if (!transition.transitionEnabled) {
            tag.putBoolean("enabled", false);
        }
        return tag;
    }

    private static CompoundTag writeLink(StateTreeStateLink link) {
        CompoundTag tag = new CompoundTag();
        if (link.linkType != TransitionType.NONE) {
            tag.putString("type", link.linkType.name());
        }
        if (link.id != null) {
            tag.putUUID("id", link.id);
        }
        if (!link.name.isEmpty()) {
            tag.putString("name", link.name);
        }
        return tag;
    }

    private static CompoundTag writeEvent(StateTreeEditorEventDesc event) {
        CompoundTag tag = new CompoundTag();
        if (event.tag.isValid()) {
            tag.putString("tag", event.tag.name());
        }
        if (event.payloadStruct != null) {
            tag.putString("payload", event.payloadStruct.getName());
        }
        if (!event.consumeEventOnSelect) {
            tag.putBoolean("consume", false);
        }
        return tag;
    }

    private static CompoundTag writePath(PropertyBindingPath path) {
        CompoundTag tag = new CompoundTag();
        if (path.structId() != null) {
            tag.putUUID("struct", path.structId());
        }
        if (!path.isEmpty()) {
            tag.putString("path", path.toString());
            // the ids of the bag properties it goes through, so a rename made elsewhere is followed (doc 52 §4.1)
            ListTag ids = new ListTag();
            boolean any = false;
            for (PropertyBindingPath.Segment segment : path.segments()) {
                ids.add(StringTag.valueOf(
                        segment.id() == null ? "" : segment.id().toString()));
                any |= segment.id() != null;
            }
            if (any) {
                tag.put("ids", ids);
            }
        }
        return tag;
    }

    private static CompoundTag writeBag(UUID id, StateTreePropertyBag bag) {
        CompoundTag tag = bag.size() > 0 ? writeBagEntries(bag) : new CompoundTag();
        tag.putUUID("id", id);
        return tag;
    }

    /**
     * A component's parameter overrides, each under its parameter's id — not in a list: a nested prefab's override of one
     * is a patch under that key, where a list is patched by position and an override switched off and on again moves.
     */
    public static CompoundTag writeOverrides(StateTreePropertyBag bag) {
        CompoundTag tag = new CompoundTag();
        for (StateTreePropertyBag.Entry entry : bag.entries()) {
            tag.put(entry.id().toString(), writeEntry(entry));
        }
        return tag;
    }

    /** {@link #writeOverrides} back, into {@code into}. */
    public static void readOverrides(CompoundTag tag, StateTreePropertyBag into) {
        for (String key : tag.getAllKeys()) {
            if (tag.get(key) instanceof CompoundTag entry) {
                readEntry(entry, into);
            }
        }
    }

    private static CompoundTag writeBagEntries(StateTreePropertyBag bag) {
        return writeBagEntries(bag.entries());
    }

    private static CompoundTag writeBagEntries(List<StateTreePropertyBag.Entry> written) {
        ListTag entries = new ListTag();
        for (StateTreePropertyBag.Entry entry : written) {
            entries.add(writeEntry(entry));
        }
        CompoundTag tag = new CompoundTag();
        tag.put("entries", entries);
        return tag;
    }

    private static CompoundTag writeEntry(StateTreePropertyBag.Entry entry) {
        if (entry.unread() instanceof CompoundTag unread) {
            // a class this build does not have: written back as the file had it, under its id and name now
            CompoundTag e = unread.copy();
            e.putUUID("id", entry.id());
            e.putString("name", entry.name());
            return e;
        }
        CompoundTag e = new CompoundTag();
        e.putUUID("id", entry.id());
        e.putString("name", entry.name());
        StateTreePropertyType type = entry.type();
        Class<?> valueClass = type.isContainer() ? type.elementType() : type.type();
        e.putString("type", valueClass == null ? Object.class.getName() : valueClass.getName());
        if (type.container() != StateTreePropertyType.Container.NONE) {
            e.putString("container", type.container().name());
        }
        Tag value = writeValue(type, entry.value());
        if (value != null) {
            e.put("value", value);
        }
        return e;
    }

    @Nullable
    private static Tag writeValue(StateTreePropertyType type, @Nullable Object value) {
        if (value == null) {
            return null;
        }
        if (!type.isContainer()) {
            return encode(type.type(), value);
        }
        ListTag list = new ListTag();
        Class<?> element = type.elementType() == null ? Object.class : type.elementType();
        if (value instanceof List<?> elements) {
            for (Object item : elements) {
                list.add(elementTag(element, item));
            }
        } else if (value.getClass().isArray()) {
            for (int i = 0; i < Array.getLength(value); i++) {
                list.add(elementTag(element, Array.get(value, i)));
            }
        }
        return list;
    }

    /** One list element: its value in a compound, or an empty one for nothing (a list keeps its length). */
    private static CompoundTag elementTag(Class<?> element, @Nullable Object item) {
        CompoundTag tag = new CompoundTag();
        Tag value = item == null ? null : encode(element, item);
        if (value != null) {
            tag.put("v", value);
        }
        return tag;
    }

    /**
     * A value by its class's serializer, or null when nothing serializes it: an object living on its own (see the class
     * comment), or anything else, said once.
     */
    @Nullable
    private static Tag encode(Class<?> type, Object value) {
        // a state link — a graph node's Request Transition target — as a transition's is saved
        if (value instanceof StateTreeStateLink link) {
            return writeLink(link);
        }
        Class<?> boxed = StateTreeStructs.box(type);
        if (AccessorRegistries.findByTypeOrNull(boxed) == null) {
            if (!StateTreeStructs.isObjectReference(boxed)) {
                WarnOnce.warn(
                        "state-tree-unsaveable-" + boxed.getName(),
                        "a state tree parameter of class {} cannot be saved: nothing serializes it",
                        boxed.getName());
            }
            return null;
        }
        Object saved = new SyncValueHolder<>("value", boxed, value).ref.readPersisted(ops());
        return saved instanceof Tag tag ? tag : null;
    }

    private static DynamicOps<Tag> ops() {
        return ESRegistries.lookup().createSerializationContext(NbtOps.INSTANCE);
    }

    // =====================================================================================================================
    // read
    // =====================================================================================================================

    public static StateTreeEditorData read(CompoundTag tag) {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = readSchema(tag.getCompound("schema"));
        CompoundTag parameters = tag.getCompound("parameters");
        if (parameters.hasUUID("id")) {
            data.rootParametersId = parameters.getUUID("id");
        }
        readBagEntries(parameters, data.rootParameters);
        readNodes(tag, "evaluators", data.evaluators);
        readNodes(tag, "globalTasks", data.globalTasks);
        data.globalTasksCompletion = readEnum(tag, "globalTasksCompletion", TasksCompletion.class, TasksCompletion.ANY);
        for (Tag state : tag.getList("states", Tag.TAG_COMPOUND)) {
            data.subTrees.add(readState((CompoundTag) state));
        }
        readBindings(tag, data.bindings);
        if (tag.contains("colors", Tag.TAG_LIST)) {
            data.colors.clear();
            for (Tag c : tag.getList("colors", Tag.TAG_COMPOUND)) {
                CompoundTag color = (CompoundTag) c;
                if (color.hasUUID("id")) {
                    data.colors.add(new StateTreeEditorColor(
                            color.getUUID("id"), color.getString("name"), color.getInt("rgb")));
                }
            }
        }
        data.reparentStates();
        return data;
    }

    /**
     * The kind of tree a payload holds — its schema's type id — read without reading the tree: what Unreal's asset registry
     * tag {@code Schema} is for, by which its Linked Asset row offers only the trees of the asset's own kind
     * ({@code StateTreeStateDetails.cpp:268-271}); empty for a tree with no schema.
     */
    public static String schemaTypeOf(CompoundTag payload) {
        return payload.getCompound("schema").getString("type");
    }

    /** What {@link #schemaTypeOf(CompoundTag)} reads off a tree of {@code schema}: empty for none. */
    public static String schemaTypeOf(@Nullable StateTreeSchema schema) {
        if (schema instanceof StateTreeUnknownSchema unknown) {
            return unknown.typeId();
        }
        StateTreeSchemas.Type type = schema == null ? null : StateTreeSchemas.byClass(schema.getClass());
        return type == null ? "" : type.id();
    }

    @Nullable
    private static StateTreeSchema readSchema(CompoundTag tag) {
        if (!tag.contains("type", Tag.TAG_STRING)) {
            return null;
        }
        String id = tag.getString("type");
        StateTreeSchemas.Type type = StateTreeSchemas.byId(id);
        if (type == null) {
            return new StateTreeUnknownSchema(id, tag.getCompound("data").copy());
        }
        StateTreeSchema schema = type.create();
        readFields(tag.getCompound("data"), schema, "schema " + id);
        return schema;
    }

    private static void readNodes(CompoundTag from, String key, List<StateTreeEditorNode<?>> into) {
        for (Tag node : from.getList(key, Tag.TAG_COMPOUND)) {
            into.add(readNode((CompoundTag) node));
        }
    }

    private static StateTreeEditorNode<?> readNode(CompoundTag tag) {
        UUID id = tag.hasUUID("id") ? tag.getUUID("id") : UUID.randomUUID();
        String typeId = tag.getString("type");
        StateTreeNodeTypes.Type type = StateTreeNodeTypes.byId(typeId);
        if (type == null) {
            StateTreeUnknownNode unknown = new StateTreeUnknownNode(typeId, tag.copy());
            unknown.name = tag.getString("name");
            return new StateTreeEditorNode<>(id, unknown);
        }
        StateTreeNodeBase node = type.create();
        node.name = tag.getString("name");
        readFields(tag.getCompound("node"), node, "node " + typeId);
        if (node instanceof StateTreeTaskBase task) {
            if (tag.contains("enabled", Tag.TAG_BYTE)) {
                task.taskEnabled = tag.getBoolean("enabled");
            }
            task.readConsideredForCompletion(
                    tag.contains("completion", Tag.TAG_BYTE) ? tag.getBoolean("completion") : null);
        }
        if (node instanceof StateTreeConditionBase condition) {
            condition.evaluationMode =
                    readEnum(tag, "evaluation", ConditionEvaluationMode.class, ConditionEvaluationMode.EVALUATED);
        }
        StateTreeEditorNode<?> editorNode = new StateTreeEditorNode<>(id, node);
        Object instance = editorNode.instanceData();
        if (instance instanceof StateTreePropertyBag) {
            // the values as saved, then its node's layout as it is now, whose defaults those left out take — kept as
            // saved
            // when that cannot be told
            StateTreePropertyBag saved = new StateTreePropertyBag();
            readBagEntries(tag.getCompound("data"), saved);
            StateTreePropertyBag layout = node.getInstanceDataBag();
            if (layout != null) {
                saved.reconcile(layout);
            }
            editorNode.setInstanceData(saved);
        } else if (instance != null) {
            readFields(tag.getCompound("data"), instance, "node data " + typeId);
        }
        editorNode.expressionIndent = tag.getInt("indent");
        editorNode.expressionOperand = readEnum(tag, "operand", ExpressionOperand.class, ExpressionOperand.AND);
        return editorNode;
    }

    private static StateTreeEditorState readState(CompoundTag tag) {
        StateTreeEditorState state = new StateTreeEditorState(tag.getString("name"));
        if (tag.hasUUID("id")) {
            state.id = tag.getUUID("id");
        }
        if (tag.hasUUID("parametersId")) {
            state.parametersId = tag.getUUID("parametersId");
        }
        state.description = tag.getString("description");
        state.tag = readTag(tag, "tag");
        state.type = readEnum(tag, "type", StateType.class, StateType.STATE);
        state.selectionBehavior =
                readEnum(tag, "selection", SelectionBehavior.class, SelectionBehavior.TRY_SELECT_CHILDREN_IN_ORDER);
        state.tasksCompletion = readEnum(tag, "completion", TasksCompletion.class, TasksCompletion.ANY);
        state.linkedSubtree = readLink(tag.getCompound("subtree"));
        if (tag.contains("asset", Tag.TAG_STRING)) {
            state.linkedAsset = tag.getString("asset");
        }
        state.hasCustomTickRate = tag.getBoolean("hasTickRate");
        state.customTickRate = tag.getFloat("tickRate");
        state.copyParameterBindingsOnTick = tag.getBoolean("copyParametersOnTick");
        readBagEntries(tag.getCompound("parameters"), state.parameters);
        for (Tag id : tag.getList("overrides", Tag.TAG_STRING)) {
            UUID override = parseUuid(id.getAsString());
            if (override != null && !state.parameterOverrides.contains(override)) {
                state.parameterOverrides.add(override);
            }
        }
        state.checkPrerequisitesWhenActivatingChildDirectly =
                !tag.contains("prerequisites", Tag.TAG_BYTE) || tag.getBoolean("prerequisites");
        state.hasRequiredEventToEnter = tag.getBoolean("hasRequiredEvent");
        readEvent(tag.getCompound("requiredEvent"), state.requiredEventToEnter);
        state.weight = tag.contains("weight", Tag.TAG_FLOAT) ? tag.getFloat("weight") : 1.0f;
        state.enabled = !tag.contains("enabled", Tag.TAG_BYTE) || tag.getBoolean("enabled");
        if (tag.hasUUID("color")) {
            state.colorRef = tag.getUUID("color");
        }
        state.expanded = !tag.contains("expanded", Tag.TAG_BYTE) || tag.getBoolean("expanded");
        readNodes(tag, "enterConditions", state.enterConditions);
        readNodes(tag, "tasks", state.tasks);
        readNodes(tag, "considerations", state.considerations);
        if (tag.contains("singleTask", Tag.TAG_COMPOUND)) {
            state.singleTask = readNode(tag.getCompound("singleTask"));
        }
        for (Tag transition : tag.getList("transitions", Tag.TAG_COMPOUND)) {
            state.transitions.add(readTransition((CompoundTag) transition));
        }
        for (Tag child : tag.getList("children", Tag.TAG_COMPOUND)) {
            state.children.add(readState((CompoundTag) child));
        }
        return state;
    }

    private static StateTreeEditorTransition readTransition(CompoundTag tag) {
        StateTreeEditorTransition transition = new StateTreeEditorTransition();
        if (tag.hasUUID("id")) {
            transition.id = tag.getUUID("id");
        }
        transition.trigger =
                tag.contains("trigger", Tag.TAG_INT) ? tag.getInt("trigger") : TransitionTrigger.ON_STATE_COMPLETED;
        readEvent(tag.getCompound("event"), transition.requiredEvent);
        transition.state = readLink(tag.getCompound("to"));
        transition.priority = readEnum(tag, "priority", TransitionPriority.class, TransitionPriority.NORMAL);
        transition.delayTransition = tag.getBoolean("delay");
        transition.delayDuration = tag.getFloat("duration");
        transition.delayRandomVariance = tag.getFloat("variance");
        readNodes(tag, "conditions", transition.conditions);
        transition.reactivateTargetState = readEnum(tag, "reactivate", ReactivateRule.class, ReactivateRule.DEFAULT);
        transition.transitionEnabled = !tag.contains("enabled", Tag.TAG_BYTE) || tag.getBoolean("enabled");
        return transition;
    }

    private static StateTreeStateLink readLink(CompoundTag tag) {
        StateTreeStateLink link =
                new StateTreeStateLink(readEnum(tag, "type", TransitionType.class, TransitionType.NONE));
        if (tag.hasUUID("id")) {
            link.id = tag.getUUID("id");
        }
        link.name = tag.getString("name");
        return link;
    }

    private static void readEvent(CompoundTag tag, StateTreeEditorEventDesc into) {
        into.tag = readTag(tag, "tag");
        into.payloadStruct = tag.contains("payload", Tag.TAG_STRING) ? classNamed(tag.getString("payload")) : null;
        into.consumeEventOnSelect = !tag.contains("consume", Tag.TAG_BYTE) || tag.getBoolean("consume");
    }

    @Nullable
    private static PropertyBindingPath readPath(CompoundTag tag) {
        UUID struct = tag.hasUUID("struct") ? tag.getUUID("struct") : null;
        PropertyBindingPath path = PropertyBindingPath.parse(struct, tag.getString("path"));
        ListTag ids = tag.getList("ids", Tag.TAG_STRING);
        if (path == null || ids.size() != path.segments().size()) {
            return path;
        }
        List<PropertyBindingPath.Segment> segments = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            PropertyBindingPath.Segment segment = path.segments().get(i);
            segments.add(segment.withNameAndId(segment.name(), parseUuid(ids.getString(i))));
        }
        return path.withSegments(segments);
    }

    @Nullable
    private static UUID parseUuid(String text) {
        try {
            return text.isEmpty() ? null : UUID.fromString(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static void readBagEntries(CompoundTag tag, StateTreePropertyBag into) {
        for (Tag e : tag.getList("entries", Tag.TAG_COMPOUND)) {
            readEntry((CompoundTag) e, into);
        }
    }

    private static void readEntry(CompoundTag entry, StateTreePropertyBag into) {
        String name = entry.getString("name");
        UUID id = entry.hasUUID("id") ? entry.getUUID("id") : UUID.randomUUID();
        Class<?> valueClass = classNamed(entry.getString("type"));
        if (valueClass == null) {
            WarnOnce.warn(
                    "state-tree-unknown-class-" + entry.getString("type"),
                    "the state tree parameter '{}' is of a class this build does not have: {}",
                    name,
                    entry.getString("type"));
            // kept as the file has it — its class and value — and written back so: a save in a build without the mod
            // that
            // has the class does not lose it
            into.addUnread(id, name, entry.copy());
            return;
        }
        StateTreePropertyType.Container container = readEnum(
                entry, "container", StateTreePropertyType.Container.class, StateTreePropertyType.Container.NONE);
        StateTreePropertyType type =
                switch (container) {
                    case NONE -> StateTreePropertyType.of(valueClass);
                    case ARRAY -> StateTreePropertyType.of(valueClass.arrayType());
                    case LIST, FIXED_LIST -> new StateTreePropertyType(List.class, valueClass, container);
                };
        into.add(id, name, type);
        if (entry.contains("value")) {
            Object value = readValue(type, entry.get("value"));
            if (value != null) {
                into.set(name, value);
            }
        }
    }

    @Nullable
    private static Object readValue(StateTreePropertyType type, Tag tag) {
        if (!type.isContainer()) {
            return decode(type.type(), tag);
        }
        if (!(tag instanceof ListTag list)) {
            return null;
        }
        Class<?> element = type.elementType() == null ? Object.class : type.elementType();
        List<Object> values = new ArrayList<>(list.size());
        for (Tag item : list) {
            Tag value = item instanceof CompoundTag holder ? holder.get("v") : null;
            values.add(value == null ? StateTreeStructs.defaultValue(element) : decode(element, value));
        }
        if (type.container() == StateTreePropertyType.Container.ARRAY) {
            Object array = Array.newInstance(element, values.size());
            for (int i = 0; i < values.size(); i++) {
                Object value = values.get(i);
                if (value != null || !element.isPrimitive()) {
                    Array.set(array, i, value);
                }
            }
            return array;
        }
        return values;
    }

    /** {@link #encode} back; nothing for a value that does not read (a class this build does not have, say). */
    @Nullable
    private static Object decode(Class<?> type, Tag tag) {
        if (type == StateTreeStateLink.class) {
            return tag instanceof CompoundTag link ? readLink(link) : null;
        }
        Class<?> boxed = StateTreeStructs.box(type);
        if (AccessorRegistries.findByTypeOrNull(boxed) == null) {
            return null;
        }
        SyncValueHolder<Object> holder = new SyncValueHolder<>("value", boxed, null);
        try {
            holder.ref.writePersisted(ops(), tag);
        } catch (RuntimeException e) {
            WarnOnce.warn(
                    "state-tree-unreadable-" + boxed.getName(),
                    e,
                    "a state tree parameter of class {} could not be read; it is left at its default",
                    boxed.getName());
            return null;
        }
        return holder.getValue();
    }

    /**
     * An object's saved fields read into it. Reading stops at a field that does not read — it and the later ones left at
     * their defaults, said once per kind — so one field (a class from a mod no longer here) costs its object, not the tree.
     */
    private static void readFields(CompoundTag tag, Object into, String what) {
        try {
            PersistedParser.deserializeNBT(tag, into, ESRegistries.lookup());
        } catch (RuntimeException e) {
            WarnOnce.warn(
                    "state-tree-unreadable-" + what,
                    e,
                    "a state tree's {} could not be read in full; what could not is left at its default",
                    what);
        }
    }

    private static GameplayTag readTag(CompoundTag tag, String key) {
        if (!tag.contains(key, Tag.TAG_STRING)) {
            return GameplayTag.NONE;
        }
        GameplayTag value = GameplayTag.tryOf(tag.getString(key));
        return value == null ? GameplayTag.NONE : value;
    }

    private static <E extends Enum<E>> E readEnum(CompoundTag tag, String key, Class<E> type, E fallback) {
        if (!tag.contains(key, Tag.TAG_STRING)) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, tag.getString(key));
        } catch (IllegalArgumentException unknown) {
            return fallback;
        }
    }

    /** Primitive names as {@link Class#getName} writes them. */
    private static final Map<String, Class<?>> PRIMITIVES = Map.of(
            "boolean",
            boolean.class,
            "byte",
            byte.class,
            "short",
            short.class,
            "char",
            char.class,
            "int",
            int.class,
            "long",
            long.class,
            "float",
            float.class,
            "double",
            double.class);

    /** The class a file names, or null — loaded, not initialised. */
    @Nullable
    static Class<?> classNamed(String name) {
        Class<?> primitive = PRIMITIVES.get(name);
        if (primitive != null) {
            return primitive;
        }
        try {
            return Class.forName(name, false, StateTreeCodec.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }
}
