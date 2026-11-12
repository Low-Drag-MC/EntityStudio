package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorColor;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorDescriptions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStruct;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Find's search</b> — Unreal's {@code SFindInAsset} ({@code ue-editor-tabs.md} §3): the properties whose value, or whose
 * name, holds the query — all of it, case not minded — among the ones Details and Asset Details show (a state's, its
 * transitions' as its own, a node's settings and its data's values, the parameters, the schema's, the global tasks'
 * completion, the theme colours' names): Asset ▸ its states, nested ▸ their nodes ▸ {@code Name = Value}. A value that says
 * nothing is not looked at. (Unreal looks at every property a struct reflects, ids and folding included — doc 52 §3.9.)
 *
 * <p>Then the trees its Linked Asset states run, and theirs, each a line of its own ({@code SStateTreeFind.cpp:399-412}) —
 * each once, where Unreal's lists a tree linked twice twice (doc 52 §3.9) — as they are saved.
 */
final class StateTreeFindSearch {

    private StateTreeFindSearch() {}

    enum Kind {
        ASSET,
        STATE,
        NODE,
        VALUE
    }

    /**
     * One line of the results: its kind, what it says, the tree it was found in — null for the one searched, else the
     * reference of a tree it links — the state and node it is under, its lines.
     */
    static final class Row implements ITreeNode<Integer, Row> {
        final Kind kind;
        final String text;

        @Nullable
        final String treeRef;

        @Nullable
        final UUID stateId;

        @Nullable
        final UUID nodeId;
        /** A node's icon and its colour, a state's selection glyph. */
        final String icon;

        final int iconColor;

        @Nullable
        private final Row parent;

        private final int key;
        private final List<Row> children = new ArrayList<>();

        private Row(
                @Nullable Row parent,
                int key,
                Kind kind,
                String text,
                @Nullable String treeRef,
                @Nullable UUID stateId,
                @Nullable UUID nodeId,
                String icon,
                int iconColor) {
            this.parent = parent;
            this.key = key;
            this.kind = kind;
            this.text = text;
            this.treeRef = treeRef;
            this.stateId = stateId;
            this.nodeId = nodeId;
            this.icon = icon;
            this.iconColor = iconColor;
        }

        @Override
        public int getDimension() {
            return parent == null ? 0 : parent.getDimension() + 1;
        }

        @Override
        public Integer getKey() {
            return key;
        }

        @Override
        public Row getContent() {
            return this;
        }

        @Nullable
        @Override
        public Row getParent() {
            return parent;
        }

        @Override
        public List<Row> getChildren() {
            return children;
        }

        /** Every line under it, it first. */
        List<Row> all() {
            List<Row> out = new ArrayList<>();
            out.add(this);
            for (Row child : children) {
                out.addAll(child.all());
            }
            return out;
        }
    }

    /** No results: the hidden root alone. */
    static Row empty() {
        return new Row(null, 0, Kind.ASSET, "", null, null, null, "", 0);
    }

    /**
     * The results: a hidden root; the line of the tree searched — called {@code assetName}, {@code assetRef} its asset — then
     * one for each tree its Linked Asset states run and theirs, found by {@code linked}: a tree's line only when something was
     * found in it.
     */
    static Row search(
            StateTreeEditorData data,
            String assetName,
            @Nullable String assetRef,
            String query,
            Function<String, StateTreeEditorData> linked) {
        Search search = new Search(query.toLowerCase(Locale.ROOT));
        Row root = search.row(null, Kind.ASSET, "", null, null);
        search.searchTree(root, data, assetName, null);
        Set<String> seen = new HashSet<>();
        if (assetRef != null) {
            seen.add(assetRef);
        }
        List<String> queue = unseenLinkedTrees(data, seen);
        for (int i = 0; i < queue.size(); i++) {
            StateTreeEditorData tree = linked.apply(queue.get(i));
            if (tree != null) {
                search.searchTree(root, tree, AssetLookup.displayName(queue.get(i)), queue.get(i));
                queue.addAll(unseenLinkedTrees(tree, seen));
            }
        }
        return root;
    }

    /** The trees {@code data}'s Linked Asset states run that are not {@code seen} yet — seen now. */
    private static List<String> unseenLinkedTrees(StateTreeEditorData data, Set<String> seen) {
        List<String> refs = new ArrayList<>();
        data.forEachState(state -> {
            if (state.type == StateType.LINKED_ASSET && state.linkedAsset != null && seen.add(state.linkedAsset)) {
                refs.add(state.linkedAsset);
            }
        });
        return refs;
    }

    private static final class Search {
        private final String query;
        private int keys;
        /** The tree being looked through, and its asset — null for the tree searched. */
        private StateTreeEditorData data;

        @Nullable
        private String treeRef;

        Search(String query) {
            this.query = query;
        }

        /** A tree's line under {@code root}, kept when anything was found in it. */
        void searchTree(Row root, StateTreeEditorData data, String name, @Nullable String ref) {
            this.data = data;
            this.treeRef = ref;
            Row asset = row(root, Kind.ASSET, name, null, null);
            if (data.schema != null) {
                fields(asset, data.schema, null, null, false);
            }
            bag(asset, data.rootParameters, null, null);
            for (StateTreeEditorNode<?> node : data.evaluators) {
                node(asset, node, null);
            }
            for (StateTreeEditorNode<?> node : data.globalTasks) {
                node(asset, node, null);
            }
            value(asset, "es.state_tree.editor.details.tasks_completion", text(data.globalTasksCompletion), null, null);
            // a theme colour's name (Unreal's DisplayName); its colour is not words
            for (StateTreeEditorColor color : data.colors) {
                value(asset, "es.state_tree.find.display_name", color.name, null, null);
            }
            for (StateTreeEditorState state : data.subTrees) {
                if (state != null) {
                    state(asset, state);
                }
            }
            keep(root, asset);
        }

        Row row(@Nullable Row parent, Kind kind, String text, @Nullable UUID stateId, @Nullable UUID nodeId) {
            return new Row(parent, keys++, kind, text, treeRef, stateId, nodeId, "", 0);
        }

        /** {@code child} kept under {@code parent} when anything was found in it. */
        void keep(Row parent, Row child) {
            if (!child.children.isEmpty()) {
                parent.children.add(child);
            }
        }

        void state(Row parent, StateTreeEditorState state) {
            Row row = new Row(
                    parent,
                    keys++,
                    Kind.STATE,
                    StateTreeTexts.stateName(state).getString(),
                    treeRef,
                    state.id,
                    null,
                    StateTreeStateRow.selectionGlyphText(state),
                    0);
            value(row, "es.state_tree.editor.details.name", state.name, state.id, null);
            value(row, "es.state_tree.editor.details.tag", state.tag.isValid() ? state.tag.name() : "", state.id, null);
            value(row, "es.state_tree.editor.details.color", colorName(state), state.id, null);
            value(row, "es.state_tree.editor.details.description", state.description, state.id, null);
            value(row, "es.state_tree.editor.details.type", text(state.type), state.id, null);
            value(
                    row,
                    "es.state_tree.editor.details.selection_behavior",
                    text(state.selectionBehavior),
                    state.id,
                    null);
            if (state.type == StateType.LINKED) {
                value(row, "es.state_tree.editor.details.linked_subtree", text(state.linkedSubtree), state.id, null);
            } else if (state.type == StateType.LINKED_ASSET) {
                value(
                        row,
                        "es.state_tree.editor.details.linked_asset",
                        StateTreeTexts.linkedName(state),
                        state.id,
                        null);
            }
            value(
                    row,
                    "es.state_tree.editor.details.has_custom_tick_rate",
                    text(state.hasCustomTickRate),
                    state.id,
                    null);
            value(row, "es.state_tree.editor.details.custom_tick_rate", text(state.customTickRate), state.id, null);
            value(row, "es.state_tree.editor.details.tasks_completion", text(state.tasksCompletion), state.id, null);
            value(row, "es.state_tree.editor.details.weight", text(state.weight), state.id, null);
            value(
                    row,
                    "es.state_tree.editor.details.required_event",
                    text(state.hasRequiredEventToEnter),
                    state.id,
                    null);
            if (state.hasRequiredEventToEnter) {
                value(
                        row,
                        "es.state_tree.editor.details.event_tag",
                        text(state.requiredEventToEnter.tag),
                        state.id,
                        null);
                value(
                        row,
                        "es.state_tree.editor.details.consume_event",
                        text(state.requiredEventToEnter.consumeEventOnSelect),
                        state.id,
                        null);
            }
            value(
                    row,
                    "es.state_tree.editor.details.check_prerequisites",
                    text(state.checkPrerequisitesWhenActivatingChildDirectly),
                    state.id,
                    null);
            value(
                    row,
                    "es.state_tree.editor.details.copy_parameter_bindings_on_tick",
                    text(state.copyParameterBindingsOnTick),
                    state.id,
                    null);
            bag(row, state.parameters, state.id, null);
            for (StateTreeEditorNode<?> node : state.enterConditions) {
                node(row, node, state.id);
            }
            for (StateTreeEditorNode<?> node : state.considerations) {
                node(row, node, state.id);
            }
            for (StateTreeEditorNode<?> node : state.tasks) {
                node(row, node, state.id);
            }
            if (state.singleTask != null) {
                node(row, state.singleTask, state.id);
            }
            // a transition is no line of its own (Unreal's: a struct, not a state or a node)
            for (StateTreeEditorTransition transition : state.transitions) {
                value(
                        row,
                        "es.state_tree.editor.details.trigger",
                        Component.translatable(StateTreeTexts.triggerKey(transition.trigger))
                                .getString(),
                        state.id,
                        null);
                if (transition.trigger == TransitionTrigger.ON_EVENT) {
                    value(
                            row,
                            "es.state_tree.editor.details.event_tag",
                            text(transition.requiredEvent.tag),
                            state.id,
                            null);
                }
                value(row, "es.state_tree.editor.details.transition_to", text(transition.state), state.id, null);
                value(row, "es.state_tree.editor.details.priority", text(transition.priority), state.id, null);
                value(
                        row,
                        "es.state_tree.editor.details.delay_transition",
                        text(transition.delayTransition),
                        state.id,
                        null);
                if (transition.delayTransition) {
                    value(
                            row,
                            "es.state_tree.editor.details.delay_duration",
                            text(transition.delayDuration),
                            state.id,
                            null);
                    value(
                            row,
                            "es.state_tree.editor.details.delay_variance",
                            text(transition.delayRandomVariance),
                            state.id,
                            null);
                }
                for (StateTreeEditorNode<?> node : transition.conditions) {
                    node(row, node, state.id);
                }
            }
            for (StateTreeEditorState child : state.children) {
                if (child != null) {
                    state(row, child);
                }
            }
            keep(parent, row);
        }

        void node(Row parent, @Nullable StateTreeEditorNode<?> node, @Nullable UUID stateId) {
            if (node == null) {
                return;
            }
            String name = StateTreeTexts.text(StateTreeEditorDescriptions.nodeName(node))
                    .getString();
            Row row = new Row(
                    parent,
                    keys++,
                    Kind.NODE,
                    name,
                    treeRef,
                    stateId,
                    node.id,
                    node.getNode() == null ? "" : StateTreeNodeIcons.glyph(node.getNode()),
                    node.getNode() == null ? 0xFFFFFFFF : node.getNode().getIconColor());
            if (node.getNode() != null) {
                // Unreal's node Name property: the name given to it (Rename), none when it has none
                value(row, "es.state_tree.editor.details.name", node.getNode().name, stateId, node.id);
                fields(row, node.getNode(), stateId, node.id, false);
            }
            if (node.instanceData() instanceof StateTreePropertyBag bag) {
                parameters(row, node.getNode(), bag, stateId, node.id);
            } else if (node.instanceData() != null) {
                fields(row, node.instanceData(), stateId, node.id, true);
            }
            keep(parent, row);
        }

        /**
         * A bag node's properties as Details shows them — those a value is shown for: its Parameters the node shows
         * ({@link StateTreeNodeBase#showsParameter}); its Contexts, Inputs and Outputs show their type.
         */
        void parameters(
                Row parent,
                @Nullable StateTreeNodeBase owner,
                StateTreePropertyBag bag,
                @Nullable UUID stateId,
                UUID nodeId) {
            for (StateTreePropertyBag.Entry entry : bag.entries()) {
                if (entry.usage() == StateTreeProperty.Usage.PARAMETER
                        && (owner == null || owner.showsParameter(entry.name()))) {
                    leaves(parent, entry.name(), entry.value(), stateId, nodeId);
                }
            }
        }

        /**
         * A holder's fields as Details shows them: those it edits ({@code @Configurable}) — of a node's data, the ones a value
         * is shown for (no IN / OUT / CONTEXT: those rows show their type).
         */
        void fields(Row parent, Object holder, @Nullable UUID stateId, @Nullable UUID nodeId, boolean data) {
            for (Field field : StateTreeStructs.fields(holder.getClass())) {
                if (!field.isAnnotationPresent(Configurable.class)) {
                    continue;
                }
                StateTreeProperty usage = field.getAnnotation(StateTreeProperty.class);
                if (data && usage != null && usage.value() != StateTreeProperty.Usage.PARAMETER) {
                    continue;
                }
                Object value;
                try {
                    value = field.get(holder);
                } catch (IllegalAccessException e) {
                    continue;
                }
                leaves(parent, label(field), value, stateId, nodeId);
            }
        }

        /** A value's lines: a list's each element under its own name, a struct's members, else the value itself. */
        void leaves(Row parent, String label, @Nullable Object value, @Nullable UUID stateId, @Nullable UUID nodeId) {
            if (value instanceof List<?> list) {
                for (Object element : list) {
                    leaves(parent, label, element, stateId, nodeId);
                }
                return;
            }
            if (value != null && value.getClass().isAnnotationPresent(StateTreeStruct.class)) {
                for (Field member : StateTreeStructs.fields(value.getClass())) {
                    try {
                        leaves(parent, label(member), member.get(value), stateId, nodeId);
                    } catch (IllegalAccessException ignored) {
                        // not shown, not found
                    }
                }
                return;
            }
            match(parent, label, text(value), stateId, nodeId);
        }

        void bag(Row parent, StateTreePropertyBag bag, @Nullable UUID stateId, @Nullable UUID nodeId) {
            for (StateTreePropertyBag.Entry entry : bag.entries()) {
                leaves(parent, entry.name(), entry.value(), stateId, nodeId);
            }
        }

        void value(Row parent, String labelKey, String value, @Nullable UUID stateId, @Nullable UUID nodeId) {
            match(parent, Component.translatable(labelKey).getString(), value, stateId, nodeId);
        }

        /** Unreal's {@code Value.Contains(query) || DisplayName.Contains(query)}; a value that says nothing is passed over. */
        void match(Row parent, String label, String value, @Nullable UUID stateId, @Nullable UUID nodeId) {
            if (value.isEmpty()) {
                return;
            }
            if (value.toLowerCase(Locale.ROOT).contains(query)
                    || label.toLowerCase(Locale.ROOT).contains(query)) {
                parent.children.add(
                        new Row(parent, keys++, Kind.VALUE, label + " = " + value, treeRef, stateId, nodeId, "", 0));
            }
        }

        private String colorName(StateTreeEditorState state) {
            for (StateTreeEditorColor color : data.colors) {
                if (color.id.equals(state.colorRef)) {
                    return color.name;
                }
            }
            return "";
        }

        /** A value as Details shows it — words for an enum, a tag's name, a link's target; nothing for what it cannot show. */
        private String text(@Nullable Object value) {
            if (value == null) {
                return "";
            }
            if (value instanceof Boolean on) {
                return on ? "True" : "False";
            }
            if (value instanceof Enum<?> e) {
                String key = StateTreeTexts.enumKey(e);
                return I18n.exists(key) ? I18n.get(key) : e.name();
            }
            if (value instanceof GameplayTag tag) {
                return tag.isValid() ? tag.name() : "";
            }
            if (value instanceof Class<?> type) {
                return type.getSimpleName();
            }
            if (value instanceof StateTreeStateLink link) {
                return StateTreeTexts.target(data, link).getString();
            }
            if (value instanceof Number || value instanceof String || value instanceof CharSequence) {
                return value.toString();
            }
            if (value instanceof UUID) {
                return "";
            }
            return value.getClass().getPackageName().startsWith("java.") ? value.toString() : "";
        }

        private static String label(Field field) {
            Configurable configurable = field.getAnnotation(Configurable.class);
            if (configurable != null && !configurable.name().isEmpty()) {
                return I18n.get(configurable.name());
            }
            boolean bool = field.getType() == boolean.class || field.getType() == Boolean.class;
            return StateTreeEditorBindings.toDisplayString(field.getName(), bool);
        }
    }
}
