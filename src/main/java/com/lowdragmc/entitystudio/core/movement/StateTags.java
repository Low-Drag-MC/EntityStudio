package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import org.jetbrains.annotations.Nullable;

/**
 * The tags a body holds — Unreal's {@code UMoverComponent::HasGameplayTagInState} and its collector, in the one place
 * the solver, the modes and the component all ask. Unreal's order: the loose tags added from outside, the mode the
 * state names, the running modifiers, the running layered moves; a queued feature holds nothing until it runs, as
 * there. Then the legs' stance, which Unreal gets from its stance modifier and this project keeps on the legs.
 *
 * <p>Two differences, both deliberate. A cancelled feature holds nothing from the moment it is cancelled; Unreal's
 * keeps its tags until the flush that ends it (cancelling only zeroes the duration). And a kind's own tags are one
 * list both questions read ({@code LayeredMove.kindGameplayTags}): Unreal asks two virtuals that have to agree, and
 * its montage move overrides only {@code HasGameplayTag}, so its tag is found by asking and missing from
 * {@code GetGameplayTags} and every tag event.
 */
public final class StateTags {

    @Nullable
    private ModeTable modes;

    private GameplayTagContainer external = GameplayTagContainer.EMPTY;

    /** The table whose modes the state's mode id names — the solver's, set as each step begins. */
    public void bind(@Nullable ModeTable modes) {
        this.modes = modes;
    }

    /**
     * The tags added from outside the simulation — Unreal's {@code ExternalGameplayTags}. Held by reference, so the
     * component's own container is read as it changes.
     */
    public void external(GameplayTagContainer external) {
        this.external = external == null ? GameplayTagContainer.EMPTY : external;
    }

    public GameplayTagContainer external() {
        return external;
    }

    /** Whether {@code state} holds {@code tag}; {@code exact} wants that very tag, not a child of it. */
    public boolean has(MoveState state, @Nullable GameplayTag tag, boolean exact) {
        if (tag == null || tag.isNone()) {
            return false;
        }
        if (exact ? external.hasTagExact(tag) : external.hasTag(tag)) {
            return true;
        }
        return heldBySimulation(state, tag, exact);
    }

    /**
     * {@link #has} without the tags added from outside: what the simulation gives the body, ChaosMover's
     * {@code UChaosMoverSimulation::HasGameplayTag}.
     *
     * <p>What a rule that changes where the body goes must ask. Every source here is in the state, replicated and
     * rolled back with it; the outside tags are this copy's alone, so a replay would re-run the past with today's, and
     * a server that holds one and a client that does not would simulate two different bodies.
     */
    public boolean heldBySimulation(MoveState state, @Nullable GameplayTag tag, boolean exact) {
        if (tag == null || tag.isNone()) {
            return false;
        }
        if (heldByModeOrFeature(state, tag, exact)) {
            return true;
        }
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        return legs != null && legsHold(legs.crouching, legs.prone, legs.swimming, legs.sprinting, tag, exact);
    }

    /**
     * {@link #heldBySimulation} with the legs standing, crouching or lying prone as {@code stance} says rather than as
     * they are: what the box of a stance the body is not in yet is chosen by, before it is taken ({@link StanceRoom}).
     */
    public boolean heldInStance(MoveState state, Stance stance, @Nullable GameplayTag tag, boolean exact) {
        if (tag == null || tag.isNone()) {
            return false;
        }
        if (heldByModeOrFeature(state, tag, exact)) {
            return true;
        }
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        return legs != null
                && legsHold(
                        stance == Stance.CROUCHING, stance == Stance.PRONE, legs.swimming, legs.sprinting, tag, exact);
    }

    private boolean heldByModeOrFeature(MoveState state, GameplayTag tag, boolean exact) {
        MovementMode mode = modes == null ? null : modes.get(state.modeId);
        return mode != null && mode.hasGameplayTag(tag, exact)
                || state.modifiers.activeHasTag(tag, exact)
                || state.layered.activeHasTag(tag, exact);
    }

    private static boolean legsHold(
            boolean crouching, boolean prone, boolean swimming, boolean sprinting, GameplayTag tag, boolean exact) {
        return crouching && held(MoverTags.IS_CROUCHING, tag, exact)
                || prone && held(MoverTags.IS_PRONE, tag, exact)
                || swimming && held(MoverTags.IS_SWIMMING_STANCE, tag, exact)
                || sprinting && held(MoverTags.IS_SPRINTING, tag, exact);
    }

    /** Whether a tag the body holds answers for {@code asked} — it, or one under it unless {@code exact}. */
    private static boolean held(GameplayTag holds, GameplayTag asked, boolean exact) {
        return exact ? holds.matchesExact(asked) : holds.matches(asked);
    }

    /** Every tag the simulation gives {@code state}, without the external ones — Unreal's collector. */
    public void collect(MoveState state, GameplayTagContainer into) {
        MovementMode mode = modes == null ? null : modes.get(state.modeId);
        if (mode != null) {
            into.addAll(mode.gameplayTags());
        }
        state.modifiers.collectActiveTags(into);
        state.layered.collectActiveTags(into);
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        if (legs != null && legs.crouching) {
            into.add(MoverTags.IS_CROUCHING);
        }
        if (legs != null && legs.prone) {
            into.add(MoverTags.IS_PRONE);
        }
        if (legs != null && legs.swimming) {
            into.add(MoverTags.IS_SWIMMING_STANCE);
        }
        if (legs != null && legs.sprinting) {
            into.add(MoverTags.IS_SPRINTING);
        }
    }

    public void copyFrom(StateTags other) {
        modes = other.modes;
        external = other.external;
    }
}
