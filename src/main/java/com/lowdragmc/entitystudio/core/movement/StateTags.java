package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The tags a body holds</b> — Unreal's {@code UMoverComponent::HasGameplayTagInState}
 * ({@code MoverComponent.cpp:693-742}) and its collector ({@code :3010-3032}), in the one place the
 * solver, the modes and the component all ask.
 *
 * <p>Unreal's order: the loose tags added from outside, the mode the state names, the running
 * modifiers, the running layered moves. A queued feature holds nothing until it runs, as there. Then
 * the legs' stance, which Unreal gets from its stance modifier and this project keeps on the legs.
 *
 * <p>⚠️ Two differences, both deliberate. A cancelled feature holds nothing from the moment it is
 * cancelled — Unreal's keeps its tags until the flush that ends it ({@code MovementModifier.cpp:
 * 145-152} only zeroes the duration). And a kind's own tags are one list that both questions read
 * ({@code LayeredMove.kindGameplayTags}): Unreal asks two virtuals that have to agree, and its
 * montage move overrides only {@code HasGameplayTag} ({@code AnimRootMotionLayeredMove.cpp:126-132}),
 * so its tag is found by asking and missing from {@code GetGameplayTags} and every tag event.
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
     * The tags added from outside the simulation — Unreal's {@code ExternalGameplayTags}. Held by
     * reference, so the component's own container is read as it changes.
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
     * {@link #has} without the tags added from outside — what the <b>simulation</b> gives the body:
     * ChaosMover's {@code UChaosMoverSimulation::HasGameplayTag} ({@code ChaosMoverSimulation.cpp:
     * 1431-1463}).
     *
     * <p>⚠️ What a rule that changes where the body goes must ask. Every source here is in the state,
     * so it is replicated and rolled back with it; the outside tags are this copy's alone and are not,
     * so a replay would re-run the past with today's — and a server that holds one and a client that
     * does not simulate two different bodies.
     */
    public boolean heldBySimulation(MoveState state, @Nullable GameplayTag tag, boolean exact) {
        if (tag == null || tag.isNone()) {
            return false;
        }
        MovementMode mode = modes == null ? null : modes.get(state.modeId);
        if (mode != null && mode.hasGameplayTag(tag, exact)) {
            return true;
        }
        if (state.modifiers.activeHasTag(tag, exact) || state.layered.activeHasTag(tag, exact)) {
            return true;
        }
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        return legs != null
                && (legs.crouching && held(MoverTags.IS_CROUCHING, tag, exact)
                        || legs.prone && held(MoverTags.IS_PRONE, tag, exact));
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
    }

    public void copyFrom(StateTags other) {
        modes = other.modes;
        external = other.external;
    }
}
