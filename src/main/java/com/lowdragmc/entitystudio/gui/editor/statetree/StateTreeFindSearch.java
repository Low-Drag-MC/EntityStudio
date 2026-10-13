package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorColor;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorDescriptions;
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
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * <b>Find's search</b> — Unreal's {@code SFindInAsset} ({@code ue-editor-tabs.md} §3): the properties whose value, or whose
 * name, holds the query — all of it, case not minded — among the ones Details and Asset Details show (a state's, its
 * transitions' as its own, a node's settings and its data's values, the parameters, the schema's, the global tasks'
 * completion, the theme colours' names): Asset ▸ its states, nested ▸ their nodes ▸ {@code Name = Value}. A value that says
 * nothing is not looked at. (Unreal looks at every property a struct reflects, ids and folding included — doc 52 §3.9.)
 */
final class StateTreeFindSearch {

    private StateTreeFindSearch() {
    }

    enum Kind {
        ASSET,
        STATE,
        NODE,
        VALUE
    }

    /** One line of the results: its kind, what it says, the state and node it is under, its lines. */
    static final class Row implements ITreeNode<Integer, Row> {
        final Kind kind;
        final String text;
        @Nullable
        final UUID stateId;
        @Nullable
        final UUID nodeId;
        /** The node's icon and its colour, for a node's line. */
        final String icon;
        final int iconColor;
        @Nullable
        private final Row parent;
        private final int key;
        private final List<Row> children = new ArrayList<>();

        private Row(@Nullable Row parent, int key, Kind kind, String text, @Nullable UUID stateId, @Nullable UUID nodeId,
                    String icon, int iconColor) {
            this.parent = parent;
            this.key = key;
            this.kind = kind;
            this.text = text;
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
        return new Row(null, 0, Kind.ASSET, "", null, null, "", 0);
    }

    /** The results: a hidden root, the asset's line its one child (none when nothing was found). */
    static Row search(StateTreeEditorData data, String assetName, String query) {
        Search search = new Search(data, query.toLowerCase(Locale.ROOT));
        Row root = search.row(null, Kind.ASSET, "", null, null);
        Row asset = search.row(root, Kind.ASSET, assetName, null, null);
        if (data.schema != null) {
            search.fields(asset, data.schema, null, null, false);
        }
        search.bag(asset, data.rootParameters, null, null);
        for (StateTreeEditorNode<?> node : data.evaluators) {
            search.node(asset, node, null);
        }
        for (StateTreeEditorNode<?> node : data.globalTasks) {
            search.node(asset, node, null);
        }
        search.value(asset, "es.state_tree.editor.details.tasks_completion", search.text(data.globalTasksCompletion), null,
                null);
        // a theme colour's name (Unreal's DisplayName); its colour is not words
        for (StateTreeEditorColor color : data.colors) {
            search.value(asset, "es.state_tree.find.display_name", color.name, null, null);
        }
        for (StateTreeEditorState state : data.subTrees) {
            if (state != null) {
                search.state(asset, state);
            }
        }
        search.keep(root, asset);
        return root;
    }

    private static final class Search {
        private final StateTreeEditorData data;
        private final String query;
        private int keys;

        Search(StateTreeEditorData data, String query) {
            this.data = data;
            this.query = query;
        }

        Row row(@Nullable Row parent, Kind kind, String text, @Nullable UUID stateId, @Nullable UUID nodeId) {
            return new Row(parent, keys++, kind, text, stateId, nodeId, "", 0);
        }

        /** {@code child} kept under {@code parent} when anything was found in it. */
        void keep(Row parent, Row child) {
            if (!child.children.isEmpty()) {
                parent.children.add(child);
            }
        }

        void state(Row parent, StateTreeEditorState state) {
            Row row = row(parent, Kind.STATE, StateTreeTexts.stateName(state).getString(), state.id, null);
            value(row, "es.state_tree.editor.details.name", state.name, state.id, null);
            value(row, "es.state_tree.editor.details.tag", state.tag.isValid() ? state.tag.name() : "", state.id, null);
            value(row, "es.state_tree.editor.details.color", colorName(state), state.id, null);
            value(row, "es.state_tree.editor.details.description", state.description, state.id, null);
            value(row, "es.state_tree.editor.details.type", text(state.type), state.id, null);
            value(row, "es.state_tree.editor.details.selection_behavior", text(state.selectionBehavior), state.id, null);
            if (state.type == StateType.LINKED) {
                value(row, "es.state_tree.editor.details.linked_subtree", text(state.linkedSubtree), state.id, null);
            }
            value(row, "es.state_tree.editor.details.has_custom_tick_rate", text(state.hasCustomTickRate), state.id, null);
            value(row, "es.state_tree.editor.details.custom_tick_rate", text(state.customTickRate), state.id, null);
            value(row, "es.state_tree.editor.details.tasks_completion", text(state.tasksCompletion), state.id, null);
            value(row, "es.state_tree.editor.details.weight", text(state.weight), state.id, null);
            value(row, "es.state_tree.editor.details.required_event", text(state.hasRequiredEventToEnter), state.id, null);
            if (state.hasRequiredEventToEnter) {
                value(row, "es.state_tree.editor.details.event_tag", text(state.requiredEventToEnter.tag), state.id, null);
                value(row, "es.state_tree.editor.details.consume_event",
                        text(state.requiredEventToEnter.consumeEventOnSelect), state.id, null);
            }
            value(row, "es.state_tree.editor.details.check_prerequisites",
                    text(state.checkPrerequisitesWhenActivatingChildDirectly), state.id, null);
            value(row, "es.state_tree.editor.details.copy_parameter_bindings_on_tick",
                    text(state.copyParameterBindingsOnTick), state.id, null);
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
                value(row, "es.state_tree.editor.details.trigger", Component.translatable(
                        StateTreeTexts.triggerKey(transition.trigger)).getString(), state.id, null);
                if (transition.trigger == TransitionTrigger.ON_EVENT) {
                    value(row, "es.state_tree.editor.details.event_tag", text(transition.requiredEvent.tag), state.id, null);
                }
                value(row, "es.state_tree.editor.details.transition_to", text(transition.state), state.id, null);
                value(row, "es.state_tree.editor.details.priority", text(transition.priority), state.id, null);
                value(row, "es.state_tree.editor.details.delay_transition", text(transition.delayTransition), state.id, null);
                if (transition.delayTransition) {
                    value(row, "es.state_tree.editor.details.delay_duration", text(transition.delayDuration), state.id, null);
                    value(row, "es.state_tree.editor.details.delay_variance", text(transition.delayRandomVariance),
                            state.id, null);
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
            String name = StateTreeTexts.text(StateTreeEditorDescriptions.nodeName(node)).getString();
            Row row = new Row(parent, keys++, Kind.NODE, name, stateId, node.id,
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
        void parameters(Row parent, @Nullable StateTreeNodeBase owner, StateTreePropertyBag bag, @Nullable UUID stateId,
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
            if (value.toLowerCase(Locale.ROOT).contains(query) || label.toLowerCase(Locale.ROOT).contains(query)) {
                parent.children.add(new Row(parent, keys++, Kind.VALUE, label + " = " + value, stateId, nodeId, "", 0));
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
