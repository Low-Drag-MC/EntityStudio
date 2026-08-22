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
     * </ul>
     */
    public static final ESStateSchema<CharacterMoveBlock> SCHEMA =
            ESStateSchema.<CharacterMoveBlock>builder()
                    .bool("grounded", ESStateField.NET, b -> b.grounded, (b, v) -> b.grounded = v)
                    .unitVec3("groundNormal", ESStateField.NET, b -> b.groundNormal)
                    .varInt("jumpCount", ESStateField.NET, b -> b.jumpCount, (b, v) -> b.jumpCount = v)
                    .varInt("airTicks", 0, b -> b.airTicks, (b, v) -> b.airTicks = v)
                    .bool("jumpWasHeld", 0, b -> b.jumpWasHeld, (b, v) -> b.jumpWasHeld = v)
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

    @Override
    public void copyFrom(MoveStateBlock other) {
        CharacterMoveBlock source = (CharacterMoveBlock) other;
        grounded = source.grounded;
        groundNormal.set(source.groundNormal);
        jumpCount = source.jumpCount;
        airTicks = source.airTicks;
        jumpWasHeld = source.jumpWasHeld;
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
                && groundNormal.equals(source.groundNormal, 0f);
    }

    @Override
    public void reset() {
        grounded = false;
        groundNormal.zero();
        jumpCount = 0;
        airTicks = 0;
        jumpWasHeld = false;
    }

    /** Landed: refresh what touching the ground refreshes. */
    public void land(float normalY) {
        grounded = true;
        groundNormal.set(0f, normalY, 0f);
        jumpCount = 0;
        airTicks = 0;
    }
}
