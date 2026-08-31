package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.mixin.client.MouseHandlerAccessor;
import net.minecraft.client.Minecraft;

/**
 * <b>A mouse movement, pushed through the game's own path.</b>
 *
 * <p>{@link HeldKeys}'s counterpart. A key can be faked at the {@code ClientKeys} layer, because that
 * layer is ours and it takes overrides; the mouse cannot, because the interesting part of it is a
 * <b>vanilla</b> method we wrap ({@code MouseHandlerMixin}) and an override would step over exactly
 * the thing under test. So this drives {@code MouseHandler.turnPlayer} itself, and everything it
 * carries runs: the sensitivity curve, cinematic smoothing, the spyglass factor, inverted-Y, the
 * tutorial hook, and finally the call our wrap decides about.
 *
 * <h2>⚠️ What this is not</h2>
 *
 * <p>It does <b>not</b> go through GLFW, so it says nothing about the cursor callback, the grab, or
 * the window being focused. Those are vanilla's and nothing here changes them. What it does say is
 * that the wrap applies, that it offers what it took, and that it suppresses vanilla's turn exactly
 * while something is bound to use it — which is the whole of what this project added.
 *
 * <p>⚠️ <b>The turn arrives on the frame the scenario asks for it, or the one after.</b> A step may
 * run either side of {@code RenderFrameEvent.Pre}, and {@code ClientMouse} holds the offer until the
 * next evaluation reads it — so a check on the resulting angle waits rather than asserting straight
 * away. That is also why {@code ClientMouse.offer} adds rather than assigns: vanilla's own
 * {@code handleAccumulatedMovement} may run in between and offer a zero, and a zero must not be able
 * to erase this.
 */
public final class SyntheticMouse {

    /**
     * How far to move, in raw device units before the sensitivity curve.
     *
     * <p>At the default sensitivity this comes out as 15° of yaw — big enough to measure against the
     * noise of a body that is also being simulated, small enough not to spin the camera somewhere a
     * later screenshot would notice.
     */
    public static final double NUDGE = 100.0;

    private SyntheticMouse() {
    }

    /**
     * Moves the mouse by one frame's worth.
     *
     * <p>The accumulators are put back to zero afterwards so that vanilla's own pass — which may run
     * at any point after this and reads the same two fields — turns nobody a second time.
     */
    public static void move(double deltaX, double deltaY) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        // smooth camera is the one option that would make the result depend on how long ago the last
        // call was; off is also the default, so this is asserting the shape rather than changing it
        minecraft.options.smoothCamera = false;
        MouseHandlerAccessor handler = (MouseHandlerAccessor) minecraft.mouseHandler;
        handler.entitystudio$setAccumulatedDX(deltaX);
        handler.entitystudio$setAccumulatedDY(deltaY);
        handler.entitystudio$turnPlayer(1.0 / 60.0);
        handler.entitystudio$setAccumulatedDX(0.0);
        handler.entitystudio$setAccumulatedDY(0.0);
    }
}
