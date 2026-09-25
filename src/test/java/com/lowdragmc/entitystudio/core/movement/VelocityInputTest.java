package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>A velocity asked for rather than a direction</b> — Unreal's {@code EMoveInputType::Velocity},
 * and the branch of {@code UMovementUtils::ComputeVelocity} that reads it
 * ({@code MovementUtils.cpp:41-63}).
 *
 * <p>Three rules, each tested where it can be told apart from its neighbours: the velocity is capped
 * at the mode's own top speed; it is accelerated to only when the settings say so
 * ({@code bUseAccelerationForVelocityMove}); and a body already going faster is brought down to it
 * at once, not braked toward it.
 */
class VelocityInputTest {

    private static final float DT = 0.05f;

    private static MoveInput velocity(float x, float y, float z) {
        MoveInput input = new MoveInput();
        input.moveInputType = MoveInputType.VELOCITY;
        input.intent.set(x, y, z);
        return input;
    }

    private static SharedSettings accelerating(boolean accelerate) {
        SharedSettings settings = SharedSettings.defaults();
        settings.characterMovement().useAccelerationForVelocityMove = accelerate;
        return settings;
    }

    private static void run(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                            MoveExecutor world, int ticks) {
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        for (int i = 0; i < ticks; i++) {
            MoveSolver.step(state, input, env, settings, Worlds.characterTable(), world, scratch);
        }
    }

