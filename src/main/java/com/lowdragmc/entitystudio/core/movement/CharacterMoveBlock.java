package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import org.joml.Vector3f;

/**
 * What a mover with legs and a floor remembers between ticks.
 *
 * <p>These used to be fields on {@link MoveState} itself, which meant every mover carried them: a
 * flying sword with a jump budget, a lift wondering whether it is grounded. Declaring them as a
 * block is what lets walking and falling share them while everything else never allocates them.
 *
 * <p>Anything that walks uses this one rather than declaring its own, so a third-party ground mode
 * inherits the same floor and jump-edge state the built-in ones use, and gameplay asking "is it
 * grounded" gets one answer.
 */
public final class CharacterMoveBlock implements MoveStateBlock {

    /**
     * <b>Which of these a watcher is told, decided field by field.</b>
     *
     * <p>Everything here travels in a rollback correction, because a replay has to reproduce all of
     * it. Only some of it is any use to somebody watching from across the map, and the two lists are
     * different for reasons worth writing down rather than rediscovering:
     *
     * <ul>
     *   <li><b>{@code grounded} is sent even though vanilla already sends {@code onGround}.</b> Not
     *       redundancy — timing. Vanilla broadcasts from {@code ChunkMap.tick()}, which
     *       {@code ServerLevel.tick()} runs <i>before</i> the entity tick this state comes out of,
     *       so its answer is one tick older than the mode and the normal it would be read beside.
     *       A landing seen as "walking, not grounded" for one tick is a blend that pops.</li>
     *   <li><b>{@code groundNormal} cannot be derived at all</b>, and an animation graph reads it
     *       ({@code Get Ground Normal}). Before this it was not merely missing on a watcher's
     *       copy: {@code SimulatedBackend} allocates the block, which defeats the "no floor state,
     *       assume straight up" fallback, so every proxy in the game reported a zero vector.</li>
     *   <li><b>{@code airTicks} is not sent.</b> It is the one field here that changes <i>every
     *       tick</i> while airborne, and a change-driven channel carrying a per-tick counter is a
     *       message every tick. A watcher that wants it can count from {@code grounded}.</li>
     *   <li><b>{@code jumpWasHeld} is not sent.</b> It is an edge detector for an input a watcher
     *       does not have.</li>
     *   <li><b>{@code crouching} and {@code sprinting} are sent</b>, and they are the reason this
     *       block gained {@link #observeInput}. They were not state at all until then — walking read
     *       {@code MoveFlags.SNEAK} straight out of the input to scale a speed and threw it away, so
     *       nothing outside the solver could ask whether a body was crouching and no watcher was
     *       ever told. An animation graph cannot have a crouch state it cannot ask about.</li>
     * </ul>
     */
    public static final ESStateSchema<CharacterMoveBlock> SCHEMA =
            ESStateSchema.<CharacterMoveBlock>builder()
                    .bool("grounded", ESStateField.NET, b -> b.grounded, (b, v) -> b.grounded = v)
                    .unitVec3("groundNormal", ESStateField.NET, b -> b.groundNormal)
                    .varInt("airTicks", 0, b -> b.airTicks, (b, v) -> b.airTicks = v)
                    .bool("jumpWasHeld", 0, b -> b.jumpWasHeld, (b, v) -> b.jumpWasHeld = v)
                    .bool("crouching", ESStateField.NET, b -> b.crouching, (b, v) -> b.crouching = v)
                    .bool("sprinting", ESStateField.NET, b -> b.sprinting, (b, v) -> b.sprinting = v)
                    // NET like the other two: a watcher across the map has to animate it, and there
                    // is nothing it could derive it from
                    .bool("prone", ESStateField.NET, b -> b.prone, (b, v) -> b.prone = v)
                    // NET: a watcher has to draw a flying body and cannot derive this from anything
                    // it is sent — and SAVE, because vanilla saves Abilities.flying and a player who
                    // logs out flying has to come back flying rather than fall out of the sky
                    .bool("flying", ESStateField.NET | ESStateField.SAVE,
                            b -> b.flying, (b, v) -> b.flying = v)
                    .bool("flyToggleWasHeld", 0,
                            b -> b.flyToggleWasHeld, (b, v) -> b.flyToggleWasHeld = v)
                    // the sprint's edges and its double tap: requests a watcher does not have, as
                    // jumpWasHeld is
                    .bool("sneakWasHeld", 0, b -> b.sneakWasHeld, (b, v) -> b.sneakWasHeld = v)
                    .bool("forwardWasEnough", 0,
                            b -> b.forwardWasEnough, (b, v) -> b.forwardWasEnough = v)
                    .varInt("sprintTriggerTime", 0,
                            b -> b.sprintTriggerTime, (b, v) -> b.sprintTriggerTime = v)
                    .build();

