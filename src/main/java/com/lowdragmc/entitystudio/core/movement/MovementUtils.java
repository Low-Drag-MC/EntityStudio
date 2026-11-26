package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.settings.StanceSettings;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** The arithmetic walking and falling both need, in one place so it cannot drift apart. */
public final class MovementUtils {

    private MovementUtils() {}

    /**
     * The intent as a direction with magnitude in 0..1. Clamped rather than normalised: half a stick means half speed,
     * and only lengths above 1 are scaled down, so "several systems each pushed a bit" adds up sensibly.
     */
    public static void clampIntent(Vector3f intent, Vector3f out) {
        float lengthSq = intent.lengthSquared();
        if (lengthSq > 1f) {
            float inverse = 1f / (float) Math.sqrt(lengthSq);
            out.set(intent).mul(inverse);
        } else {
            out.set(intent);
        }
    }

    /**
     * The direction and strength the input asks for, magnitude 0..1 — Unreal's
     * {@code UMovementUtils::ComputeDirectionIntent}.
     *
     * <p>A directional intent is itself, clamped to the unit ball ({@link #clampIntent}). A velocity is its direction
     * scaled by how much of {@code maxSpeed} it asks for, so a mode that multiplies this by its speed gets the
     * requested velocity back, capped at its maximum, and an animation sees "walking at half speed" for half the walk
     * velocity.
     */
    public static Vector3f directionIntent(MoveInput input, float maxSpeed, Vector3f dest) {
        return directionIntent(input.intent, input.moveInputType, maxSpeed, dest);
    }

    /**
     * {@link #directionIntent(MoveInput, float, Vector3f)} of any vector — for a mode that steers
     * only part of it, the horizontal of a velocity whose vertical it reads separately.
     * {@code dest} may be {@code intent}.
     */
    public static Vector3f directionIntent(Vector3fc intent, MoveInputType type, float maxSpeed, Vector3f dest) {
        if (type != MoveInputType.VELOCITY) {
            clampIntent(dest.set(intent), dest);
            return dest;
        }
        float speed = intent.length();
        if (speed < 1e-6f || maxSpeed <= 0f) {
            return dest.zero();
        }
        return dest.set(intent).mul(Math.min(speed / maxSpeed, 1f) / speed);
    }

    /**
     * A mode's proposal says which way the body is trying to go: {@code intent} clamped to the unit ball, and "has one"
     * only when it is not nearly zero — Unreal's {@code OutMove.DirectionIntent = …; OutMove.bHasDirIntent =
     * !OutMove.DirectionIntent.IsNearlyZero()} in each of its mode helpers. {@code intent} may be
     * {@code out.directionIntent}.
     */
    public static void proposeIntent(Vector3f intent, ProposedMove out) {
        clampIntent(intent, out.directionIntent);
        Vector3f d = out.directionIntent;
        out.hasDirectionIntent = Math.abs(d.x) > 1e-4f || Math.abs(d.y) > 1e-4f || Math.abs(d.z) > 1e-4f;
    }

    /**
     * What the walk speed is scaled by in the stance the body is in: prone or crouching (prone first, at most one),
     * times sprinting. Multiplied, as vanilla's are: the sprint is x1.3 on the speed attribute and a crouch a third of
     * the push, and a sprint does not end when the body crouches ({@link CharacterMoveBlock}).
     *
     * <p>In the air as on the ground: vanilla scales the keys by the crouch before it asks where the body is, and steers
     * an airborne sprinter toward the sprint ({@code Player.getFlyingSpeed}, 0.026 against 0.02).
     *
     * @return 1 for a mover whose author took the stance numbers away, which has one speed
     */
    public static float stanceMultiplier(MoveState state, SharedSettings settings) {
        StanceSettings stances = settings.get(StanceSettings.TYPE);
        if (stances == null) {
            return 1f;
        }
        CharacterMoveBlock stance = state.block(CharacterMoveBlock.TYPE);
        float lowered = stance.prone ? stances.proneMultiplier : stance.crouching ? stances.crouchMultiplier : 1f;
        return stance.sprinting ? lowered * stances.sprintMultiplier : lowered;
    }

