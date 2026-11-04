package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.movement.EntityLocator;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * <b>A push away from a point, or a pull toward it, on whatever is close enough</b> — Unreal's
 * {@code FLayeredMove_RadialImpulse} ({@code BasicLayeredMoves.h:351-412}, {@code .cpp:575-691}): an
 * explosion, a vortex, a gravity well.
 *
 * <p>Term for term. Within {@link #radius} of the centre the body is given {@link #magnitude} blocks a
 * second along the line from it, less what {@link #distanceFalloff} and {@link #magnitudeOverTime} take
 * off; outside it the move contributes <b>nothing</b> — not a stop, which the mixer would weigh against
 * everything else moving the body. Additive, and one tick long, unless told otherwise.
 *
 * <p>⚠️ Both curves are read at an x of their own, not across their keys: the falloff at
 * {@code distance / radius} and the time curve at {@code elapsed / duration}, each clamped to
 * {@code [0, 1]} — Unreal's {@code GetFloatValue} of those, so a curve keyed across zero to one means
 * what it looks like. Each takes off {@code 1 − value}, and what is left is clamped to {@code [0, 1]}.
 */
public final class RadialImpulseMove extends LayeredMove {

    public static final LayeredMoveType<RadialImpulseMove> TYPE =
            LayeredMoves.register("es:radial_impulse", RadialImpulseMove::new);

    /** Unreal's {@code GetSafeNormal} threshold on the squared length — below it there is no direction. */
    private static final double SMALL_SQUARED = 1.0E-8;

    /** The centre, world space. */
    public final Vector3d location = new Vector3d();

    /** An entity to be the centre instead — Unreal's {@code LocationActor}. {@link EntityLocator#NONE} for {@link #location}. */
    public int locationEntity = EntityLocator.NONE;

    /** How far from the centre a body is reached, blocks. */
    public float radius = 1f;

    /** Blocks per second, at full strength. */
    public float magnitude;

    /** Away from the centre; off to pull toward it. */
    public boolean push = true;

    /** Nothing along the body's up — Unreal's {@code bNoVerticalVelocity}, a push that keeps feet on the ground. */
    public boolean noVerticalVelocity;

    /**
     * Strength by {@code distance / radius}. None is full strength everywhere inside.
     *
     * <p>⚠️ This and {@link #magnitudeOverTime} are shared with the move's copies, as Unreal's curve asset pointers are: set a
     * new curve rather than editing one already queued.
     */
    @Nullable
    public RichCurve distanceFalloff;

    /** Strength by {@code elapsed / duration}, for a move that lasts. None is full strength throughout. */
    @Nullable
    public RichCurve magnitudeOverTime;

    /** Whether to push along {@link #fixedWorldYaw} / {@link #fixedWorldPitch} instead of from the centre. */
    public boolean useFixedWorldDirection;

    /** Degrees, {@link Orientation}'s convention — Unreal's {@code FixedWorldDirection}. */
    public float fixedWorldYaw;
    public float fixedWorldPitch;

    public RadialImpulseMove() {
        duration = 0f;
        mixMode = MoveMixMode.ADDITIVE_VELOCITY;
    }

    /** A push of {@code magnitude} blocks a second out of a sphere of {@code radius} blocks round {@code x, y, z}. */
    public static RadialImpulseMove pushFrom(double x, double y, double z, float radius, float magnitude) {
        RadialImpulseMove move = new RadialImpulseMove();
        move.location.set(x, y, z);
        move.radius = radius;
        move.magnitude = magnitude;
        return move;
    }

    @Override
    public LayeredMoveType<?> type() {
        return TYPE;
    }

    @Override
    public boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                SharedSettings settings, ProposedMove out) {
        centre.set(location);
        if (locationEntity != EntityLocator.NONE && env.entities != null) {
            env.entities.locate(locationEntity, centre);
        }
        double dx = centre.x - state.locationX();
        double dy = centre.y - state.locationY();
        double dz = centre.z - state.locationZ();
        double distanceSquared = dx * dx + dy * dy + dz * dz;
        double distance = Math.sqrt(distanceSquared);
        if (!(distance < radius)) {
            return false;
        }
        float factor = 1f;
        if (MoveCurves.has(distanceFalloff)) {
            factor -= 1f - distanceFalloff.eval(clamp01((float) (distance / radius)));
        }
        if (MoveCurves.has(magnitudeOverTime) && duration > 0f) {
            factor -= 1f - magnitudeOverTime.eval(clamp01(elapsed / duration));
        }
        float strength = magnitude * clamp01(factor);
        if (useFixedWorldDirection) {
            Orientation.forward(fixedWorldYaw, fixedWorldPitch, out.velocity).mul(strength);
        } else if (distanceSquared < SMALL_SQUARED) {
            out.velocity.zero();
        } else {
            double scale = (push ? -strength : strength) / distance;
            out.velocity.set((float) (dx * scale), (float) (dy * scale), (float) (dz * scale));
        }
        // proposed in the body's frame (doc 43), where "along its up" is simply y
        MovementUtils.worldToLocal(env.up, out.velocity);
        if (noVerticalVelocity) {
            out.velocity.y = 0f;
        }
        return true;
    }

    private static float clamp01(float value) {
        return value < 0f ? 0f : value > 1f ? 1f : value;
    }

    /** Filled before it is read — per instance so a tick allocates nothing. */
    private final Vector3d centre = new Vector3d();

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.f64(location.x);
        out.f64(location.y);
        out.f64(location.z);
        out.i32(locationEntity);
        out.f32(radius);
        out.f32(magnitude);
        out.bool(push);
        out.bool(noVerticalVelocity);
        MoveCurves.write(out, distanceFalloff);
        MoveCurves.write(out, magnitudeOverTime);
        out.bool(useFixedWorldDirection);
        out.f32(fixedWorldYaw);
        out.f32(fixedWorldPitch);
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        location.set(in.f64(), in.f64(), in.f64());
        locationEntity = in.i32();
        radius = in.f32();
        magnitude = in.f32();
        push = in.bool();
        noVerticalVelocity = in.bool();
        distanceFalloff = MoveCurves.readCurve(in);
        magnitudeOverTime = MoveCurves.readCurve(in);
        useFixedWorldDirection = in.bool();
        fixedWorldYaw = in.f32();
        fixedWorldPitch = in.f32();
    }

    @Override
    public LayeredMove copy() {
        RadialImpulseMove copy = copyBase(new RadialImpulseMove());
        copy.location.set(location);
        copy.locationEntity = locationEntity;
        copy.radius = radius;
        copy.magnitude = magnitude;
        copy.push = push;
        copy.noVerticalVelocity = noVerticalVelocity;
        // shared, as Unreal's curve assets are — see MoveCurves
        copy.distanceFalloff = distanceFalloff;
        copy.magnitudeOverTime = magnitudeOverTime;
        copy.useFixedWorldDirection = useFixedWorldDirection;
        copy.fixedWorldYaw = fixedWorldYaw;
        copy.fixedWorldPitch = fixedWorldPitch;
        return copy;
    }
}
