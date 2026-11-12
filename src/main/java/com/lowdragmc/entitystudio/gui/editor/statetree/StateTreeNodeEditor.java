package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeConditionBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorDescriptions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorPropertyBinding;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTickMarks;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchema;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchemas;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ConditionEvaluationMode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ExpressionOperand;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeGraphNodeResource;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphNodes;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeParameterRows;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>Nodes in Details</b> — Unreal's {@code FStateTreeEditorNodeDetails} and {@code StateTreeEditorNodeUtils}
 * ({@code ue-editor.md} §2.6, §4.2–§4.3): a node list's "+" (the node picker) and empty buttons on its category's header, and
 * each node as a group — its header the node's place in an expression (indent, operand, brackets), its completion switch,
 * icon and title, what it is switched to, and its menu; its rows its own settings and its data's, the ones a binding must
 * fill (IN), fills (OUT) or that the context fills (CONTEXT) marked and given their type rather than a value.
 */
final class StateTreeNodeEditor {

    /**
     * Where a node list lives — found again in the document's data for every edit and every frame, as an undo makes every
     * object anew.
     */
    record ListRef(Where where, @Nullable UUID stateId, @Nullable UUID transitionId) {

        enum Where {
            ENTER_CONDITIONS,
            CONSIDERATIONS,
            TASKS,
            TRANSITION_CONDITIONS,
            EVALUATORS,
            GLOBAL_TASKS
        }

        static ListRef of(Where where, UUID stateId) {
            return new ListRef(where, stateId, null);
        }

        static ListRef transitionConditions(UUID stateId, UUID transitionId) {
            return new ListRef(Where.TRANSITION_CONDITIONS, stateId, transitionId);
        }

        static ListRef global(Where where) {
            return new ListRef(where, null, null);
        }

        /** The list a chip's node is in — none for a single task, which is in no list. */
        @Nullable
        static ListRef forItem(StateTreeEditorOps.ItemHandle item) {
            StateTreeEditorState state = item.state();
            if (item.nodes() == state.enterConditions) {
                return of(Where.ENTER_CONDITIONS, state.id);
            }
            if (item.nodes() == state.tasks) {
                return of(Where.TASKS, state.id);
            }
            if (item.nodes() == state.considerations) {
                return of(Where.CONSIDERATIONS, state.id);
            }
            return null;
        }

        @Nullable
        List<StateTreeEditorNode<?>> resolve(StateTreeEditorData data) {
            if (where == Where.EVALUATORS) {
                return data.evaluators;
            }
            if (where == Where.GLOBAL_TASKS) {
                return data.globalTasks;
            }
            StateTreeEditorState state = stateId == null ? null : data.findState(stateId);
            if (state == null) {
                return null;
            }
            return switch (where) {
                case ENTER_CONDITIONS -> state.enterConditions;
                case CONSIDERATIONS -> state.considerations;
                case TASKS -> state.tasks;
                default -> {
                    for (StateTreeEditorTransition transition : state.transitions) {
                        if (transition.id.equals(transitionId)) {
                            yield transition.conditions;
                        }
                    }
                    yield null;
                }
            };
        }

        StateTreeNodeTypes.Kind kind() {
            return switch (where) {
                case ENTER_CONDITIONS, TRANSITION_CONDITIONS -> StateTreeNodeTypes.Kind.CONDITION;
                case CONSIDERATIONS -> StateTreeNodeTypes.Kind.CONSIDERATION;
                case TASKS, GLOBAL_TASKS -> StateTreeNodeTypes.Kind.TASK;
                case EVALUATORS -> StateTreeNodeTypes.Kind.EVALUATOR;
            };
        }

        /** Whether its nodes join in an expression — conditions and considerations ({@code ue-editor.md} §4.2 1–3). */
        boolean expression() {
            StateTreeNodeTypes.Kind kind = kind();
            return kind == StateTreeNodeTypes.Kind.CONDITION || kind == StateTreeNodeTypes.Kind.CONSIDERATION;
        }

        /** The "+" tooltip — Unreal's "Add new Enter Condition" and the like. */
        String addTipsKey() {
            return switch (where) {
                case ENTER_CONDITIONS -> "es.state_tree.editor.details.add_enter_conditions";
                case CONSIDERATIONS -> "es.state_tree.editor.details.add_considerations";
                case TASKS -> "es.state_tree.editor.details.add_tasks";
                case TRANSITION_CONDITIONS -> "es.state_tree.editor.details.add_transition_conditions";
                case EVALUATORS -> "es.state_tree.editor.details.add_evaluators";
                case GLOBAL_TASKS -> "es.state_tree.editor.details.add_global_tasks";
            };
        }

        String idPart() {
            return where.name().toLowerCase(java.util.Locale.ROOT) + (transitionId == null ? "" : "_" + transitionId);
        }
    }

    private final StateTreeEditorView host;
    private final UIElement owner;
    private final Runnable requestRebuild;
    private final StateTreeBindingRows bindings;

    StateTreeNodeEditor(StateTreeEditorView host, UIElement owner, Runnable requestRebuild) {
        this.host = host;
        this.owner = owner;
        this.requestRebuild = requestRebuild;
        this.bindings = new StateTreeBindingRows(host, owner, requestRebuild);
        this.bindings.setFunctionRows((into, function) -> addFields(into, function.instanceData(), function.id, true));
    }

    /**
     * A property function's input rows for another editor's rows (a state's parameters): its data's rows as a node's are,
     * each with its binding column from {@code bindings}, its Outputs not shown.
     */
    static StateTreeBindingRows.FunctionRows functionRows(
            StateTreeEditorView host, UIElement owner, Runnable rebuild, StateTreeBindingRows bindings) {
        StateTreeNodeEditor rows = new StateTreeNodeEditor(host, owner, rebuild, bindings);
        return (into, function) -> rows.addFields(into, function.instanceData(), function.id, true);
    }

    private StateTreeNodeEditor(
            StateTreeEditorView host, UIElement owner, Runnable requestRebuild, StateTreeBindingRows bindings) {
        this.host = host;
        this.owner = owner;
        this.requestRebuild = requestRebuild;
        this.bindings = bindings;
    }

