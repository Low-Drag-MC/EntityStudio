package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboPress;
import com.lowdragmc.entitystudio.core.combo.ComboRules;
import com.lowdragmc.entitystudio.core.combo.ComboStart;
import com.lowdragmc.entitystudio.core.combo.ComboWindows;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.combo.ComboRun;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * The body of an ability with a combo graph (doc 57 §11.4) — runs the graph ({@link ComboRun}) as the ability begins,
 * around the ability's own body, if it has one: that body's graph or Java code runs as it would, and hears each move
 * begin and end ({@code On Combo Move Started / Ended}).
 *
 * <p>What starts the combo: the press that started the ability — its event, by the entry's links — or a move asked for by
 * name ({@link AbilitySystemComponent#tryActivateComboAt}, the move on the event, {@link ComboStart}). A start with
 * neither is cancelled, said once.
 */
final class ComboAbilityBody implements AbilityBody {

    @Nullable
    private final AbilityBody inner;

    private final String graphRef;

    @Nullable
    private ComboRun combo;
    /**
     * What this run has spent of the ability's own commit, whoever spent it: the combo as its first move starts, or the
     * ability's own code — a whole Commit Ability or either half, in its Activate Ability or later. Its graph may have
     * been written to commit by itself, which a combo ability once had to: a half already made is not made again while
     * the combo goes — asked, it passes; applied, nothing more is put on — so it is paid once, and the graph's own
     * commit still succeeds rather than being refused by the cooldown the combo started. Forgotten as the run ends.
     */
    private boolean costPaid;

    private boolean cooldownStarted;

    ComboAbilityBody(@Nullable AbilityBody inner, String graphRef) {
        this.inner = inner;
        this.graphRef = graphRef;
    }

    /** The combo going, or null before it begins. */
    @Nullable
    ComboRun run() {
        return combo;
    }

    @Nullable
    private static ComboGraph graph(AbilitySystemComponent system, String ref) {
        return GameplayAssets.get(ESAssetKinds.COMBO_GRAPH, system, ref);
    }

    @Override
    public boolean hasEntry() {
        return true;
    }

    @Override
    public void bind(AbilityActivation run) {
        if (inner != null) {
            inner.bind(run);
        }
    }

    @Override
    public void onGiveAbility(AbilityActivation instance) {
        if (inner != null) {
            inner.onGiveAbility(instance);
        }
    }

    @Override
    public void onRemoveAbility(AbilityActivation instance) {
        if (inner != null) {
            inner.onRemoveAbility(instance);
        }
    }

    /**
     * The ability's own body first — its Activate Ability may set up what its move events read — then the combo, which
     * commits the ability as its first move starts: the half of it that body has not already made, nothing if it made
     * both.
     */
    @Override
    public void onActivate(AbilityActivation run) {
        costPaid = false;
        cooldownStarted = false;
        if (inner != null && inner.hasEntry()) {
            inner.onActivate(run);
        }
        if (run.hasEnded()) {
            return;
        }
        AbilitySystemComponent system = run.system();
        ComboGraph graph = graph(system, graphRef);
        if (graph == null) {
            WarnOnce.warn(
                    "combo-no-graph-" + run.spec().def().id() + "-" + graphRef,
                    "the ability '{}' names the combo graph '{}', which its library does not have; it does nothing",
                    run.spec().def().id(),
                    graphRef);
            run.cancelAbility();
            return;
        }
        GameplayEventData event = run.event();
        boolean commits = !(costPaid && cooldownStarted);
        if (event != null && event.optionalObject() instanceof ComboStart start) {
            combo = ComboRun.startedAt(run, graph, start.move(), commits);
        } else if (event != null && !event.tag().isNone()) {
            combo = ComboRun.startedBy(run, graph, pressOf(event), commits);
        } else {
            WarnOnce.warn(
                    "combo-no-start-" + run.spec().def().id(),
                    "the combo ability '{}' was started with no press and no move — started by a press its graph takes, or "
                            + "at a move with Try Activate Combo At; it does nothing",
                    run.spec().def().id());
            run.cancelAbility();
            return;
        }
        run.beginTask(combo);
    }

    /**
     * What started it: a press of the event's tag — what a gameplay event is — unless the event carries the input itself,
     * as a start by an input tag does (its tag taken exactly; for a release, held so long).
     */
    static ComboPress pressOf(GameplayEventData event) {
        return event.optionalObject() instanceof ComboPress press
                ? new ComboPress(event.tag(), press.timing(), press.heldSeconds(), press.exact())
                : ComboPress.press(event.tag());
    }

    /**
     * Whether {@code input} starts a move from the entry — a link for it, or for a tag above it, may be taken now.
     */
    static boolean startsSomething(
            AbilitySystemComponent system, AbilitySpec grant, ComboGraph graph, ComboPress input) {
        return ComboRules.decide(
                        graph,
                        null,
                        0f,
                        ComboWindows.NONE,
                        input,
                        link -> ComboRun.takeable(system, grant, graph, link),
                        0f)
                .goesOn();
    }

    /** Whether the entry has a link for {@code input} at all, takeable now or not (on cooldown). */
    static boolean entryHasLinkFor(ComboGraph graph, ComboPress input) {
        return ComboRules.decide(graph, null, 0f, ComboWindows.NONE, input, link -> true, 0f)
                .goesOn();
    }

    /**
     * An event starts it only when the entry has a way it may take for it now — or, asked to start at a move
     * ({@link ComboStart}), when the graph has the move and it is off cooldown and affordable — and its own body agrees.
     */
    @Override
    public boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
        AbilitySystemComponent system = run.system();
        ComboGraph graph = graph(system, graphRef);
        if (graph == null || payload == null) {
            return false;
        }
        boolean starts = false;
        if (payload.optionalObject() instanceof ComboStart start) {
            var move = graph.moveNamed(start.move());
            starts = move != null && ComboRun.startable(system, run.spec(), move);
        } else {
            starts = startsSomething(system, run.spec(), graph, pressOf(payload));
        }
        return starts && (inner == null || inner.shouldRespondToEvent(run, payload));
    }

    @Override
    public boolean asksAboutEvents() {
        return true;
    }

    @Override
    public boolean canActivateAbility(AbilityActivation instance, GameplayTagContainer relevantTags) {
        return inner == null || inner.canActivateAbility(instance, relevantTags);
    }

    @Override
    public boolean asksCanActivate() {
        return inner != null && inner.asksCanActivate();
    }

    @Override
    public boolean doesAbilitySatisfyTagRequirements(
            AbilityActivation instance,
            @Nullable GameplayTagContainer sourceTags,
            @Nullable GameplayTagContainer targetTags,
            @Nullable GameplayTagContainer optionalRelevantTags) {
        return inner == null
                ? AbilityBody.super.doesAbilitySatisfyTagRequirements(
                        instance, sourceTags, targetTags, optionalRelevantTags)
                : inner.doesAbilitySatisfyTagRequirements(instance, sourceTags, targetTags, optionalRelevantTags);
    }

    /** Whether the combo of this run is going — while it does, a half of the commit already made is not made again. */
    private boolean going() {
        return combo != null && combo.isGoing();
    }

    @Override
    public boolean checkCooldown(AbilityActivation instance, @Nullable GameplayTagContainer optionalRelevantTags) {
        if (cooldownStarted && going()) {
            return true; // this run's own cooldown, started already: no refusal of its own commit
        }
        return inner == null
                ? AbilityBody.super.checkCooldown(instance, optionalRelevantTags)
                : inner.checkCooldown(instance, optionalRelevantTags);
    }

    @Override
    public void applyCooldown(AbilityActivation run) {
        if (cooldownStarted && going()) {
            return;
        }
        if (inner == null) {
            AbilityBody.super.applyCooldown(run);
        } else {
            inner.applyCooldown(run);
        }
        cooldownStarted = true;
    }

    @Override
    public boolean checkCost(AbilityActivation instance, @Nullable GameplayTagContainer optionalRelevantTags) {
        if (costPaid && going()) {
            return true;
        }
        return inner == null
                ? AbilityBody.super.checkCost(instance, optionalRelevantTags)
                : inner.checkCost(instance, optionalRelevantTags);
    }

    @Override
    public void applyCost(AbilityActivation run) {
        if (costPaid && going()) {
            return;
        }
        if (inner == null) {
            AbilityBody.super.applyCost(run);
        } else {
            inner.applyCost(run);
        }
        costPaid = true;
    }

    @Override
    @Nullable
    public GameplayTagContainer getCooldownTags(AbilityActivation instance) {
        return inner == null ? AbilityBody.super.getCooldownTags(instance) : inner.getCooldownTags(instance);
    }

    @Override
    @Nullable
    public EffectDef getCooldownGameplayEffect(AbilityActivation instance) {
        return inner == null
                ? AbilityBody.super.getCooldownGameplayEffect(instance)
                : inner.getCooldownGameplayEffect(instance);
    }

    @Override
    @Nullable
    public EffectDef getCostGameplayEffect(AbilityActivation instance) {
        return inner == null
                ? AbilityBody.super.getCostGameplayEffect(instance)
                : inner.getCostGameplayEffect(instance);
    }

    /** The move playing ends first — its tags given back, its end told — then the ability's own On End. */
    @Override
    public void onEnd(AbilityActivation run, boolean cancelled) {
        if (combo != null) {
            combo.abilityEnding();
        }
        if (inner != null) {
            inner.onEnd(run, cancelled);
        }
        costPaid = false;
        cooldownStarted = false;
    }

    @Override
    public void onCommitExecute(AbilityActivation run) {
        if (inner != null) {
            inner.onCommitExecute(run);
        }
    }

    @Override
    public void editSpecValues(AbilityActivation run, EffectSpec spec) {
        if (inner != null) {
            inner.editSpecValues(run, spec);
        }
    }

    @Override
    public void applyAbilityTagsToGameplayEffectSpec(
            AbilityActivation run, EffectSpec spec, @Nullable AbilitySpec grant) {
        if (inner == null) {
            AbilityBody.super.applyAbilityTagsToGameplayEffectSpec(run, spec, grant);
        } else {
            inner.applyAbilityTagsToGameplayEffectSpec(run, spec, grant);
        }
    }

    @Override
    public void onWaitingForConfirmInputBegin(AbilityActivation run) {
        if (inner != null) {
            inner.onWaitingForConfirmInputBegin(run);
        }
    }

    @Override
    public void onWaitingForConfirmInputEnd(AbilityActivation run) {
        if (inner != null) {
            inner.onWaitingForConfirmInputEnd(run);
        }
    }

    @Override
    public void onComboMoveStarting(AbilityActivation run, String move, String from) {
        if (inner != null) {
            inner.onComboMoveStarting(run, move, from);
        }
    }

    @Override
    public void onComboMoveStarted(AbilityActivation run, String move, String from) {
        if (inner != null) {
            inner.onComboMoveStarted(run, move, from);
        }
    }

    @Override
    public void onComboMoveNotify(AbilityActivation run, String move, String notify) {
        if (inner != null) {
            inner.onComboMoveNotify(run, move, notify);
        }
    }

    @Override
    public void onComboMoveEnded(AbilityActivation run, String move, boolean interrupted) {
        if (inner != null) {
            inner.onComboMoveEnded(run, move, interrupted);
        }
    }

    @Override
    public void onInputPressed(AbilityActivation run) {
        if (inner != null) {
            inner.onInputPressed(run);
        }
    }

    @Override
    public void onInputReleased(AbilityActivation run) {
        if (inner != null) {
            inner.onInputReleased(run);
        }
    }

    @Override
    public boolean onCustomScriptEvent(AbilityActivation run, String name, Map<String, Object> args) {
        return inner != null && inner.onCustomScriptEvent(run, name, args);
    }

    @Override
    public void resume(AbilityActivation run, NodeModel node, @Nullable Object extra) {
        if (inner != null) {
            inner.resume(run, node, extra);
        }
    }

    @Override
    public void resumeNow(AbilityActivation run, NodeModel node, @Nullable Object extra) {
        if (inner != null) {
            inner.resumeNow(run, node, extra);
        }
    }

    @Override
    @Nullable
    public EsScriptRunner runner() {
        return inner == null ? null : inner.runner();
    }

    @Override
    @Nullable
    public GameplayAbility written() {
        return inner == null ? null : inner.written();
    }
}
