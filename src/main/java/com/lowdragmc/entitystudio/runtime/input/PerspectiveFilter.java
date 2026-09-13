package com.lowdragmc.entitystudio.runtime.input;

/**
 * <b>Which perspectives a context is live in.</b>
 *
 * <p>Coarse on purpose: the question an author asks is "third person only", not "third person from
 * behind but not from in front". A graph that genuinely needs the finer answer reads the exact
 * {@link ViewPerspective} instead (the {@code View Perspective} node), and there is no third place
 * to look.
 *
 * <p>⚠️ <b>{@link ViewPerspective#NONE} matches only {@link #ANY}.</b> A context filtered to a
 * perspective is not live where there is no camera — which is a server, a fixture, or a client whose
 * window has not come up yet. The alternative is a filter that silently means nothing off-screen.
 */
public enum PerspectiveFilter {

    /** However the player is looking. What every context authored before this field existed means. */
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
