package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeConditionBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTickMarks;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ConditionEvaluationMode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.FlexWrap;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>One state's row in the States view</b> — Unreal's {@code SStateTreeViewRow} ({@code ue-editor.md} §3.2): the state's box
 * in its theme colour (darker for a top state; a marker on top states) holding the enter-conditions mark, the selection
 * behaviour, a warning, the name and a description mark; to its right the transitions in Unreal's four groups; under it the
 * enter conditions as an IF / AND / OR expression and the tasks. Rebuilt when the tree changes; the name can be edited in
 * place (F2, a new state). Its tasks, enter conditions and transitions are chips ({@link Chip}); the row takes a task's or a
 * condition's chip dragged from another state.
 */
final class StateTreeStateRow extends UIElement {

    private static final int CHIP = 0xFF2B2B2B;
    private static final int CHIP_DISABLED = 0xFF1E1E1E;
    private static final int TRANSITION = 0xFFCE85C7;
    /** How wide a state's name (and a linked state's name) may be in its box before it is clipped and rolls. */
    private static final float NAME_WIDTH = 200;
    /** How wide a task's, a condition's or a transition's chip may be. */
    private static final float CHIP_WIDTH = 220;
    /** The rename field's width. */
    private static final float RENAME_WIDTH = 90;
    /** A row a dragged chip would go onto. */
    private static final IGuiTexture DROP = new ColorRectTexture(0x404FA8FF);

    private final StateTreeStatesPanel panel;
    private final UUID id;
    private int builtVersion = Integer.MIN_VALUE;
    /** The view settings and the compile the row was made for: either changing makes it again (Unreal's RebuildList). */
    private int builtSettings = Integer.MIN_VALUE;

    @Nullable
    private StateTree builtCompiled;

    @Nullable
    private Label name;

    private boolean renaming;

