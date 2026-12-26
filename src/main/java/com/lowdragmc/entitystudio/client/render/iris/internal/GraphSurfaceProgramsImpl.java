package com.lowdragmc.entitystudio.client.render.iris.internal;

import com.lowdragmc.entitystudio.client.render.iris.GraphSurfacePrograms;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledSurface;
import com.lowdragmc.kilagraph.rendertype.iris.PackGlow;
import com.lowdragmc.kilagraph.rendertype.iris.PackProgramKey;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurface;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceKeys;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceKeys.Kind;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceOutput;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceProgram;
import org.jetbrains.annotations.Nullable;

/** {@link GraphSurfacePrograms} over KilaGraph's variants of the pack's programs. */
final class GraphSurfaceProgramsImpl implements GraphSurfacePrograms {

    /** Whether any was made, so KilaGraph's side is known to link with this version of Iris. */
    private static boolean any;

    private final boolean lit;
    private final boolean emits;
    private final PackSurface surface;

    /**
     * The surface with its emission colour in it, for a pack told of the two at once; null with no such colour, or one
     * the pack is not to make a glow of.
     */
    @Nullable
    private final PackSurface glowing;

    /** That colour alone, for a pack told of it over the surface; null as {@link #glowing} is. */
    @Nullable
    private final PackSurface emission;

    GraphSurfaceProgramsImpl(CompiledSurface compiled) {
        this.lit = compiled.settings().isLit();
        this.emits = lit && compiled.emitsColor();
        this.surface = PackSurface.of(compiled);
        boolean glows = emits && !compiled.emissionAsIs();
        this.glowing = glows ? PackSurface.of(compiled, PackSurfaceOutput.SURFACE_AND_EMISSION, false) : null;
        this.emission = glows ? PackSurface.of(compiled, PackSurfaceOutput.EMISSION, false) : null;
        any = true;
    }

    /** Moves each time one of these programs is deleted while Iris keeps its own. */
    static int deletions() {
        return any ? PackSurface.releases() : 0;
    }

    @Override
    @Nullable
    public PackSurfaceProgram program(boolean blends) {
        PackProgramKey key = PackSurfaceKeys.current(kind(blends));
        if (key == null || !lit && !key.isShadow()) {
            return null;
        }
        if (key.isShadow()) {
            return surface.program(key);
        }
        PackGlow glow = glow(key);
        PackSurfaceProgram program = (glow == PackGlow.IN_SURFACE ? glowing : surface).program(key);
        // not before its glow, which would come up a moment after it
        return glow != PackGlow.OVER_SURFACE || emission.program(eyes()) != null ? program : null;
    }

    @Override
    @Nullable
    public PackSurfaceProgram emission(boolean blends) {
        PackProgramKey key = PackSurfaceKeys.current(kind(blends));
        return key != null && !key.isShadow() && glow(key) == PackGlow.OVER_SURFACE ? emission.program(eyes()) : null;
    }

    @Override
    public boolean glowsLate(boolean blends) {
        PackProgramKey key = PackSurfaceKeys.current(kind(blends));
        return emits && key != null && !key.isShadow() && glow(key) == PackGlow.UNTOLD;
    }

    /**
     * How the pack is told of the emission colour of what it draws under {@code key}; untold where there is none, or the
     * graph wants it shown as it is.
     */
    private PackGlow glow(PackProgramKey key) {
        // a pack's water glows by which block it is, not by what the surface says, and over it many a pack's program
        // for glowing eyes shows nothing
        if (emission == null || key == PackProgramKey.WATER_AS_ENTITY) {
            return PackGlow.UNTOLD;
        }
        PackGlow glow = PackSurface.glow();
        boolean failed =
                switch (glow) {
                    case IN_SURFACE -> glowing.failed(key);
                    case OVER_SURFACE -> emission.failed(eyes());
                    case UNTOLD -> false;
                };
        return failed ? PackGlow.UNTOLD : glow;
    }

    /** The program for glowing eyes, the same in every pass but the shadow's. */
    private static PackProgramKey eyes() {
        return PackSurfaceKeys.level(Kind.UNLIT);
    }

    @Override
    public boolean waits() {
        PackProgramKey key = PackSurfaceKeys.waiting(kind(true));
        return key != null && !surface.failed(key);
    }

    @Override
    @Nullable
    public PackSurfaceProgram waiting() {
        PackProgramKey key = PackSurfaceKeys.waiting(kind(true));
        return key == null ? null : surface.program(key);
    }

    @Override
    public void prepare(boolean blends) {
        if (lit) {
            Kind kind = kind(blends);
            PackProgramKey key = PackSurfaceKeys.level(kind);
            PackGlow glow = PackSurfaceKeys.waitsInLevel(kind) ? PackGlow.UNTOLD : glow(key);
            (glow == PackGlow.IN_SURFACE ? glowing : surface).program(key);
            if (glow == PackGlow.OVER_SURFACE) {
                emission.program(eyes());
            }
        }
        if (IrisBridgeImpl.pipelineHasShadowPass()) {
            surface.program(PackSurfaceKeys.shadow());
        }
    }

    private Kind kind(boolean blends) {
        return !lit ? Kind.UNLIT : blends ? Kind.LIT_TRANSLUCENT : Kind.LIT;
    }

    @Override
    public void release() {
        surface.release();
        if (emission != null) {
            glowing.release();
            emission.release();
        }
    }
}
