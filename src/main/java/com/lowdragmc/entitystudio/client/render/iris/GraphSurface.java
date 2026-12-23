package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledSurface;
import com.lowdragmc.kilagraph.rendertype.compiler.MaterialUniformLayout;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceProgram;
import com.lowdragmc.kilagraph.rendertype.runtime.KGMaterialValues;
import com.lowdragmc.kilagraph.rendertype.runtime.SurfaceValues;
import com.mojang.blaze3d.systems.RenderSystem;
import org.jetbrains.annotations.Nullable;

/**
 * A shader graph drawn by a shader pack's own programs (design doc 85): a lit one's code goes into the pack's entity
 * program, which lights what the graph says the surface is, shadows it and fogs it as it does everything else, or for
 * one that blends into its water program, where the pack draws its entities solid whatever their alpha. Its emission
 * colour goes in with it, or into the pack's program for glowing eyes over it, so that it glows as the pack's own lamps
 * do; our own program adds it after the pack has lit the frame where the pack can be told of it neither way. That draws
 * an unlit graph whole: what is there to be seen as it is needs nothing of the pack, and few packs have a program that
 * would show it so. Either's code goes into the pack's shadow program.
 *
 * <p>One per compiled graph, whatever materials are on it: their values are uniforms ({@code DrawMaterial.packValues}).
 * A program takes a moment to build and is null until then; a pass is drawn by our own program meanwhile, after the pack
 * has lit the frame, as one the pack cannot take is for good. Render thread.
 */
public final class GraphSurface {

    /** Set once KilaGraph's side did not link with the Iris installed: none is asked for again. */
    private static boolean unavailable;

    private final CompiledSurface surface;

    /** What the graph gives everything a material does not set. */
    private final KGMaterialValues defaults;

    @Nullable
    private GraphSurfacePrograms programs;

    private boolean released;

    public GraphSurface(CompiledSurface surface) {
        this.surface = surface;
        this.defaults = new KGMaterialValues(surface);
    }

    /** Whether the pack lights it, rather than leaving it to our own program. */
    public boolean lit() {
        return surface.settings().isLit();
    }

    /** Whether it has an emission colour of its own. */
    public boolean emits() {
        return surface.emitsColor();
    }

    /** Whether it moves its vertices, and so does not lie where the mesh does. */
    public boolean displaces() {
        return surface.displacesPosition();
    }

    public SurfaceValues defaults() {
        return defaults;
    }

    /** The uniform the surface reads a material's parameter through, or null when it does not read it. */
    @Nullable
    public String uniformOf(String parameter) {
        MaterialUniformLayout.Field field = surface.uniformFields().get(parameter);
        return field == null ? null : field.name();
    }

    /** The sampler the surface reads a material's texture parameter through, or null when it does not read it. */
    @Nullable
    public String samplerOf(String parameter) {
        return surface.variableSamplers().get(parameter);
    }

    /** See {@link GraphSurfacePrograms#program}. Null once released. */
    @Nullable
    public PackSurfaceProgram program(boolean blends) {
        if (!attached()) {
            return null;
        }
        try {
            return programs.program(blends);
        } catch (LinkageError e) {
            return unavailable(e);
        }
    }

    /** See {@link GraphSurfacePrograms#emission}. Null once released. */
    @Nullable
    public PackSurfaceProgram emission(boolean blends) {
        if (!attached()) {
            return null;
        }
        try {
            return programs.emission(blends);
        } catch (LinkageError e) {
            return unavailable(e);
        }
    }

    /** See {@link GraphSurfacePrograms#glowsLate}. False once released. */
    public boolean glowsLate(boolean blends) {
        if (!attached()) {
            return false;
        }
        try {
            return programs.glowsLate(blends);
        } catch (LinkageError e) {
            unavailable(e);
            return false;
        }
    }

    /** See {@link GraphSurfacePrograms#waits}. False once released. */
    public boolean waits() {
        if (!attached()) {
            return false;
        }
        try {
            return programs.waits();
        } catch (LinkageError e) {
            unavailable(e);
            return false;
        }
    }

    /** See {@link GraphSurfacePrograms#waiting}. Null once released. */
    @Nullable
    public PackSurfaceProgram waiting() {
        if (!attached()) {
            return null;
        }
        try {
            return programs.waiting();
        } catch (LinkageError e) {
            return unavailable(e);
        }
    }

    /** Starts building the programs drawing it in the level takes, ahead of the first draw. */
    public void prepare(boolean blends) {
        if (!attached()) {
            return;
        }
        try {
            programs.prepare(blends);
        } catch (LinkageError e) {
            unavailable(e);
        }
    }

    private boolean attached() {
        RenderSystem.assertOnRenderThread();
        if (released || unavailable) {
            return false;
        }
        if (programs == null) {
            try {
                programs = IrisCompat.surfacePrograms(surface);
            } catch (LinkageError e) {
                unavailable(e);
            }
        }
        return programs != null;
    }

    @Nullable
    private static PackSurfaceProgram unavailable(LinkageError e) {
        unavailable = true;
        EntityStudio.LOGGER.warn(
                "[Iris compat] this version of Iris does not take shader graphs into a pack's programs; they are drawn "
                        + "by ours, after the pack",
                e);
        return null;
    }

    /** The resources were read again, and the GLSL the graph's code brings with it may have changed: builds anew. */
    public void reload() {
        RenderSystem.assertOnRenderThread();
        if (programs != null) {
            programs.release();
            programs = null;
        }
    }

    /** The graph was saved again or is gone: its programs are freed. Not between a draw's start and its end. */
    public void release() {
        reload();
        released = true;
    }
}
