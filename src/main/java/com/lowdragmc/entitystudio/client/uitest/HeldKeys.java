package com.lowdragmc.entitystudio.client.uitest;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;

/**
 * <b>A key, held down, for as long as it is installed.</b>
 *
 * <p>{@code Input#tick} is where vanilla samples the keyboard, so replacing {@code player.input}
 * with one of these is the only way a test presses anything: the harness's own
 * {@code KeyState} covers the keys the <i>UI</i> reads, and movement keys are not among them —
 * {@code LocalPlayer.aiStep} reads this object, not the key mapping.
 *
 * <p>Four scenarios had grown their own private copy of the same eight-line class, differing only
 * in which fields were true. Extracting it is not tidiness for its own sake: the multi-process
 * scenarios need a version that is reachable from a class the <b>dedicated server</b> also loads,
 * and a copy nested inside each scenario cannot be. Here it is a plain client class named only
 * from inside step bodies, which is the shape the dist rule asks for.
 *
 * <p>⚠️ Both {@code forwardImpulse}/{@code leftImpulse} <b>and</b> the {@code up}/{@code left}
 * booleans have to be set. The impulses are what {@code aiStep} turns into movement; the booleans
 * are what sprint detection and the "is anything held" checks read, and a version that set only the
 * impulses walks without ever being able to sprint.
 */
public final class HeldKeys {

    private HeldKeys() {
    }

    /** W. */
    public static Input forward() {
        return new Held(1f, 0f, false, false);
    }

    /** A — the key that makes the body angle and the look angle two different numbers. */
    public static Input left() {
        return new Held(0f, 1f, false, false);
    }

    /** Space. */
    public static Input jump() {
        return new Held(0f, 0f, true, false);
    }

    /** Hands the keyboard back to the person at the machine. */
    public static void release(LocalPlayer player) {
        player.input = new KeyboardInput(Minecraft.getInstance().options);
    }

    private record Axes(float forward, float strafe, boolean jumping, boolean sneaking) {
    }

    private static final class Held extends Input {

        private final Axes axes;

        private Held(float forward, float strafe, boolean jumping, boolean sneaking) {
            this.axes = new Axes(forward, strafe, jumping, sneaking);
        }

        @Override
        public void tick(boolean isSneaking, float sneakingSpeedMultiplier) {
            up = axes.forward() > 0f;
            down = axes.forward() < 0f;
            left = axes.strafe() > 0f;
            right = axes.strafe() < 0f;
            forwardImpulse = axes.forward();
            leftImpulse = axes.strafe();
            jumping = axes.jumping();
            shiftKeyDown = axes.sneaking();
        }
    }
}
