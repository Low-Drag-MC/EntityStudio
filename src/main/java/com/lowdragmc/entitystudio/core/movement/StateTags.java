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
 * modifiers, the running layered moves. A queued feature holds nothing until it runs, and a
 * cancelled one holds its tags until the flush that ends it — both as there. Then the legs' stance,
 * which Unreal gets from its stance modifier and this project keeps on the legs.
 *
 * <p>⚠️ Unreal's layered moves answer {@code HasGameplayTag} but never add their tags to the
 * collection ({@code LayeredMove.h:112-118}), so a montage's tag is found by asking and missing from
 * {@code GetGameplayTags} and from every tag event. Here the two agree.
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
        MovementMode mode = modes == null ? null : modes.get(state.modeId);
        if (mode != null && mode.hasGameplayTag(tag, exact)) {
            return true;
        }
        if (state.modifiers.activeHasTag(tag, exact) || state.layered.activeHasTag(tag, exact)) {
            return true;
        }
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        return legs != null && legs.crouching
                && (exact ? MoverTags.IS_CROUCHING.matchesExact(tag) : MoverTags.IS_CROUCHING.matches(tag));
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
    }

    public void copyFrom(StateTags other) {
        modes = other.modes;
        external = other.external;
    }
}
