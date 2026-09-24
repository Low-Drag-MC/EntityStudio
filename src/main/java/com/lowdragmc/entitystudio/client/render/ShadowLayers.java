package com.lowdragmc.entitystudio.client.render;

/**
 * <b>Which faces under a body its shadow falls on</b> — {@code EntityRenderDispatcher.renderShadow}'s
 * layers, measured up the body's own up ({@link TurnedShadow}): from the face of the block the feet
 * are in, down to {@code reach} under the feet. Plain arithmetic, apart from the drawing, so the rule
 * can be pinned without a level to draw in.
 */
public final class ShadowLayers {

    private ShadowLayers() {
    }

    /**
     * ⚠️ The feet are nudged up by a hair before they are floored. Feet resting on a face are on it to
     * within the last bit of a coordinate, and when that bit lands them a hair inside, flooring puts
     * them in the layer below and the face they stand on is never drawn — vanilla's {@code floor(y)}
     * does the same the world's way up, where a body is rarely left a hair in the ground.
     *
     * @param feet  how far up the body's up its feet are
     * @param face  how far up it a face is — a whole number, the up lying along an axis
     * @param reach how far down under the feet a shadow still falls
     */
    public static boolean shades(double feet, double face, float reach) {
        double nudged = feet + 1.0E-4;
        return face <= Math.floor(nudged) && face >= Math.floor(nudged - reach);
    }

    /** How far above {@code face} the feet are — what a shadow fades with. Never below it. */
    public static double height(double feet, double face) {
        return Math.max(0.0, feet - face);
    }
}
