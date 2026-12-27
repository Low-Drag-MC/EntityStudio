package com.lowdragmc.entitystudio.client.render;

import net.minecraft.client.renderer.ShaderInstance;

/**
 * Leaves out some of the pixels of what is drawn, in a fixed pattern, whatever programs draw it: those pixels have the
 * nearest depth there is meanwhile. How what is seen from afar goes out of sight where it has no fog to go into, under a
 * shader pack for one. Render thread.
 */
public final class Dissolve {

    /** Of this many pixels, all. */
    public static final int WHOLE = 16;

    private static final ScreenPass PASS = new ScreenPass("es_dissolve");
    private static final SceneCopy BEFORE = new SceneCopy(true);

    private static int shown = WHOLE;
    private static int framebuffer;
    private static int width;
    private static int height;

    private Dissolve() {}

    /** How many of {@link #WHOLE} pixels to {@link #show} for {@code left} of something to be seen. */
    public static int of(float left) {
        return Math.round(left * WHOLE);
    }

    /**
     * Has so many of {@link #WHOLE} pixels drawn from here on, what was queued before drawn already. More each time, all
     * of them at the end.
     *
     * @param depth the texture {@code framebuffer} has its depth in
     */
    public static void show(int pixels, int framebuffer, int depth, int width, int height) {
        ShaderInstance shader = pixels == shown ? null : PASS.shader();
        if (shader == null) {
            return;
        }
        if (shown < WHOLE) {
            open(shader, pixels);
            return;
        }
        Dissolve.framebuffer = framebuffer;
        Dissolve.width = width;
        Dissolve.height = height;
        BEFORE.copy(framebuffer, depth);
        put(shader, pixels, WHOLE, true);
        shown = pixels;
    }

    /** Has all of them drawn again. */
    public static void end() {
        ShaderInstance shader = shown == WHOLE ? null : PASS.shader();
        if (shader != null) {
            open(shader, WHOLE);
        }
    }

    private static void open(ShaderInstance shader, int pixels) {
        put(shader, shown, pixels, false);
        shown = pixels;
    }

    private static void put(ShaderInstance shader, int from, int to, boolean shut) {
        shader.setSampler("Before", BEFORE.texture());
        shader.safeGetUniform("Part").set((float) from, (float) to);
        shader.safeGetUniform("Shut").set(shut ? 1f : 0f);
        ScreenPass.drawDepth(shader, framebuffer, width, height);
    }

    static void endFrame() {
        shown = WHOLE;
        BEFORE.endFrame();
    }

    static void reloadShaders() {
        PASS.release();
    }

    static void release() {
        shown = WHOLE;
        reloadShaders();
        BEFORE.release();
    }
}
