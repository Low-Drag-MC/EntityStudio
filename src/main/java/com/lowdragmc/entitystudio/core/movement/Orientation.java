package com.lowdragmc.entitystudio.core.movement;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>The one place that says what "which way is this body pointing" means.</b>
 *
 * <p>Three angles, and the order they compose in. Written down once because it is the kind of
 * convention that is otherwise re-derived at every call site, and a sign error in one of them is
 * invisible in the code and obvious on screen — a model that leans the wrong way when it banks, or
 * turns the wrong way when it walks east.
 *
 * <h2>The basis</h2>
 *
 * <p>At {@code yaw = pitch = roll = 0} a body faces <b>+Z</b>, its up is <b>+Y</b>, and its
 * <b>left</b> is +X. That last one surprises people and it is Minecraft's, not ours: facing south
 * (+Z) with north behind you, east (+X) is on your left. It is why
 * {@link MoveIntent#worldPush} puts {@code strafe} where vanilla puts {@code xxa}, and why
 * {@code LocalPlayer}'s field for the A key is called {@code leftImpulse}.
 *
 * <p>From there:
 *
 * <ul>
 *   <li><b>yaw</b> turns about +Y, positive toward −X — so yaw 90 faces west. This is
 *       {@code Entity.getYRot}'s convention, and it is a <i>left</i>-handed turn about the up axis,
 *       which is why every conversion below carries a minus sign.</li>
 *   <li><b>pitch</b> tips the nose <b>down</b> when positive. {@code Entity.getXRot}'s convention:
 *       {@code calculateViewVector} gives the look vector a {@code y} of {@code −sin(pitch)}.</li>
 *   <li><b>roll</b> banks <b>right side down</b> when positive, which is every aircraft's convention
 *       and the one a dragon leaning into a turn wants. Minecraft has no field for it: it lives on
 *       the mover, is replicated with the rest of the state, and is applied by our own renderers.
 *       A vanilla-rendered body simply cannot show it — the two angles an {@code Entity} carries are
 *       a <b>projection</b> of this, not the whole of it.</li>
 * </ul>
 *
 * <p>Composed <b>yaw, then pitch, then roll</b>, each about the axis the previous ones left it on —
 * the ordinary aerospace order, and the one that makes "bank" mean bank rather than a corkscrew:
 * {@code R = Ry(−yaw) · Rx(pitch) · Rz(roll)}.
 *
 * <p>Not a value class. Three floats live directly on {@link MoveState}, which is copied, compared
 * and replicated field by field twenty times a second per mover; wrapping them would put an object
 * and an indirection on that path to buy nothing. What needs a name is the <i>convention</i>, and
 * that is what this is.
 */
public final class Orientation {

    private static final float DEG_TO_RAD = (float) StrictMath.PI / 180f;

    private Orientation() {
    }

    /**
     * The rotation that takes the identity basis to this body's, in world space.
     *
     * <p>Apply it to a model authored facing <b>+Z</b>. Minecraft's own models face −Z, which is
     * where the extra half turn in {@code LivingEntityRenderer.setupRotations} comes from — that
     * belongs to the model, not to the orientation, so it is not folded in here.
     */
    public static Quaternionf toQuaternion(float yaw, float pitch, float roll, Quaternionf dest) {
        return dest.rotationY(-yaw * DEG_TO_RAD)
                .rotateX(pitch * DEG_TO_RAD)
                .rotateZ(roll * DEG_TO_RAD);
    }

    /**
     * Which way the body is pointing.
     *
     * <p>Roll does not appear, because rolling about the forward axis cannot move it. Identical
     * arithmetic to {@code Entity.calculateViewVector}, which is what makes a mover's facing and a
     * ray cast agree.
     */
    public static Vector3f forward(float yaw, float pitch, Vector3f dest) {
        float yawRad = yaw * DEG_TO_RAD;
        float pitchRad = pitch * DEG_TO_RAD;
        float cosPitch = (float) StrictMath.cos(pitchRad);
        return dest.set(-(float) StrictMath.sin(yawRad) * cosPitch,
                -(float) StrictMath.sin(pitchRad),
                (float) StrictMath.cos(yawRad) * cosPitch);
    }

    /** Which way is up for this body — the vector a roll actually moves. */
    public static Vector3f up(float yaw, float pitch, float roll, Vector3f dest) {
        return toQuaternion(yaw, pitch, roll, SCRATCH.get()).transform(dest.set(0f, 1f, 0f));
    }

    /**
     * The body's right — <b>−X at rest</b>, for the reason in the class comment.
     *
     * <p>Spelled out as its own method rather than left to callers to cross-product, because getting
     * it backwards produces a model that banks the wrong way and nothing else.
     */
    public static Vector3f right(float yaw, float pitch, float roll, Vector3f dest) {
        return toQuaternion(yaw, pitch, roll, SCRATCH.get()).transform(dest.set(-1f, 0f, 0f));
    }

    /**
     * One quaternion per thread for the two derived-vector helpers.
     *
     * <p>They are called from rendering, from a solver and from tests, on whichever threads those
     * run on; a shared instance would be the same fault {@code MoveIntent.applyTo} documents, where
     * "no process is both a client and a server" turned out to be false for every single-player
     * world. A thread local costs a lookup and cannot be got wrong.
     */
    private static final ThreadLocal<Quaternionf> SCRATCH = ThreadLocal.withInitial(Quaternionf::new);

    /**
     * <b>The inverse of {@link #toQuaternion}</b>: the three angles a rotation is made of.
     *
     * <p>Needed the moment a rotation arrives as a matrix rather than as angles — an object placed
     * by a transform, a bone, anything composed — because everything downstream of a camera or a
     * body speaks in yaw/pitch/roll.
     *
     * <p>⚠️ <b>Derived from the vectors, not by reading Euler angles off the quaternion.</b>
     * {@code getEulerAnglesYXZ} answers in its own order and its own signs, and reconciling those
     * with this class's convention by trial is how a value put in comes back out as something else.
     * Here the forward vector gives yaw and pitch by the same arithmetic {@link #forward} used, and
     * the up vector — with yaw and pitch undone — gives the roll.
     *
     * <p>⚠️ At the poles yaw and roll describe the same turn and the split between them is
     * arbitrary; this puts it all in the yaw, which is what {@link #forward} would produce again.
     *
     * @param dest receives {@code (yaw, pitch, roll)} in degrees
     */
    public static Vector3f yawPitchRollOf(Quaternionf rotation, Vector3f dest) {
        Vector3f forward = rotation.transform(dest.set(0f, 0f, 1f));
        float yaw = yawOf(forward.x, forward.z);
        float pitch = pitchOf(forward.y);
        // undo the yaw and the pitch, and whatever is left of the up vector is the roll
        Vector3f up = SCRATCH.get().set(rotation)
                .premul(toQuaternion(yaw, pitch, 0f, new Quaternionf()).invert())
                .transform(new Vector3f(0f, 1f, 0f));
        float roll = (float) StrictMath.toDegrees(StrictMath.atan2(-up.x, up.y));
        return dest.set(yaw, pitch, roll);
    }

    /**
     * The yaw that points along {@code (x, z)} — the inverse of {@link #forward}'s horizontal part.
     *
     * <p>{@link StrictMath} because both ends of a prediction compute this from the same recorded
     * move and have to reach the same float; {@code Math.atan2} is permitted a one-ulp error that a
     * different JVM or architecture may resolve differently, which is a body that turns
     * imperceptibly differently on two machines and is corrected for it once a tick forever.
     */
    public static float yawOf(float x, float z) {
        return (float) StrictMath.toDegrees(StrictMath.atan2(-x, z));
    }

    /**
     * The pitch that points along a <b>unit</b> direction — the inverse of {@link #forward}'s
     * vertical part, nose-down positive. Clamped, so a direction a rounding error past vertical is
     * straight up or down rather than a NaN. {@link StrictMath} for {@link #yawOf}'s reason.
     */
    public static float pitchOf(float y) {
        return (float) StrictMath.toDegrees(StrictMath.asin(Math.max(-1f, Math.min(1f, -y))));
    }
}
