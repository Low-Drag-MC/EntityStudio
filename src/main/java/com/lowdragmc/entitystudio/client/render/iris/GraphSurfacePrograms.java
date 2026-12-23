package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceProgram;
import org.jetbrains.annotations.Nullable;

/**
 * The shader pack's programs with one graph's surface in them, Iris's side of {@link GraphSurface}: made by {@link
 * IrisBridge#surfacePrograms}, so nothing here is asked for without Iris. None of them draws the surface's emission
 * colour, which our own program adds over it after the pack ({@code DrawMaterial.lateGlow}). Render thread.
 *
 * <p>Asking starts the build and never waits for it.
 */
public interface GraphSurfacePrograms {

    /**
     * The program to draw the surface with in what the pack is drawing now (the level, the hands, its shadow map), or
     * null: it is still being built, cannot be, is left to our own program (an unlit surface, but for its shadow), or
     * the pack draws nothing with its own programs here.
     */
    @Nullable
    PackSurfaceProgram program(boolean blends);

    /**
     * Whether the surface, blended and asked for now, is drawn later in the frame, once the pack starts on what is
     * see-through ({@code PackTranslucentsEvent}): with {@link #waiting}, never {@link #program}. Not once that program
     * is known to have failed.
     */
    boolean waits();

    /** The program to draw it with then; null while that is still being built. */
    @Nullable
    PackSurfaceProgram waiting();

    /** Starts building what drawing it in the level takes. */
    void prepare(boolean blends);

    /** Done with: its programs are freed once no other graph has the same content. */
    void release();
}
