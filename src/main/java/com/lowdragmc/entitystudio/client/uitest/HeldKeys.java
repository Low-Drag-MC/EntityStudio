package com.lowdragmc.entitystudio.client.uitest;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;

/**
 * <b>A movement key, held down, for as long as it is installed.</b>
 *
 * <p>{@code Input#tick} is where vanilla samples the keyboard, so replacing {@code player.input}
 * with one of these is the only way a test presses anything that moves a body: the harness's own
 * {@code KeyState} covers the keys the <i>UI</i> reads, and movement keys are not among them —
 * {@code LocalPlayer.aiStep} reads this object, not the key mapping.
 *
 * <p>Four scenarios had grown a private copy of the same eight-line class. Extracting it is not
 * tidiness for its own sake: the multi-process scenarios need a version reachable from a class the
 * <b>dedicated server</b> also loads, and a copy nested inside each scenario cannot be. Here it is a
 * plain client class named only from inside step bodies, which is the shape the dist rule asks for.
 *
 * <p>⚠️ Both the impulses <b>and</b> the {@code up}/{@code left} booleans have to be set. The
 * impulses are what {@code aiStep} turns into movement; the booleans are what sprint detection and
 * the "is anything held" checks read, and a version that set only the impulses walks without ever
 * being able to sprint.
 *
 * <p>⚠️ <b>Only the keys something presses live here.</b> One of the four copies this replaced was a
 * {@code HeldJump} that no scenario ever used, and the first version of this class faithfully
 * carried it forward as {@code jump()} — extracting dead code preserves it. Add a key when a
 * scenario holds it.
 */
public final class HeldKeys {

    private HeldKeys() {
    }

    /** W. */
    public static Input forward() {
        return new Held(1f, 0f);
    }

    /** A — the key that makes the body angle and the look angle two different numbers. */
    public static Input left() {
        return new Held(0f, 1f);
    }

    /**
     * Space, held.
     *
     * <p>Not a jump: it is the key that climbs a ladder and the one that gains height in creative
     * flight, and in both of those {@code MoveFlags.JUMP} means "keep going up" rather than "leave
     * the ground once". A scenario that wanted either had no way to say so.
     */
    public static Input jump() {
        return new Held(0f, 0f, true, false);
    }

    /**
     * Shift, held.
     *
     * <p>One key, two requests, and which one a mode reads is the mode's business: it is
     * {@code MoveFlags.SNEAK} to a body on the ground and {@code MoveFlags.DESCEND} to one that is
     * flying or swimming. A scenario that wants to sink had no way to say so.
     */
    public static Input descend() {
        return new Held(0f, 0f, false, true);
    }

    /** W and space together — walking forward while gaining height. */
    public static Input forwardAndJump() {
        return new Held(1f, 0f, true, false);
    }

    /** Hands the keyboard back to the person at the machine. Safe when nothing was held. */
    public static void release(LocalPlayer player) {
        player.input = new KeyboardInput(Minecraft.getInstance().options);
    }

    private static final class Held extends Input {

        private final float forward;
        private final float strafe;
        /** Named for the key rather than the field it drives — {@code Input.up} is already W. */
        private final boolean jumpHeld;
        private final boolean sneakHeld;

        private Held(float forward, float strafe) {
            this(forward, strafe, false, false);
        }

        private Held(float forward, float strafe, boolean jumpHeld, boolean sneakHeld) {
            this.forward = forward;
            this.strafe = strafe;
            this.jumpHeld = jumpHeld;
            this.sneakHeld = sneakHeld;
        }

        @Override
        public void tick(boolean isSneaking, float sneakingSpeedMultiplier) {
            up = forward > 0f;
            down = forward < 0f;
            left = strafe > 0f;
            right = strafe < 0f;
            forwardImpulse = forward;
            leftImpulse = strafe;
            jumping = jumpHeld;
            shiftKeyDown = sneakHeld;
        }
    }
}
