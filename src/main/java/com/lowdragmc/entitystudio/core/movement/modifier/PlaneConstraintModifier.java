package com.lowdragmc.entitystudio.core.movement.modifier;

import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * <b>Locks a body to a plane for as long as it runs</b> — the runtime way into
 * {@link PlanarConstraintSettings}.
 *
 * <h2>⭐ Why a modifier and not a setting a script writes</h2>
 *
 * <p>{@code SharedSettings} is what an author set and the simulation may not touch it — a script that
 * wrote a plane into it would break replay in the way that class spells out: replaying past ticks
 * against the new plane is wrong, and snapshotting the plane so a rollback restores it would forget
 * that the plane was ever set.
 *
 * <p>A modifier is the mechanism that already solves this. It lives in {@link MoveState}, so it
 * replicates and rolls back; it derives the tick's settings rather than writing the author's; and
 * it ends by ceasing to exist, with nothing to put back. A cutscene that pins a body to a rail for
 * four seconds is a four-second modifier, and a correction that rewinds into the middle of it
 * reproduces exactly the plane that tick ran under.
 *
 * <p>⚠️ Both halves of the constraint follow from the derived settings, so queueing this gets the
 * direction rule and the location rule together — they are the two halves of
 * {@code MoveSolver.constrainToPlane}. Neither is reachable on its own and neither means much
 * without the other.
 */
public final class PlaneConstraintModifier extends MovementModifier {

    public static final MovementModifierType<PlaneConstraintModifier> TYPE =
            MovementModifiers.register("es:plane_constraint", PlaneConstraintModifier::new);

    /**
     * Which way is "off the plane". Need not be unit length.
     *
     * <p>⚠️ A zero names no plane, and a modifier carrying one does nothing rather than freezing
     * the body — which is what an unwired pin would otherwise produce.
     */
    @Configurable(name = "es.movement.modifier.plane_normal",
            tips = "es.movement.modifier.plane_normal.tips")
    public Vector3f normal = new Vector3f(0f, 0f, 1f);

    /**
     * Where the plane sits along that normal — see {@link PlanarConstraintSettings#planeConstraintOffset} for
     * why this is a distance and not a point.
     *
     * <p>⚠️ A graph's pin for it is a <b>float</b>, because that is what a graph's numbers are. At
     * the distances anybody plays at the difference is under a millimetre; out past ten million
     * blocks a script-set plane is only accurate to a block, and one set from Java or from the
     * Inspector is exact. {@link com.lowdragmc.entitystudio.core.movement.MovementUtils#planeOffset}
     * is how a caller works the number out from a position it already has.
     */
    @Configurable(name = "es.movement.modifier.plane_offset",
            tips = "es.movement.modifier.plane_offset.tips")
    public double offset = 0;

    public PlaneConstraintModifier() {
    }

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

    /** ⚠️ {@code f64} for the offset. It is a world coordinate; see the field. */
    @Override
    public void write(ESStateOut out) {
        out.f32(normal.x);
        out.f32(normal.y);
        out.f32(normal.z);
        out.f64(offset);
    }

    /** ⚠️ One read per line. Java evaluates arguments left to right, but a decoder is not the place to lean on that. */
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
