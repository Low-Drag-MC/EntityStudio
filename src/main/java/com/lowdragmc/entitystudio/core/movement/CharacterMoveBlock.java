package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.layered.MultiJumpMove;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import org.joml.Vector3f;

/**
 * What a mover with legs and a floor remembers between ticks. A block rather than fields on {@link MoveState}, so a
 * flying sword carries no jump budget and a lift does not wonder whether it is grounded.
 *
 * <p>Anything that walks uses this one rather than declaring its own, so a third-party ground mode inherits the floor
 * and jump-edge state the built-in ones use, and gameplay asking "is it grounded" gets one answer.
 */
public final class CharacterMoveBlock implements MoveStateBlock {

    /**
     * Which of these a watcher is told, field by field. Everything travels in a rollback correction, which must
     * reproduce all of it; a watcher gets only what is any use across the map:
     *
     * <ul>
     *   <li>{@code grounded} is sent although vanilla sends {@code onGround}, for timing: vanilla broadcasts from
     *       {@code ChunkMap.tick()}, which {@code ServerLevel.tick()} runs before the entity tick this state comes
     *       from, so its answer is a tick older than the mode and the normal read beside it, and a landing seen as
     *       "walking, not grounded" for a tick is a blend that pops.
     *   <li>{@code groundNormal} cannot be derived, and an animation graph reads it ({@code Get Ground Normal}). A
     *       watcher's copy has the block ({@code SimulatedBackend} allocates it), so the "no floor state, assume
     *       straight up" fallback does not apply, and unsent every proxy reported a zero vector.
     *   <li>{@code airTicks} is not sent: it changes every tick while airborne, and a per-tick counter on a
     *       change-driven channel is a message every tick. A watcher can count from {@code grounded}.
     *   <li>{@code jumpWasHeld} is not sent: an edge detector for an input a watcher does not have.
     *   <li>{@code crouching} and {@code sprinting} are sent, and are why this block has {@link #observeInput}: read
     *       straight out of the input, a stance could not be asked about outside the solver nor told to a watcher, and
     *       an animation graph cannot have a crouch state it cannot ask about.
     * </ul>
     */
    public static final ESStateSchema<CharacterMoveBlock> SCHEMA = ESStateSchema.<CharacterMoveBlock>builder()
            .bool("grounded", ESStateField.NET, b -> b.grounded, (b, v) -> b.grounded = v)
            .unitVec3("groundNormal", ESStateField.NET, b -> b.groundNormal)
            .varInt("airTicks", 0, b -> b.airTicks, (b, v) -> b.airTicks = v)
            .bool("jumpWasHeld", 0, b -> b.jumpWasHeld, (b, v) -> b.jumpWasHeld = v)
            .bool("crouching", ESStateField.NET, b -> b.crouching, (b, v) -> b.crouching = v)
            .bool("sprinting", ESStateField.NET, b -> b.sprinting, (b, v) -> b.sprinting = v)
            // NET like the other two: a watcher has to animate it and could derive it from nothing
            .bool("prone", ESStateField.NET, b -> b.prone, (b, v) -> b.prone = v)
            .bool("swimming", ESStateField.NET, b -> b.swimming, (b, v) -> b.swimming = v)
            // NET: a watcher has to draw a flying body and could derive this from nothing it is sent. SAVE: vanilla
            // saves Abilities.flying, and a player who logs out flying must come back flying, not fall out of the sky
            .bool("flying", ESStateField.NET | ESStateField.SAVE, b -> b.flying, (b, v) -> b.flying = v)
            .bool("flyToggleWasHeld", 0, b -> b.flyToggleWasHeld, (b, v) -> b.flyToggleWasHeld = v)
            // as flying: a watcher draws the open wing, and vanilla saves FallFlying
            .bool("gliding", ESStateField.NET | ESStateField.SAVE, b -> b.gliding, (b, v) -> b.gliding = v)
            // the sprint's edges and its double tap: requests a watcher does not have, as jumpWasHeld is
            .bool("sneakWasHeld", 0, b -> b.sneakWasHeld, (b, v) -> b.sneakWasHeld = v)
            .bool("forwardWasEnough", 0, b -> b.forwardWasEnough, (b, v) -> b.forwardWasEnough = v)
            .varInt("sprintTriggerTime", 0, b -> b.sprintTriggerTime, (b, v) -> b.sprintTriggerTime = v)
            .build();

    public static final MoveStateBlockType<CharacterMoveBlock> TYPE =
            MoveStateBlocks.register("es:character", CharacterMoveBlock::new, SCHEMA);