    private static MoveState walking() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        state.block(CharacterMoveBlock.TYPE).grounded = true;
        return state;
    }

    // ---- the direction a velocity means ----

    /** Unreal's {@code ComputeDirectionIntent}: a velocity's share of the top speed, in its direction. */
    @Test
    void aVelocitysDirectionIntentIsItsShareOfTheTopSpeed() {
        Vector3f out = new Vector3f();
        MovementUtils.directionIntent(velocity(2f, 0f, 0f), 4f, out);
        assertEquals(0.5f, out.x, 1e-6f, "half the top speed is half strength");
        MovementUtils.directionIntent(velocity(0f, 0f, -8f), 4f, out);
        assertEquals(-1f, out.z, 1e-6f, "and past it, full strength and no more");
        MovementUtils.directionIntent(velocity(0f, 0f, 0f), 4f, out);
        assertEquals(0f, out.lengthSquared(), 0f, "a zero velocity has no direction");
        MovementUtils.directionIntent(velocity(3f, 0f, 0f), 0f, out);
        assertEquals(0f, out.lengthSquared(), 0f, "and a mode that cannot move has no share to give");

        MoveInput stick = new MoveInput();
        stick.intent.set(2f, 0f, 0f);
        MovementUtils.directionIntent(stick, 4f, out);
        assertEquals(1f, out.x, 1e-6f, "a directional push is itself, clamped — the speed is not asked");
    }

    // ---- walking ----

    /**
     * Off, the body has the velocity on the next tick — Unreal's "just set velocity directly".
     *
     * <p>⚠️ Four blocks a second, which one tick of acceleration cannot reach: at two, accelerating
     * and taking it outright both arrive in a tick, and this could not tell them apart.
     */
    @Test
    void takenOutrightTheBodyHasTheVelocityAtOnce() {
        MoveState state = walking();
        SharedSettings settings = accelerating(false);
        assertTrue(settings.characterMovement().acceleration * DT < 4f, "the setup has to need two");
        run(state, velocity(4f, 0f, 0f), new MoveEnv(), settings, Worlds.FLOOR, 1);
        assertEquals(4f, state.velocity.x, 1e-5f);
        assertEquals(0f, state.velocity.z, 1e-5f);
    }

    /** Capped at the mode's own top speed, whichever way it is taken. */
    @Test
    void aVelocityPastTheTopSpeedIsCappedAtIt() {
        MoveState state = walking();
        SharedSettings settings = accelerating(false);
        run(state, velocity(0f, 0f, 20f), new MoveEnv(), settings, Worlds.FLOOR, 1);
        assertEquals(settings.characterMovement().maxSpeed, state.velocity.z, 1e-4f);
    }

    /** On, it is reached at the acceleration — one tick is not enough to cover 4 blocks a second. */
    @Test
    void acceleratedToItIsReachedAtTheAcceleration() {
        MoveState state = walking();
        SharedSettings settings = accelerating(true);
        float perTick = settings.characterMovement().acceleration * DT;
        assertTrue(perTick < 4f, "the setup needs more than a tick to reach 4, or this proves nothing");

        run(state, velocity(4f, 0f, 0f), new MoveEnv(), settings, Worlds.FLOOR, 1);
        assertEquals(perTick, state.velocity.x, 1e-4f, "one tick of acceleration");
        run(state, velocity(4f, 0f, 0f), new MoveEnv(), settings, Worlds.FLOOR, 1);
        assertEquals(4f, state.velocity.x, 1e-4f, "and there on the next");
    }

    /**
     * ⭐ <b>Even accelerating, a body already going faster is brought down at once</b> — "so we don't
     * slide through the destination if we can't brake fast enough". Braked instead, a path follower
     * asking for 1 block a second from 4 would still be doing more than one a tick later.
     */
    @Test
    void aBodyGoingFasterIsBroughtDownAtOnceEvenWhenAccelerating() {
        MoveState state = walking();
        state.velocity.set(4f, 0f, 0f);
        run(state, velocity(1f, 0f, 0f), new MoveEnv(), accelerating(true), Worlds.FLOOR, 1);
        assertEquals(1f, state.velocity.x, 1e-5f);
    }

    /** Walking's stance scales the cap: a crouching body asked for a sprint gets a crouch. */
    @Test
    void theStanceScalesTheCap() {
        MoveState state = walking();
        state.velocity.set(0f, 0f, 0f);
        MoveInput input = velocity(20f, 0f, 0f);
        input.set(MoveFlags.SNEAK, true);
        SharedSettings settings = accelerating(false);
        run(state, input, new MoveEnv(), settings, Worlds.FLOOR, 2);
        float crouched = settings.characterMovement().maxSpeed
                * settings.get(com.lowdragmc.entitystudio.core.movement.settings.StanceSettings.TYPE)
                .crouchMultiplier;
        assertEquals(crouched, state.velocity.x, 1e-4f);
    }

    /**
     * The walk's decision, for an animation: a velocity of half the walk reads as walking at half
     * strength, in its direction — so a blend space driven by a path follower looks the same as one
     * driven by half a stick.
     */
    @Test
    void theDirectionIntentAnAnimationReadsIsTheVelocitysShare() {
        SharedSettings settings = accelerating(false);
        float walk = settings.characterMovement().maxSpeed;
        ProposedMove out = new ProposedMove();
        new com.lowdragmc.entitystudio.core.movement.modes.WalkingMode()
                .generateMove(walking(), velocity(walk / 2f, 0f, 0f), new MoveEnv(), settings, out);
        assertTrue(out.hasDirectionIntent);
        assertEquals(0.5f, out.directionIntent.x, 1e-5f);
    }

    // ---- the other modes ----

    /** In the air it is taken outright too, not scaled by air control — Unreal's FallingMode. */
    @Test
    void fallingTakesItOutrightWhateverTheAirControl() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        run(state, velocity(3f, 0f, 0f), new MoveEnv(), accelerating(false), Worlds.NOWHERE, 1);
        assertEquals(3f, state.velocity.x, 1e-5f);
    }

    /**
     * Flying reads the velocity's own vertical, capped at the climb rate — and not JUMP, which a
     * producer asking for a velocity has already answered.
     */
    @Test
    void flyingReadsTheVelocitysVerticalNotTheKeys() {
        SharedSettings settings = accelerating(false);
        FlightSettings flight = settings.get(FlightSettings.TYPE);
        // allowed to fly: without leave, flight is left before it moves (LeaveFlightTransition)
        MoveEnv allowed = new MoveEnv();
        allowed.mayFly = true;
        MoveState state = Worlds.in(MovementModes.FLYING);
        state.block(CharacterMoveBlock.TYPE).flying = true;
        MoveInput input = velocity(1f, -1f, 0f);
        input.set(MoveFlags.JUMP, true);   // would ask to climb
        run(state, input, allowed, settings, Worlds.NOWHERE, 1);
        assertEquals(-1f, state.velocity.y, 1e-5f, "down, as the velocity said");
        assertEquals(1f, state.velocity.x, 1e-5f);

        MoveState climbing = Worlds.in(MovementModes.FLYING);
        climbing.block(CharacterMoveBlock.TYPE).flying = true;
        run(climbing, velocity(0f, 100f, 0f), allowed, settings, Worlds.NOWHERE, 1);
        assertEquals(flight.verticalSpeed, climbing.velocity.y, 1e-4f, "capped at the climb rate");
    }

    /** Swimming the same, against the swim rate. */
    @Test
    void swimmingReadsTheVelocitysVerticalNotTheKeys() {
        SharedSettings settings = accelerating(false);
        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);
        MoveState state = Worlds.in(MovementModes.SWIMMING);
        MoveInput input = velocity(0f, 100f, 0f);
        run(state, input, Worlds.deepWater(), settings, Worlds.NOWHERE, 1);
        assertEquals(water.verticalSwimSpeed, state.velocity.y, 1e-4f);
    }

    /** And a directional push is untouched by all of this — the control for every test above. */
    @Test
    void aDirectionalPushStillAcceleratesAsItDid() {
        MoveState state = walking();
        MoveInput stick = new MoveInput();
        stick.intent.set(1f, 0f, 0f);
        SharedSettings settings = accelerating(false);   // says nothing about a stick
        CharacterMovementSettings character = settings.characterMovement();
        run(state, stick, new MoveEnv(), settings, Worlds.FLOOR, 1);
        assertEquals(Math.min(character.maxSpeed, character.acceleration * DT), state.velocity.x,
                1e-4f);
    }
}
