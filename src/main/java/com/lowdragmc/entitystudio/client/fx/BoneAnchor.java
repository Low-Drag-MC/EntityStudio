package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * A bone of the body an animation is playing on, by name — Unreal's {@code SocketName}.
 *
 * <p>Resolved in Unreal's order ({@code USkinnedMeshComponent::GetSocketTransform},
 * {@code SkinnedMeshComponent.cpp:3525}): the named bone if the pose knows it, else the body
 * itself — the host entity's centre in a world, the animated object in a preview that has no
 * entity. An empty name goes straight to the body. The name is a <b>skeleton</b> name and not an
 * object: a clip is the skeleton's asset and must land on every prefab that shares the skeleton,
 * and the pose the animation instance holds is what answers, whether or not a joint drives an
 * object in this tree.
 */
public final class BoneAnchor implements EffectAnchor {

    private final BoneLocator bones;
    private final String bone;
    @Nullable
    private final Entity host;
    @Nullable
    private final ESObject body;
    private final Matrix4f scratch = new Matrix4f();

    /**
     * @param bones the pose to ask
     * @param bone  the joint name; empty for the body
     * @param host  the entity the body rides, or null in a preview
     * @param body  the animated object — what a preview falls back to, and what says whether the
     *              tree is still there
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

    @Override
    public boolean world(Matrix4f dest, float partialTicks) {
        if (!bone.isEmpty() && bones.boneWorld(bone, dest, partialTicks)) {
            return true;
        }
        if (host != null) {
            // the body's centre where the body is drawn this frame: the interpolated position, half
            // the height up — the bounding box itself is at the tick's position
            Vec3 at = host.getPosition(partialTicks);
            dest.translation((float) at.x, (float) at.y + host.getBbHeight() / 2f, (float) at.z);
            return true;
        }
        return body != null && ObjectAnchor.worldOf(body, dest, scratch, partialTicks);
    }

    @Override
    public boolean alive() {
        if (host != null) {
            return !host.isRemoved();
        }
        return body == null || ObjectAnchor.treeAlive(body);
    }
}