    /** True while standing on something walkable. */
    public boolean grounded;

    /**
     * Contact normal of the floor found last tick; zero when not on one. Not {@code final}: written in place by
     * everything that touches it, the decoder included.
     */
    public Vector3f groundNormal = new Vector3f();

    /**
     * Ticks since the mover left the ground, counted by falling and gliding. Nothing shipped reads it; a movement graph
     * can, as {@code es:character.airTicks}.
     */
    public int airTicks;

    /**
     * Whether the jump flag was set last tick, so a jump can be edge-triggered — what
     * {@code MoveInput.jumpJustPressed} is worked out against, once a tick, before anything reads it.
     *
     * <p>Without it "jump" means "held", and a double jump is spent the instant the body leaves the ground, the second
     * firing next tick because the key is still down. Unreal's producer keeps the same edge
     * ({@code bIsJumpJustPressed}). In the predicted state, not on the component, because a replay must reproduce it.
     *
     * <p>Kept whatever mode the body is in, as a key's edge is: jump held through a swim and out of the water is not a
     * fresh press at the bank.
     */
    public boolean jumpWasHeld;

    /**
     * Crouching — Unreal's {@code ACharacter::bIsCrouched}, not its {@code bWantsToCrouch}.
     *
     * <p>That distinction is why this is a field rather than a read of the input: {@code MoveFlags.SNEAK} is the
     * request, in the recorded move; this is what the body is, in the state, so it is restored by a rollback, replayed
     * identically and told to every watcher. Unreal replicates exactly this pair for this reason.
     *
     * <p>What the body has room for, not only what was asked ({@link StanceRoom}): let go of under a ceiling, the body
     * stays down, slow and tagged so, as vanilla keeps a player crouched that has no room to stand
     * ({@code LocalPlayer.aiStep}'s {@code !canPlayerFitWithinBlocksAndEntitiesWhen(Pose.STANDING)}). Never while the
     * body flies: vanilla will not crouch a flying player, and flight's Descend is shift.
     *
     * <p>Not gated on being grounded or out of water. Crouching in mid-air is a pose, and snapping upright off a ledge
     * would be a mode leaking into a stance. Vanilla makes the same call for swimming: {@code isShiftKeyDown()} stays
     * true underwater and {@code Player.updatePlayerPose} ranks {@code SWIMMING} above {@code CROUCHING}. So an
     * animation graph asks about the mode first and the stance second.
     */
    public boolean crouching;

    /**
     * Sprinting — a state that holds, as vanilla's is, not a key being held.
     *
     * <p>{@code LocalPlayer.aiStep}'s rules, all of them ({@link #observeSprint}): it starts on the sprint key or on
     * the forward push going down twice in six ticks, and ends on the push stopping, the food running out, a wall met
     * head-on, surfacing or a sprinting hit, not on the key coming up. (As the key held while moving, letting go
     * stopped the run and a double tap of W did nothing.)
     *
     * <p>Crouching does not end it: vanilla scales the push by a third and asks only whether there is any left
     * ({@code Input.hasForwardImpulse}). Both are true at once, and the speeds multiply.
     */
    public boolean sprinting;

    /** Sneak last tick — vanilla's {@code flag1}, read before the new input: it resets the double tap. */
    public boolean sneakWasHeld;

    /**
     * Whether last tick's forward push was enough to start a sprint — vanilla's {@code flag2}. The
     * double tap is two rises of this.
     */
    public boolean forwardWasEnough;

    /**
     * Ticks in which a second rise of the push still sprints — vanilla's {@code sprintTriggerTime}:
     * 7 on the first, counted down at the top of every tick ({@link #beginTick}), so six are left.
     */
    public int sprintTriggerTime;

    /**
     * Lying down — a third stance beside {@link #crouching} and {@link #sprinting}, asked for by the character block's
     * {@code Prone} field ({@link MoveFlags#PRONE}). One of the character block's own buttons because anything with
     * legs can lie down; a feature with buttons of its own declares a block.
     *
     * <p>A stance rather than a mode, as crouching is: a prone body is still walking, slower and lower, and a mode of
     * its own would reimplement every rule walking has about floors, friction and steps.
     */
    public boolean prone;

