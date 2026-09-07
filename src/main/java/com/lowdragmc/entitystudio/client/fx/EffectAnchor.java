package com.lowdragmc.entitystudio.client.fx;

import org.joml.Matrix4f;

/**
 * <b>Where an effect is, and whether that place still exists.</b>
 *
 * <p>The one question an attached effect asks every frame, separated from who is asking it. A
 * notify anchors to a bone by name ({@link BoneAnchor}); a component anchors to the object it sits
 * on ({@link ObjectAnchor}); a script may anchor to either. The executor that follows the anchor
 * ({@link AnchoredEffectExecutor}) knows none of that — it composes the notify's offset onto
 * whatever matrix comes back and moves the FX root there, which is the whole of Unreal's
 * {@code AttachToComponent(MeshComp, SocketName)} as seen from the particle system.
 *
 * <p>Answers are in <b>level space</b> when the tree rides an entity and in <b>tree space</b> in an
 * editor preview, whose tree rides nothing and whose tree space is the scene's world — the same
 * convention {@code PoseBoneLocator} keeps, and the same one the particles are drawn in.
 */
public interface EffectAnchor {

    /**
     * The anchor's world matrix — position, orientation and scale of the thing the effect hangs
     * from. False when there is nowhere: the bone is not in this rig and there is no body to fall
     * back to. {@code dest} is left as it was in that case.
     */
    boolean world(Matrix4f dest);

    /**
     * Whether what this is anchored to still exists. An attached effect ends when it stops being
     * true — as Unreal's attached component goes with its actor.
     */
    boolean alive();
}
