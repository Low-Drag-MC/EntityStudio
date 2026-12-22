package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceProgram;
import org.jetbrains.annotations.Nullable;

/**
 * The shader pack's programs with one graph's surface in them, Iris's side of {@link GraphSurface}: made by {@link
 * IrisBridge#surfacePrograms}, so nothing here is asked for without Iris. Render thread.
 *
 * <p>Asking starts the build and never waits for it.
 */
public interface GraphSurfacePrograms {

    /**
     * The program to draw the surface with in what the pack is drawing now (the level, the hands, its shadow map), or
     * null: it is still being built, cannot be, is left to our own program (an unlit surface that blends), or the pack
     * draws nothing with its own programs here.
     */
    @Nullable
    PackSurfaceProgram program(boolean blends);

    /**
     * The program to draw a lit surface's own emission colour with over it; null as above, in the shadow map, and in a
     * pack where {@link #program} draws the colour with the surface.
     */
    @Nullable
    PackSurfaceProgram emission();

    /** Starts building what drawing it in the level takes. */
    void prepare(boolean blends);

    /** Done with: its programs are freed once no other graph has the same content. */
    void release();
}
