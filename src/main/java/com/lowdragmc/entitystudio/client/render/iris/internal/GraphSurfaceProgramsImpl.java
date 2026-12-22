package com.lowdragmc.entitystudio.client.render.iris.internal;

import com.lowdragmc.entitystudio.client.render.iris.GraphSurfacePrograms;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledSurface;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurface;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceKeys;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceKeys.Kind;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceOutput;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceProgram;
import com.lowdragmc.kilagraph.rendertype.iris.PackVariant;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.irisshaders.iris.shadows.ShadowRenderer;
import org.jetbrains.annotations.Nullable;

/** {@link GraphSurfacePrograms} over KilaGraph's variants of the pack's programs. */
final class GraphSurfaceProgramsImpl implements GraphSurfacePrograms {

    private final boolean lit;
    private final PackSurface surface;

    /** The emission colour, drawn over the surface in the pack's blend for glowing eyes, as vanilla's eyes are. */
    @Nullable
    private final PackSurface emission;

    /**
     * The surface with that colour in it, for a pack where the pass over it would black out what glows faintly, or has
     * no program that works.
     */
    @Nullable
    private final PackSurface glowing;

    /** Whether any was made, so KilaGraph's side is known to link with this version of Iris. */
    private static boolean any;

    GraphSurfaceProgramsImpl(CompiledSurface compiled) {
        this.lit = compiled.settings().isLit();
        // an unlit surface keeps the material's blend, where the pack's program for glowing eyes would add it on
        this.surface = PackSurface.of(compiled, !lit);
        boolean emits = compiled.emitsColor();
        this.emission = emits ? PackSurface.of(compiled, PackSurfaceOutput.EMISSION, false) : null;
        this.glowing = emits ? PackSurface.of(compiled, PackSurfaceOutput.SURFACE_AND_EMISSION, false) : null;
        any = true;
    }

    /** Moves each time one of these programs is deleted while Iris keeps its own. */
    static int deletions() {
        return any ? PackSurface.releases() : 0;
    }

    @Override
    @Nullable
    public PackSurfaceProgram program(boolean blends) {
        ShaderKey key = PackSurfaceKeys.current(kind(blends));
        if (key == null || leftToOurs(blends) && !key.isShadow()) {
            return null;
        }
        if (key.isShadow()) {
            return surface.program(key);
        }
        if (carriesGlow()) {
            return glowing.program(key);
        }
        PackSurfaceProgram program = surface.program(key);
        // not before its glow, which would come up a moment after it
        return emission == null || emission() != null ? program : null;
    }

    /** Whether the surface is drawn with its glow in it: in such a pack, or where the glow has no program of its own. */
    private boolean carriesGlow() {
        if (glowing == null || PackSurface.replacesUnderGlow()) {
            return glowing != null;
        }
        ShaderKey key = PackSurfaceKeys.current(Kind.UNLIT);
        return key != null
                && !key.isShadow()
                && emission.program(key) == null
                && emission.status(key).status() == PackVariant.Status.FAILED;
    }

    @Override
    @Nullable
    public PackSurfaceProgram emission() {
        if (emission == null || ShadowRenderer.ACTIVE || carriesGlow()) {
            return null;
        }
        ShaderKey key = PackSurfaceKeys.current(Kind.UNLIT);
        return key == null ? null : emission.program(key);
    }

    @Override
    public void prepare(boolean blends) {
        boolean carriesGlow = carriesGlow();
        if (!leftToOurs(blends)) {
            (carriesGlow ? glowing : surface).program(PackSurfaceKeys.level(kind(blends)));
        }
        if (IrisBridgeImpl.pipelineHasShadowPass()) {
            surface.program(PackSurfaceKeys.shadow());
        }
        if (emission != null && !carriesGlow) {
            emission.program(PackSurfaceKeys.level(Kind.UNLIT));
        }
    }

    /**
     * An unlit surface that blends: what a pack's program for glowing eyes writes is mostly not a colour yet but what
     * the pack is still to light, and blended there it comes out black or solid.
     */
    private boolean leftToOurs(boolean blends) {
        return !lit && blends;
    }

    private Kind kind(boolean blends) {
        return !lit ? Kind.UNLIT : blends ? Kind.LIT_TRANSLUCENT : Kind.LIT;
    }

    @Override
    public void release() {
        surface.release();
        if (emission != null) {
            emission.release();
        }
        if (glowing != null) {
            glowing.release();
        }
    }
}
