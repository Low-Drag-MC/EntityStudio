package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import net.minecraft.world.entity.Entity;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>Something is steering this.</b> Owns the intent accumulator and the control rotation.
 *
 * <p>Unreal's {@code UPawnMovementComponent}: {@code AddInputVector} / {@code ConsumeInputVector},
 * and the fact that a controller writes intent and nothing else. Everything above this level can be
 * driven by a player, an AI, a cutscene or a test, interchangeably, because they all speak the same
 * two sentences — "push this way" and "look that way".
 *
 * <p><b>Why the level exists.</b> A controller should only have to know one type. A floating boss, a
 * camera pawn or a ghost wants intent and its own modes — hovering, charging, dashing — but not a
 * floor, step-up or a jump budget. Extending this rather than {@link CharacterMovementComponent} is
 * how it says so, and it is why the mode table is built one level further down instead of here.
 *
 * <p>The intent is <b>accumulated, not assigned</b>, and cleared on consumption. That is what lets
 * several systems push in one tick without knowing about each other — a controller, a wind volume,
 * a conveyor — which is exactly why Unreal's is an accumulator too.
 */
public abstract class PawnMovementComponent extends MovementComponent {

    private final Vector3f pendingInput = new Vector3f();
    private final Vector3f lastInput = new Vector3f();
    private int pendingFlags;
    private float controlYaw;
    private float controlPitch;
    private boolean controlRotationSet;
    private boolean ignoreInput;

    /**
     * Adds to this tick's intent. World space, and <b>not</b> normalised.
     *
     * <p>Magnitude is meaningful: half a stick is half speed. The solver clamps the total to 1, so
     * two systems each pushing fully cannot produce double speed.
     */
    public void addInputVector(float x, float y, float z) {
        if (!ignoreInput) {
            pendingInput.add(x, y, z);
        }
    }

    public void addInputVector(Vector3fc worldVector) {
        addInputVector(worldVector.x(), worldVector.y(), worldVector.z());
    }

    public void setIntentFlag(int flag, boolean on) {
        if (!ignoreInput) {
            pendingFlags = MoveFlags.with(pendingFlags, flag, on);
        }
    }

    /**
     * Where the controller is looking — separate from where the body is facing.
     *
     * <p>They are different quantities and conflating them is a mistake that is expensive to undo:
     * aim offsets and turn-in-place are both built on the difference, and a mover that turns its
     * whole body to look at something can never express either.
     */
    public void setControlRotation(float yaw, float pitch) {
        controlYaw = yaw;
        controlPitch = pitch;
        controlRotationSet = true;
    }

    /**
     * Where the controller is looking, or the body's own facing while nothing is steering.
     *
     * <p>The fallback is not a placeholder: an unsteered mover <i>is</i> looking where it faces, so
     * the aim offset an animation graph computes from {@code controlYaw - actorYaw} comes out at
     * zero, which is the truth. Returning the raw field instead reported a control yaw of 0° for
     * every mover ever built — nothing calls {@link #setControlRotation} until a controller exists —
     * so an entity facing south read as 180° of aim offset and its upper body twisted for no reason.
     * Nothing consumed it yet, which is exactly why it would have shipped.
     */
    public float controlYaw() {
        return controlRotationSet ? controlYaw : bodyYaw();
    }

    public float controlPitch() {
        return controlRotationSet ? controlPitch : bodyPitch();
    }

    /** Whether anything has actually steered this — as opposed to the body's facing standing in. */
    public boolean hasControlRotation() {
        return controlRotationSet;
    }

    private float bodyYaw() {
        IMovementTarget moved = target();
        if (moved != null) {
            return moved.yaw();
        }
        Entity entity = hostEntity();
        return entity == null ? 0f : entity.getYRot();
    }

    private float bodyPitch() {
        IMovementTarget moved = target();
        if (moved != null) {
            return moved.pitch();
        }
        Entity entity = hostEntity();
        return entity == null ? 0f : entity.getXRot();
    }

    /** Last tick's intent, kept after consumption — "was anything asked for" outlives the tick. */
    public Vector3f lastInputVector(Vector3f dest) {
        return dest.set(lastInput);
    }

    /** Stops accepting intent — a stun, a cutscene, a dead pawn. Existing velocity still applies. */
    public void setIgnoreInput(boolean ignore) {
        this.ignoreInput = ignore;
        if (ignore) {
            pendingInput.zero();
            pendingFlags = MoveFlags.NONE;
        }
    }

    public boolean isInputIgnored() {
        return ignoreInput;
    }

    /**
     * Takes the accumulated intent and clears it — Unreal's {@code ConsumeInputVector}.
     *
     * <p>Exactly once per tick, from the simulation. Consuming it is what makes "several systems
     * each pushed a bit" add up to one decision instead of the last writer winning.
     */
    @Override
    protected MoveInput consumeInput() {
        MoveInput input = pending;
        input.clear();
        input.intent.set(pendingInput);
        input.flags = pendingFlags;
        input.controlYaw = controlYaw();
        input.controlPitch = controlPitch();

        lastInput.set(pendingInput);
        pendingInput.zero();
        // flags are held state, not edges: the solver turns "jump is down" into "jump was pressed".
        // Clearing them here would make a key held across a tick boundary read as a new press.
        return input;
    }
}
