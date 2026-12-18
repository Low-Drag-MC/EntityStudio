package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerators;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.runtime.movement.TurnGeneratorRows;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import org.jetbrains.annotations.Nullable;

/**
 * Which way the body of a player vanilla moves faces, and how fast it turns there (doc 89): the facing settings of a
 * body no movement component of ours drives, as {@code PlayerInputComponent} and the walking mode's turn generator are
 * of one that is. The built-in player carries one; a body without it faces as {@link Mode#VANILLA} with these
 * defaults.
 *
 * <p>{@link Mode#VANILLA} is how the built-in player has always faced, drawn by its animation update
 * ({@link VanillaPlayerAnimUpdate}) over vanilla's angle, every number of it here. The other two turn the body itself
 * ({@link PlayerFacing}): the player's own client turns it and every other copy, the server's included, holds it where
 * that client says, so play (which way it faces for its abilities and its root motion, which side a hit came from)
 * agrees with what is drawn.
 *
 * <p>Every value goes to every client ({@link ESStateField#NET}): the player's own client turns the body by them and
 * every client draws Vanilla Style by them, so a weapon's code on the server switching the mode switches it everywhere.
 */
public class PlayerFacingComponent extends ESComponent {

    public static final String TYPE = "player_facing";

    /** The defaults, which a body without the component faces by. */
    public static final float LEASH = 50f;

    public static final float BLOCKING_LEASH = 15f;
    public static final float BACK_ON = 115f;
    public static final float BACK_OFF = 65f;
    public static final boolean STEPS = true;
    public static final float STEP_START = 55f;
    public static final float STEP_START_USING = 20f;
    public static final float STEP_LIMIT = 75f;
    public static final float HEAD_YAW_LIMIT = 75f;

    /** What the body turns toward. */
    public enum Mode {
        /**
         * Vanilla's rule, as the built-in player draws it: toward the walk, its back to it when walking backward, at
         * most {@link #leash} from the view; standing, the feet step round after the view.
         */
        VANILLA,
        /** Toward the way it walks; standing, it stays — the camera turns round it. */
        MOVEMENT,
        /** Toward where the player looks, walking or standing. */
        CAMERA
    }

    /**
     * What the body turns toward. Vanilla Style: toward the walk, its back to it when walking backward, never far from
     * where the player looks; standing, the feet step round after the view. Suits animations for every direction.
     * Face Movement: toward the way it walks, turning the camera leaves it be; suits a forward walk only. Face Camera:
     * where the player looks, walking or standing; suits strafing.
     *
     * <p>Set on the server it changes on every machine. Face Movement and Face Camera are also which way the body faces
     * in play: abilities aimed in front of it, root motion, which side a hit came from.
     *
     * @implNote {@link Mode#MOVEMENT} and {@link Mode#CAMERA} are Unreal's {@code bOrientRotationToMovement} on and off
     *     ({@code AMoverExamplesCharacter}); {@link Mode#VANILLA} is ours.
     */
    @Configurable(name = "es.player_facing.mode", tips = "es.player_facing.mode.tips")
    @ScriptProperty(
            name = "facingMode",
            getter = "mode",
            setter = "setMode",
            category = "es_input",
            keywords = {"orient rotation to movement", "strafe", "face camera", "body yaw"})
    private Mode mode = Mode.VANILLA;

    /**
     * Face Movement in first person too. Off, a body set to Face Movement is drawn facing where the player looks while
     * they look through its eyes, so arms drawn in first person stay in front of the camera when stepping sideways.
     * Only how it is drawn on that player's own screen: everybody else, and the game, still see it facing its walk.
     *
     * @implNote {@code PlayerInputComponent}'s setting of the same name, and its default.
     */
    @Configurable(
            name = "es.player_facing.orient_to_movement_first_person",
            tips = "es.player_facing.orient_to_movement_first_person.tips")
    @ScriptProperty(
            name = "facingOrientToMovementFirstPerson",
            getter = "orientToMovementFirstPerson",
            setter = "setOrientToMovementFirstPerson",
            category = "es_input",
            keywords = {"orient rotation to movement", "first person"})
    private boolean orientToMovementFirstPerson;