    public static final MoveStateBlockType<CharacterMoveBlock> TYPE =
            MoveStateBlocks.register("es:character", CharacterMoveBlock::new, SCHEMA);

    /** True while standing on something walkable. */
    public boolean grounded;

    /**
     * Contact normal of the floor found last tick; zero when not on one.
     *
     * <p>Not {@code final}: it is written in place by everything that touches it, including the
     * decoder, so the vector object outlives any one value.
     */
    public Vector3f groundNormal = new Vector3f();

    /**
     * Ticks since the mover left the ground, counted by falling. Nothing shipped reads it; a
     * movement graph can, as {@code es:character.airTicks}.
     */
    public int airTicks;

    /**
     * Whether the jump flag was set last tick, so a jump can be edge-triggered — what
     * {@code MoveInput.jumpJustPressed} is worked out against, once a tick, before anything reads it.
     *
     * <p>Without it "jump" means "held", and a mover with a double jump spends both the instant it
     * leaves the ground — the second fires on the very next tick because the key is still down.
     * Unreal's producer keeps the same edge ({@code bIsJumpJustPressed}). It lives in the predicted
     * state rather than on the component because a replay has to reproduce it.
     *
     * <p>⚠️ Kept whatever mode the body is in, as a key's edge is: jump held through a swim and out of
     * the water is not a fresh press at the bank.
     */
    public boolean jumpWasHeld;

    /**
     * Crouching — Unreal's {@code ACharacter::bIsCrouched}, not its {@code bWantsToCrouch}.
     *
     * <p>The distinction is the whole reason this is a field rather than a read of the input.
     * {@code MoveFlags.SNEAK} is the <i>request</i>, which lives in the recorded move; this is what
     * the body <i>is</i>, which lives in the state — so it is restored by a rollback, replayed
     * identically, and told to every watcher. Unreal replicates exactly this pair for exactly this
     * reason.
     *
     * <p>Not gated on being grounded, and not on being out of water either. Crouching in mid-air is
     * a pose, and a character that snapped upright the instant it stepped off a ledge would be a
     * mode leaking into a stance. Swimming is the same call and vanilla makes it the same way:
     * {@code isShiftKeyDown()} stays true underwater and {@code Player.updatePlayerPose} simply
     * ranks {@code SWIMMING} above {@code CROUCHING}. So an animation graph asks about the mode
     * first and the stance second, rather than this field lying about one of them.
     */
    public boolean crouching;

    /**
     * Sprinting — <b>a state that holds</b>, as vanilla's is, not a key being held.
     *
     * <p>{@code LocalPlayer.aiStep}'s rules, all of them ({@link #observeSprint}): it starts on the
     * sprint key, or on the forward push going down twice in six ticks, and it ends on the push
     * stopping, the food running out, a wall met head-on, surfacing, or a sprinting hit — not on
     * the key coming up. It used to be the key held while moving, so letting go of it stopped the
     * run and a double tap of W did nothing.
     *
     * <p>⚠️ Crouching does not end it either: vanilla scales the push by a third and asks only
     * whether there is any left ({@code Input.hasForwardImpulse}). Both are true at once, and the
     * speeds multiply.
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
     * Lying down — a third stance beside {@link #crouching} and {@link #sprinting}, asked for by the
     * character block's {@code Prone} field ({@link MoveFlags#PRONE}).
     *
     * <p>It was the one flag claimed by name from a pool of spare bits, to show that a button nobody
     * anticipated reaches the simulation. It is a stance anything with legs can be in, so it is one of
     * the character block's own buttons now; a feature with buttons of its own declares a block.
     *
     * <p>A stance rather than a mode, for the reason crouching is one: a prone body is still
     * walking, just slower and lower, and a mode of its own would have to reimplement every rule
     * walking already has about floors, friction and steps.
     */
    public boolean prone;

    /**
     * <b>Flying under its own power, gravity off</b> — creative flight, as a decision this mover
     * made rather than one it read off the entity.
     *
     * <p>It used to be {@code MoveEnv.flying}, sampled from {@code Abilities.flying} every tick, and
     * that made vanilla the authority: the double tap on jump was vanilla's, so a body whose mover
     * had never heard of flight flew anyway. Now the toggle is an action
     * ({@link MoveFlags#TOGGLE_FLY}) and this is what it moves — so a prefab that binds nothing to it
     * cannot fly, and {@code Abilities.flying} is written <i>from</i> here for the vanilla systems
     * that read it (fall damage, swimming, the flight speed).
     *
     * <p>Still gated on permission, which stays vanilla's: {@code MoveEnv.mayFly} is
     * {@code Abilities.mayfly}, so a survival player toggling this gets nothing.
     */
    public boolean flying;

