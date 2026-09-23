package com.lowdragmc.entitystudio.core.movement.settings;

import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * <b>Whether this body's movement is locked to a plane</b> — Unreal's {@code FPlanarConstraint}
 * ({@code ConstrainedMoveUtils.h:15-34}), and what a 2.5D game is made of: a side-scrolling
 * corridor, a boss that circles on one ring, a rail a minecart-like thing runs along.
 *
 * <h2>⚠️ A settings bundle where Unreal has a struct on the component</h2>
 *
 * <p>{@code UMoverComponent} holds one of these directly and exposes
 * {@code Get/SetPlanarConstraint}, so a game turns one on by calling a setter. That cannot work
 * here: a setter mutates the component, and a correction that rewinds past the call leaves the
 * plane on — or off — for the ticks being replayed, with nothing to put it back. Ours is a
 * <b>settings bundle</b> so that {@code PlaneConstraintModifier} can switch it on for a while by
 * deriving the tick's settings, which a rollback reproduces exactly.
 *
 * <p>It is declared by {@code MovementComponent} rather than by any mode, because that is where
 * Unreal keeps it and because it is true of the <i>body</i> rather than of any one way of moving:
 * {@code MoveSolver} applies it whatever mode is running.
 *
 * <p>Both halves of the rule are in {@code MoveSolver.constrainToPlane}: the proposed velocity and
 * step have their off-plane part taken out ({@code ConstrainDirectionToPlane}), and a body that has
 * drifted is pulled back ({@code SnapUpdatedComponentToPlane}).
 */
public class PlanarConstraintSettings implements MovementSettings {

    public static final MovementSettingsType<PlanarConstraintSettings> TYPE =
            MovementSettingsTypes.register("es:planar_constraint", PlanarConstraintSettings.class,
                    PlanarConstraintSettings::new);

    @Configurable(name = "es.movement.planar_constraint", tips = "es.movement.planar_constraint.tips")
    public boolean constrainToPlane = false;

    /**
     * Which way is "off the plane". Need not be unit length; a zero names no plane and leaves the
     * body free, which is what makes an unconfigured constraint inert rather than a body frozen.
     *
     * <p>Defaults to Z, so the body runs along the X axis — the side-scroller a flat constraint is
     * usually wanted for.
     */
    @Configurable(name = "es.movement.planar_constraint_normal",
            tips = "es.movement.planar_constraint_normal.tips")
    public Vector3f planeConstraintNormal = new Vector3f(0f, 0f, 1f);

    /**
     * <b>Where the plane sits along its normal</b>: the plane is every point whose dot product with
     * {@link #planeConstraintNormal} is this. With the default Z normal it is simply the world Z the
     * body is held at.
     *
     * <h2>⚠️⚠️⚠️ A double, and that is not fussiness</h2>
     *
     * <p>Unreal names a plane with an origin <i>point</i> ({@code PlaneConstraintOrigin}), and the
     * obvious port of that is a {@code Vector3f}. It does not work here: a Minecraft coordinate runs
     * to 30,000,000 and a float has 24 bits of mantissa, so one float step is <b>1 block at ten
     * million and 2 at the border</b> — the plane could not even be named out there, let alone held
     * to. Written as a float origin first; the game tests caught it because GameTest places its
     * structures at coordinates like 10,875,603 and every assertion failed by half a block.
     *
     * <p>A single distance rather than a point because that is all the correction needs, and because
     * it is the only part that has to be precise — a normal is a <i>direction</i>, and a direction
     * is small numbers whatever the world coordinates are. (Unreal's {@code FVector} is doubles
     * since 5.0, so an origin point is double-precision there too; ours has to be a number LDLib2
     * can draw, and it has a row for {@code double} and none for a double vector.)
     */
    @Configurable(name = "es.movement.planar_constraint_offset",
            tips = "es.movement.planar_constraint_offset.tips")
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
        // ⚠️⚠️⚠️ Copied INTO, never assigned. Assigning would leave the derived collection and the
        // author's sharing one vector, so the first modifier that set a plane would write it into
        // the author's settings — permanently, and invisibly, because everything would still read
        // the value it expected until the modifier expired and the plane stayed.
        planeConstraintNormal.set(from.planeConstraintNormal);
        planeConstraintOffset = from.planeConstraintOffset;
    }
}