    /**
     * Face Movement: once the movement keys are let go, keep turning toward the way they last pointed, so a tap still
     * finishes the turn. Off, a body let go halfway round stays there.
     *
     * @implNote Unreal's {@code bMaintainLastInputOrientation}, off by default there; on here as on
     *     {@code PlayerInputComponent}.
     */
    @Configurable(
            name = "es.player_facing.maintain_last_orientation",
            tips = "es.player_facing.maintain_last_orientation.tips")
    @ScriptProperty(
            name = "facingFinishTurns",
            getter = "maintainLastInputOrientation",
            setter = "setMaintainLastInputOrientation",
            category = "es_input",
            keywords = "maintain last input orientation")
    private boolean maintainLastInputOrientation = true;

    // How MOVEMENT and CAMERA turn the body: the same kinds a walking mode picks from; none turns at
    // turningRate. VANILLA turns as vanilla does whatever this says. Not a row of its own: the picker and
    // the chosen kind's dials are drawn by buildConfigurator, under turningRate.
    @Persisted
    @Nullable
    private TurnGenerator turnGenerator;

    // ---- vanilla's rule ----

    /** Vanilla Style: walking, how far the body may face from where the player looks, degrees. Vanilla's is 50. */
    @Configurable(name = "es.player_facing.leash", tips = "es.player_facing.leash.tips")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5f)
    @ScriptProperty(name = "facingLeash", getter = "leash", setter = "setLeash", category = "es_input")
    private float leash = LEASH;

    /**
     * Vanilla Style: the same with a shield raised, degrees. Vanilla's is 15, so the shield is drawn where the game
     * blocks.
     */
    @Configurable(name = "es.player_facing.blocking_leash", tips = "es.player_facing.blocking_leash.tips")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5f)
    @ScriptProperty(
            name = "facingBlockingLeash",
            getter = "blockingLeash",
            setter = "setBlockingLeash",
            category = "es_input")
    private float blockingLeash = BLOCKING_LEASH;

    /**
     * Vanilla Style: walking this far from where the player looks, degrees, the body turns its back to the walk and
     * steps backward. It turns to face the walk again only under Back Off, so a sideways step does not flip back and
     * forth as the camera turns.
     */
    @Configurable(name = "es.player_facing.back_on", tips = "es.player_facing.back_on.tips")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5f)
    @ScriptProperty(name = "facingBackOn", getter = "backOn", setter = "setBackOn", category = "es_input")
    private float backOn = BACK_ON;

    /**
     * Vanilla Style: walking backward, the body turns to face the walk again once it is under this many degrees from
     * where the player looks. Keep it under Back On.
     */
    @Configurable(name = "es.player_facing.back_off", tips = "es.player_facing.back_off.tips")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5f)
    @ScriptProperty(name = "facingBackOff", getter = "backOff", setter = "setBackOff", category = "es_input")
    private float backOff = BACK_OFF;

    /**
     * Vanilla Style: standing, step round after the camera with the animation's turn-on-the-spot clips. Off, the feet
     * stay planted until the camera drags the body along at Step Limit.
     */
    @Configurable(name = "es.player_facing.steps", tips = "es.player_facing.steps.tips")
    @ScriptProperty(name = "facingSteps", getter = "steps", setter = "setSteps", category = "es_input")
    private boolean steps = STEPS;

    /** Vanilla Style: standing, a step round starts once the camera is this many degrees from the body. */
    @Configurable(name = "es.player_facing.step_start", tips = "es.player_facing.step_start.tips")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5f)
    @ScriptProperty(name = "facingStepStart", getter = "stepStart", setter = "setStepStart", category = "es_input")
    private float stepStart = STEP_START;

    /**
     * Vanilla Style: the same while an item is in use or a loaded crossbow is raised, degrees, so a drawn bow keeps
     * pointing near where the player looks.
     */
    @Configurable(name = "es.player_facing.step_start_using", tips = "es.player_facing.step_start_using.tips")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5f)
    @ScriptProperty(
            name = "facingStepStartUsing",
            getter = "stepStartUsing",
            setter = "setStepStartUsing",
            category = "es_input")
    private float stepStartUsing = STEP_START_USING;

    /**
     * Vanilla Style: standing, the furthest the body is left behind the camera, degrees; turning further drags the body
     * round with it.
     */
    @Configurable(name = "es.player_facing.step_limit", tips = "es.player_facing.step_limit.tips")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5f)
    @ScriptProperty(name = "facingStepLimit", getter = "stepLimit", setter = "setStepLimit", category = "es_input")
    private float stepLimit = STEP_LIMIT;

    /**
     * How far the head turns from the body toward where the player looks, degrees, in every mode. Vanilla's is 75.
     */
    @Configurable(name = "es.player_facing.head_yaw_limit", tips = "es.player_facing.head_yaw_limit.tips")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5f)
    @ScriptProperty(
            name = "facingHeadYawLimit",
            getter = "headYawLimit",
            setter = "setHeadYawLimit",
            category = "es_input")
    private float headYawLimit = HEAD_YAW_LIMIT;

    /**
     * How fast Face Movement and Face Camera turn the body, degrees a second, when no turn generator is picked; -1
     * turns it at once.
     *
     * @implNote Unreal Mover's {@code TurningRate}, 500 by default. Last of the rows, so the turn generator's picker
     *     comes right under it.
     */
    @Configurable(name = "es.player_facing.turning_rate", tips = "es.player_facing.turning_rate.tips")
    @ConfigNumber(
            range = {-1f, 3600f},
            wheel = 30f)
    @ScriptProperty(
            name = "facingTurningRate",
            getter = "turningRate",
            setter = "setTurningRate",
            category = "es_input",
            keywords = {"turn rate", "rotation rate"})
    private float turningRate = 500f;

    final transient PlayerFacing.Turning turning = new PlayerFacing.Turning();

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(PlayerFacingComponent.class)
                .varInt("mode", ESStateField.NET, c -> c.mode.ordinal(), (c, v) -> c.setMode(modeOf(v)))
                .bool(
                        "first_person",
                        ESStateField.NET,
                        PlayerFacingComponent::orientToMovementFirstPerson,
                        PlayerFacingComponent::setOrientToMovementFirstPerson)
                .bool(
                        "maintain_last",
                        ESStateField.NET,
                        PlayerFacingComponent::maintainLastInputOrientation,
                        PlayerFacingComponent::setMaintainLastInputOrientation)
                .utf(
                        "turn_generator",
                        ESStateField.NET,
                        c -> TurnGenerators.write(c.turnGenerator),
                        (c, text) -> c.setTurnGenerator(TurnGenerators.parse(text)))
                .f32(
                        "turning_rate",
                        ESStateField.NET,
                        PlayerFacingComponent::turningRate,
                        PlayerFacingComponent::setTurningRate)
                .f32("leash", ESStateField.NET, PlayerFacingComponent::leash, PlayerFacingComponent::setLeash)
                .f32(
                        "blocking_leash",
                        ESStateField.NET,
                        PlayerFacingComponent::blockingLeash,
                        PlayerFacingComponent::setBlockingLeash)
                .f32("back_on", ESStateField.NET, PlayerFacingComponent::backOn, PlayerFacingComponent::setBackOn)
                .f32("back_off", ESStateField.NET, PlayerFacingComponent::backOff, PlayerFacingComponent::setBackOff)
                .bool("steps", ESStateField.NET, PlayerFacingComponent::steps, PlayerFacingComponent::setSteps)
                .f32(
                        "step_start",
                        ESStateField.NET,
                        PlayerFacingComponent::stepStart,
                        PlayerFacingComponent::setStepStart)
                .f32(
                        "step_start_using",
                        ESStateField.NET,
                        PlayerFacingComponent::stepStartUsing,
                        PlayerFacingComponent::setStepStartUsing)
                .f32(
                        "step_limit",
                        ESStateField.NET,
                        PlayerFacingComponent::stepLimit,
                        PlayerFacingComponent::setStepLimit)
                .f32(
                        "head_yaw_limit",
                        ESStateField.NET,
                        PlayerFacingComponent::headYawLimit,
                        PlayerFacingComponent::setHeadYawLimit);
    }

    private static Mode modeOf(int ordinal) {
        Mode[] modes = Mode.values();
        return ordinal >= 0 && ordinal < modes.length ? modes[ordinal] : Mode.VANILLA;
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        TurnGeneratorRows.add(father, this::turnGenerator, this::setTurnGenerator, "es.player_facing.turn_generator");
    }

    // ---- accessors ----

    public Mode mode() {
        return mode;
    }

    public void setMode(@Nullable Mode mode) {
        Mode next = mode == null ? Mode.VANILLA : mode;
        if (next != this.mode) {
            this.mode = next;
            markStateDirty();
        }
    }

    public boolean orientToMovementFirstPerson() {
        return orientToMovementFirstPerson;
    }

    public void setOrientToMovementFirstPerson(boolean orientToMovementFirstPerson) {
        if (orientToMovementFirstPerson != this.orientToMovementFirstPerson) {
            this.orientToMovementFirstPerson = orientToMovementFirstPerson;
            markStateDirty();
        }
    }

    public boolean maintainLastInputOrientation() {
        return maintainLastInputOrientation;
    }

    public void setMaintainLastInputOrientation(boolean maintainLastInputOrientation) {
        if (maintainLastInputOrientation != this.maintainLastInputOrientation) {
            this.maintainLastInputOrientation = maintainLastInputOrientation;
            markStateDirty();
        }
    }

    @Nullable
    public TurnGenerator turnGenerator() {
        return turnGenerator;
    }

    /** Null turns at {@link #turningRate}. Held as given: a generator holds the author's dials. */
    public void setTurnGenerator(@Nullable TurnGenerator turnGenerator) {
        if (turnGenerator != this.turnGenerator) {
            this.turnGenerator = turnGenerator;
            markStateDirty();
        }
    }

    public float turningRate() {
        return turningRate;
    }

    public void setTurningRate(float turningRate) {
        set(turningRate, this.turningRate, v -> this.turningRate = v);
    }

    public float leash() {
        return leash;
    }

    public void setLeash(float leash) {
        set(angle(leash), this.leash, v -> this.leash = v);
    }

    public float blockingLeash() {
        return blockingLeash;
    }

    public void setBlockingLeash(float blockingLeash) {
        set(angle(blockingLeash), this.blockingLeash, v -> this.blockingLeash = v);
    }

    public float backOn() {
        return backOn;
    }

    public void setBackOn(float backOn) {
        set(angle(backOn), this.backOn, v -> this.backOn = v);
    }

    public float backOff() {
        return backOff;
    }

    public void setBackOff(float backOff) {
        set(angle(backOff), this.backOff, v -> this.backOff = v);
    }

    public boolean steps() {
        return steps;
    }

    public void setSteps(boolean steps) {
        if (steps != this.steps) {
            this.steps = steps;
            markStateDirty();
        }
    }

    public float stepStart() {
        return stepStart;
    }

    public void setStepStart(float stepStart) {
        set(angle(stepStart), this.stepStart, v -> this.stepStart = v);
    }

    public float stepStartUsing() {
        return stepStartUsing;
    }

    public void setStepStartUsing(float stepStartUsing) {
        set(angle(stepStartUsing), this.stepStartUsing, v -> this.stepStartUsing = v);
    }

    public float stepLimit() {
        return stepLimit;
    }

    public void setStepLimit(float stepLimit) {
        set(angle(stepLimit), this.stepLimit, v -> this.stepLimit = v);
    }

    public float headYawLimit() {
        return headYawLimit;
    }

    public void setHeadYawLimit(float headYawLimit) {
        set(angle(headYawLimit), this.headYawLimit, v -> this.headYawLimit = v);
    }

    /**
     * An angle a rule compares with: 0 to 180, as the Inspector's range has it (a saved or scripted one is not); NaN,
     * which {@link #set} drops, for one that is not a number.
     */
    private static float angle(float degrees) {
        return Float.isFinite(degrees) ? Math.max(0f, Math.min(180f, degrees)) : Float.NaN;
    }

    private void set(float next, float now, FloatSetter setter) {
        if (Float.isFinite(next) && Float.compare(next, now) != 0) {
            setter.set(next);
            markStateDirty();
        }
    }

    @FunctionalInterface
    private interface FloatSetter {
        void set(float value);
    }
}
