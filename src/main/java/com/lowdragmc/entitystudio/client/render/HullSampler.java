package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.render.mesh.HullGroups;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL31;

/** Where a program that pushes its vertices out as a hull ({@code es_hull.glsl}) reads its mesh's {@link HullGroups}. */
public final class HullSampler {

    /** Past the twelve a program of ours binds its samplers to, before the level light's 13 and 14. */
    private static final int UNIT = 12;

    private static final int UNKNOWN = -2;
    private static final Int2IntOpenHashMap LOCATIONS = new Int2IntOpenHashMap();

    static {
        LOCATIONS.defaultReturnValue(UNKNOWN);
    }

    private HullSampler() {}

    /**
     * Points a newly linked program's sampler at its unit, once for its life: left unset it reads unit 0, where a 2D
     * sampler is, and two sampler types on one unit make GL refuse every draw with the program.
     */
    public static void pointSampler(int program) {
        int location = GL20.glGetUniformLocation(program, "HullGroups");
        LOCATIONS.put(program, location);
        if (location >= 0) {
            int current = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            GL20.glUseProgram(program);
            GL20.glUniform1i(location, UNIT);
            GL20.glUseProgram(current);
        }
    }

    static boolean reads(int program) {
        int location = LOCATIONS.get(program);
        if (location == UNKNOWN) {
            location = GL20.glGetUniformLocation(program, "HullGroups");
            LOCATIONS.put(program, location);
        }
        return location >= 0;
    }

    static void bind(MeshRenderData mesh) {
        int texture = mesh.hullTexture();
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + UNIT);
        GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, texture);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
    }

    /** Programs were deleted, and GL hands their names to the next ones. */
    public static void invalidateProgramCache() {
        LOCATIONS.clear();
    }
}
