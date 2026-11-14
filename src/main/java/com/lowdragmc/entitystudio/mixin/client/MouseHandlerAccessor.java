package com.lowdragmc.entitystudio.mixin.client;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Lets the editor's Game view grab the mouse ({@code GameViewInput}).
 *
 * <p>An accessor rather than a second injection, for the reason {@code EntityTypeAccessor} gives: it adds no branch
 * to anything vanilla runs.
 */
@Mixin(MouseHandler.class)
public interface MouseHandlerAccessor {

    /** Grabbed without {@code grabMouse}, which also closes the screen — the editor the game is played in. */
    @Accessor("mouseGrabbed")
    void entitystudio$setMouseGrabbed(boolean grabbed);

    @Accessor("ignoreFirstMove")
    void entitystudio$setIgnoreFirstMove(boolean ignore);
}
