package com.lowdragmc.entitystudio.core.notify;

import org.joml.Matrix4f;

/**
 * Where a bone is in the world right now — what a notify that attaches something to a socket asks
 * ({@code MeshComp->GetSocketTransform(SocketName)} in {@code AnimNotify_PlayParticleEffect.cpp:112}).
 *
 * <p>Answered by whoever owns the evaluated pose: the client's animator, a server that evaluates
 * its pose, an editor preview's document tree. A player that has no pose (a dedicated server
 * with pose evaluation off) answers {@link #NONE}, and a notify that needed the bone falls back
 * to the host — the way Unreal's falls back to the component when the socket is missing.
 */
@FunctionalInterface
public interface BoneLocator {

    /**
     * @param bone the joint name, or empty for the host's root
     * @param dest receives the bone's world matrix
     * @return false when the bone is unknown; {@code dest} is then untouched
     */
    boolean boneWorld(String bone, Matrix4f dest);

    /** Knows no bones. */
    BoneLocator NONE = (bone, dest) -> false;
}
