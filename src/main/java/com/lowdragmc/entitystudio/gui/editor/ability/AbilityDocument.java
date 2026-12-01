package com.lowdragmc.entitystudio.gui.editor.ability;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.NetSecurityPolicy;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagQueryConfigurator;
import com.lowdragmc.entitystudio.gui.editor.effects.CooldownRows;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.EffectEntryRows;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector2f;

/**
 * An {@code es_ability} while an author is editing it — the graph plus its class defaults, which
 * belong to the asset, not to a node, as Unreal's Details panel on a Gameplay Ability Blueprint.
 *
 * <p>The mutable twin of {@link AbilitySettings}: the tag rows edit its containers in place, and
 * {@link #toSettings()} is what the runtime gets.
 */
public class AbilityDocument implements IConfigurable {

    /**
     * The live graph the editor is editing, not a tag, so Save can serialise whatever the canvas
     * shows; {@code GraphEditorView} keeps its {@code Graph} private, so the document holds both halves.
     */
    private EsAbilityGraph graph = freshGraph();

    private final GameplayTagContainer assetTags = new GameplayTagContainer();
    private final GameplayTagContainer requireTags = new GameplayTagContainer();
    private final GameplayTagContainer ignoreTags = new GameplayTagContainer();
    private final GameplayTagContainer ownedTags = new GameplayTagContainer();
    private final GameplayTagContainer cancelTags = new GameplayTagContainer();
    private final GameplayTagContainer blockTags = new GameplayTagContainer();
    /** What a starting event's instigator and target must and must not hold — Unreal's Source / Target tags. */
    private final GameplayTagContainer sourceRequiredTags = new GameplayTagContainer();

    private final GameplayTagContainer sourceBlockedTags = new GameplayTagContainer();
    private final GameplayTagContainer targetRequiredTags = new GameplayTagContainer();
    private final GameplayTagContainer targetBlockedTags = new GameplayTagContainer();
    /**
     * The three requirements' queries, carried through — Unreal's ability has no query row, and one written in Java or
     * by hand would otherwise be lost on the next save. Drawn only when there is one ({@link #queryRow}).
     */
    private GameplayTagQuery activationQuery = GameplayTagQuery.EMPTY;

    private GameplayTagQuery sourceQuery = GameplayTagQuery.EMPTY;
    private GameplayTagQuery targetQuery = GameplayTagQuery.EMPTY;
    private EffectEntry cost = EffectEntry.EMPTY;
    private String cooldownEffect = "";
    /** See {@link AbilitySettings#cooldownTags} and {@link AbilitySettings#cooldownSeconds}. */
    private final GameplayTagContainer cooldownTags = new GameplayTagContainer();

    private float cooldownSeconds;
    private final List<EffectEntry> additionalCosts = new ArrayList<>();
    /**
     * What starts this ability without being asked — Unreal's {@code AbilityTriggers}, its own category in
     * the Details pane. See {@link AbilityTrigger}.
     */
    private final List<AbilityTrigger> triggers = new ArrayList<>();
    /** Where it runs and what a client may ask of it — {@code AbilityNetSettings}, Unreal's Advanced category. */
    private NetExecutionPolicy netExecutionPolicy = NetExecutionPolicy.LOCAL_PREDICTED;

    private NetSecurityPolicy netSecurityPolicy = NetSecurityPolicy.CLIENT_OR_SERVER;
    private boolean serverRespectsRemoteAbilityCancellation = true;
    private boolean retriggerInstancedAbility;
    private boolean replicateInputDirectly;
    private InstancingPolicy instancingPolicy = InstancingPolicy.INSTANCED_PER_EXECUTION;
    /**
     * How long a start refused outside every interruptible window that lets it waits for one — see
     * {@link AbilitySettings#bufferSeconds}.
     */
    private float bufferSeconds;
    /** The combo graph it runs — see {@link AbilitySettings#comboGraph}; empty for none. */
    private String comboGraph = "";

