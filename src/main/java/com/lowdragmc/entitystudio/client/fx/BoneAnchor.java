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
public final class BoneAnchor implements FxAnchor {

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

    /**
     * The named bone, else <b>the animated body's own transform</b> — position and orientation both.
     *
     * <p>⚠️⚠️⚠️ The body fallback used to be two different answers depending on where the effect
     * was playing, and one of them threw the orientation away. In a world it was
     * {@code dest.translation(entity centre)} — a pure-translation matrix, so the rotation was not
     * merely the entity's but <b>identity</b>: an attached effect with no bone followed the body
     * around and never turned with it. In a preview, which has no entity, the very same notify took
     * the {@link ObjectAnchor} path and got a full transform. So "attached, no bone" meant one thing
     * while authoring and another in the game, and neither was written down.
     *
     * <p>It is one answer now, and it is Unreal's: {@code GetSocketTransform} with no socket returns
     * the <b>component's</b> transform, rotation included, and a skeletal mesh component's origin is
     * where the body stands rather than its centre. The animated object is that component.
     *
     * <p>⚠️ Two consequences worth knowing before reaching for it: an effect with no bone now turns
     * with the body, and it sits at the body's origin rather than half its height up. Both are what
     * the preview has always shown.
     */
    @Override
    public boolean world(Matrix4f dest, float partialTicks) {
        if (!bone.isEmpty() && bones.boneWorld(bone, dest, partialTicks)) {
            return true;
        }
        if (body != null && ObjectAnchor.worldOf(body, dest, scratch, partialTicks)) {
            return true;
        }
        if (host != null) {
            // nothing animated to ask — a script naming a bone on a body with no tree. The entity's
            // own placement, which at least carries where it is
            Vec3 at = host.getPosition(partialTicks);
            dest.translation((float) at.x, (float) at.y + host.getBbHeight() / 2f, (float) at.z);
            return true;
        }
        return false;
    }

    @Override
    public boolean alive() {
        if (host != null) {
            return !host.isRemoved();
        }
        return body == null || ObjectAnchor.treeAlive(body);
    }
}
