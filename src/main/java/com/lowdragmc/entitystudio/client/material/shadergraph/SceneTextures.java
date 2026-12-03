package com.lowdragmc.entitystudio.client.material.shadergraph;

/**
 * What a shader graph's Scene Color and Scene Depth sample: copies of the frame as it was before the passes that read
 * it, made by whoever draws those passes, never the target being drawn into (design doc 77 §3.4). Zero — black —
 * outside such a draw, as in the editor's previews, which have no world behind them. Render thread.
 */
public final class SceneTextures {

    private static int color;
    private static int depth;

    private SceneTextures() {}

    /** The textures the passes about to be drawn sample; {@link #clear()} once they are drawn. */
    public static void set(int colorTexture, int depthTexture) {
        color = colorTexture;
        depth = depthTexture;
    }

    public static void clear() {
        color = 0;
        depth = 0;
    }

    static int color() {
        return color;
    }

    static int depth() {
        return depth;
    }
}
