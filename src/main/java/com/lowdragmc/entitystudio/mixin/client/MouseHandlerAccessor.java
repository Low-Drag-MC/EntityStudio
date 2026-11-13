package com.lowdragmc.entitystudio.mixin.client;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Lets a scenario move the mouse, and the editor's Game view grab it ({@code GameViewInput}).
 *
 * <p>The only way into {@link MouseHandlerMixin}, whose failure mode is a client crash, is
 * {@code MouseHandler.turnPlayer}: private, and reading its input from two private fields that GLFW's cursor callback
 * fills. A uitest can hold a key through {@code ClientKeys}, but without this nothing it does reaches a mouse.
 *
 * <p>{@code turnPlayer} directly, rather than {@code handleAccumulatedMovement}: the public method is gated on
 * {@code isMouseGrabbed() && isWindowActive()}, and an automated run's window is not reliably focused, so the
 * honest-looking call would quietly do nothing on some machines and report a pass. Everything below the gate is still
 * vanilla's (the sensitivity curve, cinematic smoothing, the spyglass factor, inverted-Y and the tutorial hook), and
 * the thing under test is the call at the end of them.
 *
 * <p>An accessor rather than a second injection, for the reason {@code EntityTypeAccessor} gives: it adds no branch
 * to anything vanilla runs.
 */
@Mixin(MouseHandler.class)
public interface MouseHandlerAccessor {

    @Accessor("accumulatedDX")
    void entitystudio$setAccumulatedDX(double value);

    @Accessor("accumulatedDY")
    void entitystudio$setAccumulatedDY(double value);

    /** Grabbed without {@code grabMouse}, which also closes the screen — the editor the game is played in. */
    @Accessor("mouseGrabbed")
    void entitystudio$setMouseGrabbed(boolean grabbed);

    @Accessor("ignoreFirstMove")
    void entitystudio$setIgnoreFirstMove(boolean ignore);

    /**
     * @param movementTime seconds since the last call. Read only by the cinematic-camera branch, so
     *                     a caller that has switched smooth camera off may pass anything.
     */
    @Invoker("turnPlayer")
    void entitystudio$turnPlayer(double movementTime);
}
