package com.lowdragmc.entitystudio.runtime.movement.base;

import com.lowdragmc.entitystudio.core.movement.sweep.BoxList;
import com.lowdragmc.entitystudio.core.movement.sweep.OrientedBox;
import com.lowdragmc.entitystudio.core.movement.sweep.OrientedMover;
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
 * The rigid body a turned body walks into, pushed ({@code RigidBodyInteraction.PUSHES}). MineBox3D's own push is part of
 * {@code Entity.move}, which such a body does not go through ({@link MineBox3DObstacles}), and works along the world's
 * axes; this is the same rule ({@link EntityCollisions}) along the face that was met.
 */
public final class MineBox3DPushes {

    /** The least upward normal of what is stood on rather than walked into, as MineBox3D has it. */
    private static final float WALKABLE = 0.7f;
    /** Blocks: less than {@link OrientedMover} reports as a collision. */
    private static final float EPSILON = 1.0e-6f;
    /** Blocks: more than a slide {@link OrientedMover} finds too short to make. */
    private static final float SLIDE = 1.0e-4f;

    private static final float TICKS_PER_SECOND = 20f;

    private MineBox3DPushes() {}

    /**
     * Pushes the rigid body that stopped a move, if {@code mover} pushes any and this one gives way. If nothing else
     * stopped it, the move is then no collision: that has a mode go on from the speed it got through with, against a
     * crate none, and it would start from rest every tick.
     *
     * @param x0    where the move began, which {@code box} is measured from
     * @param box   the mover's box where the move ended
     * @param up    the mover's up
     * @param asked what the move was to be, blocks a tick
     * @param world what the move was swept through; left without its rigid bodies
     * @param moved what came of the move
     */
    public static void push(
            Entity mover,
            double x0,
            double y0,
            double z0,
            OrientedBox box,
            Vector3fc up,
            Vector3fc asked,
            BoxList world,
            OrientedMover.Result moved) {
        if (!EntityAuthority.pushesBodies(mover)) {
            return;
        }
        Vector3f went = new Vector3f((float) moved.mx, (float) moved.my, (float) moved.mz);
        Vector3f left = new Vector3f(asked).sub(went);
        // falling onto one pushes nothing
        left.fma(-Math.min(left.dot(up), 0f), up);
        if (left.length() < EPSILON) {
            return;
        }
        BoxSweep hit = new BoxSweep();
        if (!EntityCollisions.sweepBox(
                mover.level(),
                x0 + box.x,
                y0 + box.y,
                z0 + box.z,
                MineBox3DObstacles.rotationOf(box, new Matrix3d(), new Quaternionf()),
                MineBox3DObstacles.extent(box.e0),
                MineBox3DObstacles.extent(box.e1),
                MineBox3DObstacles.extent(box.e2),
                left.x,
                left.y,
                left.z,
                true,
                null,
                mover,
                hit)) {
            return;
        }
        Shape shape = hit.shape();
        Vector3f into = hit.normal(new Vector3f()).negate();
        if (shape == null || into.dot(up) < -WALKABLE) {
            return;
        }
        Body body = shape.body();
        MassData mass = new MassData();
        if (!givesWay(body, into, mass)) {
            return;
        }

        // the blocks have their say first: no further than they let the mover come does it push
        world.setExtra(null);
        var among = new OrientedMover.Result();
        OrientedMover.move(new OrientedBox().set(box), world, left.x, left.y, left.z, 0.0, false, among);
        Vector3f let = new Vector3f((float) among.mx, (float) among.my, (float) among.mz);
        if (let.dot(into) < hit.fraction() * left.dot(into) + EPSILON) {
            return;
        }
        // a replica goes where the server's body does, which the server pushes
        if (!SyncedBodies.isReplica(body)) {
            Vector3d middle = new Vector3d(x0, y0, z0);
            press(mover, box, middle, body, mass, into, went.add(let).dot(into) * TICKS_PER_SECOND);
        }
        moved.horizontalCollision &= among.horizontalCollision || leavesMoreThan(into, left, up);
    }

