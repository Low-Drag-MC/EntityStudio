package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ConditionEvaluationMode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeConditionBase;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.FlexWrap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * <b>One state's row in the States view</b> — Unreal's {@code SStateTreeViewRow} ({@code ue-editor.md} §3.2): the state's box in
 * its theme colour (darker for a top state; a marker on top states) holding the enter-conditions mark, the selection
 * behaviour, a warning, the name and a description mark; to its right the transitions in Unreal's four groups; under it the
 * enter conditions as an IF / AND / OR expression and the tasks. Rebuilt when the tree changes; the name can be edited in
 * place (F2, a new state).
 */
final class StateTreeStateRow extends UIElement {

    private static final int CHIP = 0xFF2B2B2B;
    private static final int CHIP_DISABLED = 0xFF1E1E1E;

    private final StateTreeStatesPanel panel;
    private final UUID id;
    private int builtVersion = Integer.MIN_VALUE;
    @Nullable
    private Label name;
    private boolean renaming;

    StateTreeStateRow(StateTreeStatesPanel panel, UUID id) {
        this.panel = panel;
        this.id = id;
        setId("es_st_row_" + id);
        layout(l -> {
            l.flexDirection(FlexDirection.COLUMN);
            l.flex(1);
            l.paddingVertical(1);
            l.gapAll(1);
        });
        addEventListener(UIEvents.TICK, e -> {
            if (!renaming && builtVersion != panel.document().version()) {
                rebuild();
            }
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

    private void rebuild() {
        builtVersion = panel.document().version();
        clearAllChildren();
        StateTreeEditorState state = state();
        if (state == null) {
            return;
        }
        StateTreeEditorData data = panel.document().data();
        UIElement first = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(4);
        });
        first.addChildren(box(data, state), transitions(data, state));
        addChild(first);
        UIElement conditions = conditionsLine(state);
        if (conditions != null) {
            addChild(conditions);
        }
        UIElement tasks = tasksLine(state);
        if (tasks != null) {
            addChild(tasks);
        }
    }

    // ---- the box ----

    private UIElement box(StateTreeEditorData data, StateTreeEditorState state) {
        boolean top = state.parent() == null || state.type == StateType.SUBTREE;
        int rgb = data.colorOf(state);
        int fill = 0xFF000000 | (top ? darken(rgb) : rgb);
        UIElement box = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.height(12);
            l.paddingHorizontal(3);
            l.gapAll(2);
        }).style(style -> style.backgroundTexture(new ColorRectTexture(state.enabled ? fill : 0xFF404040)));
        if (top) {
            // Unreal's subtree marker: a light bar at the front of a top state's box
            box.addChild(new UIElement().layout(l -> {
                l.width(2);
                l.heightPercent(100);
            }).style(style -> style.backgroundTexture(new ColorRectTexture(0x40FFFFFF))));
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
        name = new Label();
        name.setText(StateTreeTexts.stateName(state));
        name.textStyle(style -> style.textColor(state.enabled ? 0xFFFFFFFF : 0xFF909090)
                .textAlignVertical(Vertical.CENTER).adaptiveWidth(true));
        name.layout(l -> l.heightPercent(100));
        name.style(style -> style.tooltips(Component.translatable(StateTreeTexts.enumKey(state.type) + ".tips")));
        box.addChild(name);
        if (!state.description.isEmpty()) {
            Label described = glyph("✎", 0xFFE0E0E0, null);
            described.style(style -> style.tooltips(Component.literal(state.description)));
            box.addChild(described);
        }
        if (state.type == StateType.LINKED) {
            box.addChild(glyph("↪ " + state.linkedSubtree.name, 0xFFE0E0E0, null));
        }
        return box;
    }