    /**
     * Told whenever a Details row is edited, so the document's one Save button lights up.
     *
     * <p>Per setter, since LDLib2 has no "something in this inspector changed" event: every row
     * must go through {@link #changed}, or its edit is silently lost on close.
     */
    private Runnable onChanged = () -> {};

    public AbilityDocument() {}

    public AbilityDocument setOnChanged(Runnable onChanged) {
        this.onChanged = onChanged == null ? () -> {} : onChanged;
        return this;
    }

    /**
     * One tag list in the Details pane. The container is edited in place, so the setter only has to
     * say "something moved".
     *
     * <p>The tip key is spelled out by the caller rather than composed from {@code name}:
     * {@code LangCoverageTest} scans string literals, so a composed key cannot be checked to exist.
     */
    private Configurator tagRow(String name, String tipKey, GameplayTagContainer container) {
        return GameplayTagContainerConfigurator.of(name, () -> container, changed(edited -> {}), true)
                .setTips(tipKey);
    }

    /**
     * One trigger: the tag it answers to and the kind of happening — Unreal's {@code FAbilityTriggerData}.
     * A record, so each edit hands the list a new one.
     */
    private Configurator triggerRow(Supplier<AbilityTrigger> get, Consumer<AbilityTrigger> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setCanCollapse(false);
        row.addConfigurators(
                new GameplayTagConfigurator(
                                "es.ability.trigger.tag",
                                () -> get.get().tag().name(),
                                name -> {
                                    // an author still typing has not named a tag yet
                                    GameplayTag tag = GameplayTag.tryOf(name);
                                    if (tag != null) {
                                        set.accept(new AbilityTrigger(
                                                tag, get.get().source()));
                                    }
                                },
                                true)
                        .setTips("es.ability.trigger.tag.tips"),
                new SelectorConfigurator<>(
                                "es.ability.trigger.source",
                                () -> get.get().source(),
                                source ->
                                        set.accept(new AbilityTrigger(get.get().tag(), source)),
                                AbilityTrigger.Source.GAMEPLAY_EVENT,
                                true,
                                List.of(AbilityTrigger.Source.values()),
                                EnumAccessor::getEnumDisplayKey)
                        .setTips("es.ability.trigger.source.tips"));
        return row;
    }

    /**
     * A requirement's tag query, shown only when it has one: the editor writes none (Unreal's ability has no query
     * row), but one written in Java or by hand is used, and an author asking why the ability will not start has to be
     * able to see it. Decided as the pane is built, so clearing it does not take the row away mid-edit.
     */
    private void queryRow(
            ConfiguratorGroup group,
            String key,
            String tipKey,
            Supplier<GameplayTagQuery> get,
            Consumer<GameplayTagQuery> set) {
        if (get.get().isEmpty()) {
            return;
        }
        group.addConfigurators(new GameplayTagQueryConfigurator(
                        key,
                        () -> get.get().write(),
                        changed(text -> {
                            GameplayTagQuery query = GameplayTagQuery.tryParse(text);
                            if (query != null) {
                                set.accept(query);
                            }
                        }),
                        true)
                .setTips(tipKey));
    }

    private <T> Consumer<T> changed(Consumer<T> setter) {
        return value -> {
            setter.accept(value);
            onChanged.run();
        };
    }

