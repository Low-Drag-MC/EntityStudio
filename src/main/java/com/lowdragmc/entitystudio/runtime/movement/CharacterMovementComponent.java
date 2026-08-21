package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import org.joml.Vector3f;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterFluidTransition;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Something with legs, a floor, and modes.</b> The level a walking creature is.
 *
 * <p>Mover 2.0's {@code UCharacterMoverComponent} — its only subclass of the mover, and like it,
 * this adds no simulation of its own. What it contributes is which modes exist, the questions that
 * only make sense once there are legs ({@link #jumpCount()}), and the presses gameplay makes rather
 * than steers. The numbers live on the modes and in {@link com.lowdragmc.entitystudio.core.movement.MoveSettings};
 * this class used to declare five of them a second time and copy them across, which meant a profile
 * and an inspector could each believe they owned the walk speed.
 *
 * <p><b>Extending it is {@link #buildModes} and nothing else.</b> A dragon that glides overrides
 * that one method, adds its mode to the table, and is done — no id budget, no central switch, no
 * edits to this class. That is the difference from {@code MOVE_Custom}, and the reason Unreal's own
 * successor (Mover 2.0) is shaped this way.
 */
public class CharacterMovementComponent extends MovementComponent implements CharacterMovementView {

    @Override
    public String type() {
        return "character_movement";
    }

    /**
     * Walking, falling and swimming — what having legs, a floor and a world with water means.
     *
     * <p>Override, call {@code super}, and add. Replacing an id is also allowed — a dragon can make
     * {@code es:falling} mean gliding without any of its callers knowing. A fresh instance per
     * mover, not a shared singleton, so the numbers on them are this creature's.
     *
     * <p>The one rule is a <b>transition</b> rather than a line in each mode, which is what makes
     * the paragraph above true: a subclass that replaces {@code es:falling} with a glide inherits
     * "deep water means swim" without knowing the rule exists, and so does one that adds a fourth
     * mode. Written into walking and falling instead, it would apply to exactly the two modes that
     * happened to be here today.
     */
    @Override
    protected ModeTable buildModes(ModeTable table) {
        return table
                .put(new WalkingMode())
                .put(new FallingMode())
                .put(new SwimmingMode())
                .transition(new EnterFluidTransition())
                .starting(MovementModes.FALLING);   // start airborne; the first tick finds the floor
    }

    // ---- jump, which is the one thing gameplay presses rather than steers ----

    public void setJumpHeld(boolean held) {
        setIntentFlag(MoveFlags.JUMP, held);
    }

    public void setSprinting(boolean sprinting) {
        setIntentFlag(MoveFlags.SPRINT, sprinting);
    }

    public void setSneaking(boolean sneaking) {
        setIntentFlag(MoveFlags.SNEAK, sneaking);
    }

    public int jumpCount() {
        return state.block(CharacterMoveBlock.TYPE).jumpCount;
    }

    // ---- replicated state ----

    /**
     * Which mode a mover is in is the server's decision and the client cannot derive it.
     *
     * <p>Velocity is deliberately <b>not</b> here: vanilla's entity tracker already sends position
     * every couple of ticks and the client already smooths it, so replicating a second copy would
     * spend bandwidth to create a source of truth that can disagree with the first.
     *
     * <p><b>Nothing carries this payload yet.</b> {@code PrefabInstance.collectComponentState} has
     * no production caller and a client-side {@code StudioEntity} has no movement component, so
     * these two methods are today only exercised by tests. They are written and guarded anyway
     * because the ordering they defend — replicated state arriving before anything asks for the
     * mode table — is not something the eventual wiring would notice going wrong.
     */
    @Override
    public boolean replicatesState() {
        return true;
    }

    @Nullable
    @Override
    public CompoundTag serializeState() {
        CompoundTag tag = new CompoundTag();
        // asking for the table is what settles which mode a mover that has not ticked yet is in;
        // without it a component serialised before its first tick would send "undecided"
        modes();
        tag.putString("mode", state.modeId);
        tag.putBoolean("grounded", isGrounded());
        return tag;
    }

    @Override
    public void deserializeState(CompoundTag tag) {
        // replicated state re-arrives every frame; assigning unconditionally is fine here because
        // nothing downstream rebuilds on it, but the mode change still has to run its callbacks
        String mode = tag.getString("mode");
        if (!mode.isEmpty()) {
            // an empty id means "undecided", never a real mode — taking it would leave this mover
            // pointing at nothing, and a mover pointing at nothing simply stops, silently
            state.modeId = mode;
        }
        if (tag.contains("grounded")) {
            state.block(CharacterMoveBlock.TYPE).grounded = tag.getBoolean("grounded");
        }
    }

    // ---- CharacterMovementView: the questions only a thing with legs has ----

    /**
     * Standing on something walkable.
     *
     * <p>{@code peek} rather than {@code block}, so asking does not allocate the block on a mover
     * that happens never to have touched the ground.
     */
    @Override
    public boolean isGrounded() {
        var legs = state.peek(CharacterMoveBlock.TYPE);
        return legs != null && legs.grounded;
    }

    @Override
    public boolean isFalling() {
        var mode = modes().get(state.modeId);
        return mode != null && mode.isFalling();
    }

    @Override
    public boolean isSwimming() {
        var mode = modes().get(state.modeId);
        return mode != null && mode.isSwimming();
    }

    /** Straight up when there is no floor state to read — see {@link #isGrounded()}. */
    @Override
    public Vector3f groundNormal(Vector3f dest) {
        var legs = state.peek(CharacterMoveBlock.TYPE);
        return legs == null ? dest.set(0f, 1f, 0f) : dest.set(legs.groundNormal);
    }
}