    /**
     * Unreal's margin in {@code ComputeVelocity}: a body within 1% of the requested speed is not
     * accelerated to it.
     */
    public static final float VELOCITY_INPUT_NO_ACCELERATION_DIFFERENCE = 1.01f;

    /**
     * Whether a velocity input is simply taken rather than accelerated to — the branch of Unreal's
     * {@code ComputeVelocity} for {@code EMoveInputType::Velocity}.
     *
     * <p>Taken outright when the settings say not to accelerate ({@code bUseAccelerationForVelocityMove} off), and even
     * when they say to whenever the body is already going as fast as asked or faster: "if decelerating we do so
     * instantly, so we don't slide through the destination". A path follower asking for 2 blocks a second from 6 wants
     * 2 now, not after a braking distance that carries it past the point it steered to.
     *
     * @param currentSpeed how fast the body is going in the plane the mode steers in
     * @param targetSpeed  the speed of the velocity the mode will aim for, after its own cap
     */
    public static boolean takesVelocityOutright(
            MoveInput input, float currentSpeed, float targetSpeed, boolean accelerate) {
        return input.moveInputType == MoveInputType.VELOCITY
                && (!accelerate || currentSpeed >= targetSpeed * VELOCITY_INPUT_NO_ACCELERATION_DIFFERENCE);
    }

    /**
     * Moves {@code velocity}'s horizontal part toward {@code target}, then applies braking.
     *
     * <p>Acceleration toward a target rather than "add force and cap", as Unreal's {@code CalcVelocity}: the correction
     * toward a new direction is proportional to how wrong the current one is, so turning feels responsive at speed and
     * keeps its speed instead of decelerating through the turn.
     *
     * @param accel   blocks/s² toward the target
     * @param braking blocks/s² applied when there is no target
     */
    public static void accelerateHorizontal(
            Vector3f velocity, Vector3f target, float accel, float braking, float stopThreshold, float dt) {
        float dx = target.x - velocity.x;
        float dz = target.z - velocity.z;
        boolean wanted = target.x != 0f || target.z != 0f;
        float rate = (wanted ? accel : braking) * dt;
        float distance = (float) Math.sqrt(dx * dx + dz * dz);
        if (distance <= rate || distance < 1e-6f) {
            velocity.x = target.x;
            velocity.z = target.z;
        } else {
            float scale = rate / distance;
            velocity.x += dx * scale;
            velocity.z += dz * scale;
        }
        // exponential approach never arrives, so a "stopped" mover keeps a millimetre of drift
        // forever — which a locomotion blend reads as walking
        if (!wanted && Math.abs(velocity.x) < stopThreshold && Math.abs(velocity.z) < stopThreshold) {
            velocity.x = 0f;
            velocity.z = 0f;
        }
    }

    /**
     * Replaces the horizontal velocity with what the sweep actually achieved, when something was in the way.
     *
     * <p>Not "zero it": vanilla's {@code Entity.move} clips each axis on its own, so a mover walking into a wall at an
     * angle keeps sliding along it. Zeroing both axes let the position slide while the velocity restarted from zero
     * every tick, so brushing a wall dropped the mover to a fraction of its speed and the locomotion blend stuttered.
     * Unreal does the same after {@code SlideAlongSurface}.
     *
     * <p>Never faster than what was asked for: {@code move} also shoves a mover out of a block it stood inside, and
     * read as a velocity that displacement would launch it across the world.
     */
    public static void adoptSweptVelocity(Vector3f velocity, Vector3f moved, float dt) {
        if (dt <= 1e-5f) {
            velocity.x = 0f;
            velocity.z = 0f;
            return;
        }
        velocity.x = slower(velocity.x, moved.x / dt);
        velocity.z = slower(velocity.z, moved.z / dt);
    }

    private static float slower(float asked, float achieved) {
        return Math.abs(achieved) < Math.abs(asked) ? achieved : asked;
    }

    /**
     * Drops upward velocity that ran into a ceiling. Shared because every mode that can send a mover upward needs it:
     * when only one had it, walking's jump left a mover pinned under a slab with a full jump's climb, which the
     * animation graph reads as a jump.
     */
    public static void stopAtCeiling(Vector3f velocity, boolean verticalCollision) {
        if (verticalCollision && velocity.y > 0f) {
            velocity.y = 0f;
        }
    }

