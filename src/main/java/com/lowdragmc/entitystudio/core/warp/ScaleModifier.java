package com.lowdragmc.entitystudio.core.warp;

import org.joml.Vector3f;

/**
 * Scales the translation — Unreal's {@code URootMotionModifier_Scale}
 * ({@code RootMotionModifier.h:492-519}). No target: a window that simply makes a lunge go twice
 * as far, or a dodge half as far, per axis in the animation's space.
 */
public final class ScaleModifier extends RootMotionModifier {

    public final Vector3f scale;

    public ScaleModifier(float x, float y, float z) {
        this.scale = new Vector3f(x, y, z);
    }

    public ScaleModifier(Vector3f scale) {
        this(scale.x, scale.y, scale.z);
    }

    @Override
    public String kind() {
        return "scale";
    }

    @Override
    public void process(WarpContext ctx, State state, float[] delta) {
        if (state.phase != Phase.ACTIVE) {
            return;
        }
        delta[0] *= scale.x;
        delta[1] *= scale.y;
        delta[2] *= scale.z;
    }
}
