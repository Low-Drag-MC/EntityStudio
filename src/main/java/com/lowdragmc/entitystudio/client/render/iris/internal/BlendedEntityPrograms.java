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
import java.util.function.Supplier;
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
        return ask(
                () -> {
                    PackProgramKey key = PackSurfaceKeys.waiting(Kind.LIT_TRANSLUCENT);
                    if (key != PackProgramKey.WATER_AS_ENTITY) {
                        return key != null;
                    }
                    PackVariant.Status status = water().status();
                    return status == PackVariant.Status.READY || status == PackVariant.Status.PENDING;
                },
                false);
    }

    /** The program for one that {@link #waits}; null while it is being built. */
    @Nullable
    static ShaderInstance waiting() {
        return ask(
                () -> {
                    PackProgramKey key = PackSurfaceKeys.waiting(Kind.LIT_TRANSLUCENT);
                    if (key == PackProgramKey.WATER_AS_ENTITY) {
                        return water().shader();
                    }
                    return key != null
                                    && Iris.getPipelineManager().getPipelineNullable()
                                            instanceof ShaderRenderingPipeline pipeline
                            ? pipeline.getShaderMap().getShader(key.setup())
                            : null;
                },
                null);
    }

    /** The program for one drawn now in the level, or null where the pack's entity program is it. */
    @Nullable
    static ShaderInstance now() {
        return ask(
                () -> PackSurfaceKeys.current(Kind.LIT_TRANSLUCENT) == PackProgramKey.WATER_AS_ENTITY
                        ? water().shader()
                        : null,
                null);
    }

    /**
     * Whether the pack's program for glowing eyes, over a surface that {@code blends} or not, shows no glow on it: it is
     * drawn in the place of what blends, or only gives the surface another colour, for the pack to light with the rest.
     */
    static boolean unlitShowsNoGlow(boolean blends) {
        return ask(() -> PackSurface.replacesUnderGlow() ? blends : PackSurface.glow() == PackGlow.UNTOLD, false);
    }

    private static PackVariant water() {
        return PackVariants.request(PackProgramKey.WATER_AS_ENTITY, PackVariantSpec.TEXTURED_ENTITY);
    }

    /** @param question a lambda, not a method reference: that would link outside the guard */
    private static <T> T ask(Supplier<T> question, T otherwise) {
        if (unavailable) {
            return otherwise;
        }
        try {
            return question.get();
        } catch (LinkageError e) {
            unavailable = true;
            EntityStudio.LOGGER.warn(
                    "[Iris compat] this version of Iris does not say how a pack blends its entities; what blends is "
                            + "drawn with its entity program",
                    e);
            return otherwise;
        }
    }
}
