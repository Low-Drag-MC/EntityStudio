package com.lowdragmc.entitystudio.client.render.iris.internal;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.kilagraph.rendertype.iris.PackGlow;
import com.lowdragmc.kilagraph.rendertype.iris.PackProgramKey;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurface;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceKeys;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceKeys.Kind;
import com.lowdragmc.kilagraph.rendertype.iris.PackVariant;
import com.lowdragmc.kilagraph.rendertype.iris.PackVariantSpec;
import com.lowdragmc.kilagraph.rendertype.iris.PackVariants;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.pipeline.ShaderRenderingPipeline;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;

/**
 * Which of the pack's programs draws a textured surface that blends, and when, as {@link GraphSurfaceProgramsImpl} asks
 * it for a graph's ({@link PackSurfaceKeys}): the pack's own for entities, or the one for its water. Render thread.
 */
final class BlendedEntityPrograms {

    /** Set once KilaGraph's side did not link with the Iris installed: the pack's entity program draws them all. */
    private static boolean unavailable;

    private BlendedEntityPrograms() {}

    /** See {@code IrisBridge.blendedEntitiesWait}. */
    static boolean waits() {
        PackProgramKey key = waitingKey();
        if (key != PackProgramKey.WATER_AS_ENTITY) {
            return key != null;
        }
        PackVariant.Status status = water().status();
        return status == PackVariant.Status.READY || status == PackVariant.Status.PENDING;
    }

    /** The program for one that {@link #waits}; null while it is being built. */
    @Nullable
    static ShaderInstance waiting() {
        PackProgramKey key = waitingKey();
        return key == null ? null : shader(key);
    }

    /** The program for one drawn now in the level, or null where the pack's entity program is it. */
    @Nullable
    static ShaderInstance now() {
        if (unavailable) {
            return null;
        }
        try {
            return PackSurfaceKeys.current(Kind.LIT_TRANSLUCENT) == PackProgramKey.WATER_AS_ENTITY
                    ? water().shader()
                    : null;
        } catch (LinkageError e) {
            unavailable(e);
            return null;
        }
    }

    /**
     * Whether the pack's program for glowing eyes, over a surface that {@code blends} or not, shows no glow on it: it is
     * drawn in the place of what blends, or only gives the surface another colour, for the pack to light with the rest.
     */
    static boolean unlitShowsNoGlow(boolean blends) {
        if (unavailable) {
            return false;
        }
        try {
            return PackSurface.replacesUnderGlow() ? blends : PackSurface.glow() == PackGlow.UNTOLD;
        } catch (LinkageError e) {
            unavailable(e);
            return false;
        }
    }

    @Nullable
    private static PackProgramKey waitingKey() {
        if (unavailable) {
            return null;
        }
        try {
            return PackSurfaceKeys.waiting(Kind.LIT_TRANSLUCENT);
        } catch (LinkageError e) {
            unavailable(e);
            return null;
        }
    }

    @Nullable
    private static ShaderInstance shader(PackProgramKey key) {
        if (key == PackProgramKey.WATER_AS_ENTITY) {
            return water().shader();
        }
        return Iris.getPipelineManager().getPipelineNullable() instanceof ShaderRenderingPipeline pipeline
                ? pipeline.getShaderMap().getShader(key.setup())
                : null;
    }

    private static PackVariant water() {
        return PackVariants.request(PackProgramKey.WATER_AS_ENTITY, PackVariantSpec.TEXTURED_ENTITY);
    }

    private static void unavailable(LinkageError e) {
        unavailable = true;
        EntityStudio.LOGGER.warn(
                "[Iris compat] this version of Iris does not say how a pack blends its entities; what blends is drawn "
                        + "with its entity program",
                e);
    }
}
