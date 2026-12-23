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
     * null: it is still being built, cannot be, is left to our own program (an unlit surface, but for its shadow), or
     * the pack draws nothing with its own programs here. With its emission colour in it where the pack can be told of
     * the two at once.
     */
    @Nullable
    PackSurfaceProgram program(boolean blends);

    /**
     * The program to draw a lit surface's emission colour with over it, in a pack told of that colour so; null as above,
     * in every other pack, and in the shadow map.
     */
    @Nullable
    PackSurfaceProgram emission(boolean blends);

    /**
     * Whether what {@link #program} draws now leaves out the surface's emission colour, for our own program to add after
     * the pack ({@code DrawMaterial.lateGlow}): in a pack that cannot be told of it, which would light it as it lights
     * the rest.
     */
    boolean glowsLate(boolean blends);

    /**
     * Whether the surface, blended and asked for now, is drawn later in the frame, once the pack starts on what is
     * see-through ({@code PackTranslucentsEvent}): with {@link #waiting}, never {@link #program}. Not once that program
     * is known to have failed.
     */
    boolean waits();

    /**
     * The program to draw it with then; null while that is still being built. Without its emission colour, which our own
     * program adds.
     */
    @Nullable
    PackSurfaceProgram waiting();

    /** Starts building what drawing it in the level takes. */
    void prepare(boolean blends);

    /** Done with: its programs are freed once no other graph has the same content. */
    void release();
}
