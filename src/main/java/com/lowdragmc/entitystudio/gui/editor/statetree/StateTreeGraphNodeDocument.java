package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeNodeGraphCodec;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodeGraph;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeNodeGraphSettings;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;

/**
 * <b>An {@code es_state_tree_node} while an author edits it</b> — a Blueprint StateTree node's editor in Unreal: the graph,
 * and beside it what Unreal keeps in the Blueprint's Class Settings and Class Defaults ({@link StateTreeNodeGraphSettings}).
 */
public class StateTreeGraphNodeDocument implements IConfigurable {

    private final EsStateTreeNodeGraph graph;
    private final StateTreeNodeGraphSettings settings;
    private Runnable onChanged = () -> {};

    private StateTreeGraphNodeDocument(EsStateTreeNodeGraph graph, StateTreeNodeGraphSettings settings) {
        this.graph = graph;
        this.settings = settings;
    }

    /**
     * A new asset of {@code kind}, its graph empty — as Unreal's new Blueprint of a StateTree node base, for which its
     * {@code DefaultEventNodes} place no event ({@code BaseEditorPerProjectUserSettings.ini}).
     */
    public static CompoundTag newPayload(StateTreeNodeTypes.Kind kind) {
        StateTreeNodeGraphSettings settings = new StateTreeNodeGraphSettings();
        settings.base = kind;
        return StateTreeNodeGraphCodec.write(new CompoundTag(), settings);
    }

    public static StateTreeGraphNodeDocument fromPayload(CompoundTag payload) {
        StateTreeNodeGraphSettings settings = StateTreeNodeGraphCodec.readSettings(payload);
        EsStateTreeNodeGraph graph = EsStateTreeNodeGraph.factory(settings.base).get();
        CompoundTag saved = StateTreeNodeGraphCodec.graphOf(payload);
        if (!saved.isEmpty()) {
            graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), saved);
        }
        return new StateTreeGraphNodeDocument(graph, settings);
    }

    public StateTreeGraphNodeDocument setOnChanged(Runnable onChanged) {
        this.onChanged = onChanged == null ? () -> {} : onChanged;
        return this;
    }

    public EsStateTreeNodeGraph graph() {
        return graph;
    }

    public StateTreeNodeTypes.Kind kind() {
        return settings.base;
    }

    /** The whole asset — what Save writes and a tree's node reads. */
    public CompoundTag toPayload() {
        return StateTreeNodeGraphCodec.write(graph.graphModel.serializeNBT(Platform.getFrozenRegistry()), settings);
    }

    /**
     * The Details pane: Unreal's Class Options — the kind shown, never changed (doc 52 §4.1, deviation 5) — its Description
     * category, and a task's settings, in a task's alone.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ConfiguratorGroup options = new ConfiguratorGroup("es.state_tree_node.group.class_options", false);
        SelectorConfigurator<StateTreeNodeTypes.Kind> kind = new SelectorConfigurator<>(
                "es.state_tree_node.settings.base",
                () -> settings.base,
                value -> {},
                settings.base,
                true,
                List.of(settings.base),
                StateTreeNodeEditor::kindKey);
        options.addConfigurators(
                tips(kind, "base"),
                text("display_name", () -> settings.displayName, value -> settings.displayName = value),
                text("tooltip", () -> settings.tooltip, value -> settings.tooltip = value),
                text("category", () -> settings.category, value -> settings.category = value),
                flag("hidden", () -> settings.hidden, value -> settings.hidden = value, false));
        father.addConfigurators(options);

        ConfiguratorGroup description = new ConfiguratorGroup("es.state_tree_node.group.description", false);
        description.addConfigurators(
                text("description", () -> settings.description, value -> settings.description = value),
                text("icon", () -> settings.iconName, value -> settings.iconName = value),
                tips(
                        new ColorConfigurator(
                                "es.state_tree_node.settings.icon_color",
                                () -> settings.iconColor,
                                changed(value -> settings.iconColor = value),
                                new StateTreeNodeGraphSettings().iconColor,
                                true),
                        "icon_color"));
        father.addConfigurators(description);

        if (settings.base == StateTreeNodeTypes.Kind.TASK) {
            ConfiguratorGroup task = new ConfiguratorGroup("es.state_tree_node.group.task", false);
            StateTreeNodeGraphSettings defaults = new StateTreeNodeGraphSettings();
            task.addConfigurators(
                    flag(
                            "state_change_on_reselect",
                            () -> settings.shouldStateChangeOnReselect,
                            value -> settings.shouldStateChangeOnReselect = value,
                            defaults.shouldStateChangeOnReselect),
                    flag(
                            "tick_only_on_events",
                            () -> settings.shouldCallTickOnlyOnEvents,
                            value -> settings.shouldCallTickOnlyOnEvents = value,
                            defaults.shouldCallTickOnlyOnEvents),
                    flag(
                            "copy_on_tick",
                            () -> settings.shouldCopyBoundPropertiesOnTick,
                            value -> settings.shouldCopyBoundPropertiesOnTick = value,
                            defaults.shouldCopyBoundPropertiesOnTick),
                    flag(
                            "copy_on_exit",
                            () -> settings.shouldCopyBoundPropertiesOnExitState,
                            value -> settings.shouldCopyBoundPropertiesOnExitState = value,
                            defaults.shouldCopyBoundPropertiesOnExitState),
                    flag(
                            "considered_for_completion",
                            () -> settings.consideredForCompletion,
                            value -> settings.consideredForCompletion = value,
                            defaults.consideredForCompletion),
                    flag(
                            "can_edit_completion",
                            () -> settings.canEditConsideredForCompletion,
                            value -> settings.canEditConsideredForCompletion = value,
                            defaults.canEditConsideredForCompletion));
            father.addConfigurators(task);
        }
    }

    private Configurator text(String setting, Supplier<String> get, Consumer<String> set) {
        return tips(
                new StringConfigurator(
                        "es.state_tree_node.settings." + setting,
                        get,
                        changed(value -> set.accept(value == null ? "" : value)),
                        "",
                        true),
                setting);
    }

    private Configurator flag(String setting, BooleanSupplier get, Consumer<Boolean> set, boolean defaultValue) {
        return tips(
                new BooleanConfigurator(
                        "es.state_tree_node.settings." + setting, get::getAsBoolean, changed(set), defaultValue, true),
                setting);
    }

    private static Configurator tips(Configurator row, String setting) {
        row.setTips("es.state_tree_node.settings." + setting + ".tips");
        row.setId("es_st_node_setting_" + setting);
        // the task flags' long names otherwise push their switches off a narrow pane, as the tree editor's Details do
        StateTreeWidgets.capLabels(row);
        return row;
    }

    private <T> Consumer<T> changed(Consumer<T> setter) {
        return value -> {
            setter.accept(value);
            onChanged.run();
        };
    }
}
