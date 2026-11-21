package com.lowdragmc.entitystudio.client.scene;

import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * A scene's anchor, drawn in the scene's edit level and, with Edit Mode on, in a simulation or a preview of it — and
 * nowhere else (doc 65 §10.20, §10.25): a post, the way it faces, its name. The scene's spawn anchor green, the rest
 * amber.
 */
public final class SceneAnchorRenderer extends EntityRenderer<SceneAnchor> {

    private static final float POST = 1.0f;
    private static final float POINTER = 0.75f;

    public SceneAnchorRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    /** Whether anchors are drawn at all. */
    static boolean shown() {
        // the scene's edit session lasts through a simulation of it, which is no edit level
        boolean inEditLevel = ClientSceneEditing.editing() != null && !SimulationState.active();
        return inEditLevel || FreeCamera.active() && ClientSimulation.inSandbox();
    }

    @Override
    public boolean shouldRender(SceneAnchor anchor, Frustum frustum, double x, double y, double z) {
        return shown() && super.shouldRender(anchor, frustum, x, y, z);
    }

    @Override
    protected boolean shouldShowName(SceneAnchor anchor) {
        return anchor.hasCustomName();
    }

    @Override
    public void render(
            SceneAnchor anchor, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        SceneSession session = ClientSceneEditing.editing();
        boolean spawn = session != null
                && session.spawn().filter(anchor.getUUID()::equals).isPresent();
        float red = spawn ? 0.3f : 1.0f;
        float green = spawn ? 1.0f : 0.7f;
        float blue = spawn ? 0.3f : 0.1f;
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        PoseStack.Pose at = pose.last();
        line(lines, at, 0, 0, 0, 0, POST, 0, red, green, blue);
        // the way it faces, as an entity's yaw has it: 0 is south, +z
        float turn = Mth.lerp(partialTick, anchor.yRotO, anchor.getYRot()) * Mth.DEG_TO_RAD;
        float dx = -Mth.sin(turn) * POINTER;
        float dz = Mth.cos(turn) * POINTER;
        line(lines, at, 0, 0.05f, 0, dx, 0.05f, dz, red, green, blue);
        LevelRenderer.renderLineBox(pose, lines, -0.15, 0, -0.15, 0.15, 0.3, 0.15, red, green, blue, 1f);
        super.render(anchor, yaw, partialTick, pose, buffers, light);
    }

    private static void line(
            VertexConsumer lines,
            PoseStack.Pose at,
            float x0,
            float y0,
            float z0,
            float x1,
            float y1,
            float z1,
            float red,
            float green,
            float blue) {
        float nx = x1 - x0;
        float ny = y1 - y0;
        float nz = z1 - z0;
        float length = Mth.sqrt(nx * nx + ny * ny + nz * nz);
        if (length > 0) {
            nx /= length;
            ny /= length;
            nz /= length;
        }
        lines.addVertex(at, x0, y0, z0).setColor(red, green, blue, 1f).setNormal(at, nx, ny, nz);
        lines.addVertex(at, x1, y1, z1).setColor(red, green, blue, 1f).setNormal(at, nx, ny, nz);
    }

    @Override
    public ResourceLocation getTextureLocation(SceneAnchor anchor) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
