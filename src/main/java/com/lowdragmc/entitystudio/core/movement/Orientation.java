package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The one place that says what "which way is this body pointing" means: three angles and the order they compose in.
 * Written down once because a sign error at a call site is invisible in the code and obvious on screen — a model that
 * leans the wrong way when it banks, or turns the wrong way when it walks east.
 *
 * <p>At {@code yaw = pitch = roll = 0} a body faces +Z, its up is +Y, and its left is +X. The last surprises people
 * and is Minecraft's: facing south (+Z), east (+X) is on your left. It is why {@link CharacterIntentBlock#worldPush} puts
 * {@code strafe} where vanilla puts {@code xxa}, and why {@code LocalPlayer}'s field for the A key is
 * {@code leftImpulse}. From there:
 *
 * <ul>
 *   <li>yaw turns about +Y, positive toward −X, so yaw 90 faces west: {@code Entity.getYRot}'s convention, a
 *       left-handed turn about the up axis, which is why every conversion below carries a minus sign.</li>
 *   <li>pitch tips the nose down when positive: {@code Entity.getXRot}'s convention ({@code calculateViewVector}
 *       gives the look vector a {@code y} of {@code −sin(pitch)}).</li>
 *   <li>roll banks right side down when positive, every aircraft's convention and what a dragon leaning into a turn
 *       wants. Minecraft has no field for it: it lives on the mover, is replicated with the state, and is applied by
 *       our own renderers. A vanilla-rendered body cannot show it; an {@code Entity}'s two angles are a projection of
 *       this, not the whole.</li>
 * </ul>
 *
 * <p>Composed yaw, then pitch, then roll, each about the axis the previous left it on — the aerospace order, which
 * makes "bank" a bank rather than a corkscrew: {@code R = Ry(−yaw) · Rx(pitch) · Rz(roll)}.
 *
 * <p>Not a value class: three floats live on {@link MoveState}, which is copied, compared and replicated field by
 * field every tick per mover, and wrapping them would put an object and an indirection on that path for nothing.
 * What needs a name is the convention.
 */
public final class Orientation {

    private static final float DEG_TO_RAD = (float) StrictMath.PI / 180f;

    private static final float HALF_TURN = MontageRootMotion.MODEL_HALF_TURN * DEG_TO_RAD;

    private Orientation() {}

    /**
     * The rotation that takes the identity basis to this body's, in world space. Apply it to a model authored facing
     * +Z. Minecraft's own models face −Z, hence the extra half turn in {@code LivingEntityRenderer.setupRotations};
     * that belongs to the model, not the orientation, so it is not folded in here.
     */
    public static Quaternionf toQuaternion(float yaw, float pitch, float roll, Quaternionf dest) {
        return dest.rotationY(-yaw * DEG_TO_RAD).rotateX(pitch * DEG_TO_RAD).rotateZ(roll * DEG_TO_RAD);
    }

    /**
     * A body at these angles as its prefab root is turned: front −Z, so the rotation's front looks where the body does.
     * Every rotation a script, an API or an asset holds is of this kind, the identity facing north (doc 84);
     * {@link #toQuaternion} is the body's own, for the mover and renderer.
     */
    public static Quaternionf toRotation(float yaw, float pitch, float roll, Quaternionf dest) {
        return asRotation(toQuaternion(yaw, pitch, roll, dest), dest);
    }

    /** A body's own rotation as its prefab root is turned: the model's half turn on top. */
    public static Quaternionf asRotation(Quaternionfc body, Quaternionf dest) {
        return dest.set(body).rotateY(HALF_TURN);
    }

    /** The inverse of {@link #asRotation}. */
    public static Quaternionf asBody(Quaternionfc rotation, Quaternionf dest) {
        return dest.set(rotation).rotateY(-HALF_TURN);
    }

    /**
     * A body's yaw as the yaw of its rotation in degrees ({@code ESTransform.degrees}' {@code y}): where the rotation's
     * front points along the ground, 0 north and positive toward west, whatever its pitch and roll.
     */
    public static float rotationYawOf(float bodyYaw) {
        return MovementUtils.wrapDegrees(MontageRootMotion.MODEL_HALF_TURN - bodyYaw);
    }

    /** The inverse of {@link #rotationYawOf}, which is the same arithmetic: the body yaw a rotation's yaw faces. */
    public static float bodyYawOf(float rotationYaw) {
        return MovementUtils.wrapDegrees(MontageRootMotion.MODEL_HALF_TURN - rotationYaw);
    }

    /**
     * The body yaw facing where a rotation in degrees ({@code ESTransform}'s: x pitch, y yaw, z roll, turned Y, then
     * X, then Z) points its front along the ground. That is its yaw's, unless a pitch past straight up or down has
     * turned the front over, half round from it; the roll does not move the front. A front straight up or down points
     * nowhere along the ground, and its yaw is taken.
     */
    public static float bodyYawOf(Vector3fc rotation) {
        float yaw = rotation.y();
        return bodyYawOf(Math.cos(rotation.x() * DEG_TO_RAD) < -1e-6 ? yaw + 180f : yaw);
    }

