package com.lowdragmc.entitystudio.runtime.input;

/**
 * Which perspectives a context is live in.
 *
 * <p>Coarse on purpose: authors ask "third person only", not "third person from behind but not from in front". A
 * graph that needs the finer answer reads the exact {@link ViewPerspective} (the {@code View Perspective} node).
 *
 * <p>{@link ViewPerspective#NONE} matches only {@link #ANY}: a context filtered to a perspective is not live where
 * there is no camera (a server, a fixture, a client whose window is not up yet). Otherwise the filter would silently
 * mean nothing off-screen.
 */
public enum PerspectiveFilter {

    /** However the player is looking. The default. */
    ANY,

    FIRST_PERSON,

    /** Either detached view — see {@link ViewPerspective#isThirdPerson()}. */
    THIRD_PERSON;

    public boolean matches(ViewPerspective perspective) {
        return switch (this) {
            case ANY -> true;
            case FIRST_PERSON -> perspective.isFirstPerson();
            case THIRD_PERSON -> perspective.isThirdPerson();
        };
    }
}
