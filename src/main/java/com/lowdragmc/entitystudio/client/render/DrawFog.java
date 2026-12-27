package com.lowdragmc.entitystudio.client.render;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.Objects;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/**
 * The fog something is drawn through in place of the level's own, which ends at the render distance: what is seen from
 * further ({@code client/far}). By how far away a vertex is, however high.
 *
 * <p>Render thread. Whoever {@link #set sets} one draws all that is queued before it sets another.
 */
public record DrawFog(float start, float end) {

    /** Hides nothing, however far away. */
    static final DrawFog NONE = new DrawFog(Float.MAX_VALUE, Float.MAX_VALUE);

    @Nullable
    private static DrawFog now;

    private static float levelStart;
    private static float levelEnd;
    private static FogShape levelShape = FogShape.SPHERE;

    /** How much it leaves to be seen of what is {@code away} from the eye, as vanilla's shaders reckon it. */
    float leaves(float away) {
        float into = Mth.clamp((away - start) / (end - start), 0f, 1f);
        return 1f - into * into * (3f - 2f * into);
    }

    /** What is being drawn through, or null for the level's own. */
    @Nullable
    public static DrawFog now() {
        return now;
    }

    /** Draws from here on through {@code fog}; null for the level's own again. */
    public static void set(@Nullable DrawFog fog) {
        if (Objects.equals(fog, now)) {
            return;
        }
        if (now == null) {
            levelStart = RenderSystem.getShaderFogStart();
            levelEnd = RenderSystem.getShaderFogEnd();
            levelShape = RenderSystem.getShaderFogShape();
        }
        now = fog;
        RenderSystem.setShaderFogStart(fog == null ? levelStart : fog.start);
        RenderSystem.setShaderFogEnd(fog == null ? levelEnd : fog.end);
        RenderSystem.setShaderFogShape(fog == null ? levelShape : FogShape.SPHERE);
    }
}