    /** Whether the body is one a push along {@code into} moves, its mass in {@code out} if so. */
    private static boolean givesWay(Body body, Vector3fc into, MassData out) {
        if (SyncedBodies.isReplica(body)) {
            // whether something holds it is the server's to see
            return SyncedBodies.serverMass(body, out) && out.mass > 0;
        }
        if (!EntityCollisions.pushable(body) || EntityCollisions.isPinned(body, into.x(), into.y(), into.z())) {
            return false;
        }
        body.massData(out);
        return out.mass > 0 && Float.isFinite(out.mass);
    }

    /** Whether, across {@code up}, {@code left} goes another way than {@code into} too: something else stopped that. */
    private static boolean leavesMoreThan(Vector3fc into, Vector3fc left, Vector3fc up) {
        Vector3f face = new Vector3f(into).fma(-into.dot(up), up);
        Vector3f rest = new Vector3f(left).fma(-left.dot(up), up);
        return rest.cross(face).length() >= SLIDE * face.length();
    }

    /**
     * An inelastic collision of the two by their masses, the mover coming at {@code speed} along {@code into}, metres a
     * second.
     *
     * @param origin what {@code box} is measured from
     */
    private static void press(
            Entity mover, OrientedBox box, Vector3d origin, Body body, MassData mass, Vector3fc into, float speed) {
        Quaternionf turned = body.rotation(new Quaternionf());
        // not worldCenter, which for a body that is not simulated is its origin
        Vector3f off = new Vector3f(mass.centerX, mass.centerY, mass.centerZ).rotate(turned);
        Vector3d centre = body.position(new Vector3d()).add(off.x, off.y, off.z);
        Vector3d at = nearest(box, origin, centre);
        float its = body.pointVelocity(at.x, at.y, at.z, new Vector3f()).dot(into);
        if (speed <= its) {
            return;
        }
        Vector3f arm = new Vector3f((float) (at.x - centre.x), (float) (at.y - centre.y), (float) (at.z - centre.z));
        float m = massAt(mass, turned, arm, into);
        float own = LevelPhysics.of(mover.level()).entities().massOf(mover);
        float shared = own == Float.POSITIVE_INFINITY ? speed : (own * speed + m * its) / (own + m);
        Vector3f impulse = new Vector3f(into).mul(m * (shared - its));
        body.applyLinearImpulse(impulse.x, impulse.y, impulse.z, at.x, at.y, at.z);
    }

    /**
     * The place in {@code box} nearest {@code centre}. Not where the sweep says they touch, which is any point of two
     * faces laid together, an edge as often as not: a crate pushed there would turn over.
     */
    private static Vector3d nearest(OrientedBox box, Vector3d origin, Vector3d centre) {
        Vector3d middle = new Vector3d(origin).add(box.x, box.y, box.z);
        Vector3d way = new Vector3d(centre).sub(middle);
        double[] half = {box.e0, box.e1, box.e2};
        for (int i = 0; i < 3; i++) {
            Vector3d axis = new Vector3d(box.axes[3 * i], box.axes[3 * i + 1], box.axes[3 * i + 2]);
            middle.fma(Math.clamp(way.dot(axis), -half[i], half[i]), axis);
        }
        return middle;
    }

    /** What a body turned by {@code turned} weighs to a push along {@code into} at {@code arm}, its turning included. */
    private static float massAt(MassData mass, Quaternionf turned, Vector3fc arm, Vector3fc into) {
        float inverse = 1 / mass.mass;
        Matrix3f inertia = new Matrix3f(mass.inertia);
        if (Math.abs(inertia.determinant()) > 0) {
            Vector3f twist = turned.transformInverse(new Vector3f(arm).cross(into));
            inverse += twist.dot(inertia.invert().transform(new Vector3f(twist)));
        }
        return 1 / inverse;
    }
}
