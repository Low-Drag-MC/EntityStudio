package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.FirstPersonRender;
import com.lowdragmc.entitystudio.runtime.prefab.ThirdPersonRender;

/**
 * Which of the three ways a tree can be seen is being drawn (doc 67 §6.3), and so which objects are in it: the
 * objects' own {@link ThirdPersonRender} and {@link FirstPersonRender}, passed down the tree, decide.
 */
public enum PerspectivePass {
    /** Any body as somebody else sees it, and the player's own from behind or in front. */
    THIRD_PERSON,
    /** The player's own body in the level, looked out of. */
    FIRST_PERSON_WORLD,
    /** The player's own body in the pass Minecraft draws its hands in. */
    FIRST_PERSON_LAYER;

    /** Whether an object with these resolved settings is drawn in this pass. */
    public boolean draws(ThirdPersonRender thirdPerson, FirstPersonRender firstPerson) {
        return switch (this) {
            case THIRD_PERSON -> thirdPerson == ThirdPersonRender.DRAW;
            case FIRST_PERSON_WORLD -> firstPerson == FirstPersonRender.WORLD;
            case FIRST_PERSON_LAYER -> firstPerson == FirstPersonRender.LAYER;
        };
    }

    /** Whether this is one of the first-person passes, where a mesh hides what it hides from inside the body. */
    public boolean isFirstPerson() {
        return this != THIRD_PERSON;
    }
}
