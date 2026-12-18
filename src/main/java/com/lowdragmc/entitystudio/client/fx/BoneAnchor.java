package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.util.TransformChain;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * A bone of the body an animation is playing on, by name — Unreal's {@code SocketName}.
 *
 * <p>Resolved in Unreal's order ({@code USkinnedMeshComponent::GetSocketTransform}): the named bone if the pose
 * knows it, else the body itself. An empty name goes straight to the body. The name is a skeleton name, not an
 * object: a clip is the skeleton's asset and must land on every prefab that shares the skeleton, and the pose the
 * animation instance holds is what answers, whether or not a joint drives an object in this tree.
 */
public final class BoneAnchor implements FxAnchor {

    private final BoneLocator bones;
    private final String bone;

    @Nullable
    private final Entity host;

    @Nullable
    private final ESObject body;

    /**
     * @param bones the pose to ask
     * @param bone  the joint name; empty for the body
     * @param host  the entity the body rides, or null in a preview
     * @param body  the animated object — what an anchor with no bone falls back to, in the world as in
     *              a preview, and what says whether the tree is still there
     */
    public BoneAnchor(BoneLocator bones, String bone, @Nullable Entity host, @Nullable ESObject body) {
        this.bones = bones;
        this.bone = bone == null ? "" : bone;
        this.host = host;
        this.body = body;
    }

    public String bone() {
        return bone;
    }

    /**
     * The named bone, else the animated body's own transform, position and orientation both — Unreal's: with no
     * socket {@code GetSocketTransform} returns the component's transform, rotation included, and a skeletal mesh
     * component's origin is where the body stands. The animated object is that component.
     *
     * <p>So an effect with no bone turns with the body and sits at its origin, not half its height up. In a world
     * this used to be a pure translation to the entity's centre, so an attached effect with no bone never turned,
     * while the same notify in a preview got the full transform.
     */
    @Override
    public boolean world(Matrix4f dest, float partialTicks) {
        if (!bone.isEmpty() && bones.boneWorld(bone, dest, partialTicks)) {
            return true;
        }
        if (body != null && ObjectAnchor.worldOf(body, dest, partialTicks)) {
            return true;
        }
        if (host != null) {
            // nothing animated to ask (a script naming a bone on a body with no tree): the entity's centre
            Vec3 at = host.getPosition(partialTicks);
            dest.translation((float) at.x, (float) at.y + host.getBbHeight() / 2f, (float) at.z);
            return true;
        }
        return false;
    }

    /** {@link #world}'s answer, in the same order, as the links that make it. */
    @Override
    public boolean chain(TransformChain dest, float partialTicks) {
        if (!bone.isEmpty() && bones.boneChain(bone, dest, partialTicks)) {
            return true;
        }
        if (body != null && ObjectAnchor.chainOf(body, dest, partialTicks)) {
            return true;
        }
        return FxAnchor.super.chain(dest, partialTicks);
    }

    @Override
    public boolean alive() {
        if (host != null) {
            return !host.isRemoved();
        }
        return body == null || ObjectAnchor.treeAlive(body);
    }
}
