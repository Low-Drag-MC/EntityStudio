package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.FirstPersonRender;
import com.lowdragmc.entitystudio.runtime.prefab.PerspectiveRenderer;
import com.lowdragmc.entitystudio.runtime.prefab.ThirdPersonRender;

/**
 * Which of the three ways a tree can be seen is being drawn (doc 67 §6.3), and so which renderers are in it: each
 * renderer's own settings decide ({@link PerspectiveRenderer}).
 */
public enum PerspectivePass {
    /** Any body as somebody else sees it, and the player's own from behind or in front. */
    THIRD_PERSON,
    /** The player's own body in the level, looked out of. */
    FIRST_PERSON_WORLD,
    /** The player's own body in the pass Minecraft draws its hands in. */
    FIRST_PERSON_LAYER;

    /** Whether a renderer with these settings is drawn in this pass. */
    public boolean draws(ThirdPersonRender thirdPerson, FirstPersonRender firstPerson) {
        return switch (this) {
            case THIRD_PERSON -> thirdPerson == ThirdPersonRender.DRAW;
            case FIRST_PERSON_WORLD -> firstPerson == FirstPersonRender.WORLD;
            case FIRST_PERSON_LAYER -> firstPerson == FirstPersonRender.LAYER;
        };
    }

    /**
     * Whether {@code component} is drawn in this pass: by its own settings, or, for a drawn component with none (one a
     * mod registered a drawer for), as Minecraft draws a body, in third person only.
     */
    public boolean draws(ESComponent component) {
        if (component instanceof PerspectiveRenderer renderer) {
            return draws(renderer.thirdPersonRender(), renderer.firstPersonRender());
        }
        return this == THIRD_PERSON;
    }

    /** Whether this is one of the first-person passes, where a mesh hides what it hides from inside the body. */
    public boolean isFirstPerson() {
        return this != THIRD_PERSON;
    }
}
