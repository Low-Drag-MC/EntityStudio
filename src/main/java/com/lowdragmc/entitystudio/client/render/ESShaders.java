package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * Availability of the GPU drawing path (design doc 08 §2.3, §5): whether the built-in lit shader's programs exist on
 * this client, for each way a vertex reaches the screen. The programs themselves, this one's and every other
 * registered shader's, are {@link ShaderPrograms}' (doc 48 §5.3).
 *
 * <p>A client running Iris or a shader pack replaces the core shaders wholesale, and Sodium can take over parts of
 * entity rendering; either way our program may never load or may be quietly displaced. The CPU path is kept working
 * so that case degrades to "slower" rather than "invisible character".
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class ESShaders {

    private ESShaders() {}

    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) {
        ESVertexFormats.init();
        // Ask, and so log, what this context can do: the first point on the render thread where the
        // answer is knowable and about to matter. Which tier a client lands in is otherwise
        // invisible: every tier draws the same picture.
        GlCaps.description();
        // every shader's programs are thrown away (the GLSL may have changed), and the lit ones are
        // built again now, with this reload's resources, so a broken GPU path is reported at load
        ShaderPrograms.rebuild(event.getResourceProvider());
        ShaderGraphs.reload();
        LatePass.reloadShaders();
        physicsBody = null;
        try {
            ShaderInstance body = new ShaderInstance(
                    event.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "es_physics_body"),
                    DefaultVertexFormat.POSITION_COLOR_NORMAL);
            if (GL20.glGetProgrami(body.getId(), GL20.GL_LINK_STATUS) != GL11.GL_TRUE
                    || body.getUniform("BodyMat") == null
                    || body.getUniform("NormalMat") == null
                    || body.getUniform("BodyColor") == null) {
                EntityStudio.LOGGER.warn(
                        "[studio] the physics editor's body shader did not link: {}",
                        GL20.glGetProgramInfoLog(body.getId()));
                body.close();
            } else {
                event.registerShader(body, shader -> physicsBody = shader);
            }
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("[studio] the physics editor's body shader is unavailable", e);
        }
        selectionOutline = null;
        try {
            ShaderInstance outline = new ShaderInstance(
                    event.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "es_selection_outline"),
                    DefaultVertexFormat.POSITION);
            if (GL20.glGetProgrami(outline.getId(), GL20.GL_LINK_STATUS) != GL11.GL_TRUE) {
                EntityStudio.LOGGER.warn(
                        "[studio] the editor's selection outline did not link: {}",
                        GL20.glGetProgramInfoLog(outline.getId()));
                outline.close();
            } else {
                event.registerShader(outline, shader -> selectionOutline = shader);
            }
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("[studio] the editor's selection outline is unavailable", e);
        }
    }

    @Nullable
    private static ShaderInstance selectionOutline;

    /** The outline an editor's viewport draws round what is selected; null where it did not load, and none is drawn. */
    @Nullable
    public static ShaderInstance selectionOutline() {
        return selectionOutline;
    }

    @Nullable
    private static ShaderInstance physicsBody;

    /**
     * The physics asset editor's bodies, a mesh kept on the GPU per shape; null where it did not load, and the bodies
     * are then drawn on the CPU.
     */
    @Nullable
    public static ShaderInstance physicsBody() {
        return physicsBody;
    }

    @Nullable
    private static ShaderInstance lit(ShaderPrograms.Variant variant) {
        return ShaderPrograms.get(BuiltinShaders.LIT, variant);
    }

    @Nullable
    public static ShaderInstance instanced() {
        return lit(ShaderPrograms.Variant.SKINNED_INSTANCED);
    }

    @Nullable
    public static ShaderInstance skinned() {
        return lit(ShaderPrograms.Variant.SKINNED);
    }

    /** Rigid geometry, one subject per draw. */
    @Nullable
    public static ShaderInstance mesh() {
        return lit(ShaderPrograms.Variant.RIGID);
    }

    /** Rigid geometry, a crowd per draw. */
    @Nullable
    public static ShaderInstance meshInstanced() {
        return lit(ShaderPrograms.Variant.RIGID_INSTANCED);
    }

    /** Already-deformed geometry from the pool, one subject per draw. */
    @Nullable
    public static ShaderInstance deformed() {
        return lit(ShaderPrograms.Variant.DEFORMED);
    }

    /** Already-deformed geometry from the pool, a crowd per draw. */
    @Nullable
    public static ShaderInstance deformedInstanced() {
        return lit(ShaderPrograms.Variant.DEFORMED_INSTANCED);
    }

    /** Whether a draw can consume the deformation pool at all — both halves, or neither. */
    public static boolean canDrawDeformed() {
        return deformed() != null && deformedInstanced() != null;
    }

    /**
     * True when the GPU path can be used for this client.
     *
     * <p>Both single-subject programs are needed before a mesh is worth uploading: a rig with an unweighted prop
     * submesh takes the rigid path for that section even though the character around it is skinned, and half a model
     * is worse than a slow one.
     */
    public static boolean isAvailable() {
        return skinned() != null && mesh() != null;
    }
}
