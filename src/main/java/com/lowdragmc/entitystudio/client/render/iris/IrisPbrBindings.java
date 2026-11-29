package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.texture.TextureManager;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * Feeds explicit LabPBR {@code normals} ({@code _n}) and {@code specular} ({@code _s}) maps to a shader pack's entity
 * program without touching Iris internals or mixins (design doc 74).
 *
 * <p>Iris normally looks up PBR maps by {@code Sampler0}'s texture id through {@code PBRTextureManager}, which only
 * knows resource-pack textures named with {@code _n} / {@code _s} suffixes. Materials in EntityStudio can point at
 * arbitrary imported textures or texture sources, and two materials sharing an albedo texture can carry different PBR
 * maps. Instead of hooking {@code PBRTextureManager}, this queries the linked pack program once for the texture units
 * Iris assigned to {@code normals} and {@code specular}, binds our textures onto those units right after
 * {@code shader.apply()}, and restores the previous bindings before {@code shader.clear()}.
 *
 * <p>When a material leaves {@code Normal} or {@code Specular} unbound, the corresponding unit is untouched — so
 * vanilla / resource-pack textures (such as equipped armor) keep Iris's own automatic {@code _n}/{@code _s} lookup.
 */
public final class IrisPbrBindings {

    private record Units(int normal, int specular) {}

    private static final Map<Integer, Units> UNITS = new HashMap<>();
    private static int pipelineGeneration = -1;

    // saved state for the active draw (render thread only, never nested)
    private static int savedNormalUnit = -1;
    private static int savedNormalTex;
    private static int savedSpecularUnit = -1;
    private static int savedSpecularTex;

    // per-frame counters rolled by IrisDrawCall.endFrame()
    private static int normalBinds;
    private static int normalBindsLastFrame;
    private static int specularBinds;
    private static int specularBindsLastFrame;

    private IrisPbrBindings() {}

    /**
     * Resolves a PBR texture to its GL texture id ahead of {@code RenderSystem.setShaderTexture(0, ...)} and
     * {@code shader.apply()}. Preparing here avoids any side effects of texture upload or {@code setFilter} on unit 0
     * or the pack's sampler units.
     *
     * @return GL texture id, or 0 when {@code texture} is null
     */
    public static int prepare(@Nullable ResolvedTexture texture, TextureManager textures) {
        return texture == null ? 0 : texture.prepare(textures).getId();
    }

    /**
     * Overrides the pack program's {@code normals} and/or {@code specular} texture units for one draw. Must be paired
     * with {@link #restore()} before {@code shader.clear()}.
     */
    public static void apply(int program, int normalTexId, int specularTexId) {
        savedNormalUnit = -1;
        savedSpecularUnit = -1;
        if (normalTexId == 0 && specularTexId == 0) {
            return;
        }
        Units units = unitsFor(program);
        boolean bindNormal = normalTexId != 0 && units.normal() >= 0;
        boolean bindSpecular = specularTexId != 0 && units.specular() >= 0;
        if (!bindNormal && !bindSpecular) {
            return;
        }
        int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        if (bindNormal) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + units.normal());
            savedNormalTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            savedNormalUnit = units.normal();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, normalTexId);
            normalBinds++;
        }
        if (bindSpecular) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + units.specular());
            savedSpecularTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            savedSpecularUnit = units.specular();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, specularTexId);
            specularBinds++;
        }
        GL13.glActiveTexture(prevActive);
    }

    /** Restores whatever textures were bound on the pack's PBR sampler units before {@link #apply}. */
    public static void restore() {
        if (savedNormalUnit < 0 && savedSpecularUnit < 0) {
            return;
        }
        int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        if (savedSpecularUnit >= 0) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + savedSpecularUnit);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, savedSpecularTex);
            savedSpecularUnit = -1;
        }
        if (savedNormalUnit >= 0) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + savedNormalUnit);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, savedNormalTex);
            savedNormalUnit = -1;
        }
        GL13.glActiveTexture(prevActive);
    }

    private static Units unitsFor(int program) {
        int generation = IrisCompat.pipelineGeneration();
        if (generation != pipelineGeneration) {
            pipelineGeneration = generation;
            UNITS.clear();
        }
        return UNITS.computeIfAbsent(program, IrisPbrBindings::queryUnits);
    }

    private static Units queryUnits(int program) {
        int normalLoc = GL20.glGetUniformLocation(program, "normals");
        int normalUnit = normalLoc >= 0 ? GL20.glGetUniformi(program, normalLoc) : -1;
        int specularLoc = GL20.glGetUniformLocation(program, "specular");
        int specularUnit = specularLoc >= 0 ? GL20.glGetUniformi(program, specularLoc) : -1;
        return new Units(normalUnit, specularUnit);
    }

    /** How many draws bound an explicit LabPBR normal map to a pack's {@code normals} unit last frame. */
    public static int normalBindsLastFrame() {
        return normalBindsLastFrame;
    }

    /** How many draws bound an explicit LabPBR specular map to a pack's {@code specular} unit last frame. */
    public static int specularBindsLastFrame() {
        return specularBindsLastFrame;
    }

    /** Rolls the counters, called from {@link IrisDrawCall#endFrame()}. */
    static void endFrame() {
        normalBindsLastFrame = normalBinds;
        specularBindsLastFrame = specularBinds;
        normalBinds = 0;
        specularBinds = 0;
    }

    /** Forgets cached program sampler units (GL recycles program ids). */
    static void reset() {
        UNITS.clear();
        pipelineGeneration = -1;
    }
}
