package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.core.util.Rotations;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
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
     * Whether what this is anchored to still exists. An attached effect ends when it stops being
     * true — as Unreal's attached component goes with its actor.
     */
    boolean alive();

    /**
     * How many times its own size an effect is drawn here, as of the last {@link #world(Matrix4f, float)}. Not the
     * matrix's scale, which an effect does not take.
     */
    default float size() {
        return 1f;
    }

    /** The entity it is, for what is hung on one that is drawn as no prefab; null otherwise. */
    @Nullable
    default Entity entity() {
        return null;
    }

    /** Moves {@code world}, a place on {@code body}, to where the body is drawn: its mover may smooth a correction. */
    static void asDrawn(@Nullable Entity body, float partialTicks, Matrix4f world) {
        if (body != null) {
            Vec3 off = MoverVisualOffset.of(body, partialTicks);
            world.translateLocal((float) off.x, (float) off.y, (float) off.z);
        }
    }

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
