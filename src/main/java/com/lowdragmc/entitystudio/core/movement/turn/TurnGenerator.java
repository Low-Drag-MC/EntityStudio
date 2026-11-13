package com.lowdragmc.entitystudio.core.movement.turn;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import org.joml.Vector3f;

/**
 * How a body turns towards where it wants to face — Unreal's {@code ITurnGeneratorInterface}, "API for generating an
 * in-place orientation change, based on a starting state and a target orientation".
 *
 * <p>A replaceable object rather than a number, following Unreal's split (ours used to be one hardcoded step, which
 * made turning impossible to author):
 *
 * <ul>
 *   <li>where to face is an input, {@code FCharacterDefaultInputs.OrientationIntent}, written by whatever steers, zero
 *       meaning "no intent to change facing". The policy behind it (face the movement, the camera, the last direction)
 *       lives in the producer, not here and not in the solver;
 *   <li>how to get there is this object, hung off the movement mode as an {@code EditAnywhere, Instanced} property, so
 *       walking and flying can turn differently;
 *   <li>whether anything turns at all is the mixer's: a layered move that overrides carries its own angular velocity
 *       and the mode's is discarded.
 * </ul>
 *
 * <p>Unreal ships {@link LinearTurnGenerator}, {@link ExactDampedTurnGenerator} and, most importantly,
 * {@code UBlueprintableTurnGenerator} for a project to write its own (ours is {@link GraphTurnGenerator}). A fixed
 * rule with a rate dial cannot express "snap to the nearest enemy while this attack plays"; a replaceable object can,
 * which is why this is not another field on {@code SharedSettings}.
 *
 * <p>Returns an angular velocity in degrees per second, not a target angle (Unreal: "an additive angular velocity
 * (degrees/second)"). A rate composes — a slice of a tick costs a proportional part of the turn — which is why
 * {@link ProposedMove#angularYaw} is one too.
 *
 * <p>Authored numbers only, like a movement mode: a generator is created per mover, its fields are the author's
 * dials, and it may not remember anything between ticks. The solver is a pure function of state, input and settings,
 * and a field written during a tick would survive a rollback and desynchronise silently.
 *
 * <p>Its fields carry {@code @Configurable} but it does not implement {@code IConfigurable}: by
 * {@code ArchitectureGuardTest.theReplayedSimulationIsPure} the packages a rollback re-runs may not name LDLib2, except
 * for annotation types, which have no behaviour and so cannot make a replay diverge. Movement modes carry their dials
 * the same way; inspector rows are built outside this package.
 */
public abstract class TurnGenerator {

    /** Namespaced registry id — {@code "es:linear"}. Stable across sides and across saves. */
    public abstract String id();

    /**
     * The turn to make this slice, as degrees per second about each axis. {@code target*} is where the body is being
     * asked to face; the current orientation is on {@code state}. A generator that wants to do nothing returns zero,
     * which is not the same as being absent ({@code MoveSolver}: absent means "use the default").
     *
     * @param env      the world as this tick sees it, with the asset libraries: where a graph-authored rule resolves
     *                 its graph. Unreal's {@code GetTurn} takes {@code FMoverTickStartData} and a
     *                 {@code UMoverBlackboard} for the same purpose.
     * @param proposed Unreal's {@code FProposedMove} argument, but empty: Unreal calls {@code GetTurn} inside
     *                 {@code ComputeControlledGroundMove}, after the linear half; {@code MoveSolver} calls it before
     *                 the mode runs, so the turn is in place for a mode that wants to overwrite it. To turn toward
     *                 where the body is going, read {@code state.velocity} (last tick's, and real). Passed so the
     *                 signature need not change if the order does.
     * @param out      written and returned, so a per-tick path allocates nothing
     */
    public abstract Vector3f getTurn(
            float targetYaw,
            float targetPitch,
            float targetRoll,
            MoveState state,
            MoveInput input,
            MoveEnv env,
            SharedSettings settings,
            float dt,
            ProposedMove proposed,
            Vector3f out);

    /** An independent copy — a mover gets its own, so one body's dials are not every body's. */
    public abstract TurnGenerator copy();

    /**
     * This generator's dials as one string, the form it is saved and sent in: the id, then the fields, space
     * separated. Only {@link #writeFields} is overridden, so no subclass can forget the id.
     *
     * <p>A string, not a codec, because a codec cannot be declared here: {@code ArchitectureGuardTest} forbids
     * {@code core/movement} from naming {@code com/mojang}, so the {@code Codec} is assembled on the runtime side from
     * these two methods ({@code ESAccessors}), as for {@code ChannelRule} and {@code AnimPhysSphericalLimit}.
     */
    public final String write() {
        String fields = writeFields();
        return fields.isEmpty() ? id() : id() + " " + fields;
    }

    /** This generator's own dials, space separated; empty when it has none. */
    protected abstract String writeFields();

    /**
     * Reads back what {@link #writeFields} wrote: what followed the id, possibly shorter than expected (a save from a
     * build whose version had fewer dials). A field with nothing to read keeps its default.
     */
    protected abstract void readFields(String[] fields);

    /** Reads {@code fields[index]} as a float, or leaves {@code fallback} when it is not there. */
    protected static float floatAt(String[] fields, int index, float fallback) {
        if (index < 0 || index >= fields.length) {
            return fallback;
        }
        try {
            return Float.parseFloat(fields[index]);
        } catch (NumberFormatException malformed) {
            return fallback;
        }
    }

    @Override
    public String toString() {
        return id();
    }
}