    private StateTreeEditorData data() {
        return host.document().data();
    }

    @Nullable
    private StateTreeSchema schema() {
        return data().schema;
    }

    /** The node with {@code id} in the list, and where it is. */
    private record Found(List<StateTreeEditorNode<?>> list, int index, StateTreeEditorNode<?> node) {}

    @Nullable
    private Found find(ListRef ref, UUID id) {
        List<StateTreeEditorNode<?>> list = ref.resolve(data());
        if (list == null) {
            return null;
        }
        for (int i = 0; i < list.size(); i++) {
            StateTreeEditorNode<?> node = list.get(i);
            if (node != null && node.id.equals(id)) {
                return new Found(list, i, node);
            }
        }
        return null;
    }

    /** One step of the history over a node list, then the panel made again. */
    private void edit(String undoKey, Runnable mutation) {
        host.edit(undoKey, mutation);
        requestRebuild.run();
    }

    // =====================================================================================================================
    // a list's header buttons
    // =====================================================================================================================

    /** "+" (the node picker) and empty on a category's header — Unreal's ({@code StateTreeEditorNodeUtils.cpp:816-928}). */
    void addListButtons(ConfiguratorGroup group, ListRef ref, boolean withEmpty) {
        if (!host.document().writable) {
            return;
        }
        Button add = StateTreeDetailsPanel.headerButton("+", ref.addTipsKey(), e -> pick(e, ref, null));
        add.setId("es_st_add_node_" + ref.idPart());
        StateTreeDetailsPanel.addCategoryButton(group, add);
        if (withEmpty) {
            Button empty = StateTreeDetailsPanel.headerButton(
                    "✕",
                    "es.state_tree.editor.details.delete_all_nodes",
                    e -> edit("es.state_tree.editor.undo.delete_all_nodes", () -> {
                        List<StateTreeEditorNode<?>> list = ref.resolve(data());
                        if (list != null) {
                            list.clear();
                        }
                    }));
            empty.setId("es_st_empty_" + ref.idPart());
            StateTreeDetailsPanel.addCategoryButton(group, empty);
        }
    }

    /**
     * The node picker ({@code ue-editor.md} §7): with no {@code replaced}, the type picked is added at the end — Unreal's "Add
     * Node"; else it takes that node's place — "Select Node".
     */
    private void pick(UIEvent event, ListRef ref, @Nullable UUID replaced) {
        if (!host.document().writable) {
            return;
        }
        Found found = replaced == null ? null : find(ref, replaced);
        List<StateTreeNodeTypes.Entry> entries = StateTreeEditorOps.pickable(schema(), ref.kind());
        StateTreeNodeTypes.Entry current = null;
        for (StateTreeNodeTypes.Entry entry : entries) {
            if (current == null && found != null && entry.isOf(found.node.getNode())) {
                current = entry;
            }
        }
        StateTreeNodePicker.show(owner, event.x, event.y, entries, current, entry -> {
            if (replaced == null) {
                edit("es.state_tree.editor.undo.add_node", () -> {
                    List<StateTreeEditorNode<?>> list = ref.resolve(data());
                    if (list != null) {
                        StateTreeEditorOps.addNode(list, entry);
                    }
                });
            } else {
                edit("es.state_tree.editor.undo.select_node", () -> {
                    Found at = find(ref, replaced);
                    if (at != null) {
                        StateTreeEditorOps.replaceNode(at.list, at.index, entry);
                    }
                });
            }
        });
    }

    // =====================================================================================================================
    // the nodes
    // =====================================================================================================================

    void addNodes(ConfiguratorGroup into, ListRef ref) {
        List<StateTreeEditorNode<?>> list = ref.resolve(data());
        if (list == null) {
            return;
        }
        for (StateTreeEditorNode<?> node : List.copyOf(list)) {
            if (node != null) {
                into.addConfigurators(nodeGroup(ref, node.id));
            }
        }
    }

    /**
     * A task header's tick mark — the tick or the tick-on-event icon in the subdued colour, with Unreal's sentence — following
     * the compile, the task's settings and the option; looked at on the title's tick, as a hidden mark is not ticked.
     */
    private Label tickMark(ListRef ref, UUID id, Label title) {
        Label mark = headerWord("", StateTreeWidgets.HEADER_MUTED);
        mark.setId("es_st_node_tick_" + id);
        StateTreeEditorTickMarks.TaskMark[] shown = {null};
        Runnable show = () -> {
            Found now = find(ref, id);
            StateTreeEditorTickMarks.TaskMark kind =
                    now == null || !StateTreeEditorSettings.showsNode(StateTreeEditorSettings.FLAG)
                            ? StateTreeEditorTickMarks.TaskMark.NONE
                            : StateTreeEditorTickMarks.taskMark(host.document().compiled(), now.node);
            if (kind == shown[0]) {
                return;
            }
            shown[0] = kind;
            mark.setDisplay(kind != StateTreeEditorTickMarks.TaskMark.NONE);
            if (kind != StateTreeEditorTickMarks.TaskMark.NONE) {
                boolean onEvents = kind == StateTreeEditorTickMarks.TaskMark.TICKS_ON_EVENTS;
                mark.setText(Component.literal(onEvents ? StateTreeStateRow.TICK_ON_EVENT : StateTreeStateRow.TICK));
                mark.style(style -> style.tooltips(Component.translatable(
                        onEvents
                                ? "es.state_tree.editor.node.tick.ticks_on_events"
                                : "es.state_tree.editor.node.tick.ticks")));
            }
        };
        show.run();
        title.addEventListener(UIEvents.TICK, e -> show.run());
        return mark;
    }

    /**
     * Gives a row with no label of its own a hidden one, {@code id}: LDLib2's Inspector keeps folds across rebuilds by the
     * path of its groups' labels, so a state's tasks, its transitions or a bag's lists — all unlabelled — would share one.
     */
    static <T extends Configurator> T foldKey(T row, UUID id) {
        row.setLabel(Component.literal(id.toString()));
        row.label.setDisplay(false);
        return row;
    }

