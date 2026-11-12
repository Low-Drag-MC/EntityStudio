package com.lowdragmc.entitystudio.core.movement.turn;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import org.joml.Vector3f;

/**
 * <b>How a body turns towards where it wants to face</b> — Unreal's {@code ITurnGeneratorInterface}
 * ({@code MoveLibrary/ModularMovement.h:17-36}), whose own summary is "API for generating an
 * in-place orientation change, based on a starting state and a target orientation".
 *
 * <h2>⭐⭐⭐ Why this is a replaceable object and not a number</h2>
 *
 * <p>Unreal's split is worth stating in full, because ours used to be one hardcoded step and that is
 * what made "turning" impossible to author:
 *
 * <ul>
 *   <li><b>Where to face</b> is an <i>input</i> — {@code FCharacterDefaultInputs.OrientationIntent},
 *       written by whatever is steering, with a zero vector meaning "no intent to change facing".
 *       The policy behind it (face the way I am moving / face the camera / hold the last direction)
 *       lives in the producer, not here and not in the solver.</li>
 *   <li><b>How to get there</b> is this object, and it hangs off the movement mode as an
 *       {@code EditAnywhere, Instanced} property, so walking and flying can turn differently.</li>
 *   <li><b>Whether anything gets to turn at all</b> is the mixer's: a layered move that overrides
 *       carries its own angular velocity and the mode's is discarded.</li>
 * </ul>
 *
 * <p>Unreal ships {@link LinearTurnGenerator} and {@link ExactDampedTurnGenerator} and — the part
 * that matters most — {@code UBlueprintableTurnGenerator}, a base class whose only purpose is to let
 * a project write its own in Blueprint. A fixed rule with a rate dial cannot express "snap to the
 * nearest enemy while this attack plays"; a replaceable object can, and that is the whole reason
 * this type exists rather than another field on {@code SharedSettings}.
 *
 * <h2>The contract</h2>
 *
 * <p>Returns an <b>angular velocity in degrees per second</b>, not a target angle. Unreal's own
 * wording: "Returns an additive angular velocity (degrees/second) based on the starting state and
 * the timestep." A rate composes — a slice of a tick costs a proportional part of the turn — which
 * is the same reason {@link ProposedMove#angularYaw} is a rate.
 *
 * <p>⚠️ <b>Authored numbers only, like a movement mode.</b> A generator is created per mover and its
 * fields are the author's dials; it may not remember anything between ticks. The solver is a pure
 * function of state, input and settings, and a field written during a tick would survive a rollback
 * and desynchronise silently.
 *
 * <p>⚠️⚠️ <b>It does not implement {@code IConfigurable}</b>, though its fields carry
 * {@code @Configurable}. That is {@code ArchitectureGuardTest.theReplayedSimulationIsPure} holding
 * the line it exists for: the packages a rollback re-runs may not name LDLib2 at all, and only
 * annotation types are excepted — they have no behaviour, so they cannot make a replay diverge.
 * Movement modes carry their dials the same way, and the rows an inspector draws are built outside
 * this package where the UI already lives.
 */
public abstract class TurnGenerator {

    /** Namespaced registry id — {@code "es:linear"}. Stable across sides and across saves. */
    public abstract String id();

    /**
     * The turn to make this slice, as degrees per second about each axis.
     *
     * <p>{@code target*} is where the body is being asked to face; the current orientation is on
     * {@code state}. A generator that wants to do nothing returns a zero vector, which is not the
     * same as being absent — see {@code MoveSolver}, where absent means "use the default".
     *
     * @param env      the world as this tick sees it, and the asset libraries with it. Unreal's
     *                 {@code GetTurn} takes {@code FMoverTickStartData} and a {@code UMoverBlackboard}
     *                 for the same purpose; a generator whose rule lives in an authored graph needs
     *                 somewhere to resolve that graph from, and this is it.
     * @param proposed the proposal being built for this slice — Unreal's {@code FProposedMove}
     *                 argument ({@code ModularMovement.h:35}).
     *                 <p>⚠️⚠️⚠️ <b>It is empty.</b> Unreal calls {@code GetTurn} from inside
     *                 {@code ComputeControlledGroundMove}, after the linear half is computed;
     *                 {@code MoveSolver} calls it <i>before</i> the mode runs, because the turn has
     *                 to be in place for a mode that wants to overwrite it. So "turn toward where
     *                 the body is actually going" cannot be read off this argument — use
     *                 {@code state.velocity}, which is last tick's and is real. It is passed at all
     *                 so that a generator still gets whatever a layered move or an earlier step put
     *                 there, and so the signature does not have to change if the ordering ever does.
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
     * This generator's dials, as one string — the form it is saved and sent in.
     *
     * <p>⚠️ <b>A string rather than a codec, because a codec cannot be declared here.</b>
     * {@code ArchitectureGuardTest} forbids {@code core/movement} from naming {@code com/mojang} at
     * all, so the {@code Codec} that persists this is assembled on the runtime side out of these
     * two methods ({@code ESAccessors}) — which is the same arrangement {@code ChannelRule} and
     * {@code AnimPhysSphericalLimit} already use, for the same reason.
     *
     * <p>The id comes first and the fields after it, space separated. Only {@link #writeFields} is
     * overridden: the id is not a subclass's to forget.
     */
    public final String write() {
        String fields = writeFields();
        return fields.isEmpty() ? id() : id() + " " + fields;
    }

    /** This generator's own dials, space separated; empty when it has none. */
    protected abstract String writeFields();

    /**
     * Reads back what {@link #writeFields} wrote. The array is what followed the id, and may be
     * shorter than this generator expects — an older save, or one written by a build whose version
     * of this generator had fewer dials. A field with nothing to read keeps its default.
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