    /**
     * {@link #yawPitchRollOf} for a rotation as {@link #toRotation} makes them.
     *
     * @param dest receives {@code (yaw, pitch, roll)} in degrees
     */
    public static Vector3f yawPitchRollOfRotation(Quaternionfc rotation, Vector3f dest) {
        return yawPitchRollOf(asBody(rotation, new Quaternionf()), dest);
    }

    /**
     * Which way the body is pointing. Roll does not appear: rolling about the forward axis cannot move it. The same
     * arithmetic as {@code Entity.calculateViewVector}, so a mover's facing and a ray cast agree.
     */
    public static Vector3f forward(float yaw, float pitch, Vector3f dest) {
        float yawRad = yaw * DEG_TO_RAD;
        float pitchRad = pitch * DEG_TO_RAD;
        float cosPitch = (float) StrictMath.cos(pitchRad);
        return dest.set(
                -(float) StrictMath.sin(yawRad) * cosPitch,
                -(float) StrictMath.sin(pitchRad),
                (float) StrictMath.cos(yawRad) * cosPitch);
    }

    /** Which way is up for this body — the vector a roll actually moves. */
    public static Vector3f up(float yaw, float pitch, float roll, Vector3f dest) {
        return toQuaternion(yaw, pitch, roll, SCRATCH.get()).transform(dest.set(0f, 1f, 0f));
    }

    /**
     * The body's right: −X at rest, for the reason in the class comment. Its own method rather than a cross product
     * at each call site, because backwards it gives a model that banks the wrong way and nothing else.
     */
    public static Vector3f right(float yaw, float pitch, float roll, Vector3f dest) {
        return toQuaternion(yaw, pitch, roll, SCRATCH.get()).transform(dest.set(-1f, 0f, 0f));
    }

    /**
     * One quaternion per thread for the helpers. They are called from rendering, a solver and tests on whichever
     * threads those run on; a shared instance would be the fault {@code MoveIntent.applyTo} documents ("no process is
     * both a client and a server" is false for every single-player world). A thread local costs a lookup and cannot be
     * got wrong.
     */
    private static final ThreadLocal<Quaternionf> SCRATCH = ThreadLocal.withInitial(Quaternionf::new);

    /**
     * The inverse of {@link #toQuaternion}: the three angles a rotation is made of, for a rotation that arrives as a
     * matrix rather than angles (an object placed by a transform, a bone, anything composed), since everything
     * downstream of a camera or a body speaks yaw/pitch/roll.
     *
     * <p>Derived from the vectors, not by reading Euler angles off the quaternion: {@code getEulerAnglesYXZ} answers in
     * its own order and signs, and reconciling them with this convention by trial is how a value put in comes back as
     * something else. The forward vector gives yaw and pitch by {@link #forward}'s arithmetic, and the up vector, with
     * yaw and pitch undone, gives the roll.
     *
     * <p>At the poles yaw and roll describe the same turn and the split is arbitrary; this puts it all in the yaw,
     * which is what {@link #forward} would produce again.
     *
     * @param dest receives {@code (yaw, pitch, roll)} in degrees
     */
    public static Vector3f yawPitchRollOf(Quaternionf rotation, Vector3f dest) {
        Vector3f forward = rotation.transform(dest.set(0f, 0f, 1f));
        float yaw = yawOf(forward.x, forward.z);
        float pitch = pitchOf(forward.y);
        // undo the yaw and the pitch, and whatever is left of the up vector is the roll
        Vector3f up = SCRATCH.get()
                .set(rotation)
                .premul(toQuaternion(yaw, pitch, 0f, new Quaternionf()).invert())
                .transform(new Vector3f(0f, 1f, 0f));
        float roll = (float) StrictMath.toDegrees(StrictMath.atan2(-up.x, up.y));
        return dest.set(yaw, pitch, roll);
    }

    /**
     * The yaw that points along {@code (x, z)}, the inverse of {@link #forward}'s horizontal part. {@link StrictMath}
     * because both ends of a prediction compute this from the same recorded move and must reach the same float;
     * {@code Math.atan2} may be a ulp off differently on another JVM or architecture, and the body would be corrected
     * for it every tick.
     */
    public static float yawOf(float x, float z) {
        return (float) StrictMath.toDegrees(StrictMath.atan2(-x, z));
    }

    /**
     * The pitch that points along a unit direction, the inverse of {@link #forward}'s vertical part, nose-down
     * positive. Clamped, so a direction a rounding error past vertical is straight up or down rather than a NaN.
     * {@link StrictMath} for {@link #yawOf}'s reason.
     */
    public static float pitchOf(float y) {
        return (float) StrictMath.toDegrees(StrictMath.asin(Math.max(-1f, Math.min(1f, -y))));
    }
}