    /**
     * A jump fires on a fresh press, not on a held key — what {@code MoveInput.jumpJustPressed} is worked out from,
     * once a tick, before any mode or move reads it. Not in the solver: jumping is a property of having legs, which a
     * flying sword should not pay for.
     */
    public static boolean jumpPressed(MoveInput input, CharacterMoveBlock legs) {
        return input.has(MoveFlags.JUMP) && !legs.jumpWasHeld;
    }

    // ---- facing ----

    /**
     * The facing the body is being asked for, as {@code (pitch, yaw, roll)}, the axis order a turn is proposed in. The
     * block each of Unreal's modes (Walking, Falling, Flying, Swimming) opens its {@code GenerateMove} with:
     *
     * <pre>{@code
     * if (!CharacterInputs || CharacterInputs->OrientationIntent.IsNearlyZero())
     *     IntendedOrientation = StartingSyncState->GetOrientation_WorldSpace();
     * else
     *     IntendedOrientation = CharacterInputs->GetOrientationIntentDir_WorldSpace().ToOrientationRotator();
     * IntendedOrientation = ApplyGravityToOrientationIntent(IntendedOrientation, ..., bShouldRemainVertical);
     * }</pre>
     *
     * <p>No intent is the current facing, not a sentinel, so "nothing to turn toward" and "already facing it" are the
     * same case; and this is the target a generator is handed, so a {@code LeashedTurnGenerator} standing still sees
     * its own facing and only the leash moves it.
     *
     * <p>No third branch facing the push when there is no intent: that was ours, and it made facing the way you walk a
     * property of walking rather than somebody's decision (see {@code MoveInput.orientationIntent}).
     *
     * <p>Levelled (pitch and roll zeroed) when the character settings say the body stays upright; without them nobody
     * has said so, and the facing passes through as asked.
     *
     * <p>In the body's own frame (doc 43): the intent is a world direction and the angles are measured against the
     * body's up, so the direction is turned into that frame first, as Unreal's
     * {@code ApplyGravityToOrientationIntent} takes it into gravity space before levelling it.
     */
    public static Vector3f intendedOrientation(
            MoveState state, MoveInput input, SharedSettings settings, Vector3fc up, Vector3f dest) {
        if (input.hasOrientationIntent()) {
            // any length: a request's is unit already, a hand-set one need not be, and the yaw
            // does not care while the pitch does
            Vector3f direction = worldToLocal(up, SCRATCH_V.get().set(input.orientationIntent));
            dest.set(
                    Orientation.pitchOf(direction.y / direction.length()),
                    Orientation.yawOf(direction.x, direction.z),
                    0f);
        } else {
            dest.set(state.pitch, state.yaw, state.roll);
        }
        var character = settings.characterMovement();
        if (character != null && character.shouldRemainVertical) {
            dest.x = 0f;
            dest.z = 0f;
        }
        return dest;
    }

    /**
     * The angular velocity that turns the body from where it points to {@code target} in one slice, no faster than
     * {@code rate}, as {@code (pitch, yaw, roll)} degrees per second — Unreal's
     * {@code UMovementUtils::ComputeAngularVelocityDegrees}: the whole difference over the step, then the vector
     * clamped to the rate, so a turn that is part heading, part pitch shares one budget.
     *
     * <p>A negative {@code rate} snaps, Unreal's convention. Short of the clamp the answer lands exactly on the target
     * this slice, which stops a body shivering either side of the facing it wants.
     *
     * <p>Per-axis differences of Euler angles rather than Unreal's quaternion difference: the state is three angles
     * ({@link Orientation}) and a turn is proposed as three rates. For heading alone, the only turn made on the
     * ground, the two are the same number.
     */
    public static Vector3f angularVelocityToward(
            MoveState state, Vector3fc target, float rate, float dt, Vector3f dest) {
        if (dt <= 0f) {
            return dest.zero();
        }
        dest.set(
                        wrapDegrees(target.x() - state.pitch),
                        wrapDegrees(target.y() - state.yaw),
                        wrapDegrees(target.z() - state.roll))
                .div(dt);
        if (rate >= 0f) {
            float length = dest.length();
            if (length > rate) {
                dest.mul(rate / length);
            }
        }
        return dest;
    }

