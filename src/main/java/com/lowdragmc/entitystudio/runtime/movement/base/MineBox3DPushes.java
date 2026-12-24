package com.lowdragmc.entitystudio.runtime.movement.base;

import com.lowdragmc.entitystudio.core.movement.sweep.OrientedBox;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityAuthority;
import com.lowdragmc.minebox3d.mc.entity.EntityCollisions;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BoxSweep;
import com.lowdragmc.minebox3d.physics.MassData;
import com.lowdragmc.minebox3d.physics.Shape;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix3d;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The rigid body a turned body walks into, pushed: {@code RigidBodyInteraction.PUSHES} for one whose up is not the
 * world's. MineBox3D's own push is part of {@code Entity.move}, which such a body does not go through
 * ({@link MineBox3DObstacles}), and works along the world's axes. This is the same rule along the face that was met: an
 * inelastic collision of the two, by their masses, and nothing pushed by falling onto it.
 */
public final class MineBox3DPushes {

    /** How far off a rigid body may be, blocks, and still be what stopped the move. */
    private static final double TOUCHING = 0.03;
    /** The least upward normal of what is stood on rather than walked into, as MineBox3D has it. */
    private static final float WALKABLE = 0.7f;

    private static final float TICKS_PER_SECOND = 20f;

    private MineBox3DPushes() {}

    /**
     * Pushes what stopped a move, if that was a rigid body that gives way and {@code mover} pushes any.
     *
     * @param x0    where the move began, which {@code box} is measured from
     * @param box   the mover's box where the move ended
     * @param up    the mover's up
     * @param asked what the move was to be, blocks a tick
     * @param moved what it was
     */
    public static void push(
            Entity mover,
            double x0,
            double y0,
            double z0,
            OrientedBox box,
            Vector3fc up,
            Vector3fc asked,
            Vector3fc moved) {
        Vector3f left = new Vector3f(asked).sub(moved);
        float rise = left.dot(up);
        if (rise < 0f) {
            left.fma(-rise, up);
        }
        double far = left.length();
        if (far < 1e-4 || !EntityAuthority.pushesBodies(mover)) {
            return;
        }
        BoxSweep sweep = new BoxSweep();
        Quaternionf turned = MineBox3DObstacles.rotationOf(box, new Matrix3d(), new Quaternionf());
        if (!EntityCollisions.sweepBox(
                mover.level(),
                x0 + box.x,
                y0 + box.y,
                z0 + box.z,
                turned,
                MineBox3DObstacles.extent(box.e0),
                MineBox3DObstacles.extent(box.e1),
                MineBox3DObstacles.extent(box.e2),
                left.x,
                left.y,
                left.z,
                true,
                null,
                mover,
                sweep)) {
            return;
        }
        Shape shape = sweep.shape();
        Vector3f into = sweep.normal(new Vector3f()).negate();
        // beyond a block that stopped the move there may be a rigid body it never reached
        if (shape == null || sweep.fraction() * far > TOUCHING || into.dot(up) < -WALKABLE) {
            return;
        }
        Body body = shape.body();
        // the server pushes its own; a replica goes where that is
        if (SyncedBodies.isReplica(body)
                || !EntityCollisions.pushable(body)
                || EntityCollisions.isPinned(body, into.x, into.y, into.z)) {
            return;
        }
        MassData mass = body.massData(new MassData());
        if (!(mass.mass > 0) || !Float.isFinite(mass.mass)) {
            return;
        }
        Vector3d centre = centreOf(body, mass);
        Vector3d at = nearest(box, x0, y0, z0, centre);
        float speed = asked.dot(into) * TICKS_PER_SECOND;
        float its = body.pointVelocity(at.x, at.y, at.z, new Vector3f()).dot(into);
        if (speed <= its) {
            return;
        }
        float m = massAt(
                body,
                mass,
                new Vector3f((float) (at.x - centre.x), (float) (at.y - centre.y), (float) (at.z - centre.z)),
                into);
        float own = LevelPhysics.of(mover.level()).entities().massOf(mover);
        float shared = own == Float.POSITIVE_INFINITY ? speed : (own * speed + m * its) / (own + m);
        into.mul(m * (shared - its));
        body.applyLinearImpulse(into.x, into.y, into.z, at.x, at.y, at.z);
    }

    /** Not {@code worldCenter}, which for a body that is not simulated is its origin. */
    private static Vector3d centreOf(Body body, MassData mass) {
        Vector3f off = new Vector3f(mass.centerX, mass.centerY, mass.centerZ).rotate(body.rotation(new Quaternionf()));
        return body.position(new Vector3d()).add(off.x, off.y, off.z);
    }

    /**
     * The place in {@code box} nearest {@code centre}. Not where the sweep says they touch, which is any point of two
     * faces laid together, an edge as often as not: a crate pushed there would turn over.
     */
    private static Vector3d nearest(OrientedBox box, double x0, double y0, double z0, Vector3d centre) {
        Vector3d middle = new Vector3d(x0 + box.x, y0 + box.y, z0 + box.z);
        Vector3d way = new Vector3d(centre).sub(middle);
        double[] half = {box.e0, box.e1, box.e2};
        for (int i = 0; i < 3; i++) {
            Vector3d axis = new Vector3d(box.axes[3 * i], box.axes[3 * i + 1], box.axes[3 * i + 2]);
            middle.fma(Math.clamp(way.dot(axis), -half[i], half[i]), axis);
        }
        return middle;
    }

    /** What the body weighs to a push along {@code way} at {@code arm} from its centre, its turning included. */
    private static float massAt(Body body, MassData mass, Vector3f arm, Vector3fc way) {
        float inverse = 1 / mass.mass;
        Matrix3f inertia = new Matrix3f(mass.inertia);
        if (Math.abs(inertia.determinant()) > 0) {
            Vector3f twist = body.rotation(new Quaternionf()).transformInverse(arm.cross(way));
            inverse += twist.dot(inertia.invert().transform(new Vector3f(twist)));
        }
        return 1 / inverse;
    }
}
