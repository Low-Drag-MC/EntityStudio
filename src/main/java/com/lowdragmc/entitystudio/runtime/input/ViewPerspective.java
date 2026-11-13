package com.lowdragmc.entitystudio.runtime.input;

/**
 * Where the camera is, as the input layer sees it — Minecraft's {@code CameraType}, named here so {@code runtime} can
 * hold it without naming {@code net.minecraft.client}.
 *
 * <p>The values beyond {@link #NONE} are vanilla's F5 cycle. Unreal has no such enum (a view there is a camera actor,
 * third person a spring arm someone added); Minecraft makes it a global option. A prefab's own camera follows this
 * option rather than setting it ({@code ESCameraDriver} reads {@code Camera.isDetached()}), so it is the whole truth
 * about which perspective a player is in.
 *
 * <p>Answered by the machine with the camera, through {@link ActionSource#perspective()}.
 */
public enum ViewPerspective {

    /**
     * No camera on this side: a dedicated server, a headless fixture, an editor document with no world.
     *
     * <p>Not "first person by default": that would make {@link PerspectiveFilter#FIRST_PERSON} match on a server,
     * where the perspective is unknowable.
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

    /** Either detached view: what "only in third person" means to an author. */
    public boolean isThirdPerson() {
        return this == THIRD_PERSON_BACK || this == THIRD_PERSON_FRONT;
    }
}
