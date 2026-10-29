package com.lowdragmc.entitystudio.runtime.ability.combo;

import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboLink;
import com.lowdragmc.entitystudio.core.combo.ComboMove;
import com.lowdragmc.entitystudio.core.combo.ComboRules;
import com.lowdragmc.entitystudio.core.combo.ComboWindows;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>One run of a combo graph</b> (doc 57 §11.4) — the moves an ability plays one after another as presses come in: the
 * first chosen by what started it, each next by {@link ComboRules} from the press, the move playing and where its montage
 * is. The ability does not end between moves; it ends when the last one ends with nothing pressed after it, or something
 * cuts the combo short (a block, a dodge, walking out of a recovery, its own montage stopped by another).
 *
 * <p>What a move does as it starts, beside playing its montage — in this order: the abilities it cancels go, its montage
 * plays, its cooldown and its start effects go on the body, it takes the tags it holds while it plays, and the ability's
 * own graph hears {@code On Combo Move Started}. As it ends — the next move taking over, the combo ending — it gives back
 * the tags and the graph hears {@code On Combo Move Ended}.
 *
 * <p>A press taken before the playing move's cancel point waits for it ({@code pending}) — the first such press; one
 * after it while it waits does nothing, as the first press of a queued combo wins.
 *
 * <p>⚠️ Ours: Unreal's Gameplay Ability System has no combo system (doc 33 §34).
 */
public final class ComboRun implements AbilityTask {

    public static final String INSTANCE_NAME = "Combo";

    private final AbilityActivation run;
    private final ComboGraph graph;
    /** The input that started it, or null when it was started at a move by name. */
    @Nullable
    private final GameplayTag startedBy;
    @Nullable
    private final String startAt;

    @Nullable
    private ComboMove move;
    @Nullable
    private MontageInstance play;
    @Nullable
    private MontagePlayer player;
    @Nullable
    private MontageListener listener;
    @Nullable
    private ComboLink pending;
    /** The playing move's held tags, as taken — given back exactly, however the move ends. */
    private final List<GameplayTag> held = new ArrayList<>(0);
    @Nullable
    private Subscription cancelled;
    private boolean going;
    /** Set while a move is being started, so the old play's end it causes is not taken for the combo's. */
    private boolean switching;
    /** How many moves have been started — what tells a start that another began from inside it ({@link #startMove}). */
    private int starts;

    private ComboRun(AbilityActivation run, ComboGraph graph, @Nullable GameplayTag startedBy, @Nullable String startAt) {
        this.run = run;
        this.graph = graph;
        this.startedBy = startedBy;
        this.startAt = startAt;
    }

    /** A run started by a press of {@code input} — at the entry's first link for it that may be taken. */
    public static ComboRun startedBy(AbilityActivation run, ComboGraph graph, GameplayTag input) {
        return new ComboRun(run, graph, input, null);
    }

    /** A run started at the move named {@code move} — an AI's choice, as its brain picks the move rather than a key. */
    public static ComboRun startedAt(AbilityActivation run, ComboGraph graph, String move) {
        return new ComboRun(run, graph, null, move);
    }

    @Override
    public String instanceName() {
        return INSTANCE_NAME;
    }

    @Override
    public String debugString() {
        return "Combo: " + (move == null ? "-" : move.name() + " @ " + String.format(java.util.Locale.ROOT, "%.2f",
                position())) + (pending == null ? "" : " → " + nameOf(pending.to()));
    }

    @Override
    public void activate() {
        going = true;
        cancelled = run.onGameplayAbilityCancelled.add(cancel -> stopOwnMontage());
        ComboMove first;
        if (startAt != null) {
            first = graph.moveNamed(startAt);
            if (first == null) {
                WarnOnce.warn("combo-no-move-" + run.spec().def().id() + "-" + startAt,
                        "the combo of '{}' was asked to start at '{}', which its graph has no move called",
                        run.spec().def().id(), startAt);
            } else if (onCooldown(first)) {
                first = null;
            }
        } else {
            ComboRules.Decision entry = decide(startedBy);
            first = entry.goesOn() ? graph.move(entry.link().to()) : null;
        }
        if (first == null) {
            end(true, false);
            return;
        }
        startMove(first);
    }

    // ---- what it is doing ----

    /** Whether it is still going — a move playing, the ability not ended. */
    public boolean isGoing() {
        return going;
    }

    /** The move playing, or null. */
    @Nullable
    public ComboMove move() {
        return move;
    }

    /** The move a press is waiting at the cancel point to go on to, or null. */
    @Nullable
    public ComboMove pendingMove() {
        return pending == null ? null : graph.move(pending.to());
    }

    /** Where the playing move's montage is, seconds; 0 with none. */
    public float position() {
        return play == null ? 0f : play.position();
    }

    public ComboGraph graph() {
        return graph;
    }

    // ---- what it is told ----