    /**
     * Whether the toggle was already being asked for last tick — the edge detector.
     *
     * <p>The same shape as {@link #jumpWasHeld}, and needed for the same reason: an author may bind
     * the toggle to a Hold trigger, which fires every frame, and a toggle applied per tick would
     * flicker rather than flip. Not replicated (a watcher has the answer, not the request) but
     * rolled back with everything else, so a replay flips it exactly once.
     */
    public boolean flyToggleWasHeld;

    /** Turns this tick's request into a stance. Called by the solver before any mode runs. */
    @Override
    public void observeInput(MoveState state, MoveInput input, MoveEnv env) {
        // the toggle first, so a mode running this tick already sees the answer it flipped to
        boolean asked = input.has(MoveFlags.TOGGLE_FLY);
        if (asked && !flyToggleWasHeld) {
            flying = !flying;
        }
        flyToggleWasHeld = asked;

        prone = input.has(MoveFlags.PRONE);
        // prone beats crouch
        crouching = !prone && input.has(MoveFlags.SNEAK);
        observeSprint(state, input, env);
    }

    /** The top of vanilla's {@code aiStep}: {@code if (sprintTriggerTime > 0) sprintTriggerTime--}. */
    @Override
    public void beginTick(MoveState state, MoveInput input, MoveEnv env) {
        if (sprintTriggerTime > 0) {
            sprintTriggerTime--;
        }
    }

    /**
     * <b>{@code LocalPlayer.aiStep}'s sprint, rule for rule</b> (21.1, lines 724-795). The one rule
     * that reads the move rather than the request — a wall met head-on — is {@link #observeMove}.
     *
     * <p>⚠️ Two departures. <b>No vehicle clause</b>: a body a mover drives is not a passenger. And
     * the push is measured against {@code MoveInput.controlYaw} — the look, vanilla's
     * {@code yRot}, or the body's own facing for a producer without one — from a stick the request
     * clamped to the unit disc, so it is read back to the square the keys give
     * ({@link #forwardImpulse}): W and A together are a full forward push in vanilla, as here.
     */
    private void observeSprint(MoveState state, MoveInput input, MoveEnv env) {
        boolean sneakBefore = sneakWasHeld;
        boolean enoughBefore = forwardWasEnough;
        boolean sneak = input.has(MoveFlags.SNEAK);
        float forward = forwardImpulse(input);
        // hasEnoughImpulseToStartSprinting, with the push scaled as KeyboardInput and aiStep scale it:
        // by a third crouched or crawling, by a fifth using an item — neither of which reaches 0.8
        boolean enough = env.underWater ? forward > 1e-5f
                : !prone && !crouching && !env.usingItem && forward >= 0.8f;
        sneakWasHeld = sneak;
        forwardWasEnough = enough;

        if (env.usingItem || sneakBefore) {
            sprintTriggerTime = 0;
        }
        boolean inWater = env.fluidHeight > 0f && !env.inLava;
        boolean key = input.has(MoveFlags.SPRINT);
        boolean canStart = !sprinting && enough && env.fedEnoughToSprint && !env.usingItem
                && !env.blind && !env.gliding;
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
            if (env.tags.heldBySimulation(state, MoverTags.IS_SWIMMING, true)) {
                // vanilla's swimming pose, which is what our swimming mode is drawn as
                if (!grounded && !sneak && spent || !inWater) {
                    sprinting = false;
                }
            } else if (spent || inWater && !env.underWater) {
                sprinting = false;
            }
        }
    }

    /**
     * <b>The forward push, as the keys give it</b> — vanilla's {@code Input.forwardImpulse}, W minus
     * S, measured against the look ({@link MoveInput#controlYaw}, the body's own facing for a
     * producer without one): {@code CharacterIntentBlock.worldPush} undone.
     *
     * <p>⚠️ The request clamps the stick to the unit disc, so W and A together arrive as 0.71 forward
     * where vanilla has 1 — and vanilla sprints on it. Scaling back by the larger axis recovers the
     * square the keys pressed; a stick short of the rim stays short. A velocity input is a
     * direction, pushed all the way.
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
        sprinting = source.sprinting;
        flying = source.flying;
        flyToggleWasHeld = source.flyToggleWasHeld;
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
                && sprinting == source.sprinting
                && flying == source.flying
                && flyToggleWasHeld == source.flyToggleWasHeld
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
        sprinting = false;
        flying = false;
        flyToggleWasHeld = false;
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
