package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture;
import com.mojang.blaze3d.platform.NativeImage;

/**
 * Measuring the built-in health bar on screen, shared by the world-UI scenarios.
 *
 * <h2>⚠️ It counts the bar's own colour, and the loose version measured the wrong thing</h2>
 *
 * <p>The first draft counted anything "strongly red". A hurt mob is drawn with vanilla's red
 * overlay, so that counted <i>the mob</i> as well as the bar. The assertion still passed — halving
 * the bar takes away more than the flash adds — but the numbers said 77% where the health said 50%,
 * and a check that passes on a number it cannot explain will pass on the next defect too.
 *
 * <p>{@link ColorPattern#RED} is {@code 0xff9d0122}, a dark crimson nothing in a field of grass
 * comes near; the hurt overlay lands around {@code (230, 85, 85)} and misses it on every channel.
 * The tolerance is wide enough for the framebuffer's own rounding and no wider.
 */
public final class WorldUIPixels {

    /** Per-channel slack when matching the fill — framebuffer rounding, nothing more. */
    private static final int TOLERANCE = 24;

    private WorldUIPixels() {
    }

    /**
     * Bar-fill pixels per framebuffer column — the bar's width is how many columns are non-zero, and
     * a column's count is how tall the bar is there, which is how near it is.
     */
    static int[] barRedColumns(TestContext ctx) {
        int wanted = ColorPattern.RED.color;
        int wantR = (wanted >> 16) & 0xFF;
        int wantG = (wanted >> 8) & 0xFF;
        int wantB = wanted & 0xFF;
        try (NativeImage frame = FrameCapture.grab()) {
            if (frame == null) {
                return new int[0];
            }
            int[] columns = new int[frame.getWidth()];
            for (int y = 0; y < frame.getHeight(); y++) {
                for (int x = 0; x < frame.getWidth(); x++) {
                    int abgr = frame.getPixelRGBA(x, y);
                    if (Math.abs((abgr & 0xFF) - wantR) <= TOLERANCE
                            && Math.abs(((abgr >> 8) & 0xFF) - wantG) <= TOLERANCE
                            && Math.abs(((abgr >> 16) & 0xFF) - wantB) <= TOLERANCE) {
                        columns[x]++;
                    }
                }
            }
            return columns;
        }
    }

    /** One framebuffer pixel as {@code {r, g, b}}, at a fraction of the frame's width and height. */
    static int[] pixelAt(double fx, double fy) {
        try (NativeImage frame = FrameCapture.grab()) {
            if (frame == null) {
                return new int[]{0, 0, 0};
            }
            int abgr = frame.getPixelRGBA((int) (frame.getWidth() * fx), (int) (frame.getHeight() * fy));
            return new int[]{abgr & 0xFF, (abgr >> 8) & 0xFF, (abgr >> 16) & 0xFF};
        }
    }

    /** Framebuffer pixels of the bar's fill colour. Public for the multi-client scenario's {@code EsMpClient}. */
    public static int countBarRed(TestContext ctx) {
        int wanted = ColorPattern.RED.color;
        int wantR = (wanted >> 16) & 0xFF;
        int wantG = (wanted >> 8) & 0xFF;
        int wantB = wanted & 0xFF;
        try (NativeImage frame = FrameCapture.grab()) {
            if (frame == null) {
                return 0;
            }
            int count = 0;
            for (int y = 0; y < frame.getHeight(); y++) {
                for (int x = 0; x < frame.getWidth(); x++) {
                    // ABGR, as EsUiTest#pixelSnapshot documents.
                    int abgr = frame.getPixelRGBA(x, y);
                    int r = abgr & 0xFF;
                    int g = (abgr >> 8) & 0xFF;
                    int b = (abgr >> 16) & 0xFF;
                    if (Math.abs(r - wantR) <= TOLERANCE
                            && Math.abs(g - wantG) <= TOLERANCE
                            && Math.abs(b - wantB) <= TOLERANCE) {
                        count++;
                    }
                }
            }
            return count;
        }
    }
}
