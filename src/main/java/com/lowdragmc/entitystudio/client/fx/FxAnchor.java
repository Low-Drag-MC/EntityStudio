package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.core.util.TransformChain;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Where an effect is, and whether that place still exists.
 *
 * <p>A notify anchors to a bone by name ({@link BoneAnchor}); a component anchors to the object it sits on
 * ({@link ObjectAnchor}); a script may anchor to either. The executor that follows the anchor
 * ({@link PhotonFxExecutor}) knows none of that: it composes the offset onto whatever matrix comes back and moves the
 * FX root there, which is the whole of Unreal's {@code AttachToComponent(MeshComp, SocketName)} as seen from the
 * particle system.
 *
 * <p>Answers are in level space when the tree rides an entity and in tree space in an editor preview, whose tree
 * rides nothing and whose tree space is the scene's world — the convention {@code PoseBoneLocator} keeps, and the one
 * the particles are drawn in.
 *
 * <p>Asked per frame with the frame's {@code partialTicks}, so it lands where the body is drawn (interpolated between
 * ticks), not where the tick left it; anchored at the tick, an effect sits still for three frames and jumps on the
 * fourth.
 */
public interface FxAnchor {

    /**
     * The anchor's world matrix — position, orientation and scale of the thing the effect hangs
     * from — as the frame being drawn sees it. False when there is nowhere: the bone is not in
     * this rig and there is no body to fall back to. {@code dest} is left as it was in that case.
     *
     * @param partialTicks how far the frame is into the current tick, {@code [0, 1]}; {@code 1}
     *                     is the tick itself
     */
    boolean world(Matrix4f dest, float partialTicks);

    /** {@link #world(Matrix4f, float)} at the tick itself. */
    default boolean world(Matrix4f dest) {
        return world(dest, 1f);
    }

    /**
     * {@link #world(Matrix4f, float)} kept as the links that make it — the body, then each object and joint down to the
     * anchor ({@link TransformChain}) — so two frames of it blend link by link, on the arc a swing makes rather than the
     * chord across it. Measured from an origin near the anchor ({@link TransformChain#clear(double, double, double)}):
     * the last matrix moved by the origin is what {@code world} answers. An anchor that knows no more answers one link,
     * measured from where it is.
     */
    default boolean chain(TransformChain dest, float partialTicks) {
        Matrix4f world = dest.scratch();
        if (!world(world, partialTicks)) {
            return false;
        }
        dest.clear(world.m30(), world.m31(), world.m32());
        dest.push(world.setTranslation(0f, 0f, 0f), 0L);
        return true;
    }

    /**
     * Whether what this is anchored to still exists. An attached effect ends when it stops being
     * true — as Unreal's attached component goes with its actor.
     */
    boolean alive();

    /**
     * An effect hung on {@code world}, an anchor's matrix: {@code offset} in the anchor's frame — its scale included, as
     * Unreal scales an attached component's relative location — and {@code rotation} composed onto the anchor's turn.
     */
    static void place(
            Matrix4fc world, Vector3fc offset, Quaternionfc rotation, Vector3f position, Quaternionf orientation) {
        world.transformPosition(offset, position);
        Rotations.of(world, orientation).mul(rotation);
    }
}
