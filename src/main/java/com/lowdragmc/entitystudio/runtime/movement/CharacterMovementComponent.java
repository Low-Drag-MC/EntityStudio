package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Something with legs, a floor, and modes.</b> The level a walking creature is.
 *
 * <p>Unreal's {@code UCharacterMovementComponent}, minus the fifteen thousand lines. What it adds
 * over the level below is the two modes having legs implies — walking and falling — and the things
 * that only make sense once there is a floor: a jump budget, ground contact, and the tunables an
 * author actually adjusts. The mode <i>machine</i> is not here: {@link MovementComponent} builds and
 * holds the table, so a mover with modes and no floor never has to come through this class.
 *
 * <p><b>Extending it is {@link #buildModes} and nothing else.</b> A dragon that glides overrides
 * that one method, adds its mode to the table, and is done — no id budget, no central switch, no
 * edits to this class. That is the difference from {@code MOVE_Custom}, and the reason Unreal's own
 * successor (Mover 2.0) is shaped this way.
 */
public class CharacterMovementComponent extends PawnMovementComponent {

    @Configurable(name = "es.movement.max_walk_speed")
    @ConfigNumber(range = {0, 40}, wheel = 0.1)
    private float maxWalkSpeed = 4.317f;

    @Configurable(name = "es.movement.jump_velocity")
    @ConfigNumber(range = {0, 40}, wheel = 0.1)
    private float jumpVelocity = 8.4f;

    @Configurable(name = "es.movement.max_jumps")
    @ConfigNumber(range = {0, 5}, type = ConfigNumber.Type.INTEGER)
    private int maxJumps = 1;

    @Configurable(name = "es.movement.acceleration")
    @ConfigNumber(range = {1, 200}, wheel = 1)
    private float acceleration = 55f;

    @Configurable(name = "es.movement.air_control")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    private float airControl = 0.2f;

    @Override
    public String type() {
        return "character_movement";
    }

    /**
     * Walking and falling — what having legs and a floor means.
     *
     * <p>Override, call {@code super}, and add. Replacing an id is also allowed — a dragon can make
     * {@code es:falling} mean gliding without any of its callers knowing. The table itself is built
     * and held by {@link MovementComponent}, so a mover with modes and no legs does not have to come
     * through here to get one.
     */
    @Override
    protected ModeTable buildModes(ModeTable table) {
        return table
                .put(WalkingMode.INSTANCE)
                .put(FallingMode.INSTANCE)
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
        return state.block(com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock.TYPE).jumpCount;
    }

    // ---- authored settings feed the solver's ----

    /**
     * Copies the annotated fields into the settings the solver reads.
     *
     * <p>Two structures rather than one because they live at different layers: {@link
     * com.lowdragmc.entitystudio.core.movement.MoveSettings} is in {@code core} and may not know
     * what an annotation is, while these fields exist to be authored. This is the seam, and it runs
     * whenever either side changes.
     */
    private void applySettings() {
        settings.maxWalkSpeed = maxWalkSpeed;
        settings.jumpVelocity = jumpVelocity;
        settings.maxJumps = maxJumps;
        settings.acceleration = acceleration;
        settings.airControl = airControl;
    }

    @ConfigSetter(field = "maxWalkSpeed")
    public void setMaxWalkSpeed(float value) {
        maxWalkSpeed = value;
        applySettings();
    }

    @ConfigSetter(field = "jumpVelocity")
    public void setJumpVelocity(float value) {
        jumpVelocity = value;
        applySettings();
    }

    @ConfigSetter(field = "maxJumps")
    public void setMaxJumps(int value) {
        maxJumps = value;
        applySettings();
    }

    @ConfigSetter(field = "acceleration")
    public void setAcceleration(float value) {
        acceleration = value;
        applySettings();
    }

    @ConfigSetter(field = "airControl")
    public void setAirControl(float value) {
        airControl = value;
        applySettings();
    }

    @Override
    public void onAttach() {
        applySettings();
    }

    @Override
    public void afterDeserialize() {
        applySettings();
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
            state.block(com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock.TYPE)
                    .grounded = tag.getBoolean("grounded");
        }
    }
}