    /** One node: its header (Unreal's {@code StateTreeEditorNodeDetails.cpp:363-750}) and its rows. */
    private ConfiguratorGroup nodeGroup(ListRef ref, UUID id) {
        Found found = find(ref, id);
        ConfiguratorGroup group = foldKey(new ConfiguratorGroup("", false), id);
        group.setId("es_st_node_" + id);
        if (found == null) {
            return group;
        }
        StateTreeEditorNode<?> node = found.node;
        StateTreeNodeBase base = node.getNode();
        UIElement line = group.inlineContainer;
        line.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
        });
        boolean writable = host.document().writable;
        int[] parens = ref.expression() ? StateTreeEditorOps.parentheses(found.list, found.index) : new int[2];

        // 1–2: indent ± and the operand — conditions and considerations, the first item only its IF / IS
        if (ref.expression()) {
            if (found.index > 0 && writable) {
                Button outdent = smallButton(
                        "‹", "es.state_tree.editor.node.outdent", e -> setIndent(ref, id, node.expressionIndent - 1));
                outdent.setId("es_st_node_outdent_" + id);
                outdent.setActive(node.expressionIndent > 0);
                Button indent = smallButton(
                        "›", "es.state_tree.editor.node.indent", e -> setIndent(ref, id, node.expressionIndent + 1));
                indent.setId("es_st_node_indent_" + id);
                line.addChildren(outdent, indent);
            }
            line.addChild(operand(ref, found, writable));
        }
        // 3: the brackets that open here
        if (parens[0] > 0) {
            line.addChild(headerWord("(".repeat(parens[0]), StateTreeWidgets.HEADER_TEXT));
        }
        // 4: the completion switch — tasks, when the schema says how tasks complete
        if (base instanceof StateTreeTaskBase task && schema() != null && schema().allowTasksCompletion()) {
            line.addChild(completion(ref, id, task, writable));
        }
        // 5–6: the icon and the title
        String glyph = base == null ? "" : StateTreeNodeIcons.glyph(base);
        if (!glyph.isEmpty()) {
            line.addChild(StateTreeWidgets.rigid(coloured(glyph, base.getIconColor())));
        }
        // the title takes what the header has left and rolls on hover, so the buttons after it stay on the header
        Label title = StateTreeWidgets.fit(new Label());
        title.setId("es_st_node_title_" + id);
        title.addClass(StateTreeWidgets.HEADER_TEXT);
        title.textStyle(style -> style.textAlignVertical(Vertical.CENTER));
        int[] shownVersion = {Integer.MIN_VALUE};
        Runnable showTitle = () -> {
            if (shownVersion[0] == host.document().version()) {
                return;
            }
            shownVersion[0] = host.document().version();
            Found now = find(ref, id);
            if (now != null) {
                title.setText(StateTreeTexts.nodeTitle(data(), now.node, true));
            }
        };
        showTitle.run();
        title.addEventListener(UIEvents.TICK, e -> showTitle.run());
        title.style(style -> style.tooltips(tooltip(base)));
        line.addChild(title);
        // 7: a task's tick mark, while Display Node shows flags (StateTreeEditorNodeDetails.cpp:752-837, 1668-1672)
        if (base instanceof StateTreeTaskBase) {
            line.addChild(tickMark(ref, id, title));
        }
        // 8: the brackets that close here
        if (parens[1] > 0) {
            line.addChild(headerWord(")".repeat(parens[1]), StateTreeWidgets.HEADER_TEXT));
        }
        // 9: what it is switched to, then its menu
        if (base instanceof StateTreeTaskBase task && !task.taskEnabled) {
            StateTreeDetailsPanel.addToHeader(
                    group,
                    headerWord(
                            Component.translatable("es.state_tree.editor.node.disabled")
                                    .getString(),
                            StateTreeWidgets.HEADER_MUTED));
        }
        if (base instanceof StateTreeConditionBase condition
                && condition.evaluationMode != ConditionEvaluationMode.EVALUATED) {
            StateTreeDetailsPanel.addToHeader(
                    group,
                    headerWord(
                            Component.translatable(
                                            condition.evaluationMode == ConditionEvaluationMode.FORCED_TRUE
                                                    ? "es.state_tree.editor.node.true"
                                                    : "es.state_tree.editor.node.false")
                                    .getString(),
                            StateTreeWidgets.HEADER_WARN));
        }
        // a node written as a graph: Unreal's Browse to BP and Edit BP (StateTreeEditorNodeDetails.cpp:623-686,
        // 2055-2120)
        if (base instanceof StateTreeGraphNodes.GraphNode graphNode
                && !graphNode.graph().isEmpty()) {
            Button browse = StateTreeWidgets.headerIconButton(
                    Icons.FOLDER,
                    "es.state_tree.editor.node.browse_graph",
                    StateTreeWidgets.HEADER_BUTTON,
                    e -> browseTo(graphNode.graph()));
            browse.setId("es_st_node_browse_" + id);
            Button open = StateTreeWidgets.headerIconButton(
                    Icons.EDIT_FILE,
                    "es.state_tree.editor.node.edit_graph",
                    StateTreeWidgets.HEADER_BUTTON,
                    e -> openGraph(graphNode.graph()));
            open.setId("es_st_node_edit_" + id);
            StateTreeDetailsPanel.addToHeader(group, browse);
            StateTreeDetailsPanel.addToHeader(group, open);
        }
        Button menu = StateTreeDetailsPanel.headerButton(
                "⋯", "es.state_tree.editor.details.item_actions", e -> openMenu(e, ref, id, title));
        menu.setId("es_st_node_menu_" + id);
        StateTreeDetailsPanel.addToHeader(group, menu);
        // a right click anywhere on the header opens the same menu (StateTreeEditorNodeDetails.cpp:839-864)
        group.lineContainer.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 1) {
                openMenu(e, ref, id, title);
                e.stopPropagation();
            }
        });

        addRows(group, ref, node);
        return group;
    }

    private void setIndent(ListRef ref, UUID id, int indent) {
        edit("es.state_tree.editor.undo.set_property", () -> {
            Found at = find(ref, id);
            if (at != null) {
                StateTreeEditorOps.setIndent(at.node, indent);
            }
        });
    }

    /** Unreal's operand combo ({@code StateTreeEditorNodeDetails.cpp:485-511, 1446-1618}). */
    private UIElement operand(ListRef ref, Found found, boolean writable) {
        boolean conditions = ref.kind() == StateTreeNodeTypes.Kind.CONDITION;
        if (found.index == 0) {
            return headerWord(
                    Component.translatable(
                                    conditions ? "es.state_tree.editor.operand.if" : "es.state_tree.editor.operand.is")
                            .getString(),
                    StateTreeWidgets.HEADER_MUTED);
        }
        ExpressionOperand operand = found.node.expressionOperand;
        Button button = smallButton(
                Component.translatable(StateTreeTexts.enumKey(operand)).getString(),
                "es.state_tree.editor.node.operand",
                e -> {
                    Editor editor = host.getEditor();
                    if (editor == null || !writable) {
                        return;
                    }
                    var menu = TreeBuilder.Menu.start();
                    List<ExpressionOperand> choices = conditions
                            ? List.of(ExpressionOperand.AND, ExpressionOperand.OR)
                            : List.of(ExpressionOperand.AND, ExpressionOperand.OR, ExpressionOperand.MULTIPLY);
                    UUID id = found.node.id;
                    for (ExpressionOperand choice : choices) {
                        menu.leaf(
                                choice == operand ? Icons.RADIOBOX_MARKED : Icons.RADIOBOX_BLANK,
                                StateTreeTexts.enumKey(choice),
                                () -> edit("es.state_tree.editor.undo.set_property", () -> {
                                    Found at = find(ref, id);
                                    if (at != null) {
                                        at.node.expressionOperand = choice;
                                    }
                                }));
                    }
                    editor.openMenu(e.x, e.y, menu);
                });
        button.setId("es_st_node_operand_" + found.node.id);
        // Unreal's colour for each, from the stylesheet: a button's face is light in ore, dark elsewhere
        button.addClass(
                switch (operand) {
                    case OR -> "es-st-operand-or";
                    case MULTIPLY -> "es-st-operand-multiply";
                    default -> "es-st-operand-and";
                });
        // as wide as its word — MULTIPLY is wider than AND — and no narrower than the shortest, so a column lines up
        button.layout(l -> {
            l.minWidth(34);
            l.paddingHorizontal(3);
        });
        return StateTreeWidgets.rigid(button);
    }

    /**
     * Unreal's completion switch ({@code StateTreeEditorNodeDetails.cpp:715-747, 1898-1972}): whether the task counts for its
     * state's completion — only to be changed where the task lets an author change it, and not shown (its room kept) while
     * the task is switched off.
     */
    private UIElement completion(ListRef ref, UUID id, StateTreeTaskBase task, boolean writable) {
        boolean considered = task.isTaskConsideredForCompletion();
        Button button = smallButton(
                considered ? "◉" : "○",
                considered ? "es.state_tree.editor.node.completion.on" : "es.state_tree.editor.node.completion.off",
                e -> edit("es.state_tree.editor.undo.toggle_completion_task", () -> {
                    Found at = find(ref, id);
                    if (at != null
                            && at.node.getNode() instanceof StateTreeTaskBase t
                            && t.canEditTaskConsideredForCompletion()) {
                        t.consideredForCompletion = !t.consideredForCompletion;
                    }
                }));
        button.setId("es_st_node_completion_" + id);
        button.addClass(considered ? "es-st-completion-on" : "es-st-completion-off");
        button.setActive(writable && task.canEditTaskConsideredForCompletion());
        if (!task.taskEnabled) {
            button.style(style -> style.opacity(0f));
            button.setActive(false);
        }
        return button;
    }

    /**
     * The header's tooltip — the node's type and what the type says of itself; a node that names its own type (a graph's) by
     * that and its own words. ⚠️ Unreal's is the node's description, a blank line and the type's name — a Blueprint node's
     * class's — with no words of the type's ({@code StateTreeEditorNodeDetails.cpp:1973-2024}; doc 52 §4.12).
     */
    private Component tooltip(@Nullable StateTreeNodeBase base) {
        if (base == null) {
            return Component.translatable("es.state_tree.editor.node.none");
        }
        String own = base.getTypeName();
        if (own != null && !own.isEmpty()) {
            StateTreeText tips = base.getTypeTooltip();
            return tips == null
                    ? Component.literal(own)
                    : Component.literal(own + "\n")
                            .append(StateTreeTexts.text(tips).withStyle(ChatFormatting.GRAY));
        }
        StateTreeNodeTypes.Type type = StateTreeNodeTypes.byClass(base.getClass());
        if (type == null) {
            return Component.literal(base.getClass().getSimpleName());
        }
        return StateTreeTexts.typeName(type)
                .copy()
                .append("\n")
                .append(Component.translatable(type.tipsKey()).withStyle(ChatFormatting.GRAY));
    }

    // =====================================================================================================================
    // the rows
    // =====================================================================================================================

    /**
     * Unreal's node body ({@code StateTreeEditorNodeDetails.cpp:1118-1202}): the node's own settings, then its data's — a
     * row a binding fills (IN, OUT, CONTEXT) marked and showing its type instead of a value.
     */
    private void addRows(ConfiguratorGroup group, ListRef ref, StateTreeEditorNode<?> node) {
        if (StateTreeEditorSettings.displayIds()) {
            // Display Nodes IDs: the node's id, the first row (StateTreeEditorNodeDetails.cpp:1127-1132)
            group.addConfigurators(StateTreeDetailsPanel.idRow(node.id));
        }
        if (node.getNode() != null) {
            addFields(group, node.getNode(), null);
        }
        Object data = node.instanceData();
        if (data instanceof StateTreePropertyBag bag) {
            addBagRows(group, ref, node, bag);
        } else if (data != null) {
            addFields(group, data, node.id);
        }
        // these rows write their fields themselves: in a tree that cannot be written they only show them
        if (!host.document().writable) {
            group.configuratorContainer.setActive(false);
        }
    }

    /**
     * A holder's rows: the node's own settings ({@code dataId} null), or its data's — each with its binding column
     * ({@link StateTreeBindingRows}), a Parameter's rows under it too (Unreal binds those at any depth).
     */
    private void addFields(ConfiguratorGroup group, Object holder, @Nullable UUID dataId) {
        addFields(group, holder, dataId, false);
    }

    /**
     * {@link #addFields(ConfiguratorGroup, Object, UUID)}; {@code function}: a property function's data, whose Outputs are not
     * shown — Unreal hides them, the binding being what they are for ({@code StateTreeEditorNodeDetails.cpp:145-150}).
     */
    private void addFields(ConfiguratorGroup group, Object holder, @Nullable UUID dataId, boolean function) {
        for (Field field : StateTreeStructs.fields(holder.getClass())) {
            StateTreeProperty property = field.getAnnotation(StateTreeProperty.class);
            StateTreeProperty.Usage usage = property == null ? StateTreeProperty.Usage.PARAMETER : property.value();
            if (function && usage == StateTreeProperty.Usage.OUTPUT) {
                continue;
            }
            PropertyBindingPath path = dataId == null
                    ? null
                    : new PropertyBindingPath(dataId, List.of(new PropertyBindingPath.Segment(field.getName(), -1)));
            if (dataId != null && usage != StateTreeProperty.Usage.PARAMETER) {
                Configurator row = capLabel(pillRow(field, usage));
                group.addConfigurators(row);
                bindings.attach(row, path);
            } else if (field.isAnnotationPresent(Configurable.class)) {
                int before = group.getConfigurators().size();
                ConfiguratorParser.createFieldConfigurator(
                        field, group, field.getDeclaringClass(), new HashMap<>(), holder);
                for (Configurator row : group.getConfigurators()
                        .subList(before, group.getConfigurators().size())) {
                    capLabel(row);
                    if (path != null && row.getSourceField() == field) {
                        bindings.attachAll(row, path);
                    }
                }
            }
        }
    }

    /** {@code row}'s names at most their share of the row ({@link StateTreeWidgets#capLabels}). */
    private static <T extends Configurator> T capLabel(T row) {
        StateTreeWidgets.capLabels(row);
        return row;
    }

    /** Unreal's order of a node's flattened properties ({@code StateTreeEditorNodeDetails.cpp:1188-1191}). */
    private static final List<StateTreeProperty.Usage> USAGE_ORDER = List.of(
            StateTreeProperty.Usage.CONTEXT,
            StateTreeProperty.Usage.INPUT,
            StateTreeProperty.Usage.PARAMETER,
            StateTreeProperty.Usage.OUTPUT);

    /**
     * A bag's rows — the properties of a node written as a graph ({@code ue-blueprint-nodes.md} §7.2): its Contexts, Inputs and
     * Outputs, and the Parameters it shows ({@link StateTreeNodeBase#showsParameter}), in that order and else in the bag's;
     * marked rows as a Java node's fields have, a Parameter its value — each with its binding column, its path carrying the
     * property's id.
     */
    private void addBagRows(
            ConfiguratorGroup group, ListRef ref, StateTreeEditorNode<?> node, StateTreePropertyBag bag) {
        StateTreeNodeBase base = node.getNode();
        List<StateTreePropertyBag.Entry> shown = new ArrayList<>();
        for (StateTreePropertyBag.Entry entry : bag.entries()) {
            if (entry.usage() != StateTreeProperty.Usage.PARAMETER
                    || base == null
                    || base.showsParameter(entry.name())) {
                shown.add(entry);
            }
        }
        shown.sort(Comparator.comparingInt(entry -> USAGE_ORDER.indexOf(entry.usage())));
        for (StateTreePropertyBag.Entry entry : shown) {
            String name = entry.name();
            PropertyBindingPath path = new PropertyBindingPath(
                    node.id, List.of(new PropertyBindingPath.Segment(name, -1).withNameAndId(name, entry.id())));
            Configurator row;
            if (entry.usage() != StateTreeProperty.Usage.PARAMETER) {
                row = new Configurator();
                row.setLabel(Component.literal(name));
                marked(row, entry.type().type(), entry.usage(), base != null && base.findsContext(name));
                group.addConfigurators(capLabel(row));
                bindings.attach(row, path);
            } else {
                row = entry.type().type() == StateTreeStateLink.class
                                && !entry.type().isContainer()
                        ? linkRow(ref, node.id, name)
                        : StateTreeParameterRows.valueRow(
                                name, entry.type(), () -> bag.get(name), value -> bag.set(name, value));
                group.addConfigurators(capLabel(row));
                bindings.attachAll(row, path);
            }
            row.setId("es_st_property_" + node.id + "_" + name.replaceAll("[^A-Za-z0-9_]", "_"));
        }
    }

    /** A State Link property's row — Unreal's state combo: the button reads the state, red when it is gone; picks another. */
    private Configurator linkRow(ListRef ref, UUID id, String property) {
        Configurator row = new Configurator();
        row.setLabel(Component.literal(property));
        // a state's name or a path: as wide as the row lets it, rolling on hover
        Button button = StateTreeWidgets.fit(new Button());
        Supplier<StateTreeStateLink> current = () -> {
            Found found = find(ref, id);
            return found != null
                            && found.node.instanceData() instanceof StateTreePropertyBag bag
                            && bag.get(property) instanceof StateTreeStateLink link
                    ? link
                    : new StateTreeStateLink();
        };
        Component[] shown = new Component[1];
        Runnable show = () -> {
            StateTreeStateLink link = current.get();
            Component text = StateTreeTexts.target(data(), link);
            if (text.equals(shown[0])) {
                return;
            }
            shown[0] = text;
            button.setText(text);
            button.style(style -> style.tooltips(
                    StateTreeTexts.isMissing(data(), link)
                            ? Component.translatable("es.state_tree.editor.details.state_missing")
                            : text));
        };
        show.run();
        button.addEventListener(UIEvents.TICK, e -> show.run());
        button.setOnClick(e -> {
            if (host.document().writable) {
                StateTreeStatePicker.show(
                        owner,
                        e.x,
                        e.y,
                        data(),
                        false,
                        current.get(),
                        link -> edit("es.state_tree.editor.undo.set_property", () -> {
                            Found found = find(ref, id);
                            if (found != null && found.node.instanceData() instanceof StateTreePropertyBag bag) {
                                bag.set(property, link);
                            }
                        }));
            }
        });
        row.addInlineChild(button);
        return row;
    }

    /** Unreal's IN / OUT / CONTEXT row for a field ({@link #marked}). */
    private Configurator pillRow(Field field, StateTreeProperty.Usage usage) {
        Configurable configurable = field.getAnnotation(Configurable.class);
        Configurator row = configurable != null && !configurable.name().isEmpty()
                ? new Configurator(configurable.name())
                : new Configurator();
        if (configurable == null || configurable.name().isEmpty()) {
            row.setLabel(Component.literal(humanize(field.getName())));
        }
        return marked(row, field.getType(), usage, false);
    }

    /**
     * Unreal's IN / OUT / CONTEXT row ({@code StateTreeEditorNodeDetails.cpp:129-322}): the name, the mark, the type; a
     * context row says which context it is joined to — or, {@code onOwner}, that the node finds it on the tree's owner (doc 52
     * §4.1.1, ruling 1).
     */
    private Configurator marked(Configurator row, Class<?> valueType, StateTreeProperty.Usage usage, boolean onOwner) {
        row.inlineContainer.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(3);
        });
        String pill =
                switch (usage) {
                    case INPUT -> "in";
                    case OUTPUT -> "out";
                    default -> "context";
                };
        String tips =
                switch (usage) {
                    case INPUT -> "es.state_tree.editor.pill.in.tips";
                    case OUTPUT -> "es.state_tree.editor.pill.out.tips";
                    default -> "es.state_tree.editor.pill.context_property.tips";
                };
        Label mark = StateTreeWidgets.pill(
                usage, Component.translatable("es.state_tree.editor.pill." + pill), Component.translatable(tips));
        // the type at the end of the cell, as the ABP's variable list: the context it is joined to, or the slack,
        // before it
        Label type = StateTreeWidgets.typeAtEnd(
                Component.literal(typeName(valueType)),
                false,
                usage == StateTreeProperty.Usage.CONTEXT
                        ? StateTreeWidgets.TYPE_SHARE_BESIDE_WORDS
                        : StateTreeWidgets.TYPE_SHARE);
        // the mark beside the name (Unreal's name cell), the type the value — which a binding folds away
        row.lineContainer.addChildAt(mark, row.lineContainer.getChildren().indexOf(row.label) + 1);
        if (usage != StateTreeProperty.Usage.CONTEXT) {
            row.addInlineChild(StateTreeWidgets.spacer());
        } else {
            String context = contextFor(valueType);
            Label joined = StateTreeWidgets.fit(new Label());
            joined.setText(
                    context != null
                            ? Component.literal("↪ " + context)
                            : onOwner
                                    ? Component.translatable("es.state_tree.editor.node.context.on_owner")
                                    : Component.translatable("es.state_tree.editor.node.context.not_found")
                                            .withStyle(ChatFormatting.GOLD));
            joined.textStyle(style -> style.textAlignVertical(Vertical.CENTER));
            if (context != null) {
                joined.style(style ->
                        style.tooltips(Component.translatable("es.state_tree.editor.node.context.connected", context)));
            } else if (onOwner) {
                joined.style(style ->
                        style.tooltips(Component.translatable("es.state_tree.editor.node.context.on_owner.tips")));
            }
            row.addInlineChild(joined);
        }
        row.addInlineChild(type);
        return row;
    }

    /** The schema's context a context property of {@code type} is joined to — the one of its class or under it. */
    @Nullable
    private String contextFor(Class<?> type) {
        if (schema() == null) {
            return null;
        }
        for (StateTreeSchema.ContextDataDesc desc : schema().contextData()) {
            if (type.isAssignableFrom(desc.type())) {
                return desc.name();
            }
        }
        return null;
    }

    /** A property's type as its row says it — a word for the plain ones, the class's own name else. */
    static String typeName(Class<?> type) {
        if (type == int.class || type == Integer.class || type == long.class || type == Long.class) {
            return "Integer";
        }
        if (type == float.class || type == Float.class || type == double.class || type == Double.class) {
            return "Float";
        }
        if (type == boolean.class || type == Boolean.class) {
            return "Boolean";
        }
        if (type == String.class) {
            return "String";
        }
        if (type == Object.class) {
            return "Object";
        }
        return type.getSimpleName();
    }

    /** {@code targetActor} as {@code Target Actor} — Unreal's display name for a property without one. */
    static String humanize(String name) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (i == 0) {
                out.append(Character.toUpperCase(c));
            } else {
                if (Character.isUpperCase(c) && !Character.isUpperCase(name.charAt(i - 1))) {
                    out.append(' ');
                }
                out.append(c);
            }
        }
        return out.toString();
    }

    // =====================================================================================================================
    // the menu
    // =====================================================================================================================

    /** Unreal's node menu ({@code StateTreeEditorNodeDetails.cpp:2165-2257}; {@code ue-editor.md} §4.2). */
    private void openMenu(UIEvent event, ListRef ref, UUID id, Label title) {
        Editor editor = host.getEditor();
        Found found = find(ref, id);
        if (editor == null || found == null) {
            return;
        }
        boolean writable = host.document().writable;
        var menu = TreeBuilder.Menu.start();
        if (writable) {
            menu.leaf(Icons.EDIT_FILE, "es.state_tree.editor.node.menu.replace_with", () -> pick(event, ref, id));
            menu.crossLine();
        }
        addEditLeaves(menu, ref, id);
        if (writable) {
            menu.leaf(Icons.EDIT_FILE, "es.state_tree.editor.menu.rename", () -> rename(ref, id, title));
            StateTreeNodeBase base = found.node.getNode();
            if (base instanceof StateTreeTaskBase task) {
                menu.crossLine();
                boolean enabled = task.taskEnabled;
                menu.leaf(
                        enabled ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK,
                        "es.state_tree.editor.node.menu.task_enabled",
                        () -> edit("es.state_tree.editor.undo.toggle_task_enabled", () -> {
                            Found at = find(ref, id);
                            if (at != null && at.node.getNode() instanceof StateTreeTaskBase t) {
                                t.taskEnabled = !enabled;
                            }
                        }));
            }
            if (base instanceof StateTreeConditionBase condition) {
                menu.crossLine();
                for (ConditionEvaluationMode mode : ConditionEvaluationMode.values()) {
                    menu.leaf(
                            condition.evaluationMode == mode ? Icons.RADIOBOX_MARKED : Icons.RADIOBOX_BLANK,
                            "es.state_tree.editor.node.menu." + mode.name().toLowerCase(java.util.Locale.ROOT),
                            () -> edit("es.state_tree.editor.undo.condition_evaluation_mode", () -> {
                                Found at = find(ref, id);
                                if (at != null && at.node.getNode() instanceof StateTreeConditionBase c) {
                                    c.evaluationMode = mode;
                                }
                            }));
                }
            }
        }
        editor.openMenu(event.x, event.y, menu);
    }

    /**
     * A node's Copy, Copy All, Paste, Duplicate, Delete and Delete All — the same in its Details menu and on its chip in a
     * States row (Unreal's {@code StateTreeEditorNodeDetails.cpp:2165-2257}, {@code SStateTreeContextMenuButton.cpp:162-262}).
     */
    void addEditLeaves(TreeBuilder.Menu menu, ListRef ref, UUID id) {
        menu.leaf(Icons.COPY, "es.state_tree.editor.menu.copy", () -> {
            Found at = find(ref, id);
            if (at != null) {
                copy(List.of(at.node));
            }
        });
        menu.leaf(Icons.COPY, "es.state_tree.editor.menu.copy_all", () -> {
            List<StateTreeEditorNode<?>> list = ref.resolve(data());
            if (list != null) {
                copy(list);
            }
        });
        if (!host.document().writable) {
            return;
        }
        menu.leaf(Icons.PASTE, "es.state_tree.editor.menu.paste", () -> paste(ref, id));
        menu.leaf(
                Icons.COPY,
                "es.state_tree.editor.menu.duplicate",
                () -> edit("es.state_tree.editor.undo.duplicate_node", () -> {
                    Found at = find(ref, id);
                    if (at != null) {
                        StateTreeEditorOps.duplicateNode(data(), at.list, at.index);
                    }
                }));
        menu.leaf(
                Icons.DELETE,
                "es.state_tree.editor.menu.delete",
                () -> edit("es.state_tree.editor.undo.delete_node", () -> {
                    Found at = find(ref, id);
                    if (at != null) {
                        at.list.remove(at.index);
                    }
                }));
        menu.leaf(
                Icons.DELETE,
                "es.state_tree.editor.menu.delete_all",
                () -> edit("es.state_tree.editor.undo.delete_all_nodes", () -> {
                    List<StateTreeEditorNode<?>> list = ref.resolve(data());
                    if (list != null) {
                        list.clear();
                    }
                }));
    }

    /** Copy / Copy All: the nodes and the bindings into them, onto the clipboard (Unreal's {@code FClipboardEditorData}). */
    private void copy(List<StateTreeEditorNode<?>> nodes) {
        List<StateTreeEditorNode<?>> copied = new ArrayList<>();
        for (StateTreeEditorNode<?> node : nodes) {
            if (node != null) {
                copied.add(node);
            }
        }
        if (!copied.isEmpty()) {
            Minecraft.getInstance()
                    .keyboardHandler
                    .setClipboard(StateTreeCodec.writeEditorData(
                                    copied, List.of(), StateTreeEditorOps.bindingsIntoNodes(data(), copied))
                            .toString());
        }
    }

    /**
     * Paste on a node ({@code StateTreeEditorNodeDetails.cpp:907-1068}): this one overwritten by the first copied, the rest
     * after it, each with new ids and the bindings into them. Refused with Unreal's message for a copy it cannot take; a
     * clipboard with no nodes pastes nothing, as Unreal's.
     */
    private void paste(ListRef ref, UUID id) {
        StateTreeCodec.EditorDataFragment copies = StateTreeCodec.readEditorDataText(
                Minecraft.getInstance().keyboardHandler.getClipboard());
        if (copies == null) {
            return;
        }
        StateTreeEditorOps.PasteRefusal refusal =
                StateTreeEditorOps.canPasteNodes(schema(), ref.kind(), copies.nodes(), copies.transitions());
        if (refusal != null) {
            refuse(host, refusal, kindName(ref.kind()));
            return;
        }
        if (copies.nodes().isEmpty()) {
            return;
        }
        edit("es.state_tree.editor.undo.paste_node", () -> {
            Found at = find(ref, id);
            if (at == null) {
                return;
            }
            List<StateTreeEditorPropertyBinding> moved =
                    StateTreeEditorOps.reidentifyNodes(copies.nodes(), List.of(), copies.bindings());
            StateTreeEditorOps.pasteNodes(at.list, at.index, copies.nodes());
            moved.forEach(data()::addPropertyBinding);
        });
    }

    /**
     * Unreal's toast for a paste it refuses ({@code StateTreeEditorDataClipboardHelpers.cpp:293-378}); {@code wanted} names
     * what the target takes.
     */
    static void refuse(StateTreeEditorView host, StateTreeEditorOps.PasteRefusal refusal, Component wanted) {
        Editor editor = host.getEditor();
        if (editor == null) {
            return;
        }
        StateTreeSchema schema = host.document().data().schema;
        Component message =
                switch (refusal.reason()) {
                    case INVALID_DATA -> Component.translatable("es.state_tree.editor.paste.invalid_data");
                    case WRONG_KIND -> Component.translatable("es.state_tree.editor.paste.wrong_kind", wanted);
                    case NOT_ALLOWED_BY_SCHEMA ->
                        Component.translatable(
                                "es.state_tree.editor.paste.not_allowed_by_schema",
                                nodeTypeName(refusal.node()),
                                schemaName(schema));
                };
        showRefusal(editor, message);
    }

    /** A paste refused, saying why — the box both refusals, a node's and a binding's, open. */
    static void showRefusal(Editor editor, Component message) {
        Dialog dialog = new Dialog();
        dialog.setTitle("es.state_tree.editor.paste.refused");
        dialog.addContent(new Label()
                .textStyle(style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true))
                .setText(message)
                .layout(l -> l.widthPercent(100)));
        dialog.addButton(new Button()
                .setOnClick(e -> dialog.close())
                .setText("ldlib.gui.tips.confirm")
                .addClass("__confirm-button__"));
        dialog.show(editor);
    }

    /** The name of what a list of {@code kind} takes. */
    static Component kindName(StateTreeNodeTypes.Kind kind) {
        return Component.translatable(kindKey(kind));
    }

    /** The lang key of {@link #kindName}. */
    static String kindKey(StateTreeNodeTypes.Kind kind) {
        return "es.state_tree.editor.kind."
                + switch (kind) {
                    case TASK -> "task";
                    case CONDITION -> "condition";
                    case EVALUATOR -> "evaluator";
                    case CONSIDERATION -> "consideration";
                    case PROPERTY_FUNCTION -> "property_function";
                };
    }

    private static Component nodeTypeName(@Nullable StateTreeNodeBase node) {
        return node == null ? Component.literal("?") : StateTreeTexts.text(StateTreeEditorDescriptions.typeName(node));
    }

    private static Component schemaName(@Nullable StateTreeSchema schema) {
        StateTreeSchemas.Type type = schema == null ? null : StateTreeSchemas.byClass(schema.getClass());
        return type == null
                ? Component.literal(schema == null ? "?" : schema.getClass().getSimpleName())
                : Component.translatable(type.nameKey());
    }

    /** Rename ({@code StateTreeEditorNodeDetails.cpp:2366-2380, 1839-1896}): the title edited in place. */
    private void rename(ListRef ref, UUID id, Label title) {
        Found found = find(ref, id);
        UIElement parent = title.getParent();
        if (found == null || found.node.getNode() == null || parent == null) {
            return;
        }
        TextField field = new TextField().setText(found.node.getNode().name, false);
        field.setId("es_st_node_rename");
        // the title's room on the header, and LDLib2's field height: at 12 the theme's padding left the text no room
        field.layout(l -> {
            l.flex(1);
            l.minWidth(60);
            l.height(14);
        });
        boolean[] cancelled = new boolean[1];
        field.addEventListener(UIEvents.BLUR, e -> {
            String typed = field.getText();
            if (!cancelled[0]) {
                edit("es.state_tree.editor.undo.set_name", () -> {
                    Found at = find(ref, id);
                    if (at != null) {
                        StateTreeEditorOps.renameNode(at.node, typed);
                    }
                });
            } else {
                requestRebuild.run();
            }
        });
        field.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == GLFW.GLFW_KEY_ENTER || e.keyCode == GLFW.GLFW_KEY_ESCAPE) {
                cancelled[0] = e.keyCode == GLFW.GLFW_KEY_ESCAPE;
                field.blur();
                e.stopPropagation();
            }
        });
        int at = parent.getChildren().indexOf(title);
        parent.removeChild(title);
        parent.addChildAt(field, Math.max(0, at));
        field.focus();
    }

    // =====================================================================================================================
    // bits
    // =====================================================================================================================

    /**
     * A word on a node's header line, coloured by the stylesheet ({@code cssClass}, one of {@link StateTreeWidgets}'
     * header classes): the line is light in ore, where a dark pane's white would vanish.
     */
    private static Label headerWord(String text, String cssClass) {
        Label label = new Label();
        label.setText(Component.literal(text));
        label.textStyle(style -> style.adaptiveWidth(true).textAlignVertical(Vertical.CENTER));
        label.addClass(cssClass);
        return StateTreeWidgets.rigid(label);
    }

    /** A glyph in a colour of its own — a node type's icon, its colour the type's. */
    private static Label coloured(String text, int color) {
        Label label = new Label();
        label.setText(Component.literal(text));
        label.textStyle(style -> style.adaptiveWidth(true).textColor(color).textAlignVertical(Vertical.CENTER));
        return label;
    }

    /** A small button on a node's header: does not fold the node it sits on. */
    private static Button smallButton(String text, String tooltipKey, java.util.function.Consumer<UIEvent> onClick) {
        Button button = StateTreeDetailsPanel.headerButton(text, tooltipKey, onClick);
        button.layout(l -> l.height(StateTreeWidgets.HEADER_BUTTON));
        return button;
    }

    /** Edit BP: the graph opened in its own editor, as a double click on it in the Resources panel opens it. */
    private void openGraph(AssetRef graph) {
        Editor editor = host.getEditor();
        if (editor == null) {
            return;
        }
        for (var entry :
                StateTreeGraphNodeResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (graph.ref().equals(entry.path().getPathWithType())) {
                var container = StateTreeGraphNodeResource.INSTANCE.createResourceProviderContainer(entry.provider());
                container.setEditor(editor);
                container.editResource(entry.path());
                return;
            }
        }
    }

    /** Browse to BP: the Assets tab opened at the graph's file, the file selected — as an asset row's folder button does. */
    private void browseTo(AssetRef graph) {
        Editor editor = host.getEditor();
        if (editor == null
                || editor.resourceView == null
                || !(IResourcePath.parse(graph.ref()) instanceof FilePath path)
                || !path.file.isFile()) {
            return;
        }
        editor.resourceView.tabView.selectTab(editor.resourceView.getAssetBrowserTab());
        editor.resourceView.getAssetBrowser().revealFile(path.file);
    }
}