    /**
     * Lying flat in the water, swimming — vanilla's swimming pose, {@code Entity.isSwimming()}, not the swimming mode.
     * The mode is any water deep enough; this is the stroke, and it is what lays the body down and gives it the low box
     * ({@link MoverTags#IS_SWIMMING_STANCE}). A body wading or treading water stands, as vanilla's does.
     *
     * <p>Vanilla's latch ({@code Entity.updateSwimming}, once a tick before the sprint rules read it): it starts on a
     * sprint with the head under water and holds while the sprint does and the body is in water. Never in flight
     * ({@code Player.updateSwimming}).
     */
    public boolean swimming;

    /**
     * Flying under its own power, gravity off — creative flight, as a decision this mover made rather than one read off
     * the entity.
     *
     * <p>When it was sampled from {@code Abilities.flying}, vanilla was the authority: its double tap on jump made a
     * body fly whose mover had never heard of flight. The toggle is an action ({@link MoveFlags#TOGGLE_FLY}) and this is what it
     * moves, so a prefab that binds nothing to it cannot fly, and {@code Abilities.flying} is written from here for
     * the vanilla systems that read it (fall damage, swimming, the flight speed).
     *
     * <p>Still gated on permission, which stays vanilla's: {@code MoveEnv.mayFly} is {@code Abilities.mayfly}. The
     * toggle flips it only with leave to fly, and leave taken away clears it, as vanilla's double tap asks
     * {@code mayfly} and {@code GameType.updatePlayerAbilities} takes {@code flying} with it: a survival player's
     * asks are not saved up for the day it turns creative.
     */
    public boolean flying;

    /**
     * Whether the toggle was already being asked for last tick — the edge detector, as {@link #jumpWasHeld} is: an
     * author may bind the toggle to a Hold trigger, which fires every frame, and a toggle applied per tick would
     * flicker rather than flip. Not replicated (a watcher has the answer, not the request) but rolled back with the
     * rest, so a replay flips it exactly once.
     */
    public boolean flyToggleWasHeld;

    /**
     * Gliding on an open wing — vanilla's fall-flying flag, as a decision this mover made rather than one read off the
     * entity. Read off it, the flag was set on the client before its own frame and on the server when the packet came,
     * so a frame the server still had queued ran as a glide on one end and a fall on the other (and a replay, and a
     * landing, the same).
     *
     * <p>Vanilla's rules ({@link #openWing}, {@link #observeInput}), and {@code MoveEnv.mayGlide} for what the
     * simulation cannot know: that a wing that can fly is worn. Vanilla's flag is written from here for what reads it
     * outside the mover (the pose, the sound, the durability vanilla still spends).
     */
    public boolean gliding;

    /** Turns this tick's request into a stance. Called by the solver before any mode runs. */
    @Override
    public void observeInput(MoveState state, MoveInput input, MoveEnv env) {
        // the toggle first, so a mode running this tick already sees the answer it flipped to
        boolean asked = input.has(MoveFlags.TOGGLE_FLY);
        if (!env.mayFly) {
            flying = false;
        } else if (asked && !flyToggleWasHeld) {
            flying = !flying;
        }
        flyToggleWasHeld = asked;
        // kept as LivingEntity.updateFallFlying keeps it, closed in flight as Player.travel closes it; opened in
        // beginTick
        gliding = gliding && !grounded && !flying && !env.levitating && env.mayGlide;

        // prone beats crouch; neither in flight, asked of the mode so flight a game put the body in counts too
        Stance wanted = inFlight(state, env)
                ? Stance.STANDING
                : input.has(MoveFlags.PRONE)
                        ? Stance.PRONE
                        : input.has(MoveFlags.SNEAK) ? Stance.CROUCHING : Stance.STANDING;
        Stance held = env.stanceRoom == null ? wanted : env.stanceRoom.fit(state, wanted);
        prone = held == Stance.PRONE;
        crouching = held == Stance.CROUCHING;
        observeSprint(state, input, env);
    }

    private static boolean inFlight(MoveState state, MoveEnv env) {
        return env.tags.heldBySimulation(state, MoverTags.IS_FLYING, true);
    }

