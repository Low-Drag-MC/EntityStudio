package com.lowdragmc.entitystudio.core.movement.modifier;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.joml.Vector3f;

/**
 * Locks a body to a plane for as long as it runs: the runtime way into {@link PlanarConstraintSettings}.
 *
 * <p>A modifier, not a setting a script writes. {@code SharedSettings} is what an author set and the simulation may
 * not touch it: replaying past ticks against a newly written plane is wrong, and snapshotting the plane so a rollback
 * restores it would forget that it was ever set. A modifier lives in {@link MoveState}, so it replicates and rolls
 * back; it derives the tick's settings rather than writing the author's; and it ends by ceasing to exist, with nothing
 * to put back. A cutscene pinning a body to a rail for four seconds is a four-second modifier, and a correction that
 * rewinds into its middle reproduces exactly the plane that tick ran under.
 *
 * <p>Queueing it gets both halves of the constraint together, the direction rule and the location rule of
 * {@code MoveSolver.constrainToPlane}: neither is reachable on its own, and neither means much without the other.
 */
public final class PlaneConstraintModifier extends MovementModifier {

    public static final MovementModifierType<PlaneConstraintModifier> TYPE =
            MovementModifiers.register("es:plane_constraint", PlaneConstraintModifier::new);

    /**
     * Which way is "off the plane". Need not be unit length; a zero names no plane and does nothing at all rather than
     * freezing the body.
     */
    @ScriptProperty(name = "planeNormal")
    public Vector3f normal = new Vector3f(0f, 0f, 1f);

    /**
     * Where the plane sits along its normal — with a Z normal, simply the world Z to hold the body at. A graph's numbers
     * are floats: at the distances anybody plays at that is accurate to under a millimetre, and out past ten million
     * blocks to about a block.
     *
     * @implNote See {@link PlanarConstraintSettings#planeConstraintOffset} for why this is a distance and not a point;
     * {@link com.lowdragmc.entitystudio.core.movement.MovementUtils#planeOffset} is how a caller works the number out
     * from a position it already has. One set from Java is exact.
     */
    @ScriptProperty(name = "planeOffset")
    public double offset = 0;

    public PlaneConstraintModifier() {}

    /** The plane {@code p · normal == offset}, for this long. */
    public static PlaneConstraintModifier of(Vector3f normal, double offset, float seconds) {
        PlaneConstraintModifier modifier = new PlaneConstraintModifier();
        modifier.normal.set(normal);
        modifier.offset = offset;
        modifier.duration = seconds;
        return modifier;
    }

    @Override
    public MovementModifierType<?> type() {
        return TYPE;
    }

    @Override
    public void applyTo(SharedSettings settings, MoveState state) {
        PlanarConstraintSettings plane = settings.get(PlanarConstraintSettings.TYPE);
        if (plane == null || normal.lengthSquared() < 1e-8f) {
            return;
        }
        plane.constrainToPlane = true;
        plane.planeConstraintNormal.set(normal);
        plane.planeConstraintOffset = offset;
    }

    /** {@code f64} for the offset: it is a world coordinate (see the field). */
    @Override
    public void write(ESStateOut out) {
        out.f32(normal.x);
        out.f32(normal.y);
        out.f32(normal.z);
        out.f64(offset);
    }

    /** One read per line: Java evaluates arguments left to right, but a decoder is not the place to lean on that. */
    @Override
    public void read(ESStateIn in) {
        float nx = in.f32();
        float ny = in.f32();
        float nz = in.f32();
        normal.set(nx, ny, nz);
        offset = in.f64();
    }

    @Override
    public MovementModifier copy() {
        PlaneConstraintModifier copy = copyBaseTo(new PlaneConstraintModifier());
        copy.normal.set(normal);
        copy.offset = offset;
        return copy;
    }
}
