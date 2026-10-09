package com.lowdragmc.entitystudio.gui.editor.ability;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.NetSecurityPolicy;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.Platform;
import org.joml.Vector2f;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>An {@code es_ability}'s class defaults, while an author is editing them</b> — Unreal's Details
 * panel on a Gameplay Ability Blueprint.
 *
 * <p>⚠️⚠️ <b>These belong to the asset, not to a node.</b> They lived on the {@code Activate
 * Ability} node's options for one commit, which was the cheap way and the wrong shape twice over:
 * Unreal's are class defaults on the ability, and an author who deleted the entry node lost the only
 * place they could be edited. An ability is a <b>document</b> — a graph <i>and</i> the rules around
 * it — exactly as an Animation Blueprint is, and it gets the same editor: the graph on the left, a
 * Details pane on the right.
 *
 * <p>The mutable twin of {@link AbilitySettings}, the way {@code EffectDocument} is the mutable twin
 * of an effect: the tag rows edit its containers in place, and {@link #toSettings()} is what the
 * runtime gets.
 */
public class AbilityDocument implements IConfigurable {

    /**
     * The graph half of the document — the <b>live</b> graph the editor is editing, not a tag.
     *
     * <p>⚠️ Live, because the save button has to be able to serialise whatever the canvas looks like
     * right now. {@code GraphEditorView} keeps its {@code Graph} private, so the document is where
     * both halves of an ability can be reached from at once — the same arrangement the Animation
     * Blueprint's document has, for the same reason.
     */
    private EsAbilityGraph graph = freshGraph();

    /**
     * ⚠️ <b>Containers, not packed text.</b> They were text for one commit, because the row that
     * edits them only spoke text — so an editor document held a domain object as a string and
     * re-parsed it on every keystroke. The row takes containers now; the text form is a wire format
     * and belongs to the things that genuinely store text (a graph pin, a node option).
     */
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
     * The three requirements' queries, carried through undrawn — Unreal's ability has no query row, and one written in
     * Java or by hand would otherwise be lost on the next save.
     */
    private GameplayTagQuery activationQuery = GameplayTagQuery.EMPTY;
    private GameplayTagQuery sourceQuery = GameplayTagQuery.EMPTY;
    private GameplayTagQuery targetQuery = GameplayTagQuery.EMPTY;
    private String costEffect = "";
    private String cooldownEffect = "";
    private final List<String> additionalCosts = new ArrayList<>();
    /**
     * What starts this ability without being asked — Unreal's {@code AbilityTriggers}, its own category in
     * the Details pane ({@code GameplayAbility.h:725-727}). See {@link AbilityTrigger}.
     *
     * <p>⚠️ It was carried through the document for a while with no row to show it, so that triggers written
     * in Java survived an open and a save — and the one link that says which event starts which ability was
     * invisible in the editor: an author reading the guard's {@code Send Gameplay Event(event.ares.blocked)}
     * could not find what answered it.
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
     * Told whenever a Details row is edited, so the document's one Save button lights up.
     *
     * <p>⚠️ Per setter rather than one event on the pane: LDLib2 has no "something in this inspector
     * changed" event, and {@code BlendSpaceEditorView} already wraps its setters this way. A row
     * added later that forgets to call it is a row whose edit is silently lost on close, which is
     * why every one of them goes through {@link #changed}.
     */
    private Runnable onChanged = () -> { };

    public AbilityDocument() {
    }

    public AbilityDocument setOnChanged(Runnable onChanged) {
        this.onChanged = onChanged == null ? () -> { } : onChanged;
        return this;
    }

    /**
     * One tag list in the Details pane.
     *
     * <p>⚠️ The container is edited <b>in place</b>, so the setter only has to say "something moved"
     * — which is what lights the document's Save.
     *
     * <p>⚠️ Every row carries its own tip. Six tag containers whose names are "asset", "owned",
     * "require", "ignore", "cancel" and "block" are six things an author cannot tell apart from the
     * label — and this whole editor surface had no tips at all until it was asked about.
     *
     * <p>⚠️⚠️ The tip key is spelled out by the caller rather than composed from {@code name}:
     * {@code LangCoverageTest} scans string literals, so a composed key cannot be checked to exist
     * and a deleted translation would show the raw key with nothing failing.
     */
    private com.lowdragmc.lowdraglib2.configurator.ui.Configurator tagRow(String name, String tipKey,
                                                                          GameplayTagContainer container) {
        return GameplayTagContainerConfigurator.of(name, () -> container,
                changed(edited -> { }), true).setTips(tipKey);
    }

    /**
     * One trigger: the tag it answers to and the kind of happening — Unreal's {@code FAbilityTriggerData}.
     * A record, so each edit hands the list a new one.
     */
    private com.lowdragmc.lowdraglib2.configurator.ui.Configurator triggerRow(
            java.util.function.Supplier<AbilityTrigger> get, java.util.function.Consumer<AbilityTrigger> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setCanCollapse(false);
        row.addConfigurators(
                new GameplayTagConfigurator("es.ability.trigger.tag", () -> get.get().tag().name(), name -> {
                    // an author still typing has not named a tag yet
                    GameplayTag tag = GameplayTag.tryOf(name);
                    if (tag != null) {
                        set.accept(new AbilityTrigger(tag, get.get().source()));
                    }
                }, true).setTips("es.ability.trigger.tag.tips"),
                new SelectorConfigurator<>("es.ability.trigger.source", () -> get.get().source(),
                        source -> set.accept(new AbilityTrigger(get.get().tag(), source)),
                        AbilityTrigger.Source.GAMEPLAY_EVENT, true, List.of(AbilityTrigger.Source.values()),
                        AbilityTrigger.Source::name)
                        .setTips("es.ability.trigger.source.tips"));
        return row;
    }

    private <T> java.util.function.Consumer<T> changed(java.util.function.Consumer<T> setter) {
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
     * A graph with its {@code Activate Ability} entry already in it — Unreal's new ability Blueprint
     * comes with {@code Event ActivateAbility} for the same reason: an ability with no entry is not
     * a blank slate, it is an ability that can never run.
     *
     * <p>⚠️ Here and not in {@code EsAbilityGraph}'s constructor, which is also what LDLib2 reaches
     * for when it builds a <b>local subgraph</b> — injecting there is how {@code EsEventGraph} ended
     * up with a stray undeletable Entry node inside every function an author wrote.
     */
    private static EsAbilityGraph freshGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        GraphAuthoring.addNode(graph.graphModel, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        return graph;
    }

    public void setSettings(AbilitySettings settings) {
        // ⚠️ set(), not assignment: the containers are final and the rows hand out references to
        // them, so replacing the objects would leave every open row editing a container nobody reads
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
        costEffect = settings.costEffect();
        cooldownEffect = settings.cooldownEffect();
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
    }

    public AbilitySettings toSettings() {
        // ⚠️ Copies on the way out: the settings record is shared with the runtime, and handing it
        // the containers this document goes on editing would let a saved ability change under it.
        return new AbilitySettings(
                GameplayTagContainer.of(assetTags.explicit()),
                new GameplayTagRequirements(GameplayTagContainer.of(requireTags.explicit()),
                        GameplayTagContainer.of(ignoreTags.explicit()), activationQuery),
                GameplayTagContainer.of(ownedTags.explicit()),
                GameplayTagContainer.of(cancelTags.explicit()),
                GameplayTagContainer.of(blockTags.explicit()),
                costEffect, cooldownEffect, List.copyOf(additionalCosts), List.copyOf(triggers),
                new AbilityNetSettings(netExecutionPolicy, netSecurityPolicy,
                        serverRespectsRemoteAbilityCancellation, retriggerInstancedAbility, replicateInputDirectly,
                        instancingPolicy),
                new GameplayTagRequirements(GameplayTagContainer.of(sourceRequiredTags.explicit()),
                        GameplayTagContainer.of(sourceBlockedTags.explicit()), sourceQuery),
                new GameplayTagRequirements(GameplayTagContainer.of(targetRequiredTags.explicit()),
                        GameplayTagContainer.of(targetBlockedTags.explicit()), targetQuery));
    }

    /** The live graph — what the editor loads and what {@link #toPayload} serialises. */
    public EsAbilityGraph graph() {
        return graph;
    }

    /** The whole asset payload — what the editor's Save writes and the runtime reads. */
    public CompoundTag toPayload() {
        return AbilityCodec.write(new AbilityDef("",
                graph.graphModel.serializeNBT(Platform.getFrozenRegistry()), toSettings()));
    }

    public static AbilityDocument fromPayload(CompoundTag payload) {
        return of(AbilityCodec.read("", payload));
    }

    /**
     * The Details pane, grouped the way Unreal groups them — because the grouping <i>is</i> the
     * explanation: what this ability is, what it needs, what it holds, what it does to others, and
     * what it costs.
     */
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
        father.addConfigurators(activation);

        ConfiguratorGroup triggered = new ConfiguratorGroup("es.ability.group.triggers", false);
        triggered.setTips("es.ability.group.triggers.tips");
        ArrayConfiguratorGroup<AbilityTrigger> rows = new ArrayConfiguratorGroup<>(
                "es.ability.triggers", false, () -> triggers, this::triggerRow, true);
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
        triggered.addConfigurators(rows,
                // only an event says who caused it and to whom, so these sit with what starts it
                tagRow("es.ability.source_required_tags", "es.ability.source_required_tags.tips", sourceRequiredTags),
                tagRow("es.ability.source_blocked_tags", "es.ability.source_blocked_tags.tips", sourceBlockedTags),
                tagRow("es.ability.target_required_tags", "es.ability.target_required_tags.tips", targetRequiredTags),
                tagRow("es.ability.target_blocked_tags", "es.ability.target_blocked_tags.tips", targetBlockedTags));
        father.addConfigurators(triggered);

        ConfiguratorGroup others = new ConfiguratorGroup("es.ability.group.others", false);
        others.setTips("es.ability.group.others.tips");
        others.addConfigurators(
                tagRow("es.ability.cancel_tags", "es.ability.cancel_tags.tips", cancelTags),
                tagRow("es.ability.block_tags", "es.ability.block_tags.tips", blockTags));
        father.addConfigurators(others);

        ConfiguratorGroup costs = new ConfiguratorGroup("es.ability.group.costs", false);
        costs.setTips("es.ability.group.costs.tips");
        costs.addConfigurators(
                AssetPickers.row("es.ability.cost", ESAssetKinds.EFFECT,
                        () -> costEffect, changed(value -> costEffect = value))
                        .setTips("es.ability.cost.tips"),
                AssetPickers.row("es.ability.cooldown", ESAssetKinds.EFFECT,
                        () -> cooldownEffect, changed(value -> cooldownEffect = value))
                        .setTips("es.ability.cooldown.tips"));
        // ⚠️ A list, because Unreal's ability has exactly one cost effect and every project that
        // ships one grows a second kind of cost (an item, a charge, a durability). Each is an
        // effect, so each is checked and spent by the same two loops.
        ArrayConfiguratorGroup<String> extra = new ArrayConfiguratorGroup<>(
                "es.ability.additional_costs", false, () -> additionalCosts,
                (getter, setter) -> AssetPickers.row("", ESAssetKinds.EFFECT, getter, setter),
                true);
        extra.setTips("es.ability.additional_costs.tips");
        extra.setAddDefault(() -> "");
        extra.setCanAdd(true);
        extra.setCanRemove(true);
        // ⚠️ Written back: the list re-reads its source every frame, so a row it added, or a pick in one, that never
        // reached this list was taken off again the frame after — Add did nothing
        extra.setOnUpdate(changed(list -> {
            additionalCosts.clear();
            additionalCosts.addAll(list);
        }));
        extra.addButton.setId("es_ability_additional_cost_add");
        costs.addConfigurators(extra);
        father.addConfigurators(costs);

        // Unreal files these under Advanced, collapsed: most abilities keep the defaults
        ConfiguratorGroup advanced = new ConfiguratorGroup("es.ability.group.advanced", true);
        advanced.setTips("es.ability.group.advanced.tips");
        advanced.addConfigurators(
                new SelectorConfigurator<>("es.ability.instancing_policy", () -> instancingPolicy,
                        changed(value -> instancingPolicy = value), InstancingPolicy.INSTANCED_PER_EXECUTION, true,
                        List.of(InstancingPolicy.values()), EnumAccessor::getEnumDisplayKey)
                        .setTips("es.ability.instancing_policy.tips"),
                new SelectorConfigurator<>("es.ability.net_execution_policy", () -> netExecutionPolicy,
                        changed(value -> netExecutionPolicy = value), NetExecutionPolicy.LOCAL_PREDICTED, true,
                        List.of(NetExecutionPolicy.values()), EnumAccessor::getEnumDisplayKey)
                        .setTips("es.ability.net_execution_policy.tips"),
                new SelectorConfigurator<>("es.ability.net_security_policy", () -> netSecurityPolicy,
                        changed(value -> netSecurityPolicy = value), NetSecurityPolicy.CLIENT_OR_SERVER, true,
                        List.of(NetSecurityPolicy.values()), EnumAccessor::getEnumDisplayKey)
                        .setTips("es.ability.net_security_policy.tips"),
                new BooleanConfigurator("es.ability.server_respects_remote_cancellation",
                        () -> serverRespectsRemoteAbilityCancellation,
                        changed(value -> serverRespectsRemoteAbilityCancellation = value), true, true)
                        .setTips("es.ability.server_respects_remote_cancellation.tips"),
                new BooleanConfigurator("es.ability.retrigger_instanced_ability",
                        () -> retriggerInstancedAbility, changed(value -> retriggerInstancedAbility = value),
                        false, true)
                        .setTips("es.ability.retrigger_instanced_ability.tips"),
                new BooleanConfigurator("es.ability.replicate_input_directly",
                        () -> replicateInputDirectly, changed(value -> replicateInputDirectly = value),
                        false, true)
                        .setTips("es.ability.replicate_input_directly.tips"));
        father.addConfigurators(advanced);
    }
}