    /**
     * The angular velocity that turns {@code from} toward {@code to} without overshooting, deg/s.
     *
     * <p>A rate rather than a new angle so it can go in a {@link ProposedMove} and be scaled by however much of the
     * tick a mode simulates: a mode change halfway through a tick costs half a tick of turning.
     *
     * <p>A negative {@code rate} snaps, Unreal's convention. The final approach lands exactly on the target; without
     * that a body oscillates around the facing it wants by up to a tick of turn, a shiver invisible to any test that
     * only asks whether it turned.
     */
    public static float turnToward(float from, float to, float rate, float dt) {
        float delta = wrapDegrees(to - from);
        if (dt <= 0f) {
            return 0f;
        }
        if (rate < 0f || Math.abs(delta) <= rate * dt) {
            return delta / dt; // arrive exactly, this slice
        }
        return delta < 0f ? -rate : rate;
    }

    /**
     * Turns {@code v} about the vertical axis by {@code degrees}, in place. Minecraft's yaw convention
     * ({@link Orientation}): local +Z at yaw θ points at {@code (−sin θ, cos θ)}, the rotation
     * {@code CharacterIntentBlock.worldPush} applies.
     *
     * <p>{@link StrictMath}: both ends of a connection run this (a base-relative request turned back into world
     * space), and {@code Math.sin} may answer a ulp differently on another JVM, a facing the server corrects for
     * nothing.
     */
    public static void rotateYaw(Vector3f v, float degrees) {
        double radians = StrictMath.toRadians(degrees);
        float cos = (float) StrictMath.cos(radians);
        float sin = (float) StrictMath.sin(radians);
        float x = v.x * cos - v.z * sin;
        float z = v.x * sin + v.z * cos;
        v.x = x;
        v.z = z;
    }

    /**
     * Takes out of {@code v} whatever part of it points off the plane — Unreal's {@code ConstrainDirectionToPlane}.
     *
     * <p>Needs no unit normal: it divides by the normal's own length, so an author who typed {@code (0, 0, 2)} gets
     * the plane they meant. A zero normal names no plane and leaves {@code v} alone, so an unconfigured constraint is
     * inert rather than a body frozen in place.
     */
    public static void projectOntoPlane(Vector3f v, Vector3f normal) {
        float lengthSq = normal.lengthSquared();
        if (lengthSq < 1e-8f) {
            return;
        }
        float along = v.dot(normal) / lengthSq;
        v.x -= normal.x * along;
        v.y -= normal.y * along;
        v.z -= normal.z * along;
    }

    /**
     * How far {@code (x, y, z)} lies off the plane {@code p · normal == offset}, in units of the normal, so the
     * correction that puts a body back is {@code normal × this} whatever the normal's length.
     *
     * <p>The subtraction is in doubles and only its small result is narrowed. A coordinate runs to 30,000,000 and a
     * float has 24 bits of mantissa: in float the position, the offset and the difference are quantised to whole
     * blocks out there, and the constraint silently stops holding far from spawn. {@code EntityMovementTarget}
     * narrows its own difference after subtracting for the same reason.
     */
    public static float offPlane(double x, double y, double z, Vector3f normal, double offset) {
        float lengthSq = normal.lengthSquared();
        if (lengthSq < 1e-8f) {
            return 0f;
        }
        double along = x * normal.x + y * normal.y + z * normal.z - offset;
        return (float) (along / lengthSq);
    }

    /** Where the plane through {@code (x, y, z)} with this normal sits — the offset that names it. */
    public static double planeOffset(double x, double y, double z, Vector3f normal) {
        return x * normal.x + y * normal.y + z * normal.z;
    }

    // ---- gravity and up (doc 43) ----

    /** The world's up, for the callers that have no body's to hand over. */
    public static final Vector3fc WORLD_UP = new Vector3f(0f, 1f, 0f);

    /**
     * Whether {@code up} is exactly the world's — every body's until something overrides its gravity, and the case
     * that takes no turning into a frame of its own.
     */
    public static boolean isWorldUp(Vector3fc up) {
        return up.x() == 0f && up.y() == 1f && up.z() == 0f;
    }