    public static AbilityDocument of(AbilityDef def) {
        AbilityDocument document = new AbilityDocument();
        if (def.hasGraph()) {
            document.graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), def.graph());
        }
        document.setSettings(def.settings());
        return document;
    }

    /**
     * A graph with its {@code Activate Ability} entry already in it, as Unreal's new ability Blueprint
     * comes with {@code Event ActivateAbility}.
     *
     * <p>Here and not in {@code EsAbilityGraph}'s constructor, which LDLib2 also calls to build a
     * local subgraph — an entry injected there would land inside every function an author writes.
     */
    private static EsAbilityGraph freshGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        GraphAuthoring.addNode(graph.graphModel, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        return graph;
    }

    public void setSettings(AbilitySettings settings) {
        // set(), not assignment: open rows hold references to these containers
        assetTags.set(settings.assetTags());
        requireTags.set(settings.activationRequirements().require());
        ignoreTags.set(settings.activationRequirements().ignore());
        ownedTags.set(settings.activationOwnedTags());
        cancelTags.set(settings.cancelAbilitiesWithTag());
        blockTags.set(settings.blockAbilitiesWithTag());
        sourceRequiredTags.set(settings.sourceRequirements().require());
        sourceBlockedTags.set(settings.sourceRequirements().ignore());
        targetRequiredTags.set(settings.targetRequirements().require());
        targetBlockedTags.set(settings.targetRequirements().ignore());
        activationQuery = settings.activationRequirements().query();
        sourceQuery = settings.sourceRequirements().query();
        targetQuery = settings.targetRequirements().query();
        cost = settings.cost();
        cooldownEffect = settings.cooldownEffect();
        cooldownTags.set(settings.cooldownTags());
        cooldownSeconds = settings.cooldownSeconds();
        additionalCosts.clear();
        additionalCosts.addAll(settings.additionalCosts());
        triggers.clear();
        triggers.addAll(settings.triggers());
        netExecutionPolicy = settings.net().executionPolicy();
        netSecurityPolicy = settings.net().securityPolicy();
        serverRespectsRemoteAbilityCancellation = settings.net().serverRespectsRemoteAbilityCancellation();
        retriggerInstancedAbility = settings.net().retriggerInstancedAbility();
        replicateInputDirectly = settings.net().replicateInputDirectly();
        instancingPolicy = settings.net().instancingPolicy();
        bufferSeconds = settings.bufferSeconds();
        comboGraph = settings.comboGraph();
    }

    public AbilitySettings toSettings() {
        // copies: the record is shared with the runtime, and this document goes on editing its containers
        return new AbilitySettings(
                GameplayTagContainer.of(assetTags.explicit()),
                new GameplayTagRequirements(
                        GameplayTagContainer.of(requireTags.explicit()),
                        GameplayTagContainer.of(ignoreTags.explicit()),
                        activationQuery),
                GameplayTagContainer.of(ownedTags.explicit()),
                GameplayTagContainer.of(cancelTags.explicit()),
                GameplayTagContainer.of(blockTags.explicit()),
                cost,
                cooldownEffect,
                List.copyOf(additionalCosts),
                List.copyOf(triggers),
                new AbilityNetSettings(
                        netExecutionPolicy,
                        netSecurityPolicy,
                        serverRespectsRemoteAbilityCancellation,
                        retriggerInstancedAbility,
                        replicateInputDirectly,
                        instancingPolicy),
                new GameplayTagRequirements(
                        GameplayTagContainer.of(sourceRequiredTags.explicit()),
                        GameplayTagContainer.of(sourceBlockedTags.explicit()),
                        sourceQuery),
                new GameplayTagRequirements(
                        GameplayTagContainer.of(targetRequiredTags.explicit()),
                        GameplayTagContainer.of(targetBlockedTags.explicit()),
                        targetQuery),
                bufferSeconds,
                comboGraph,
                GameplayTagContainer.of(cooldownTags.explicit()),
                cooldownSeconds);
    }

    /** The live graph — what the editor loads and what {@link #toPayload} serialises. */
    public EsAbilityGraph graph() {
        return graph;
    }

    /** The whole asset payload — what the editor's Save writes and the runtime reads. */
    public CompoundTag toPayload() {
        return AbilityCodec.write(
                new AbilityDef("", graph.graphModel.serializeNBT(Platform.getFrozenRegistry()), toSettings()));
    }

    public static AbilityDocument fromPayload(CompoundTag payload) {
        return of(AbilityCodec.read("", payload));
    }

    /** The Details pane, grouped the way Unreal groups them. */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ConfiguratorGroup tags = new ConfiguratorGroup("es.ability.group.tags", false);
        tags.setTips("es.ability.group.tags.tips");
        tags.addConfigurators(
                tagRow("es.ability.asset_tags", "es.ability.asset_tags.tips", assetTags),
                tagRow("es.ability.owned_tags", "es.ability.owned_tags.tips", ownedTags));
        father.addConfigurators(tags);

        ConfiguratorGroup activation = new ConfiguratorGroup("es.ability.group.activation", false);
        activation.setTips("es.ability.group.activation.tips");
        activation.addConfigurators(
                tagRow("es.ability.require_tags", "es.ability.require_tags.tips", requireTags),
                tagRow("es.ability.ignore_tags", "es.ability.ignore_tags.tips", ignoreTags));
        queryRow(
                activation,
                "es.ability.activation_query",
                "es.ability.activation_query.tips",
                () -> activationQuery,
                query -> activationQuery = query);
        father.addConfigurators(activation);

        ConfiguratorGroup triggered = new ConfiguratorGroup("es.ability.group.triggers", false);
        triggered.setTips("es.ability.group.triggers.tips");
        ArrayConfiguratorGroup<AbilityTrigger> rows =
                new ArrayConfiguratorGroup<>("es.ability.triggers", false, () -> triggers, this::triggerRow, true);
        rows.setTips("es.ability.triggers.tips");
        rows.setAddDefault(() -> new AbilityTrigger(GameplayTag.NONE, AbilityTrigger.Source.GAMEPLAY_EVENT));
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(changed(list -> {
            triggers.clear();
            triggers.addAll(list);
        }));
        rows.addButton.setId("es_ability_trigger_add");
        rows.removeButton.setId("es_ability_trigger_remove");
        // with what starts it: every press its ways on take starts it, beside the triggers above (doc 57 §11.4)
        var combo = AssetPickers.row(
                "es.ability.combo_graph",
                ESAssetKinds.COMBO_GRAPH,
                () -> comboGraph,
                changed(value -> comboGraph = value == null ? "" : value));
        combo.setTips("es.ability.combo_graph.tips");
        combo.setId("es_ability_combo_graph");
        triggered.addConfigurators(
                rows,
                combo,
                // only an event says who caused it and to whom, so these sit with what starts it
                tagRow("es.ability.source_required_tags", "es.ability.source_required_tags.tips", sourceRequiredTags),
                tagRow("es.ability.source_blocked_tags", "es.ability.source_blocked_tags.tips", sourceBlockedTags),
                tagRow("es.ability.target_required_tags", "es.ability.target_required_tags.tips", targetRequiredTags),
                tagRow("es.ability.target_blocked_tags", "es.ability.target_blocked_tags.tips", targetBlockedTags));
        queryRow(
                triggered,
                "es.ability.source_query",
                "es.ability.source_query.tips",
                () -> sourceQuery,
                query -> sourceQuery = query);
        queryRow(
                triggered,
                "es.ability.target_query",
                "es.ability.target_query.tips",
                () -> targetQuery,
                query -> targetQuery = query);
        father.addConfigurators(triggered);

        ConfiguratorGroup others = new ConfiguratorGroup("es.ability.group.others", false);
        others.setTips("es.ability.group.others.tips");
        NumberConfigurator buffer = new NumberConfigurator(
                "es.ability.buffer_seconds",
                () -> bufferSeconds,
                changed(value -> bufferSeconds = value.floatValue()),
                0f,
                true);
        buffer.setRange(0, AbilitySettings.MAX_BUFFER_SECONDS).setWheel(0.05f);
        buffer.setTips("es.ability.buffer_seconds.tips");
        buffer.setId("es_ability_buffer_seconds");
        others.addConfigurators(
                tagRow("es.ability.cancel_tags", "es.ability.cancel_tags.tips", cancelTags),
                // with what it cancels: how long a start waits when what it would cancel is not yet in a window
                // letting it
                buffer,
                tagRow("es.ability.block_tags", "es.ability.block_tags.tips", blockTags));
        father.addConfigurators(others);

        ConfiguratorGroup costs = new ConfiguratorGroup("es.ability.group.costs", false);
        costs.setTips("es.ability.group.costs.tips");
        costs.addConfigurators(
                // the cost and the numbers handed it — its amount — in the rows every field naming an effect has
                EffectEntryRows.entry(
                        "es.ability.cost",
                        "es.ability.cost.tips",
                        () -> cost,
                        changed(value -> cost = value),
                        "es_ability_cost"),
                // beyond Unreal's single cost effect: each extra cost is an effect with its own numbers, checked and
                // spent by the same loops
                EffectEntryRows.list(
                        "es.ability.additional_costs",
                        "es.ability.additional_costs.tips",
                        "es.ability.additional_cost",
                        "es.ability.additional_cost.tips",
                        () -> additionalCosts,
                        changed(list -> {
                            additionalCosts.clear();
                            additionalCosts.addAll(list);
                        }),
                        "es_ability_additional_cost"));
        costs.addConfigurators(CooldownRows.of(
                        new CooldownRows.Keys(
                                "es.ability.cooldown_seconds",
                                "es.ability.cooldown_seconds.tips",
                                "es.ability.cooldown_tags",
                                "es.ability.cooldown_tags.tips",
                                "es.ability.cooldown_custom",
                                "es.ability.cooldown_custom.tips",
                                "es.ability.cooldown",
                                "es.ability.cooldown.tips"),
                        "es_ability_cooldown",
                        () -> cooldownSeconds,
                        this.<Number>changed(value -> cooldownSeconds = Math.max(0f, value.floatValue())),
                        () -> cooldownTags,
                        changed(edited -> {}),
                        () -> cooldownEffect,
                        changed(value -> cooldownEffect = value),
                        () -> toSettings().cooldownEffectRef())
                .toArray(Configurator[]::new));
        father.addConfigurators(costs);

        // Unreal files these under Advanced, collapsed: most abilities keep the defaults
        ConfiguratorGroup advanced = new ConfiguratorGroup("es.ability.group.advanced", true);
        advanced.setTips("es.ability.group.advanced.tips");
        advanced.addConfigurators(
                new SelectorConfigurator<>(
                                "es.ability.instancing_policy",
                                () -> instancingPolicy,
                                changed(value -> instancingPolicy = value),
                                InstancingPolicy.INSTANCED_PER_EXECUTION,
                                true,
                                List.of(InstancingPolicy.values()),
                                EnumAccessor::getEnumDisplayKey)
                        .setTips("es.ability.instancing_policy.tips"),
                new SelectorConfigurator<>(
                                "es.ability.net_execution_policy",
                                () -> netExecutionPolicy,
                                changed(value -> netExecutionPolicy = value),
                                NetExecutionPolicy.LOCAL_PREDICTED,
                                true,
                                List.of(NetExecutionPolicy.values()),
                                EnumAccessor::getEnumDisplayKey)
                        .setTips("es.ability.net_execution_policy.tips"),
                new SelectorConfigurator<>(
                                "es.ability.net_security_policy",
                                () -> netSecurityPolicy,
                                changed(value -> netSecurityPolicy = value),
                                NetSecurityPolicy.CLIENT_OR_SERVER,
                                true,
                                List.of(NetSecurityPolicy.values()),
                                EnumAccessor::getEnumDisplayKey)
                        .setTips("es.ability.net_security_policy.tips"),
                new BooleanConfigurator(
                                "es.ability.server_respects_remote_cancellation",
                                () -> serverRespectsRemoteAbilityCancellation,
                                changed(value -> serverRespectsRemoteAbilityCancellation = value),
                                true,
                                true)
                        .setTips("es.ability.server_respects_remote_cancellation.tips"),
                new BooleanConfigurator(
                                "es.ability.retrigger_instanced_ability",
                                () -> retriggerInstancedAbility,
                                changed(value -> retriggerInstancedAbility = value),
                                false,
                                true)
                        .setTips("es.ability.retrigger_instanced_ability.tips"),
                new BooleanConfigurator(
                                "es.ability.replicate_input_directly",
                                () -> replicateInputDirectly,
                                changed(value -> replicateInputDirectly = value),
                                false,
                                true)
                        .setTips("es.ability.replicate_input_directly.tips"));
        father.addConfigurators(advanced);
    }
}
