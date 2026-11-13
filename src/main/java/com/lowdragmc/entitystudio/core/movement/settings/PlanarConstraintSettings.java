package com.lowdragmc.entitystudio.core.movement.settings;

import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * Whether this body's movement is locked to a plane — Unreal's {@code FPlanarConstraint}, and what a 2.5D game is
 * made of: a side-scrolling corridor, a boss that circles on one ring, a rail a minecart-like thing runs along.
 *
 * <p>A settings bundle where Unreal has a struct on the component. {@code UMoverComponent} holds one directly behind
 * {@code Get/SetPlanarConstraint}, so a game turns it on with a setter. That cannot work here: a setter mutates the
 * component, and a correction that rewinds past the call leaves the plane on (or off) for the replayed ticks with
 * nothing to put it back. As settings, {@code PlaneConstraintModifier} can switch it on for a while by deriving the
 * tick's settings, which a rollback reproduces exactly.
 *
 * <p>Declared by {@code MovementComponent} rather than any mode, as Unreal keeps it, because it is true of the body
 * rather than of one way of moving: {@code MoveSolver} applies it whatever mode is running. Both halves of the rule
 * are in {@code MoveSolver.constrainToPlane}: the proposed velocity and step lose their off-plane part
 * ({@code ConstrainDirectionToPlane}), and a body that has drifted is pulled back
 * ({@code SnapUpdatedComponentToPlane}).
 */
public class PlanarConstraintSettings implements MovementSettings {

    public static final MovementSettingsType<PlanarConstraintSettings> TYPE = MovementSettingsTypes.register(
            "es:planar_constraint", PlanarConstraintSettings.class, PlanarConstraintSettings::new);

    @Configurable(name = "es.movement.planar_constraint", tips = "es.movement.planar_constraint.tips")
    public boolean constrainToPlane = false;

    /**
     * Which way is "off the plane". Need not be unit length; a zero names no plane and leaves the body free, so an
     * unconfigured constraint is inert rather than a frozen body. Defaults to Z, so the body runs along X: the
     * side-scroller a flat constraint is usually wanted for.
     */
    @Configurable(name = "es.movement.planar_constraint_normal", tips = "es.movement.planar_constraint_normal.tips")
    public Vector3f planeConstraintNormal = new Vector3f(0f, 0f, 1f);

    /**
     * Where the plane sits along its normal: the plane is every point whose dot product with
     * {@link #planeConstraintNormal} is this. With the default Z normal it is simply the world Z the body is held at.
     *
     * <p>A double, and not out of fussiness. Unreal names a plane with an origin point ({@code PlaneConstraintOrigin}),
     * whose obvious port is a {@code Vector3f}, and that fails here: a coordinate runs to 30,000,000 and a float has 24
     * bits of mantissa, so one float step is 1 block at ten million and 2 at the border, and the plane could not even
     * be named out there. (It was a float origin first; GameTest places structures at coordinates like 10,875,603, and
     * every assertion failed by half a block.)
     *
     * <p>A single distance rather than a point because that is all the correction needs and the only part that has to
     * be precise: a normal is a direction, small numbers whatever the world coordinates. (Unreal's {@code FVector} is
     * doubles since 5.0, so its origin is double-precision too; ours has to be something LDLib2 can draw, which has a
     * row for {@code double} and none for a double vector.)
     */
    @Configurable(name = "es.movement.planar_constraint_offset", tips = "es.movement.planar_constraint_offset.tips")
    public double planeConstraintOffset = 0;

    @Override
    public MovementSettingsType<?> type() {
        return TYPE;
    }

    @Override
    public String displayName() {
        return "es.movement.settings.planar_constraint";
    }

    @Override
    public void copyFrom(MovementSettings other) {
        PlanarConstraintSettings from = (PlanarConstraintSettings) other;
        constrainToPlane = from.constrainToPlane;
        // Copied into, never assigned: assigning would leave the derived collection and the author's sharing one
        // vector, so the first modifier that set a plane would write it into the author's settings, permanently and
        // invisibly — everything reads as expected until the modifier expires and the plane stays.
        planeConstraintNormal.set(from.planeConstraintNormal);
        planeConstraintOffset = from.planeConstraintOffset;
    }
}
