package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigColor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSelector;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>A state tree node graph's class defaults</b> — what Unreal keeps on a Blueprint StateTree node's class and its Class
 * Defaults, beside the graph (doc 52 §4.1, {@code 52-research/ue-blueprint-nodes.md} §3.2, §9): which of the four node
 * bases it is — chosen when it is made, never changed after (doc 52 §4.1, deviation 5) — how the node picker lists it, what
 * the node shows, and a task's settings.
 */
public class StateTreeNodeGraphSettings {

    /** Which node base the graph is — Unreal's parent class: one of {@link StateTreeNodeTypes.Kind#GRAPH_KINDS}. */
    @Configurable(name = "es.state_tree_node.settings.base", tips = "es.state_tree_node.settings.base.tips")
    @ConfigSelector(candidate = {"TASK", "CONDITION", "EVALUATOR", "CONSIDERATION"})
    public StateTreeNodeTypes.Kind base = StateTreeNodeTypes.Kind.TASK;

    /** The picker's name for it, blank for the asset's — Unreal's "Blueprint Display Name". */
    @Configurable(
            name = "es.state_tree_node.settings.display_name",
            tips = "es.state_tree_node.settings.display_name.tips")
    public String displayName = "";

    /** What the picker says about it — Unreal's "Blueprint Description", its {@code Tooltip}. */
    @Configurable(name = "es.state_tree_node.settings.tooltip", tips = "es.state_tree_node.settings.tooltip.tips")
    public String tooltip = "";

    /** Where the picker files it, its levels split by {@code |} — Unreal's "Blueprint Category". */
    @Configurable(name = "es.state_tree_node.settings.category", tips = "es.state_tree_node.settings.category.tips")
    public String category = "";

    /** Left out of the picker — Unreal's "Generate Abstract Class"; a tree that names it still runs it. */
    @Configurable(name = "es.state_tree_node.settings.hidden", tips = "es.state_tree_node.settings.hidden.tips")
    public boolean hidden;

    /** What a node of it says it does when it has no name of its own — Unreal's node base {@code Description}. */
    @Configurable(
            name = "es.state_tree_node.settings.description",
            tips = "es.state_tree_node.settings.description.tips")
    public String description = "";

    /** The icon the editor draws for a node of it, blank for none — Unreal's {@code IconName}, unset by default. */
    @Configurable(name = "es.state_tree_node.settings.icon", tips = "es.state_tree_node.settings.icon.tips")
    public String iconName = "";

    /** Unreal's {@code IconColor}, Grey by default. */
    @Configurable(name = "es.state_tree_node.settings.icon_color", tips = "es.state_tree_node.settings.icon_color.tips")
    @ConfigColor
    public int iconColor = StateTreeNodeBase.GREY;

    /** A task's: Enter and Exit State also on a re-selection that keeps it — Unreal's default, on. */
    @Configurable(
            name = "es.state_tree_node.settings.state_change_on_reselect",
            tips = "es.state_tree_node.settings.state_change_on_reselect.tips")
    public boolean shouldStateChangeOnReselect = true;

    /** A task's: ticked only when there are events — no effect once its graph has a Tick entry, as Unreal's. */
    @Configurable(
            name = "es.state_tree_node.settings.tick_only_on_events",
            tips = "es.state_tree_node.settings.tick_only_on_events.tips")
    public boolean shouldCallTickOnlyOnEvents;

    /** A task's: its bindings copied before every Tick. */
    @Configurable(
            name = "es.state_tree_node.settings.copy_on_tick",
            tips = "es.state_tree_node.settings.copy_on_tick.tips")
    public boolean shouldCopyBoundPropertiesOnTick = true;

    /** A task's: its bindings copied before Exit State. */
    @Configurable(
            name = "es.state_tree_node.settings.copy_on_exit",
            tips = "es.state_tree_node.settings.copy_on_exit.tips")
    public boolean shouldCopyBoundPropertiesOnExitState = true;

    /** A task's: whether a node of it counts towards its state's completion, where its own switch has not been changed. */
    @Configurable(
            name = "es.state_tree_node.settings.considered_for_completion",
            tips = "es.state_tree_node.settings.considered_for_completion.tips")
    public boolean consideredForCompletion = true;

    /** A task's: whether a node of it may change that. */
    @Configurable(
            name = "es.state_tree_node.settings.can_edit_completion",
            tips = "es.state_tree_node.settings.can_edit_completion.tips")
    public boolean canEditConsideredForCompletion = true;
}