    StateTreeStateRow(StateTreeStatesPanel panel, UUID id) {
        this.panel = panel;
        this.id = id;
        setId("es_st_row_" + id);
        // while a run is shown, the lines a pixel further apart: their rings and task edges each have a gap to the next
        int spacing = panel.host().debugSource() != null ? 2 : 1;
        layout(l -> {
            l.flexDirection(FlexDirection.COLUMN);
            l.flex(1);
            l.paddingVertical(spacing);
            l.gapAll(spacing);
        });
        addEventListener(UIEvents.TICK, e -> {
            if (!renaming
                    && (builtVersion != panel.document().version()
                            || builtSettings != StateTreeEditorSettings.version()
                            || builtCompiled != panel.document().compiled())) {
                rebuild();
            }
        });
        // a node's chip dragged onto another state's row — onto it only (SStateTreeViewRow.cpp:2280-2352)
        style(style ->
                style.overlayTexture(DynamicTexture.of(() -> panel.isNodeDropTarget(id) ? DROP : IGuiTexture.EMPTY)));
        addEventListener(
                UIEvents.DRAG_ENTER,
                e -> {
                    if (panel.acceptsNodeDrop(e, id)) {
                        panel.setNodeDropTarget(id);
                    }
                },
                true);
        addEventListener(
                UIEvents.DRAG_LEAVE,
                e -> {
                    if (e.relatedTarget != this && !isAncestorOf(e.relatedTarget)) {
                        panel.clearNodeDropTarget(id);
                    }
                },
                true);
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (panel.acceptsNodeDrop(e, id)) {
                panel.dropNode(e, id);
                e.stopPropagation();
            }
            panel.clearNodeDropTarget(id);
        });
        rebuild();
    }

    UUID stateId() {
        return id;
    }

    @Nullable
    private StateTreeEditorState state() {
        return panel.document().data().findState(id);
    }

    /**
     * The row made again. The view options choose the lines (Unreal's Display Node, {@code SStateTreeViewRow.cpp:340-369}):
     * the transitions beside the box, the conditions line under it, the tasks line — the box always.
     */
    private void rebuild() {
        builtVersion = panel.document().version();
        builtSettings = StateTreeEditorSettings.version();
        builtCompiled = panel.document().compiled();
        clearAllChildren();
        StateTreeEditorState state = state();
        if (state == null) {
            return;
        }
        StateTreeEditorData data = panel.document().data();
        // the transitions go under the box when the pane is too narrow for both, as the tasks line wraps — not cut off
        // at the
        // pane's edge
        UIElement first = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.wrap(FlexWrap.WRAP);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(4);
        });
        first.addChild(box(data, state));
        StateTreeDebugSource debug = panel.host().debugSource();
        if (debug != null) {
            first.addChild(timeInState(debug, state.id));
        }
        if (StateTreeEditorSettings.displayIds()) {
            // Unreal's id text after the state's box (SStateTreeViewRow.cpp:295-307)
            Label shownId = glyph(idText(state.id), 0xBFE6E6E6, null);
            shownId.setId("es_st_row_id_" + state.id);
            first.addChild(shownId);
        }
        if (StateTreeEditorSettings.showsNode(StateTreeEditorSettings.TRANSITION)) {
            first.addChild(transitions(data, state));
        }
        addChild(first);
        if (StateTreeEditorSettings.showsNode(StateTreeEditorSettings.CONDITION)) {
            UIElement conditions = conditionsLine(state);
            if (conditions != null) {
                addChild(conditions);
            }
        }
        if (StateTreeEditorSettings.showsNode(StateTreeEditorSettings.TASK)) {
            UIElement tasks = tasksLine(state);
            if (tasks != null) {
                addChild(tasks);
            }
        }
    }

    /** An id as Unreal writes it there: {@code LexToString(FGuid)}, 32 upper-case hex digits. */
    static String idText(UUID id) {
        return id.toString().replace("-", "").toUpperCase(java.util.Locale.ROOT);
    }

    // ---- the box ----

    private UIElement box(StateTreeEditorData data, StateTreeEditorState state) {
        boolean top = state.parent() == null || state.type == StateType.SUBTREE;
        int rgb = data.colorOf(state);
        int fill = 0xFF000000 | (top ? darken(rgb) : rgb);
        float height = StateTreeEditorSettings.stateHeight();
        UIElement box = new UIElement()
                .layout(l -> {
                    l.flexDirection(FlexDirection.ROW);
                    l.alignItems(AlignItems.CENTER);
                    l.height(height);
                    l.paddingHorizontal(3);
                    l.gapAll(2);
                })
                .style(style -> style.backgroundTexture(new ColorRectTexture(state.enabled ? fill : 0xFF404040)));
        StateTreeDebugSource debug = panel.host().debugSource();
        if (debug != null) {
            UUID stateId = state.id;
            box.setId("es_st_row_box_" + stateId);
            box.style(style -> style.overlayTexture((graphics, mouseX, mouseY, x, y, w, h, partialTicks) -> {
                // Unreal's ring round an active state's box (SStateTreeViewRow.cpp:135-141, 1318-1333) — within the
                // box, as
                // Unreal's border is, and a pixel: drawn out past it, it ran into the rings of the lines above and
                // below
                if (debug.isStateActive(stateId)) {
                    DrawerHelper.drawBorder(graphics, x, y, w, h, StateTreeDebugSource.ACTIVE, 1);
                }
                // its breakpoint dot, at the box's top left (:313-328)
                if (debug.hasAnyBreakpoint(stateId)) {
                    breakpointDot(graphics, x, y);
                }
            }));
        }
        if (top) {
            // Unreal's subtree marker: a light bar at the front of a top state's box
            box.addChild(new UIElement()
                    .layout(l -> {
                        l.width(2);
                        l.heightPercent(100);
                    })
                    .style(style -> style.backgroundTexture(new ColorRectTexture(0x40FFFFFF))));
        }
        if (!state.enterConditions.isEmpty()) {
            box.addChild(glyph("◆", 0xFFEFD964, "es.state_tree.editor.row.enter_conditions.tips"));
        }
        box.addChild(selectionGlyph(state));
        Component warning = warning(state);
        if (warning != null) {
            Label mark = glyph("⚠", 0xFFFFC040, null);
            mark.style(style -> style.tooltips(warning));
            box.addChild(mark);
        }
        // as wide as it is, up to NAME_WIDTH — past it clipped, rolling on hover
        name = StateTreeWidgets.capped(new Label(), NAME_WIDTH);
        name.setText(StateTreeTexts.stateName(state));
        name.textStyle(style ->
                style.textColor(state.enabled ? 0xFFFFFFFF : 0xFF909090).textAlignVertical(Vertical.CENTER));
        name.layout(l -> l.heightPercent(100));
        name.style(style -> style.tooltips(Component.translatable(StateTreeTexts.enumKey(state.type) + ".tips")));
        box.addChild(name);
        if (!state.description.isEmpty()) {
            Label described = glyph("✎", 0xFFE0E0E0, null);
            described.style(style -> style.tooltips(Component.literal(state.description)));
            box.addChild(described);
        }
        if (StateTreeEditorSettings.showsNode(StateTreeEditorSettings.FLAG)) {
            Label mark =
                    tickMark(StateTreeEditorTickMarks.stateMark(panel.document().compiled(), state.id));
            if (mark != null) {
                mark.setId("es_st_row_tick_" + state.id);
                box.addChild(mark);
            }
        }
        if (state.type == StateType.LINKED || state.type == StateType.LINKED_ASSET) {
            Label linked = StateTreeWidgets.capped(
                    glyph("↪ " + StateTreeTexts.linkedName(state), 0xFFE0E0E0, null), NAME_WIDTH);
            linked.setId("es_st_row_linked_" + state.id);
            box.addChild(linked);
        }
        return box;
    }

    /**
     * Unreal's flag icon ({@code SStateTreeViewRow::MakeFlagsWidget}, {@code SStateTreeViewRow.cpp:1166-1276}): one, white at
     * half alpha, the tick or the tick-on-event one, its reason as the tooltip; none when the state does not tick.
     */
    @Nullable
    private static Label tickMark(StateTreeEditorTickMarks.StateMark mark) {
        String tips =
                switch (mark) {
                    case NONE -> null;
                    case CUSTOM_TICK_RATE -> "es.state_tree.editor.row.tick.custom_tick_rate";
                    case TICKING_TASK -> "es.state_tree.editor.row.tick.ticking_task";
                    case TASK_TICKING_ON_EVENTS -> "es.state_tree.editor.row.tick.task_ticking_on_events";
                    case TRANSITION_TASK -> "es.state_tree.editor.row.tick.transition_task";
                    case TICKING_TRANSITION -> "es.state_tree.editor.row.tick.ticking_transition";
                    case EVENT_TRANSITION -> "es.state_tree.editor.row.tick.event_transition";
                };
        if (tips == null) {
            return null;
        }
        return glyph(mark.onEvent ? TICK_ON_EVENT : TICK, 0x80FFFFFF, tips);
    }

    /** Unreal's {@code StateTreeEditor.Flags.Tick} and {@code .TickOnEvent} icons. */
    static final String TICK = "⟳";

    static final String TICK_ON_EVENT = "⟳⚡";

    /** Unreal's selection icon ({@code StateTreeEditorStyle.cpp:125-163}), its "converted" tooltip on a childless state. */
    private static Label selectionGlyph(StateTreeEditorState state) {
        SelectionBehavior behavior = state.selectionBehavior;
        boolean converted = convertsToEnter(state);
        Label label = glyph(selectionGlyphText(state), 0xFFFFFFFF, null);
        Component tips = Component.translatable(StateTreeTexts.enumKey(behavior) + ".tips");
        if (converted) {
            tips = Component.translatable(
                    "es.state_tree.editor.row.selection.converted",
                    Component.translatable(StateTreeTexts.enumKey(behavior)));
        }
        Component finalTips = tips;
        label.style(style -> style.tooltips(finalTips));
        return label;
    }

    /** The selection behaviour's icon (the Outliner shows the same, {@code SCompactTreeEditorView.cpp:96-121}). */
    static String selectionGlyphText(StateTreeEditorState state) {
        return switch (state.selectionBehavior) {
            case NONE -> "∅";
            case TRY_ENTER_STATE -> "→";
            case TRY_FOLLOW_TRANSITIONS -> "⇢";
            case TRY_SELECT_CHILDREN_AT_RANDOM -> "⚄";
            default -> convertsToEnter(state) ? "→" : "⇣";
        };
    }

    /** A behaviour that selects children, on a state that has none to select (or is linked): it enters the state itself. */
    private static boolean convertsToEnter(StateTreeEditorState state) {
        SelectionBehavior behavior = state.selectionBehavior;
        boolean selectsChildren = behavior != SelectionBehavior.NONE
                && behavior != SelectionBehavior.TRY_ENTER_STATE
                && behavior != SelectionBehavior.TRY_FOLLOW_TRANSITIONS;
        return selectsChildren
                && (state.children.isEmpty() || state.type == StateType.LINKED || state.type == StateType.LINKED_ASSET);
    }

    /**
     * Unreal's row warning ({@code SStateTreeViewRow.cpp:1734-1775}): a linked state with children, or considerations a parent
     * that does not choose by utility never reads.
     */
    @Nullable
    private static Component warning(StateTreeEditorState state) {
        if ((state.type == StateType.LINKED || state.type == StateType.LINKED_ASSET) && !state.children.isEmpty()) {
            return Component.translatable("es.state_tree.editor.row.warning.linked_children");
        }
        if (!state.considerations.isEmpty()
                && (state.parent() == null || !usesUtility(state.parent().selectionBehavior))) {
            return Component.translatable("es.state_tree.editor.row.warning.considerations");
        }
        return null;
    }

    private static boolean usesUtility(SelectionBehavior behavior) {
        return behavior == SelectionBehavior.TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY
                || behavior == SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM_WEIGHTED_BY_UTILITY;
    }

    // ---- transitions ----

    /**
     * Unreal's four groups ({@code SStateTreeViewRow.cpp:840-1095}): completed, succeeded, failed, and tick / event; each its
     * enabled transitions' targets; a leaf with none for a completion trigger shows where Unreal's selection would go anyway —
     * Parent when an ancestor has one, else Root.
     */
    private UIElement transitions(StateTreeEditorData data, StateTreeEditorState state) {
        // each group of transitions goes onto the next line when the pane is too narrow for them all
        UIElement row = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.wrap(FlexWrap.WRAP);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(4);
        });
        int[] groups = {
            TransitionTrigger.ON_STATE_COMPLETED,
            TransitionTrigger.ON_STATE_SUCCEEDED,
            TransitionTrigger.ON_STATE_FAILED,
            TransitionTrigger.ON_TICK | TransitionTrigger.ON_EVENT | TransitionTrigger.ON_DELEGATE
        };
        String[] prefixes = {"", "✓", "✗", "⚡"};
        boolean leaf = state.children.isEmpty()
                && state.parent() != null
                && (state.type == StateType.STATE
                        || state.type == StateType.LINKED
                        || state.type == StateType.LINKED_ASSET);
        int enabledTriggers = 0;
        for (StateTreeEditorTransition transition : state.transitions) {
            if (transition.transitionEnabled) {
                enabledTriggers |= transition.trigger;
            }
        }
        for (int g = 0; g < groups.length; g++) {
            int group = groups[g];
            boolean completion = g < 3;
            List<UIElement> chips = new ArrayList<>();
            for (StateTreeEditorTransition transition : state.transitions) {
                if (!transition.transitionEnabled) {
                    continue;
                }
                boolean matches = completion ? transition.trigger == group : (transition.trigger & group) != 0;
                if (matches) {
                    MutableComponent target =
                            StateTreeTexts.target(data, transition.state).copy();
                    if (transition.reactivateTargetState
                            == com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ReactivateRule.FORCE_CHANGED) {
                        target.append(Component.translatable("es.state_tree.editor.transition.reactivate")
                                .withStyle(ChatFormatting.GRAY));
                    }
                    // Unreal's tooltip: the state's path, then the sentence (SStateTreeViewRow.cpp:1844-1851)
                    Component tooltip =
                            Component.literal(state.path() + ": ").append(StateTreeTexts.transition(data, transition));
                    Chip chip = new Chip(id, transition.id, true, false, target, 0, tooltip);
                    debugMarks(chip, transition.id, false);
                    chips.add(chip);
                }
            }
            if (chips.isEmpty()
                    && completion
                    && leaf
                    && ((enabledTriggers ^ TransitionTrigger.ON_STATE_COMPLETED) == group)) {
                Label implicit = new Label();
                implicit.setText(Component.translatable(
                                StateTreeEditorOps.parentHandles(state, group)
                                        ? "es.state_tree.editor.target.parent"
                                        : "es.state_tree.editor.target.root")
                        .withStyle(ChatFormatting.ITALIC, ChatFormatting.GRAY));
                implicit.textStyle(style -> style.adaptiveWidth(true));
                chips.add(implicit);
            }
            if (chips.isEmpty()) {
                continue;
            }
            float height = StateTreeEditorSettings.stateHeight();
            UIElement groupRow = new UIElement().layout(l -> {
                l.flexDirection(FlexDirection.ROW);
                l.alignItems(AlignItems.CENTER);
                l.height(height);
            });
            Label prefix = new Label();
            prefix.setText(Component.literal(prefixes[g].isEmpty() ? "→ " : prefixes[g] + "→ "));
            prefix.textStyle(style -> style.textColor(TRANSITION).adaptiveWidth(true));
            prefix.style(style -> style.tooltips(
                    Component.translatable(StateTreeTexts.triggerKey(completion ? group : TransitionTrigger.ON_TICK))));
            groupRow.addChild(prefix);
            for (int i = 0; i < chips.size(); i++) {
                if (i > 0) {
                    Label comma = new Label();
                    comma.setText(Component.literal(", "));
                    comma.textStyle(style -> style.textColor(TRANSITION).adaptiveWidth(true));
                    groupRow.addChild(comma);
                }
                groupRow.addChild(chips.get(i));
            }
            row.addChild(groupRow);
        }
        return row;
    }

    // ---- enter conditions and tasks ----

    /** Unreal's conditions line ({@code SStateTreeViewRow.cpp:553-838}): the required event, then IF a AND (b OR c). */
    @Nullable
    private UIElement conditionsLine(StateTreeEditorState state) {
        if (state.enterConditions.isEmpty() && !state.hasRequiredEventToEnter) {
            return null;
        }
        UIElement line = wrapLine();
        float height = StateTreeEditorSettings.nodeHeight();
        if (state.hasRequiredEventToEnter) {
            String tag = state.requiredEventToEnter.tag.isValid() ? state.requiredEventToEnter.tag.name() : "";
            String payload = state.requiredEventToEnter.payloadStruct == null
                    ? ""
                    : state.requiredEventToEnter.payloadStruct.getSimpleName();
            Label event = new Label();
            event.setText(Component.translatable("es.state_tree.editor.row.required_event", tag, payload));
            event.textStyle(
                    style -> style.adaptiveWidth(true).textColor(0xFFE0E0E0).textAlignVertical(Vertical.CENTER));
            event.layout(l -> {
                l.paddingHorizontal(3);
                l.height(height);
            });
            event.style(style -> style.backgroundTexture(new ColorRectTexture(CHIP)));
            line.addChild(event);
        }
        List<StateTreeEditorNode<?>> conditions = state.enterConditions;
        StateTreeEditorData data = panel.document().data();
        for (int i = 0; i < conditions.size(); i++) {
            StateTreeEditorNode<?> node = conditions.get(i);
            if (node == null) {
                continue;
            }
            // the operand and brackets around the chip, the chip the icon and description
            // (SStateTreeViewRow.cpp:1636-1722)
            int[] parens = StateTreeEditorOps.parentheses(conditions, i);
            UIElement item = new UIElement().layout(l -> {
                l.flexDirection(FlexDirection.ROW);
                l.alignItems(AlignItems.CENTER);
                l.height(height);
            });
            item.addChild(plain(Component.translatable(
                            i == 0 ? "es.state_tree.editor.operand.if" : StateTreeTexts.enumKey(node.expressionOperand))
                    .withStyle(ChatFormatting.GRAY)
                    .append(" ")
                    .append(Component.literal("(".repeat(parens[0])).withStyle(ChatFormatting.WHITE))));
            MutableComponent text = Component.empty();
            appendIcon(text, node);
            text.append(StateTreeTexts.nodeTitle(data, node));
            if (node.getNode() instanceof StateTreeConditionBase condition
                    && condition.evaluationMode != ConditionEvaluationMode.EVALUATED) {
                text.append(Component.literal(
                                condition.evaluationMode == ConditionEvaluationMode.FORCED_TRUE
                                        ? " [TRUE]"
                                        : " [FALSE]")
                        .withStyle(ChatFormatting.GOLD));
            }
            withId(text, node.id);
            Chip chip = new Chip(id, node.id, false, true, text, CHIP, plainTooltip(text));
            chip.layout(l -> l.height(height));
            item.addChild(chip);
            if (parens[1] > 0) {
                item.addChild(plain(Component.literal(")".repeat(parens[1]))));
            }
            line.addChild(item);
        }
        return line;
    }

    /** Unreal's tasks line ({@code SStateTreeViewRow.cpp:385-551}): a chip per task, a disabled one greyed. */
    @Nullable
    private UIElement tasksLine(StateTreeEditorState state) {
        List<StateTreeEditorNode<?>> tasks = new ArrayList<>(state.tasks);
        if (state.singleTask != null) {
            tasks.add(state.singleTask);
        }
        if (tasks.isEmpty()) {
            return null;
        }
        UIElement line = wrapLine();
        StateTreeEditorData data = panel.document().data();
        float height = StateTreeEditorSettings.nodeHeight();
        for (StateTreeEditorNode<?> node : tasks) {
            if (node == null) {
                continue;
            }
            boolean enabled =
                    state.enabled && (!(node.getNode() instanceof StateTreeTaskBase task) || task.taskEnabled);
            MutableComponent text = Component.empty();
            appendIcon(text, node);
            text.append(StateTreeTexts.nodeTitle(data, node));
            withId(text, node.id);
            Component tooltip = plainTooltip(text);
            if (!enabled) {
                // the colours the description's parts carry would show through a grey set on the whole
                text = Component.literal(text.getString()).withStyle(ChatFormatting.DARK_GRAY);
            }
            Chip chip = new Chip(id, node.id, false, true, text, enabled ? CHIP : CHIP_DISABLED, tooltip);
            chip.layout(l -> l.height(height));
            debugMarks(chip, node.id, node.getNode() instanceof StateTreeTaskBase);
            line.addChild(chip);
        }
        return line;
    }

    // ---- the debugger's marks (doc 55), in its colours (StateTreeDebugSource) ----

    /**
     * A task's or a transition's chip marked while a run is shown: its breakpoint dot (Unreal's, {@code :526-543, 947-970}),
     * and a task of an active state edged in what it last said — not Unreal's, whose States view marks no task.
     */
    private void debugMarks(Chip chip, UUID element, boolean task) {
        StateTreeDebugSource debug = panel.host().debugSource();
        if (debug == null) {
            return;
        }
        chip.style(style -> style.overlayTexture((graphics, mouseX, mouseY, x, y, width, height, partialTicks) -> {
            if (task) {
                StateTreeRunStatus status = debug.taskStatus(element);
                int colour = status == null
                        ? 0
                        : switch (status) {
                            case RUNNING -> StateTreeDebugSource.YELLOW;
                            case SUCCEEDED -> StateTreeDebugSource.GREEN;
                            case FAILED -> StateTreeDebugSource.RED;
                            default -> 0xFF909090;
                        };
                if (colour != 0) {
                    DrawerHelper.drawBorder(graphics, x, y, width, height, colour, 1);
                    DrawerHelper.drawSolidRect(graphics, x, y, 2, height, colour);
                }
            }
            if (debug.hasAnyBreakpoint(element)) {
                breakpointDot(graphics, x - 1, y - 1);
            }
        }));
    }

    /** A red dot at a corner — a breakpoint is set here. */
    private static void breakpointDot(GuiGraphics graphics, float x, float y) {
        DrawerHelper.drawSolidRect(graphics, x - 1, y - 1, 5, 5, 0xFF000000);
        DrawerHelper.drawSolidRect(graphics, x, y, 3, 3, StateTreeDebugSource.RED);
    }

    /** How long an active state has been in, beside its box — not Unreal's, whose bar on the timeline is the only measure. */
    private static Label timeInState(StateTreeDebugSource debug, UUID state) {
        Label label = new Label();
        label.setId("es_st_row_time_" + state);
        label.bindDataSource(SupplierDataSource.of(() -> {
            long ticks = debug.ticksInState(state);
            return ticks < 0 ? Component.empty() : Component.literal(StateTreeDebugSource.inState(ticks));
        }));
        label.textStyle(style ->
                style.adaptiveWidth(true).textColor(StateTreeDebugSource.ACTIVE).textAlignVertical(Vertical.CENTER));
        return label;
    }

    /**
     * Unreal's {@code "{desc} ({ID})"} on a task's or an enter condition's chip while ids are shown
     * ({@code SStateTreeViewRow.cpp:1544-1560, 1616-1632}).
     */
    private static void withId(MutableComponent text, UUID nodeId) {
        if (StateTreeEditorSettings.displayIds()) {
            text.append(Component.literal(" (" + idText(nodeId) + ")"));
        }
    }

    /** Unreal's chip tooltip: the description as plain text ({@code SStateTreeViewRow.cpp:470-546}). */
    private static Component plainTooltip(Component text) {
        return Component.literal(text.getString());
    }

    private static Label plain(Component text) {
        Label label = new Label();
        label.setText(text);
        label.textStyle(style -> style.adaptiveWidth(true).textColor(0xFFE0E0E0));
        return label;
    }

    /**
     * A task's, an enter condition's or a transition's chip — Unreal's {@code SStateTreeContextMenuButton}: a click brings its
     * item to focus in Details, Alt+click on a transition goes to where it goes, a right click opens its menu (the panel's),
     * and a task's or a condition's can be dragged onto another state — Ctrl as the drag starts copies it.
     */
    final class Chip extends Label {
        final UUID stateId;
        final UUID itemId;
        final boolean transition;
        private boolean pressed;

        Chip(
                UUID stateId,
                UUID itemId,
                boolean transition,
                boolean draggable,
                Component text,
                int background,
                Component tooltip) {
            this.stateId = stateId;
            this.itemId = itemId;
            this.transition = transition;
            setId("es_st_chip_" + itemId);
            setText(text);
            // as wide as its words, up to CHIP_WIDTH — a long description past it clipped, rolling on hover
            StateTreeWidgets.capped(this, CHIP_WIDTH);
            textStyle(style ->
                    style.textColor(transition ? TRANSITION : 0xFFE0E0E0).textAlignVertical(Vertical.CENTER));
            if (background != 0) {
                layout(l -> l.paddingHorizontal(3));
                style(style -> style.backgroundTexture(new ColorRectTexture(background)));
            }
            style(style -> style.tooltips(tooltip));
            addEventListener(UIEvents.MOUSE_DOWN, e -> {
                if (e.button == 0) {
                    // the press is the chip's: not the start of a drag of its state's row
                    pressed = draggable;
                    e.stopPropagation();
                }
            });
            addEventListener(UIEvents.MOUSE_UP, e -> pressed = false);
            addEventListener(
                    UIEvents.MOUSE_LEAVE,
                    e -> {
                        // leaving the pressed chip with the button held begins the drag (as TreeList's rows do)
                        if (pressed && isMouseDown(0)) {
                            panel.startNodeDrag(this, e.isCtrlDown());
                        }
                        pressed = false;
                    },
                    true);
            addEventListener(UIEvents.DRAG_END, e -> panel.clearNodeDropTarget(null), true);
            addEventListener(UIEvents.CLICK, e -> {
                if (e.button != 0) {
                    return;
                }
                e.stopPropagation();
                if (this.transition && e.isAltDown()) {
                    panel.navigate(stateId, itemId);
                } else {
                    panel.host().focusItem(stateId, itemId);
                }
            });
        }
    }

    /** A node's icon before its chip's words — Unreal's icon + rich description ({@code SStateTreeViewRow.cpp:470-546}). */
    private static void appendIcon(MutableComponent text, StateTreeEditorNode<?> node) {
        if (node.getNode() == null) {
            return;
        }
        String glyph = StateTreeNodeIcons.glyph(node.getNode());
        if (!glyph.isEmpty()) {
            text.append(Component.literal(glyph + " ").withColor(node.getNode().getIconColor() & 0xFFFFFF));
        }
    }

    // ---- renaming ----

    /**
     * The name edited in place — Unreal's inline rename ({@code SStateTreeViewRow.cpp:2232-2264}): Enter or leaving the field
     * keeps it — trimmed, and only when not empty — Escape leaves the name as it was.
     */
    void startRename() {
        StateTreeEditorState state = state();
        if (state == null || name == null || renaming || !panel.document().writable) {
            return;
        }
        renaming = true;
        Label label = name;
        TextField field = new TextField().setText(state.name);
        field.setId("es_st_rename");
        field.layout(l -> {
            l.width(RENAME_WIDTH);
            l.heightPercent(100);
        });
        // the field sits in the name, emptied while it is typed in: the name keeps the field's room, so the field does
        // not
        // cover the marks after it (rebuilt as the rename ends)
        label.layout(l -> l.minWidth(RENAME_WIDTH));
        boolean[] cancelled = new boolean[1];
        field.addEventListener(UIEvents.BLUR, e -> {
            String typed = field.getText().trim();
            label.removeChild(field);
            renaming = false;
            if (!cancelled[0] && !typed.isEmpty()) {
                panel.renameState(id, typed);
            }
            builtVersion = Integer.MIN_VALUE;
        });
        field.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == GLFW.GLFW_KEY_ENTER || e.keyCode == GLFW.GLFW_KEY_ESCAPE) {
                cancelled[0] = e.keyCode == GLFW.GLFW_KEY_ESCAPE;
                field.blur();
                // finished from the keyboard: the keys go back to the tree, as Unreal's view keeps them
                panel.focus();
                e.stopPropagation();
            }
        });
        label.setText("");
        label.addChild(field);
        field.focus();
    }

    // ---- bits ----

    private static UIElement wrapLine() {
        return new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.wrap(FlexWrap.WRAP);
            l.gapAll(2);
            l.paddingLeft(6);
        });
    }

    private static Label glyph(String text, int color, @Nullable String tooltipKey) {
        Label label = new Label();
        label.setText(Component.literal(text));
        label.textStyle(style -> style.textColor(color).adaptiveWidth(true).textAlignVertical(Vertical.CENTER));
        label.layout(l -> l.heightPercent(100));
        if (tooltipKey != null) {
            label.style(style -> style.tooltips(Component.translatable(tooltipKey)));
        }
        return label;
    }

    /** Unreal darkens a top state's box by a quarter toward black ({@code StateTreeViewModel.cpp:2303-2321}). */
    private static int darken(int rgb) {
        int r = (rgb >> 16 & 0xFF) * 3 / 4;
        int g = (rgb >> 8 & 0xFF) * 3 / 4;
        int b = (rgb & 0xFF) * 3 / 4;
        return r << 16 | g << 8 | b;
    }
}