    /**
     * Opens the wing, rule for rule vanilla's (21.1): the jump going down ({@code LocalPlayer.aiStep}:
     * {@code input.jumping && !flag}), not the tap that flips flight ({@code !flag9}), not flying, not climbing
     * ({@code onClimbable}), then {@code Player.tryToStartFallFlying}: off the ground, not already gliding, not in
     * water, not levitating, a wing that can fly on ({@code canElytraFly}). Riding is {@code MoveEnv.mayGlide}'s.
     * Keeping it is {@link #observeInput}'s.
     *
     * <p>Once a tick, as vanilla's is, ahead of the toggle: asked again on a later slice of the same tick, the press
     * that ended flight opened the wing after all.
     *
     * <p>With air jumps left the press is the jump's ({@link MultiJumpMove#takesThePress}): the air jumps are spent
     * first and the next press opens the wing — the user's rule. Without a wing it is a press that does nothing more.
     */
    private void openWing(MoveState state, MoveInput input, MoveEnv env) {
        boolean toggling = env.mayFly && input.has(MoveFlags.TOGGLE_FLY) && !flyToggleWasHeld;
        boolean inWater = env.fluidHeight > 0f && !env.inLava;
        if (!gliding
                && input.jumpJustPressed
                && !toggling
                && !(flying && env.mayFly)
                && !grounded
                && !env.climbable
                && !inWater
                && !env.levitating
                && env.mayGlide
                && !MultiJumpMove.takesThePress(state, input.tick)) {
            gliding = true;
        }
    }

    /**
     * The top of vanilla's {@code aiStep}: {@code if (sprintTriggerTime > 0) sprintTriggerTime--}. And the swimming
     * pose's latch, {@code Entity.updateSwimming} in {@code baseTick}, which vanilla runs before {@code aiStep}: from
     * last tick's sprint, for the sprint rules this tick to read. And the wing ({@link #openWing}).
     */
    @Override
    public void beginTick(MoveState state, MoveInput input, MoveEnv env) {
        if (sprintTriggerTime > 0) {
            sprintTriggerTime--;
        }
        boolean inWater = env.fluidHeight > 0f && !env.inLava;
        swimming = sprinting && !inFlight(state, env) && (swimming ? inWater : inWater && env.underWater);
        openWing(state, input, env);
    }

    /**
     * {@code LocalPlayer.aiStep}'s sprint, rule for rule (21.1, lines 724-795). The one rule that reads the move rather
     * than the request, a wall met head-on, is {@link #observeMove}.
     *
     * <p>Two departures. No vehicle clause: a body a mover drives is not a passenger. And the push is measured against
     * {@code MoveInput.controlYaw} (the look, vanilla's {@code yRot}, or the body's own facing for a producer without
     * one) from a stick the request clamped to the unit disc, so it is read back to the square the keys give
     * ({@link #forwardImpulse}): W and A together are a full forward push in vanilla, as here.
     */
    private void observeSprint(MoveState state, MoveInput input, MoveEnv env) {
        boolean sneakBefore = sneakWasHeld;
        boolean enoughBefore = forwardWasEnough;
        boolean sneak = input.has(MoveFlags.SNEAK);
        float forward = forwardImpulse(input);
        // hasEnoughImpulseToStartSprinting, with the push scaled as KeyboardInput and aiStep scale it:
        // by a third crouched or crawling, by a fifth using an item — neither of which reaches 0.8
        boolean enough = env.underWater ? forward > 1e-5f : !prone && !crouching && !env.usingItem && forward >= 0.8f;
        sneakWasHeld = sneak;
        forwardWasEnough = enough;

        if (env.usingItem || sneakBefore) {
            sprintTriggerTime = 0;
        }
        boolean inWater = env.fluidHeight > 0f && !env.inLava;
        boolean key = input.has(MoveFlags.SPRINT);
        boolean canStart = !sprinting && enough && env.fedEnoughToSprint && !env.usingItem && !env.blind && !gliding;
        // the double tap: the push rising on the ground (or under water) while it was not a tick ago — from keys a
        // person taps only, as vanilla's is the local player's alone; a steering producer stops and goes as a matter
        // of course (MoveFlags.TAPPED)
        if ((grounded || env.underWater) && !sneakBefore && !enoughBefore && canStart && input.has(MoveFlags.TAPPED)) {
            if (sprintTriggerTime <= 0 && !key) {
                sprintTriggerTime = 7;
            } else {
                sprinting = true;
            }
        }
        // the key
        if (!sprinting && (!inWater || env.underWater) && canStart && key) {
            sprinting = true;
        }
        if (sprinting) {
            boolean spent = forward <= 1e-5f || !env.fedEnoughToSprint;
            if (swimming) {
                // vanilla's swimming pose: a stroke at the surface goes on, a sprint carried into the water does not
                if (!grounded && !sneak && spent || !inWater) {
                    sprinting = false;
                }
            } else if (spent || inWater && !env.underWater) {
                sprinting = false;
            }
        }
    }

