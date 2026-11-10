package com.lowdragmc.entitystudio.mixin.client;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * <b>Lets a scenario move the mouse.</b>
 *
 * <p>The only way into {@link MouseHandlerMixin} is through {@code MouseHandler.turnPlayer}, which is
 * private and reads its input from two private fields that GLFW's cursor callback fills. So the
 * takeover — the one piece of this whose failure mode is a client crash — had no automated coverage
 * at all: a uitest can hold a key through {@code ClientKeys}, but nothing it can do reaches a mouse.
 *
 * <p>⚠️ <b>{@code turnPlayer} directly, rather than {@code handleAccumulatedMovement}.</b> The public
 * method is gated on {@code isMouseGrabbed() && isWindowActive()}, and an automated run's window is
 * not reliably focused — so the honest-looking call is the one that would quietly do <i>nothing</i>
 * on some machines and report a pass. Everything below the gate is still vanilla's: the sensitivity
 * curve, cinematic smoothing, the spyglass factor, inverted-Y and the tutorial hook all run, and the
 * thing under test is the call at the end of them.
 *
 * <p>An accessor rather than a second injection, for the reason {@code EntityTypeAccessor} gives: it
 * adds no branch to anything vanilla runs.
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
