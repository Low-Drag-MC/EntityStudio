package com.lowdragmc.entitystudio.client.render.iris.internal;

import com.lowdragmc.entitystudio.client.render.iris.GraphSurfacePrograms;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledSurface;
import com.lowdragmc.kilagraph.rendertype.iris.PackProgramKey;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurface;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceKeys;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceKeys.Kind;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceProgram;
import org.jetbrains.annotations.Nullable;

/** {@link GraphSurfacePrograms} over KilaGraph's variants of the pack's programs. */
final class GraphSurfaceProgramsImpl implements GraphSurfacePrograms {

    /** Whether any was made, so KilaGraph's side is known to link with this version of Iris. */
    private static boolean any;

    private final boolean lit;
    private final PackSurface surface;

    GraphSurfaceProgramsImpl(CompiledSurface compiled) {
        this.lit = compiled.settings().isLit();
        this.surface = PackSurface.of(compiled);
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
        return key == null || !lit && !key.isShadow() ? null : surface.program(key);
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
            surface.program(PackSurfaceKeys.level(kind(blends)));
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
    }
}
