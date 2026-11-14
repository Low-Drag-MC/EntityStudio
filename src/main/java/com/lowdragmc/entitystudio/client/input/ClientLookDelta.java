package com.lowdragmc.entitystudio.client.input;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * How far the camera turned since the last frame, measured rather than intercepted. Vanilla applies the mouse to the
 * player's rotation every frame ({@code MouseHandler.turnPlayer} → {@code player.turn}). Taking that method away to
 * hand a blueprint a "Look" axis would also take cinematic smoothing, spyglass sensitivity, inverted-Y and the
 * tutorial hints with it — a pattern this project has paid for before — so this reads the result: the difference
 * between this frame's angles and the last is the mouse, filtered as the player configured it.
 *
 * <p>Degrees per frame, not a normalised stick: an author scaling it should use a {@code Scalar} modifier and think
 * in degrees; treated as a −1..1 axis it feels wrong at every sensitivity but one.
 */
public final class ClientLookDelta {

    private static float lastYaw;
    private static float lastPitch;
    private static float yaw;
    private static float pitch;
    private static boolean seeded;

    private ClientLookDelta() {}

    /** Once per rendered frame with a player, before the input evaluation that reads it. */
    public static void tick() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            measure(player.getYRot(), player.getXRot());
        }
    }

    /**
     * Leaving a world. The next world's first frame then measures from its own angles, not from where the last
     * world's player was looking.
     */
    public static void reset() {
        seeded = false;
        yaw = 0f;
        pitch = 0f;
    }

    /** {@link #tick}'s arithmetic, for the player's current angles. */
    static void measure(float nowYaw, float nowPitch) {
        if (!seeded) {
            // the first measurement reports zero, not the whole difference between nothing and wherever the player
            // is looking — one enormous look input as a world loads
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
