package com.lowdragmc.entitystudio.client.input;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * How far the camera turned this tick, measured rather than intercepted.
 *
 * <p>Vanilla applies the mouse to the player's rotation every frame
 * ({@code MouseHandler.turnPlayer} → {@code player.turn}), consuming the raw deltas as it goes. To
 * hand a blueprint a "Look" axis without taking that method away — which would also take cinematic
 * smoothing, spyglass sensitivity, inverted-Y and the tutorial hints with it, the fifth instance of
 * a pattern this project has paid for four times — the answer is to read the result: the difference
 * between this tick's angles and last tick's <i>is</i> the mouse, filtered exactly as the player
 * configured it.
 *
 * <p>⚠️ <b>Degrees per tick, not a normalised stick.</b> An author scaling it should use a
 * {@code Scalar} modifier and think in degrees; treating it as a −1..1 axis will feel wrong at every
 * sensitivity but one.
 */
public final class ClientLookDelta {

    private static float lastYaw;
    private static float lastPitch;
    private static float yaw;
    private static float pitch;
    private static boolean seeded;

    private ClientLookDelta() {
    }

    /** Once per client tick, before the input evaluation that reads it. */
    public static void tick() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            seeded = false;
            yaw = 0f;
            pitch = 0f;
            return;
        }
        float nowYaw = player.getYRot();
        float nowPitch = player.getXRot();
        if (!seeded) {
            // ⚠️ The first tick after joining or respawning reports zero rather than the whole
            // difference between "nothing" and wherever the player is looking, which would be a
            // single enormous look input on the tick a world loads
            lastYaw = nowYaw;
            lastPitch = nowPitch;
            seeded = true;
        }
        yaw = wrapDegrees(nowYaw - lastYaw);
        pitch = nowPitch - lastPitch;
        lastYaw = nowYaw;
        lastPitch = nowPitch;
    }

    public static float yaw() {
        return yaw;
    }

    public static float pitch() {
        return pitch;
    }

    /** Turning past ±180 is a small turn, not a full circle in the other direction. */
    private static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360f;
        if (wrapped >= 180f) {
            wrapped -= 360f;
        }
        if (wrapped < -180f) {
            wrapped += 360f;
        }
        return wrapped;
    }
}
