package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.client.gui.GuiGraphics;

import java.util.function.DoubleSupplier;

/**
 * <b>A player node's playhead</b>, along the bottom edge of the node — Unreal's sequence player position
 * bar ({@code SGraphNodeSequencePlayer::GetSequencePositionRatio}, {@code SGraphNodeSequencePlayer.cpp:243}),
 * shown only while the node is being debugged and runs.
 *
 * <p>⚠️ An overlay <b>texture</b> on the node's element rather than a child of it: a node element rebuilds
 * its children from the model whenever the node changes shape, and a bar added from outside would be gone
 * after the first rebuild. A texture is drawn, not laid out, so it moves nothing and survives every rebuild.
 */
public final class PlayheadTexture implements IGuiTexture {

    private static final int TRACK = 0x90000000;
    /** The live green the wires and state boxes use, so "this is running" reads the same everywhere. */
    private static final int FILL = 0xFF50C878;
    private static final int THICKNESS = 2;
    private static final int INSET = 3;

    private final DoubleSupplier ratio;

    /** @param ratio the playhead, 0..1 of the length, or negative while there is nothing to show */
    public PlayheadTexture(DoubleSupplier ratio) {
        this.ratio = ratio;
    }

    /** Where it would draw the playhead now — what a test reads off the node, through the node's own lookup. */
    public double ratioForTests() {
        return ratio.getAsDouble();
    }

    @Override
    public IGuiTexture copy() {
        return this;
    }

    @Override
    public void draw(GuiGraphics graphics, float mouseX, float mouseY, float x, float y, float width, float height,
                     float partialTicks) {
        double at = ratio.getAsDouble();
        if (at < 0) {
            return;
        }
        int left = (int) (x + INSET);
        int right = (int) (x + width - INSET);
        int bottom = (int) (y + height - INSET);
        int top = bottom - THICKNESS;
        if (right <= left) {
            return;
        }
        graphics.fill(left, top, right, bottom, TRACK);
        int filled = left + (int) Math.round((right - left) * Math.min(1d, at));
        graphics.fill(left, top, filled, bottom, FILL);
    }
}
