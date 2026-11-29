package com.lowdragmc.entitystudio.client.material;

import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;

/**
 * Custom shader program hook carried by a {@link MaterialPass} (design doc 75).
 *
 * <p>Used by {@code es:shader_graph} (KilaGraph Shader Graph materials) and available to future custom-GLSL material
 * kinds. Supplies its own compiled {@link ShaderInstance} per vertex {@link ShaderPrograms.Variant}, uploads its own
 * uniforms/samplers, and declares its own depth-test, depth-write and shadow-casting rules. Under Iris shader packs,
 * passes with a {@code CustomShader} are routed through Track B ({@code IrisCustomPass}) so their GLSL actually runs.
 */
public interface CustomShader {

    /** Compiled program for the given vertex variant, or null if compilation failed (falls back to {@code es:lit}). */
    @Nullable
    ShaderInstance shader(ShaderPrograms.Variant variant);

    /** Uploads all material uniforms, samplers, and engine-driven scene textures to {@code shader}. */
    void upload(ShaderInstance shader);

    /** Depth comparison function for this material. */
    ShaderDescription.DepthTest depthTest();

    /** Whether this material writes depth (in vanilla and into the Iris pack's live depth buffer under Track B). */
    boolean depthWrite();

    /** Whether this material casts shadows into an Iris shader pack's shadow pass. */
    boolean castsShadow();
}
