package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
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
 * Availability of the GPU drawing path (design doc 08 §2.3, §5): whether the built-in lit shader's
 * programs exist on this client, for each way a vertex reaches the screen. The programs themselves —
 * this one and every other registered shader's — are {@link ShaderPrograms}' (doc 48 §5.3).
 *
 * <p>Availability is a first-class question here, not an afterthought. A client running Iris or a
 * shader pack replaces the core shaders wholesale, and Sodium can take over parts of entity
 * rendering; in either case our program may never load or may be quietly displaced. The design
 * commits to keeping the CPU path working precisely so that case degrades to "slower" rather than
 * "invisible character", which in the Minecraft ecosystem is the difference between a mod that
 * works and one that does not.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class ESShaders {

    private ESShaders() {}

    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) {
        ESVertexFormats.init();
        // ⚠️ GL recycles program names, so a new program can be handed an old one's id and a uniform
        // location cached against it would answer for the wrong program. This is the only moment
        // that can happen, so it is the only place that has to invalidate.
        InstanceBatcher.invalidateProgramCache();
        MeshDrawCall.invalidateProgramCache();
        // Ask — and so log — what this context can do, here because this is the first point on the
        // render thread at which the answer is both knowable and about to matter. Which tier a
        // client lands in is otherwise invisible: every one of them draws the same picture, and the
        // only symptom of landing a tier low is a frame time nobody compares against anything.
        GlCaps.description();
        // every shader's programs are thrown away (the GLSL may have changed), and the lit ones are
        // built again now, with this reload's resources, so a broken GPU path is reported at load
        ShaderPrograms.rebuild(event.getResourceProvider());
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
    }

    @Nullable
    private static ShaderInstance physicsBody;

    /** The physics asset editor's bodies, a mesh kept on the GPU a shape; null where it did not load — then drawn on the CPU. */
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
     * <p>Both of the single-subject programs, because both are needed before a mesh is worth
     * uploading: a rig with an unweighted prop submesh takes the rigid path for that one section
     * even though the character around it is skinned, and half a model is worse than a slow one.
     */
    public static boolean isAvailable() {
        return skinned() != null && mesh() != null;
    }
}
