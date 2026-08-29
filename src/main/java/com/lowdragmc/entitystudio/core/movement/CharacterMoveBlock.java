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
 * inherits the same jump budget and coyote timer the built-in ones use, and gameplay asking "is it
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
     *       ({@code es_get_ground_normal}). Before this it was not merely missing on a watcher's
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
    /** The bit {@link MoveFlags#PRONE_ID} claimed. Static, so no instance field carries it. */
    private static final int PRONE = MoveFlags.register(MoveFlags.PRONE_ID);

    public static final ESStateSchema<CharacterMoveBlock> SCHEMA =
            ESStateSchema.<CharacterMoveBlock>builder()
                    .bool("grounded", ESStateField.NET, b -> b.grounded, (b, v) -> b.grounded = v)
                    .unitVec3("groundNormal", ESStateField.NET, b -> b.groundNormal)
                    .varInt("jumpCount", ESStateField.NET, b -> b.jumpCount, (b, v) -> b.jumpCount = v)
                    .varInt("airTicks", 0, b -> b.airTicks, (b, v) -> b.airTicks = v)
                    .bool("jumpWasHeld", 0, b -> b.jumpWasHeld, (b, v) -> b.jumpWasHeld = v)
                    .bool("crouching", ESStateField.NET, b -> b.crouching, (b, v) -> b.crouching = v)
                    .bool("sprinting", ESStateField.NET, b -> b.sprinting, (b, v) -> b.sprinting = v)
                    // NET like the other two: a watcher across the map has to animate it, and there
                    // is nothing it could derive it from
                    .bool("prone", ESStateField.NET, b -> b.prone, (b, v) -> b.prone = v)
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

    /** Jumps used since last touching the ground — what a double jump counts. */
    public int jumpCount;

    /** Ticks since the mover left the ground. Coyote time and fall damage both want it. */
    public int airTicks;

    /**
     * Whether the jump flag was set last tick, so a jump can be edge-triggered.
     *
     * <p>Without it "jump" means "held", and a mover with a double jump spends both the instant it
     * leaves the ground — the second fires on the very next tick because the key is still down.
     * Unreal keeps the same edge in {@code bPressedJump}/{@code StopJumping}. It lives in the
     * predicted state rather than on the component because a replay has to reproduce it.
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
     * Sprinting, and <b>only while actually asking to move</b>.
     *
     * <p>A key held while standing still is not a sprint, and the difference matters to the only
     * thing that reads this: a locomotion graph that took the key would blend a run over a body at
     * zero speed. Vanilla draws the same line — it clears {@code isSprinting} when the forward
     * impulse stops.
     */
    public boolean sprinting;

    /**
     * Lying down — a third stance beside {@link #crouching} and {@link #sprinting}.
     *
     * <p>⚠️ <b>Driven by a registered custom flag, not by a hard-coded bit.</b>
     * {@link MoveFlags#PRONE_ID} claims one of the spare sixteen at bootstrap and this reads
     * whichever one it got, so a mod that registers its own stance flag alongside gets a different
     * bit and neither has to know about the other. Reading {@code CUSTOM_0} directly would work
     * exactly until something else registered first.
     *
     * <p>A stance rather than a mode, for the reason crouching is one: a prone body is still
     * walking, just slower and lower, and a mode of its own would have to reimplement every rule
     * walking already has about floors, friction and steps.
     */
    public boolean prone;

    /**
     * Turns this tick's request into a stance. Called by the solver before any mode runs.
     *
     * <p>Sneak beats sprint, which is the order walking already applied to its speed multipliers and
     * is now stated once instead of twice.
     */
    @Override
    public void observeInput(MoveInput input) {
        prone = input.has(PRONE);
        // prone beats crouch beats sprint, which is the order the speed multipliers apply in and is
        // now stated once rather than three times
        crouching = !prone && input.has(MoveFlags.SNEAK);
        sprinting = !prone && !crouching && input.has(MoveFlags.SPRINT)
                && (input.intent.x != 0f || input.intent.z != 0f);
    }

    @Override
    public void copyFrom(MoveStateBlock other) {
        CharacterMoveBlock source = (CharacterMoveBlock) other;
        grounded = source.grounded;
        groundNormal.set(source.groundNormal);
        jumpCount = source.jumpCount;
        airTicks = source.airTicks;
        jumpWasHeld = source.jumpWasHeld;
        crouching = source.crouching;
        prone = source.prone;
        sprinting = source.sprinting;
    }

    @Override
    public boolean matches(MoveStateBlock other) {
        if (!(other instanceof CharacterMoveBlock source)) {
            return false;
        }
        return grounded == source.grounded
                && jumpCount == source.jumpCount
                && airTicks == source.airTicks
                && jumpWasHeld == source.jumpWasHeld
                && crouching == source.crouching
                && prone == source.prone
                && sprinting == source.sprinting
                && groundNormal.equals(source.groundNormal, 0f);
    }

    @Override
    public void reset() {
        grounded = false;
        groundNormal.zero();
        jumpCount = 0;
        airTicks = 0;
        jumpWasHeld = false;
        crouching = false;
        prone = false;
        sprinting = false;
    }

    /** Landed: refresh what touching the ground refreshes. */
    public void land(float normalY) {
        grounded = true;
        groundNormal.set(0f, normalY, 0f);
        jumpCount = 0;
        airTicks = 0;
    }
}
