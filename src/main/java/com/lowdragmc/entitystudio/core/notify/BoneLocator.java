package com.lowdragmc.entitystudio.core.notify;

import com.lowdragmc.entitystudio.core.util.TransformChain;
import org.joml.Matrix4f;

/**
 * Where a bone is in the world right now — what a notify that attaches something to a socket asks
 * ({@code MeshComp->GetSocketTransform(SocketName)} in {@code UAnimNotify_PlayParticleEffect::SpawnParticleSystem}).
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

    /**
     * The same, as the frame being drawn sees it: an entity is drawn at a position and a
     * body angle interpolated between the last tick and this one, and an effect that reads the
     * tick's own position sits still for the frames of a tick and jumps on the next. {@code 1}
     * is the tick itself — what the two-argument form answers, and all a tick-clock caller needs.
     */
    default boolean boneWorld(String bone, Matrix4f dest, float partialTicks) {
        return boneWorld(bone, dest);
    }

    /**
     * The same, measured from {@code origin} instead of from the level's zero.
     *
     * <p>For a caller that is going to compare the answer against another world position at the
     * size of a hurt box: a float holds a level position to a whole block eleven million blocks
     * out, and no subtraction afterwards puts back what the conversion threw away — the reason a
     * collider is placed from its tree's own position and {@code PrefabInstance.hostToWorld} takes
     * an origin. A locator that owns the host's double position answers exactly; this
     * default, for one that does not, subtracts after the fact and is only as good as the float it
     * started from.
     */
    default boolean boneWorld(
            String bone, Matrix4f dest, float partialTicks, double originX, double originY, double originZ) {
        if (!boneWorld(bone, dest, partialTicks)) {
            return false;
        }
        dest.m30(dest.m30() - (float) originX);
        dest.m31(dest.m31() - (float) originY);
        dest.m32(dest.m32() - (float) originZ);
        return true;
    }

    /**
     * {@link #boneWorld(String, Matrix4f, float)} kept as the links that make it — the body, then each joint down to the
     * bone ({@link TransformChain}) — for a caller that blends two frames of it link by link: a trail sampled between
     * frames. Measured from an origin near the bone ({@link TransformChain#clear(double, double, double)}). A locator
     * that knows no more than the bone's matrix answers it as one link, measured from where it is.
     */
    default boolean boneChain(String bone, TransformChain dest, float partialTicks) {
        Matrix4f world = dest.scratch();
        if (!boneWorld(bone, world, partialTicks)) {
            return false;
        }
        dest.clear(world.m30(), world.m31(), world.m32());
        dest.push(world.setTranslation(0f, 0f, 0f), 0L);
        return true;
    }

    /** Knows no bones. */
    BoneLocator NONE = (bone, dest) -> false;
}