    /**
     * {@code v}, a direction in the world, as the body sees it — turned into the frame its angles are
     * measured in ({@code MoveState.worldToGravity}). In place.
     */
    public static Vector3f worldToLocal(Vector3fc up, Vector3f v) {
        return isWorldUp(up)
                ? v
                : worldToGravity(up, SCRATCH_Q.get()).conjugate().transform(v);
    }

    /** The other way: a direction in the body's frame, as the world sees it. In place. */
    public static Vector3f localToWorld(Vector3fc up, Vector3f v) {
        return isWorldUp(up) ? v : worldToGravity(up, SCRATCH_Q.get()).transform(v);
    }

    /** Per thread, for the helpers above — the solver runs on whichever thread ticks the entity. */
    private static final ThreadLocal<Quaternionf> SCRATCH_Q = ThreadLocal.withInitial(Quaternionf::new);

    private static final ThreadLocal<Vector3f> SCRATCH_V = ThreadLocal.withInitial(Vector3f::new);

    /**
     * Up, as gravity implies it — Unreal's {@code DeduceUpDirectionFromGravity}: away from gravity, or the world's up
     * when there is none. {@code gravity} and {@code dest} may be the same vector.
     */
    public static Vector3f upFromGravity(Vector3fc gravity, Vector3f dest) {
        // scaled down by its largest part before it is squared: a float squares to infinity from about 1.8e19, and a
        // huge gravity then came out as the zero vector, an up of no direction
        float largest = Math.max(Math.abs(gravity.x()), Math.max(Math.abs(gravity.y()), Math.abs(gravity.z())));
        if (!(largest > 1e-6f) || largest == Float.POSITIVE_INFINITY) {
            return dest.set(0f, 1f, 0f); // none, NaN or infinite: no direction to take
        }
        float x = gravity.x() / largest;
        float y = gravity.y() / largest;
        float z = gravity.z() / largest;
        float scale = -1f / (float) Math.sqrt(x * x + y * y + z * z);
        return dest.set(x * scale, y * scale, z * scale);
    }

    /**
     * The rotation that takes the world's up onto {@code up} — Unreal's
     * {@code GetWorldToGravityTransform}, {@code FQuat::FindBetweenNormals(UpVector, up)}: the
     * shortest arc, and a half turn about the world's x when {@code up} points straight down.
     *
     * <p>Computed from {@code up} every time. Unreal caches it and the cache goes stale (neither
     * {@code SetUpDirectionOverride} nor a change of physics volume refreshes it); its Chaos mover recomputes it every
     * tick for that reason.
     */
    public static Quaternionf worldToGravity(Vector3fc up, Quaternionf dest) {
        // about the axis world-up × up, by the angle between them. Not joml's rotationTo, whose "opposite" branch opens
        // at a dot of -1 + 1e-6 and so turns an up a thousandth of a radian off straight down into straight down. The
        // half angle in doubles through StrictMath: taken from the cross product's length, which stays exact near
        // straight down where up.y does not; joml's trigonometry may be its fast approximation, 1e-5 out; and both
        // ends of a prediction turn the same velocity by this, so it must agree to the bit
        double axisX = up.z();
        double axisZ = -up.x();
        double sin = StrictMath.sqrt(axisX * axisX + axisZ * axisZ);
        if (sin < 1e-7) {
            return up.y() >= 0f ? dest.identity() : dest.set(1f, 0f, 0f, 0f); // a half turn about x
        }
        double half = StrictMath.atan2(sin, up.y()) * 0.5;
        double scale = StrictMath.sin(half) / sin;
        return dest.set((float) (axisX * scale), 0f, (float) (axisZ * scale), (float) StrictMath.cos(half));
    }

