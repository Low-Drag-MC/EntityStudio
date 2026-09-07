package com.lowdragmc.entitystudio.core.notify;

/**
 * A notify that hangs something off a bone of the body — Unreal's {@code SocketName} /
 * {@code AttachName} on its sound and particle notifies.
 *
 * <p>The name is a <b>skeleton</b> name: a clip is the skeleton's asset and has to land on every
 * prefab that shares the skeleton, so it cannot name an object of one prefab's tree. Resolved at
 * delivery against the pose the animation instance holds ({@link BoneLocator}); empty means the
 * body itself. The editor reads this to offer a bone from the skeleton tree by drag, and to say
 * when the previewed rig has no such bone.
 */
public interface AttachedNotify {

    /** The joint name; empty for the body. */
    String bone();

    void setBone(String bone);
}
