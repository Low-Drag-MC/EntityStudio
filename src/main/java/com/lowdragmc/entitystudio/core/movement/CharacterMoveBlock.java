package com.lowdragmc.entitystudio.core.movement;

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

    public static final MoveStateBlockType<CharacterMoveBlock> TYPE =
            MoveStateBlocks.register("es:character", CharacterMoveBlock::new);

    /** True while standing on something walkable. */
    public boolean grounded;

    /** Contact normal of the floor found last tick; zero when not on one. */
    public final Vector3f groundNormal = new Vector3f();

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