    /**
     * How far a body's yaw turns when its up turns and the body turns with it (doc 43).
     *
     * <p>The body is carried from {@code from} to {@code to} by the shortest arc between them, the way a body stepping
     * from the floor onto a wall tips forward onto it, and its angles (measured in the frame {@link #worldToGravity}
     * names) stay what they were but for this: two frames that are each the shortest arc from the world's up are not
     * the shortest arc from each other, and the difference is a turn about the new up. Zero whenever either up is the
     * world's.
     *
     * <p>When the two are opposite every half turn is as short as any other; the one taken is about the body's own
     * level forward, so a body flipped onto the ceiling keeps looking where it looked, as Unreal's {@code MakeFromZX}
     * leaves it.
     *
     * @param yaw the body's yaw before the turn, degrees — only read when the ups are opposite
     * @return degrees to add to the yaw
     */
    public static float twistDegrees(Vector3fc from, Vector3fc to, float yaw) {
        Quaternionf fromFrame = worldToGravity(from, new Quaternionf());
        Quaternionf arc = shortestArc(
                from, to, fromFrame.transform(Orientation.forward(yaw, 0f, new Vector3f())), new Quaternionf());
        // what is left of the arc once both frames are taken out: a turn about +y by θ, which is
        // (0, sin θ/2, 0, cos θ/2) — and a yaw of −θ, yaw being a left-handed turn (Orientation)
        Quaternionf twist =
                worldToGravity(to, new Quaternionf()).conjugate().mul(arc).mul(fromFrame);
        double theta = 2.0 * StrictMath.atan2(twist.y, twist.w);
        return wrapDegrees((float) -StrictMath.toDegrees(theta));
    }

    /**
     * The shortest rotation taking the unit vector {@code from} onto {@code to}; when they are
     * opposite, the half turn about {@code axisIfOpposite} (which must be at right angles to
     * {@code from}). In doubles, through {@link StrictMath}, for {@link #worldToGravity}'s reasons.
     */
    public static Quaternionf shortestArc(Vector3fc from, Vector3fc to, Vector3fc axisIfOpposite, Quaternionf dest) {
        double ax = (double) from.y() * to.z() - (double) from.z() * to.y();
        double ay = (double) from.z() * to.x() - (double) from.x() * to.z();
        double az = (double) from.x() * to.y() - (double) from.y() * to.x();
        double sin = StrictMath.sqrt(ax * ax + ay * ay + az * az);
        double cos = (double) from.x() * to.x() + (double) from.y() * to.y() + (double) from.z() * to.z();
        if (sin < 1e-7) {
            if (cos >= 0.0) {
                return dest.identity();
            }
            double length = StrictMath.sqrt((double) axisIfOpposite.x() * axisIfOpposite.x()
                    + (double) axisIfOpposite.y() * axisIfOpposite.y()
                    + (double) axisIfOpposite.z() * axisIfOpposite.z());
            return dest.set(
                    (float) (axisIfOpposite.x() / length),
                    (float) (axisIfOpposite.y() / length),
                    (float) (axisIfOpposite.z() / length),
                    0f);
        }
        double half = StrictMath.atan2(sin, cos) * 0.5;
        double scale = StrictMath.sin(half) / sin;
        return dest.set((float) (ax * scale), (float) (ay * scale), (float) (az * scale), (float) StrictMath.cos(half));
    }

    /**
     * How far {@code rotation} turns about {@code up}, as a yaw in degrees: its twist about that axis (the swing–twist
     * split), a turn about the axis by θ read as a yaw of −θ ({@link Orientation}).
     *
     * <p>What a body standing on a base takes from the base's turn; the swing, the base tipping, it does not, because
     * it stands up straight. The twist rather than Unreal's "turn the facing by the whole rotation, then level it":
     * that levelling depends on which way the body faces, so a rider facing across a see-saw would spin as it rocked.
     * Zero when the rotation is a half turn about an axis across {@code up}, which has no twist to speak of.
     */
    public static float twistYawDegrees(double qx, double qy, double qz, double qw, Vector3fc up) {
        double along = qx * up.x() + qy * up.y() + qz * up.z();
        if (along == 0.0 && qw == 0.0) {
            return 0f;
        }
        return wrapDegrees((float) -StrictMath.toDegrees(2.0 * StrictMath.atan2(along, qw)));
    }

    /** The rotation a thing facing {@code yaw} degrees is turned by, about the world's up — through {@link StrictMath}. */
    public static Quaterniond yawRotation(double yaw, Quaterniond dest) {
        double half = -StrictMath.toRadians(yaw) * 0.5;
        return dest.set(0.0, StrictMath.sin(half), 0.0, StrictMath.cos(half));
    }

    /** Into [−180, 180), the same range and the same arithmetic as {@code Mth.wrapDegrees}. */
    public static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360f;
        if (wrapped >= 180f) {
            wrapped -= 360f;
        }
        if (wrapped < -180f) {
            wrapped += 360f;
        }
        return wrapped;
    }
}
