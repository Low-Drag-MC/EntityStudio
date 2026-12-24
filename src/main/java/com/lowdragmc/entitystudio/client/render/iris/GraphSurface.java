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
 * program, or its water program for one that blends, where the pack draws its entities solid whatever their alpha; an
 * unlit one is our own program's to draw and only its shadow is the pack's. {@link GraphSurfacePrograms} says which
 * program draws what; here is what holds with no program built yet, once freed, and with an Iris that lacks what
 * KilaGraph needs, so that callers ask without knowing of any of it: the answer is null or false, and our own program
 * draws the pass once the pack has lit the frame.
 *
 * <p>One per compiled graph, whatever materials are on it: their values are uniforms ({@code DrawMaterial.packValues}).
 * Render thread.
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

    public boolean lit() {
        return surface.settings().isLit();
    }

    public boolean emits() {
        return surface.emitsColor();
    }

    public boolean displaces() {
        return surface.displacesPosition();
    }

    public SurfaceValues defaults() {
        return defaults;
    }

    /** The uniform a material's parameter is read through, or null when it is not read. */
    @Nullable
    public String uniformOf(String parameter) {
        MaterialUniformLayout.Field field = surface.uniformFields().get(parameter);
        return field == null ? null : field.name();
    }

    @Nullable
    public String samplerOf(String parameter) {
        return surface.variableSamplers().get(parameter);
    }

    @Nullable
    public PackSurfaceProgram program(boolean blends) {
        return ask(GraphSurfacePrograms::program, blends, null);
    }

    @Nullable
    public PackSurfaceProgram emission(boolean blends) {
        return ask(GraphSurfacePrograms::emission, blends, null);
    }

    public boolean glowsLate(boolean blends) {
        return ask(GraphSurfacePrograms::glowsLate, blends, false);
    }

    public boolean waits() {
        return ask((programs, any) -> programs.waits(), true, false);
    }

    @Nullable
    public PackSurfaceProgram waiting() {
        return ask((programs, any) -> programs.waiting(), true, null);
    }

    public void prepare(boolean blends) {
        ask(
                (programs, blended) -> {
                    programs.prepare(blended);
                    return null;
                },
                blends,
                null);
    }

    /** Not a {@code Function}: one would capture {@code blends}, and these are asked for every pass drawn. */
    private interface Question<T> {
        T of(GraphSurfacePrograms programs, boolean blends);
    }

    private <T> T ask(Question<T> question, boolean blends, T otherwise) {
        RenderSystem.assertOnRenderThread();
        if (released || unavailable) {
            return otherwise;
        }
        try {
            if (programs == null) {
                programs = IrisCompat.surfacePrograms(surface);
            }
            return programs == null ? otherwise : question.of(programs, blends);
        } catch (LinkageError e) {
            unavailable = true;
            EntityStudio.LOGGER.warn(
                    "[Iris compat] this version of Iris does not take shader graphs into a pack's programs; they are "
                            + "drawn by ours, after the pack",
                    e);
            return otherwise;
        }
    }

    /** The resources were read again, and the GLSL the graph's code brings with it may have changed: builds anew. */
    public void reload() {
        RenderSystem.assertOnRenderThread();
        if (programs == null) {
            return;
        }
        GraphSurfacePrograms old = programs;
        programs = null;
        try {
            old.release();
        } catch (LinkageError e) {
            // what did not link built nothing to free
            unavailable = true;
        }
    }

    /** The graph was saved again or is gone: its programs are freed. Not between a draw's start and its end. */
    public void release() {
        reload();
        released = true;
    }
}
