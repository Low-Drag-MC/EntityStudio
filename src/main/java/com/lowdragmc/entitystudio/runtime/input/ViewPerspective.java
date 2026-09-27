package com.lowdragmc.entitystudio.runtime.input;

/**
 * <b>Where the camera is, as the input layer sees it</b> — Minecraft's {@code CameraType}, named here
 * so that {@code runtime} can hold the answer without naming {@code net.minecraft.client}.
 *
 * <p>The three values are vanilla's F5 cycle and nothing else. Unreal has no equivalent enum, because
 * a view in Unreal is a camera actor and "third person" is a spring arm somebody added; Minecraft
 * makes it a global option with three states, and a framework that pretends otherwise would have to
 * ask every prefab what its camera means. ⚠️ A prefab's own camera <b>follows</b> this option rather
 * than setting it ({@code ESCameraDriver} reads {@code Camera.isDetached()}: an arm reaches out in
 * third person and folds away in first), so this option really is the whole truth about which
 * perspective a player is in.
 *
 * <p>Answered by the machine with the camera, through {@link ActionSource#perspective()} — the same
 * inversion an action's value comes through, for the same reason.
 */
public enum ViewPerspective {

    /**
     * <b>There is no camera on this side.</b> A dedicated server, a headless fixture, a document open
     * in the editor with no world behind it.
     *
     * <p>⚠️ Not "first person by default". A side with no camera that claimed to be in first person
     * would make {@link PerspectiveFilter#FIRST_PERSON} match on a server, which is precisely the
     * place where the author's answer to "which perspective is the player in" is unknowable.
     */
    NONE,

    /** Down the barrel; vanilla does not draw the player at all. */
    FIRST_PERSON,

    /** The camera is behind the body — what an action game means by third person. */
    THIRD_PERSON_BACK,

    /** The mirror view: the camera is in front, looking back at the body. */
    THIRD_PERSON_FRONT;

    public boolean isFirstPerson() {
        return this == FIRST_PERSON;
    }

    /** Either detached view. What "only in third person" means to an author. */
    public boolean isThirdPerson() {
        return this == THIRD_PERSON_BACK || this == THIRD_PERSON_FRONT;
    }
}
