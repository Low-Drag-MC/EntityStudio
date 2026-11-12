package com.lowdragmc.entitystudio.runtime.movement.base;

import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.sweep.ObstacleSource;
import com.lowdragmc.entitystudio.core.movement.sweep.OrientedBox;
import com.lowdragmc.entitystudio.core.movement.sweep.SweepHit;
import com.lowdragmc.minebox3d.mc.entity.EntityCollisions;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BoxSweep;
import com.lowdragmc.minebox3d.physics.Shape;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>MineBox3D's rigid bodies in a turned body's way</b> (doc 58 §16) — swept exactly by MineBox3D
 * ({@link EntityCollisions#sweepBox}), the way {@code OrientedMover} sweeps the blocks: what a body standing on a wall
 * meets and stands on besides blocks. The box is measured from the move's origin, as the blocks are; MineBox3D is asked in
 * the world.
 *
 * <p>One per thread, set up for each move ({@link #at}).
 */
public final class MineBox3DObstacles implements ObstacleSource {

    private static final ThreadLocal<MineBox3DObstacles> PER_THREAD = ThreadLocal.withInitial(MineBox3DObstacles::new);

    @Nullable
    private Level level;

    private double x0;
    private double y0;
    private double z0;

    @Nullable
    private Body ignored;
    /** Whose box is swept: the bodies that never meet it (its own ragdoll's, doc 56 §20.9) are passed through */
    @Nullable
    private Entity mover;

    private final BoxSweep sweep = new BoxSweep();
    private final Matrix3d axes = new Matrix3d();
    private final Quaternionf rotation = new Quaternionf();
    private final Vector3f normal = new Vector3f();

    private MineBox3DObstacles() {}

    /**
     * This thread's, for {@code mover}'s move in {@code level} measured from {@code (x0, y0, z0)}; {@code ignoring}, the
     * base the body is being carried with (its rigid body is passed through), or null.
     */
    public static MineBox3DObstacles at(
            Level level, double x0, double y0, double z0, @Nullable MovementBase ignoring, @Nullable Entity mover) {
        MineBox3DObstacles obstacles = PER_THREAD.get();
        obstacles.level = level;
        obstacles.x0 = x0;
        obstacles.y0 = y0;
        obstacles.z0 = z0;
        obstacles.ignored = MineBox3DBodyKind.bodyOf(ignoring);
        obstacles.mover = mover;
        return obstacles;
    }

    /** Done with this thread's: it holds no level past the move, so a level left behind is not kept alive by it. */
    public static void release() {
        MineBox3DObstacles obstacles = PER_THREAD.get();
        obstacles.level = null;
        obstacles.ignored = null;
        obstacles.mover = null;
    }

    @Override
    public boolean sweep(OrientedBox box, double dx, double dy, double dz, boolean ignoreExits, SweepHit out) {
        if (level == null || !Double.isFinite(dx + dy + dz)) {
            return false;
        }
        rotationOf(box, axes, rotation);
        // a body of no size (one nothing has given a shape yet) is swept as a sliver, as the blocks sweep it
        if (!EntityCollisions.sweepBox(
                level,
                x0 + box.x,
                y0 + box.y,
                z0 + box.z,
                rotation,
                extent(box.e0),
                extent(box.e1),
                extent(box.e2),
                (float) dx,
                (float) dy,
                (float) dz,
                ignoreExits,
                ignored,
                mover,
                sweep)) {
            return false;
        }
        sweep.normal(normal);
        out.time = sweep.fraction();
        out.nx = normal.x;
        out.ny = normal.y;
        out.nz = normal.z;
        out.startPenetrating = sweep.startPenetrating();
        out.depth = sweep.depth();
        out.exactNormal = true;
        Shape shape = sweep.shape();
        out.canStepUpOn = shape == null || mover == null || EntityCollisions.canStepUpOnto(shape, mover);
        return true;
    }

    static float extent(double half) {
        return Math.max((float) half, MINIMUM_HALF);
    }

    /** What MineBox3D is given for a box with no extent along an axis, metres. */
    private static final float MINIMUM_HALF = 1.0e-4f;

    /** The rotation that turns the world's axes onto {@code box}'s: its three axes are the rotation's columns. */
    static Quaternionf rotationOf(OrientedBox box, Matrix3d scratch, Quaternionf out) {
        double[] a = box.axes;
        scratch.set(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8]);
        return out.setFromNormalized(scratch);
    }
}