    /**
     * <b>A press</b> of {@code input} — the gameplay event it sent, taken by the run going rather than starting the ability
     * again: goes on now, waits for the cancel point, or does nothing ({@link ComboRules}).
     *
     * @return whether it went on, or will at the cancel point
     */
    public boolean press(GameplayTag input) {
        if (!going || move == null || pending != null) {
            return false;
        }
        ComboRules.Decision decision = decide(input);
        switch (decision.kind()) {
            case NOW -> {
                go(decision.link());
                return true;
            }
            case AT_CANCEL -> {
                pending = decision.link();
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    /**
     * <b>Goes on to the move named {@code name} now</b> — an AI's choice made while the combo goes, as {@link #startedAt}
     * is one made before. Not if the move is on cooldown.
     *
     * @return whether it went on
     */
    public boolean goTo(String name) {
        ComboMove next = going ? graph.moveNamed(name) : null;
        if (next == null || onCooldown(next)) {
            return false;
        }
        pending = null;
        startMove(next);
        return true;
    }

    @Override
    public boolean isTickingTask() {
        return true;
    }

    /** The waiting press goes on at the cancel point. */
    @Override
    public void tickTask(float deltaSeconds) {
        if (going && pending != null && move != null && play != null && play.position() >= move.cancelAt()) {
            go(pending);
        }
    }

    // ---- moves ----

    private ComboRules.Decision decide(@Nullable GameplayTag input) {
        if (input == null) {
            return ComboRules.Decision.NONE;
        }
        Montage montage = play == null ? null : play.montage();
        ComboWindows windows = montage == null ? ComboWindows.NONE : ComboWindows.of(montage);
        return ComboRules.decide(graph, move, position(), windows, input, this::takeable, 0f);
    }

    private boolean takeable(ComboLink link) {
        return takeable(run.system(), graph, link);
    }

    private boolean onCooldown(ComboMove move) {
        return onCooldown(run.system(), move);
    }

    /** Whether a link may be taken on {@code system}'s body: what it holds meets its requirements, its move off cooldown. */
    public static boolean takeable(AbilitySystemComponent system, ComboGraph graph, ComboLink link) {
        ComboMove to = graph.move(link.to());
        return to != null && link.requirements().met(system.ownedTags()) && !onCooldown(system, to);
    }

    /** Whether {@code system}'s body holds a tag the move's cooldown effect grants. */
    public static boolean onCooldown(AbilitySystemComponent system, ComboMove move) {
        String ref = move.cooldownEffect();
        if (ref == null || ref.isEmpty()) {
            return false;
        }
        GameplayTagContainer cooling = AbilitySystemComponent.cooldownTagsOf(
                GameplayAssets.get(ESAssetKinds.EFFECT, system, ref));
        return cooling != null && !cooling.isEmpty() && system.hasAny(cooling);
    }

    private void go(ComboLink link) {
        ComboMove next = graph.move(link.to());
        pending = null;
        if (next != null) {
            startMove(next);
        }
    }

    /**
     * Starts {@code next}. ⚠️ Every step may end this run or start another move from inside it — the ability's code
     * hearing the last move end (an End Ability, a Try Activate Combo At), what the move cancels, what its effects set off —
     * so the run is asked after each whether it is still this start's to go on with ({@link #starts}).
     */
    private void startMove(ComboMove next) {
        AbilitySystemComponent system = run.system();
        int start = ++starts;
        ComboMove previous = move;
        if (previous != null) {
            // let go before anything else is told: what hears it may end the run, which must not end this move again
            move = null;
            play = null;
            unlisten();
            letGoOf(previous, false);
            if (!stillStarting(start)) {
                return;
            }
        }
        if (!next.cancelAbilitiesWithTag().isEmpty()) {
            system.cancelAbilities(next.cancelAbilitiesWithTag(), null, run);
            if (!stillStarting(start)) {
                return;   // what it cancelled took this run with it
            }
        }
        unlisten();
        switching = true;
        MontagePlays.Played played;
        try {
            played = system.playMontage(run, MontagePlays.blueprintOf(system.owner()), next.montage(), next.playRate(),
                    null, 0f, true, 0, RootMotionMix.DEFAULT, "Combo");
        } finally {
            switching = false;
        }
        MontagePlayer on = played.player();
        MontageInstance instance = on == null || !played.played() ? null : on.instance(played.instanceId());
        if (instance == null) {
            WarnOnce.warn("combo-no-montage-" + run.spec().def().id() + "-" + next.name(),
                    "the combo of '{}' could not play the montage '{}' of its move '{}'; the combo ends",
                    run.spec().def().id(), next.montage(), next.name());
            end(true, false);
            return;
        }
        move = next;
        play = instance;
        player = on;
        listen(instance.instanceId());
        // the tags first: what the effects set off may end the run, which then gives back exactly what is held
        for (GameplayTag tag : next.ownedTags()) {
            system.addLooseTag(tag);
            held.add(tag);
        }
        EffectDef cooldown = effect(next.cooldownEffect());
        if (cooldown != null) {
            run.applyGameplayEffectToOwner(cooldown, run.level(), 1);
            if (!stillStarting(start)) {
                return;
            }
        }
        for (String ref : next.startEffects()) {
            EffectDef effect = effect(ref);
            if (effect != null) {
                run.applyGameplayEffectToOwner(effect, run.level(), 1);
                if (!stillStarting(start)) {
                    return;
                }
            }
        }
        run.comboMoveStarted(next.name(), previous == null ? "" : previous.name());
    }

    /** Whether the run still goes and no other move has been started since start {@code start} began. */
    private boolean stillStarting(int start) {
        return going && starts == start;
    }

    /** Gives back what the move holds and tells the ability's graph it ended. */
    private void letGoOf(ComboMove ending, boolean interrupted) {
        for (GameplayTag tag : held) {
            run.system().removeLooseTag(tag);
        }
        held.clear();
        run.comboMoveEnded(ending.name(), interrupted);
    }

    @Nullable
    private EffectDef effect(@Nullable String ref) {
        return ref == null || ref.isEmpty() ? null : GameplayAssets.get(ESAssetKinds.EFFECT, run.system(), ref);
    }

    @Nullable
    private String nameOf(java.util.UUID id) {
        ComboMove found = graph.move(id);
        return found == null ? null : found.name();
    }

    // ---- its montage ----

    private void listen(int id) {
        MontagePlayer on = player;
        if (on == null) {
            return;
        }
        listener = new MontageListener() {
            /**
             * ⚠️ Cut short by another play, the combo is over at once — not when the blend out ends: its playhead goes on
             * through the blend out, and a press or a waiting move taken then would play over what cut it (as Play
             * Montage And Wait ends its task on the cut, Unreal's aggressive end).
             */
            @Override
            public void onMontageBlendingOut(MontageInstance instance, boolean interrupted) {
                if (instance.instanceId() != id || !interrupted || play != instance) {
                    return;
                }
                // as Play Montage And Wait lets an ability go as the one animating once its play is cut
                if (run.currentMontagePlay() == play) {
                    run.system().clearAnimatingAbility(run);
                }
                if (!switching) {
                    playEnded(true);
                }
            }

            @Override
            public void onMontageEnded(Montage montage, String assetRef, int instanceId, boolean interrupted) {
                if (instanceId == id && !switching) {
                    playEnded(interrupted);
                }
            }
        };
        on.addListener(listener);
    }

    private void unlisten() {
        if (listener != null && player != null) {
            player.removeListener(listener);
        }
        listener = null;
    }

    /**
     * The playing move's montage ended: played out, the press waiting goes on (its cancel point at or past the end) or the
     * combo is over; cut short by something else, the combo is over — the move told it was cut short.
     */
    private void playEnded(boolean interrupted) {
        if (!going) {
            return;
        }
        if (!interrupted && pending != null) {
            go(pending);
            return;
        }
        end(false, interrupted);
    }

    /**
     * Stops its own montage while it is still the body's — as the ability is cancelled, or ended by something else: Play
     * Montage And Wait's stop as its ability ends ({@code bStopWhenAbilityEnds}), so its blows do not play on with no
     * ability.
     */
    private void stopOwnMontage() {
        AbilitySystemComponent system = run.system();
        if (play != null && system.getAnimatingAbility() == run && play.assetRef().equals(system.getCurrentMontage())) {
            unlisten();
            system.currentMontageStop();
        }
    }

    /**
     * The combo is over: what the move held given back, and the ability ended — cancelled when it never began.
     *
     * @param interrupted whether the move was cut short by another play, rather than playing out
     */
    private void end(boolean cancel, boolean interrupted) {
        if (!going) {
            return;
        }
        going = false;
        pending = null;
        unlisten();
        ComboMove ending = move;
        if (ending != null) {
            letGoOf(ending, interrupted);
        }
        if (cancel) {
            run.cancelAbility();
        } else {
            run.endAbility();
        }
    }

    /**
     * <b>The ability is ending under it</b> — cancelled, or ended by something else (walked out of a recovery, its own code's
     * End Ability): its montage stopped while still the body's, what the move held given back and the ability's own code
     * told the move was cut short. From the ability's end, before its own {@code On End}: the move ends, then the ability —
     * and while its code may still run, which it may not once its waits are swept.
     */
    public void abilityEnding() {
        if (!going) {
            unlisten();
            return;
        }
        going = false;
        pending = null;
        stopOwnMontage();
        unlisten();
        ComboMove ending = move;
        if (ending != null) {
            letGoOf(ending, true);
        }
    }

    /** Let go of as the run sweeps its waits — whatever {@link #abilityEnding} has not already given back. */
    @Override
    public void cancel() {
        if (cancelled != null) {
            cancelled.close();
            cancelled = null;
        }
        abilityEnding();
    }
}