    /**
     * The forward push, as the keys give it — vanilla's {@code Input.forwardImpulse}, W minus S, measured against the
     * look ({@link MoveInput#controlYaw}, the body's own facing for a producer without one):
     * {@code CharacterIntentBlock.worldPush} undone.
     *
     * <p>The request clamps the stick to the unit disc, so W and A together arrive as 0.71 forward where vanilla has 1,
     * and vanilla sprints on that. Scaling back by the larger axis recovers the square the keys pressed; a stick short
     * of the rim stays short. A velocity input is a direction, pushed all the way.
     */
    static float forwardImpulse(MoveInput input) {
        float radians = input.controlYaw * ((float) StrictMath.PI / 180f);
        float sin = (float) StrictMath.sin(radians);
        float cos = (float) StrictMath.cos(radians);
        float forward = -input.intent.x * sin + input.intent.z * cos;
        float strafe = input.intent.x * cos + input.intent.z * sin;
        float length = (float) Math.sqrt(forward * forward + strafe * strafe);
        float largest = Math.max(Math.abs(forward), Math.abs(strafe));
        if (largest <= 1e-6f) {
            return 0f;
        }
        float reach = input.moveInputType == MoveInputType.VELOCITY ? 1f : Math.min(1f, length);
        return forward / largest * reach;
    }

    /**
     * Vanilla's {@code horizontalCollision && !minorHorizontalCollision}: running into a wall ends a
     * sprint, brushing along one does not. Minor is {@code Entity.isHorizontalCollisionMinor} — the
     * way the body was pushed against the way the world let it go, under 8° ({@code 0.13962634}) —
     * and nothing to compare is not minor. Asked straight after the move rather than at the top of
     * the next tick, which is where vanilla asks it; the next tick runs unsprinted either way.
     */
    @Override
    public void observeMove(MoveState state, MoveInput input, MoveExecutor.SweepResult moved) {
        if (!sprinting || !moved.horizontalCollision) {
            return;
        }
        float wantX = input.intent.x;
        float wantZ = input.intent.z;
        float wanted = wantX * wantX + wantZ * wantZ;
        float went = moved.moved.x * moved.moved.x + moved.moved.z * moved.moved.z;
        boolean minor = false;
        if (wanted >= 1e-5f && went >= 1e-5f) {
            double cos = (wantX * moved.moved.x + wantZ * moved.moved.z) / Math.sqrt((double) wanted * went);
            minor = Math.acos(Math.max(-1.0, Math.min(1.0, cos))) < 0.13962634f;
        }
        if (!minor) {
            sprinting = false;
        }
    }

    @Override
    public void copyFrom(MoveStateBlock other) {
        CharacterMoveBlock source = (CharacterMoveBlock) other;
        grounded = source.grounded;
        groundNormal.set(source.groundNormal);
        airTicks = source.airTicks;
        jumpWasHeld = source.jumpWasHeld;
        crouching = source.crouching;
        prone = source.prone;
        swimming = source.swimming;
        sprinting = source.sprinting;
        flying = source.flying;
        flyToggleWasHeld = source.flyToggleWasHeld;
        gliding = source.gliding;
        sneakWasHeld = source.sneakWasHeld;
        forwardWasEnough = source.forwardWasEnough;
        sprintTriggerTime = source.sprintTriggerTime;
    }

    @Override
    public boolean matches(MoveStateBlock other) {
        if (!(other instanceof CharacterMoveBlock source)) {
            return false;
        }
        return grounded == source.grounded
                && airTicks == source.airTicks
                && jumpWasHeld == source.jumpWasHeld
                && crouching == source.crouching
                && prone == source.prone
                && swimming == source.swimming
                && sprinting == source.sprinting
                && flying == source.flying
                && flyToggleWasHeld == source.flyToggleWasHeld
                && gliding == source.gliding
                && sneakWasHeld == source.sneakWasHeld
                && forwardWasEnough == source.forwardWasEnough
                && sprintTriggerTime == source.sprintTriggerTime
                && groundNormal.equals(source.groundNormal, 0f);
    }

    @Override
    public void reset() {
        grounded = false;
        groundNormal.zero();
        airTicks = 0;
        jumpWasHeld = false;
        crouching = false;
        prone = false;
        swimming = false;
        sprinting = false;
        flying = false;
        flyToggleWasHeld = false;
        gliding = false;
        sneakWasHeld = false;
        forwardWasEnough = false;
        sprintTriggerTime = 0;
    }

    /** Landed: refresh what touching the ground refreshes. */
    public void land(float normalY) {
        grounded = true;
        groundNormal.set(0f, normalY, 0f);
        airTicks = 0;
    }
}