    /** Unreal's selection icons ({@code StateTreeEditorStyle.cpp:125-163}), with its "converted" tooltip for a childless state. */
    private static Label selectionGlyph(StateTreeEditorState state) {
        SelectionBehavior behavior = state.selectionBehavior;
        boolean selectsChildren = behavior != SelectionBehavior.NONE && behavior != SelectionBehavior.TRY_ENTER_STATE
                && behavior != SelectionBehavior.TRY_FOLLOW_TRANSITIONS;
        boolean converted = selectsChildren && (state.children.isEmpty() || state.type == StateType.LINKED
                || state.type == StateType.LINKED_ASSET);
        String glyph = switch (behavior) {
            case NONE -> "∅";
            case TRY_ENTER_STATE -> "→";
            case TRY_FOLLOW_TRANSITIONS -> "⇢";
            case TRY_SELECT_CHILDREN_AT_RANDOM -> "⚄";
            default -> converted ? "→" : "⇣";
        };
        Label label = glyph(glyph, 0xFFFFFFFF, null);
        Component tips = Component.translatable(StateTreeTexts.enumKey(behavior) + ".tips");
        if (converted) {
            tips = Component.translatable("es.state_tree.editor.row.selection.converted",
                    Component.translatable(StateTreeTexts.enumKey(behavior)));
        }
        Component finalTips = tips;
        label.style(style -> style.tooltips(finalTips));
        return label;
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
        if (!state.considerations.isEmpty() && (state.parent() == null || !usesUtility(state.parent().selectionBehavior))) {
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
        UIElement row = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(4);
        });
        int[] groups = {TransitionTrigger.ON_STATE_COMPLETED, TransitionTrigger.ON_STATE_SUCCEEDED,
                TransitionTrigger.ON_STATE_FAILED, TransitionTrigger.ON_TICK | TransitionTrigger.ON_EVENT
                | TransitionTrigger.ON_DELEGATE};
        String[] prefixes = {"", "✓", "✗", "⚡"};
        boolean leaf = state.children.isEmpty() && state.parent() != null
                && (state.type == StateType.STATE || state.type == StateType.LINKED || state.type == StateType.LINKED_ASSET);
        int enabledTriggers = 0;
        for (StateTreeEditorTransition transition : state.transitions) {
            if (transition.transitionEnabled) {
                enabledTriggers |= transition.trigger;
            }
        }
        for (int g = 0; g < groups.length; g++) {
            int group = groups[g];
            boolean completion = g < 3;
            List<Component> targets = new ArrayList<>();
            for (StateTreeEditorTransition transition : state.transitions) {
                if (!transition.transitionEnabled) {
                    continue;
                }
                boolean matches = completion ? transition.trigger == group : (transition.trigger & group) != 0;
                if (matches) {
                    MutableComponent target = StateTreeTexts.target(data, transition.state).copy();
                    if (transition.reactivateTargetState
                            == com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ReactivateRule.FORCE_CHANGED) {
                        target.append(Component.translatable("es.state_tree.editor.transition.reactivate")
                                .withStyle(ChatFormatting.GRAY));
                    }
                    targets.add(target);
                }
            }
            if (targets.isEmpty() && completion && leaf
                    && ((enabledTriggers ^ TransitionTrigger.ON_STATE_COMPLETED) == group)) {
                targets.add(Component.translatable(StateTreeEditorOps.parentHandles(state, group)
                        ? "es.state_tree.editor.target.parent" : "es.state_tree.editor.target.root")
                        .withStyle(ChatFormatting.ITALIC, ChatFormatting.GRAY));
            }
            if (targets.isEmpty()) {
                continue;
            }
            MutableComponent text = Component.literal(prefixes[g].isEmpty() ? "→ " : prefixes[g] + "→ ");
            for (int i = 0; i < targets.size(); i++) {
                if (i > 0) {
                    text.append(", ");
                }
                text.append(targets.get(i));
            }
            Label label = new Label();
            label.setText(text);
            label.textStyle(style -> style.textColor(0xFFCE85C7).adaptiveWidth(true));
            label.style(style -> style.tooltips(Component.translatable(StateTreeTexts.triggerKey(
                    completion ? group : TransitionTrigger.ON_TICK))));
            row.addChild(label);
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
        if (state.hasRequiredEventToEnter) {
            String tag = state.requiredEventToEnter.tag.isValid() ? state.requiredEventToEnter.tag.name() : "";
            String payload = state.requiredEventToEnter.payloadStruct == null ? ""
                    : state.requiredEventToEnter.payloadStruct.getSimpleName();
            line.addChild(chip(Component.translatable("es.state_tree.editor.row.required_event", tag, payload), CHIP));
        }
        List<StateTreeEditorNode<?>> conditions = state.enterConditions;
        StateTreeEditorData data = panel.document().data();
        for (int i = 0; i < conditions.size(); i++) {
            StateTreeEditorNode<?> node = conditions.get(i);
            if (node == null) {
                continue;
            }
            int[] parens = StateTreeEditorOps.parentheses(conditions, i);
            MutableComponent text = Component.empty();
            text.append(Component.translatable(i == 0 ? "es.state_tree.editor.operand.if"
                    : StateTreeTexts.enumKey(node.expressionOperand)).withStyle(ChatFormatting.GRAY)).append(" ");
            text.append("(".repeat(parens[0]));
            appendIcon(text, node);
            text.append(StateTreeTexts.nodeTitle(data, node));
            text.append(")".repeat(parens[1]));
            if (node.getNode() instanceof StateTreeConditionBase condition
                    && condition.evaluationMode != ConditionEvaluationMode.EVALUATED) {
                text.append(Component.literal(condition.evaluationMode == ConditionEvaluationMode.FORCED_TRUE
                        ? " [TRUE]" : " [FALSE]").withStyle(ChatFormatting.GOLD));
            }
            line.addChild(chip(text, CHIP));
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
        for (StateTreeEditorNode<?> node : tasks) {
            if (node == null) {
                continue;
            }
            boolean enabled = state.enabled && (!(node.getNode() instanceof StateTreeTaskBase task) || task.taskEnabled);
            MutableComponent text = Component.empty();
            appendIcon(text, node);
            text.append(StateTreeTexts.nodeTitle(data, node));
            if (!enabled) {
                // the colours the description's parts carry would show through a grey set on the whole
                text = Component.literal(text.getString()).withStyle(ChatFormatting.DARK_GRAY);
            }
            line.addChild(chip(text, enabled ? CHIP : CHIP_DISABLED));
        }
        return line;
    }

    /** A node's icon in front of its chip's words — Unreal's chip (icon + rich description, {@code SStateTreeViewRow.cpp:470-546}). */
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
            l.width(90);
            l.heightPercent(100);
        });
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

    private static Label chip(Component text, int background) {
        Label chip = new Label();
        chip.setText(text);
        chip.textStyle(style -> style.adaptiveWidth(true).textColor(0xFFE0E0E0));
        chip.layout(l -> l.paddingHorizontal(3));
        chip.style(style -> style.backgroundTexture(new ColorRectTexture(background)));
        return chip;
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
