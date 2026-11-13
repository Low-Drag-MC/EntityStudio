package com.lowdragmc.entitystudio.client.render;

/**
 * Which faces under a body its shadow falls on — {@code EntityRenderDispatcher.renderShadow}'s layers, measured
 * along the body's own up ({@link TurnedShadow}): from the face of the block the feet are in, down to {@code reach}
 * under the feet. Kept apart from the drawing so the rule can be tested without a level.
 */
public final class ShadowLayers {

    private ShadowLayers() {}

    /**
     * The feet are nudged up by a hair before they are floored: feet resting on a face can land a last bit inside
     * it, and flooring would then put them in the layer below so the face they stand on is never drawn. Vanilla's
     * {@code floor(y)} has the same edge along the world's up, where a body is rarely left a hair in the ground.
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
