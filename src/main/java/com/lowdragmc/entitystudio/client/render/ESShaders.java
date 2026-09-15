package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * Registration and availability of the skinning shader (design doc 08 §2.3, §5).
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

    @Nullable
    private static ShaderInstance skinned;
    @Nullable
    private static ShaderInstance instanced;
    @Nullable
    private static ShaderInstance mesh;
    @Nullable
    private static ShaderInstance meshInstanced;
    @Nullable
    private static ShaderInstance deformed;
    @Nullable
    private static ShaderInstance deformedInstanced;
    private static boolean attempted;

    private ESShaders() {
    }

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
        attempted = true;
        // Four programs, two axes: is the geometry deformed as it is drawn, and is this one subject
        // or a crowd. They share one fragment shader, because what differs is entirely a question of
        // where a vertex position comes from.
        register(event, "es_mesh", ESVertexFormats.MESH, shader -> mesh = shader);
        register(event, "es_mesh_instanced", ESVertexFormats.MESH, shader -> meshInstanced = shader);
        register(event, "es_skinned", ESVertexFormats.SKINNED, shader -> skinned = shader);
        register(event, "es_skinned_instanced", ESVertexFormats.SKINNED, shader -> instanced = shader);
        // ⚠️ These two are GLSL 4.30 — they read the deformation pool as a storage buffer — so on a
        // client without compute they simply fail to link and stay null, which is the same answer
        // GlCaps gives and reaches the same fallback.
        if (GlCaps.canDeformOnGpu()) {
            register(event, "es_deformed", ESVertexFormats.DEFORMED, shader -> deformed = shader);
            register(event, "es_deformed_instanced", ESVertexFormats.DEFORMED,
                    shader -> deformedInstanced = shader);
        }
    }

    /**
     * Registers one shader, reporting availability honestly.
     *
     * <p>{@code ShaderInstance} hands back an instance whose program the driver refused to LINK, and
     * every draw with it then fails silently with {@code GL_INVALID_OPERATION}. Asking GL for the
     * link status is what makes the fallback actually trigger.
     */
    private static void register(RegisterShadersEvent event, String name,
                                 com.mojang.blaze3d.vertex.VertexFormat format,
                                 Consumer<ShaderInstance> sink) {
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, name),
                            format),
                    instance -> {
                        int linked = org.lwjgl.opengl.GL20.glGetProgrami(instance.getId(),
                                org.lwjgl.opengl.GL20.GL_LINK_STATUS);
                        if (linked == org.lwjgl.opengl.GL11.GL_TRUE) {
                            sink.accept(instance);
                            EntityStudio.LOGGER.info("[studio] shader '{}' ready", name);
                        } else {
                            EntityStudio.LOGGER.warn("[studio] shader '{}' did not link: {}", name,
                                    org.lwjgl.opengl.GL20.glGetProgramInfoLog(instance.getId()));
                        }
                    });
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("[studio] shader '{}' unavailable", name, e);
        }
    }

    @Nullable
    public static ShaderInstance instanced() {
        return instanced;
    }

    @Nullable
    public static ShaderInstance skinned() {
        return skinned;
    }

    /** Rigid geometry, one subject per draw. */
    @Nullable
    public static ShaderInstance mesh() {
        return mesh;
    }

    /** Rigid geometry, a crowd per draw. */
    @Nullable
    public static ShaderInstance meshInstanced() {
        return meshInstanced;
    }

    /** Already-deformed geometry from the pool, one subject per draw. */
    @Nullable
    public static ShaderInstance deformed() {
        return deformed;
    }

    /** Already-deformed geometry from the pool, a crowd per draw. */
    @Nullable
    public static ShaderInstance deformedInstanced() {
        return deformedInstanced;
    }

    /** Whether a draw can consume the deformation pool at all — both halves, or neither. */
    public static boolean canDrawDeformed() {
        return deformed != null && deformedInstanced != null;
    }

    /**
     * True when the GPU path can be used for this client.
     *
     * <p>Both of the single-subject programs, because both are needed before a mesh is worth
     * uploading: a rig with an unweighted prop submesh takes the rigid path for that one section
     * even though the character around it is skinned, and half a model is worse than a slow one.
     */
    public static boolean isAvailable() {
        return skinned != null && mesh != null;
    }

}
