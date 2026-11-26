package com.lowdragmc.entitystudio.core.movement;

/**
 * Which stance a body has room for where it stands — vanilla's {@code canPlayerFitWithinBlocksAndEntitiesWhen}, asked
 * by the legs as they turn the request into a stance ({@code CharacterMoveBlock.observeInput}).
 *
 * <p>Asked inside the simulation, so the stance a body holds under a ceiling (its speed, its tags, what a watcher is
 * told) is reached on every copy from the same state and the same blocks, and a replay asks again where the replay has
 * got to, as it samples the rest of the world. How big a stance's box is belongs to the body ({@code core.movement} does
 * not know what a box is); the runtime answers.
 */
@FunctionalInterface
public interface StanceRoom {

    /**
     * The stance the body can take, asked for {@code wanted}: it, when its box fits; else the largest of crouching and
     * prone that is smaller and fits, vanilla's order; else {@code wanted}, stuck as vanilla would be.
     *
     * @param state the state as it stands, its legs still in the stance they were in
     */
    Stance fit(MoveState state, Stance wanted);
}
