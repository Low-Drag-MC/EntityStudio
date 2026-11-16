package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * Something drawn that says what it draws in each perspective (doc 67 §6.3): a renderer with its
 * {@link PerspectiveSettings}, or an effect, which is drawn by Photon but still has to say whether it wants the body
 * drawn from inside. A drawn component that is not one draws as Minecraft's own body does: in third person, not from
 * inside in first.
 */
public interface PerspectiveRenderer {

    ThirdPersonRender thirdPersonRender();

    FirstPersonRender firstPersonRender();
}
