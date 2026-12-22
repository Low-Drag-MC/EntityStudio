package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.Winding;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LightTexture;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Draws one section of one subject with the shader pack's own programs. The pack's, not the material's: a pack takes
 * over every program it draws with, vanilla's included, so our shader only declares which of the pack's it means and
 * which of its textures and colours that one gets (doc 48 §5.3); a shader graph's surface goes into it instead (doc 85).
 *
 * <p>Our meshes go into the pack's gbuffer pass as ordinary scene geometry, so they land in every render target the
 * pack writes (albedo, normals, the material mask) and are lit by its deferred stage. The rejected alternative,
 * drawing our own program into a framebuffer whose other attachments the pack expects it to fill, leaves those
 * attachments undefined for exactly the pixels a character covers.
 *
 * <p>A subject at a time, for what {@link IrisBatch} cannot take.
 */
public final class IrisDrawCall {

    private static final Matrix4f MODEL_VIEW = new Matrix4f();
    private static final Matrix4f PLACED = new Matrix4f();

    /**
     * Draws that went out while Iris was building the shadow map, this frame and last.
     *
     * <p>Counted rather than inferred: inferring it from "Iris fires no event in the shadow pass" gave a wrong answer
     * (doc 37 §2.3.1). Pixels cannot settle it either: a shadow lands on ground the subject may also cover, in a
     * colour the pack chooses.
     */
    private static int shadowDraws;

    private static int shadowDrawsLastFrame;
    /** Times this method was entered during the shadow pass, whether or not a draw came out of it. */
    private static int shadowEntries;

    private static int shadowEntriesLastFrame;
    /** Passes drawn with the pack's glint program — an enchantment glint over a mesh (doc 48 §5.7). */
    private static int glintDraws;

    private static int glintDrawsLastFrame;
    /** Glows drawn over their passes with the pack's glowing-eyes program ({@link DrawMaterial#packGlow()}). */
    private static int glowDraws;

    private static int glowDrawsLastFrame;
    /** Of those, the ones {@link IrisBatch} drew. */
    private static int batchedGlowDraws;

    private static int batchedGlowDrawsLastFrame;

    private IrisDrawCall() {}

    /** How many of our draws went into the shadow map last frame. */
    public static int shadowDrawsLastFrame() {
        return shadowDrawsLastFrame;
    }

    /**
     * How many times the shadow pass reached this method last frame.
     *
     * <p>Separate from {@link #shadowDrawsLastFrame()} because the two failures have the same symptom. Zero entries
     * means Iris never asked us (its entity list, its shadow frustum, or the pack's {@code shadowEntities}); entries
     * without draws means we were asked and declined, which is ours.
     */
    public static int shadowEntriesLastFrame() {
        return shadowEntriesLastFrame;
    }

    /** How many passes went out through the pack's glint program last frame. */
    public static int glintDrawsLastFrame() {
        return glintDrawsLastFrame;
    }

    /** How many glows went out through the pack's glowing-eyes program last frame. */
    public static int glowDrawsLastFrame() {
        return glowDrawsLastFrame;
    }

    /** How many of {@link #glowDrawsLastFrame()} went out with a batch. */
    public static int batchedGlowDrawsLastFrame() {
        return batchedGlowDrawsLastFrame;
    }

    /** The same counters for what {@link IrisBatch} takes: entered when queued, drawn when it goes out. */
    static void countBatchedEntry(boolean shadowPass) {
        if (shadowPass) {
            shadowEntries++;
        }
    }

    static void countBatchedDraws(boolean shadowPass, boolean glint, boolean glow, int subjects) {
        if (shadowPass) {
            shadowDraws += subjects;
        }
        if (glint) {
            glintDraws += subjects;
        }
        if (glow) {
            glowDraws += subjects;
            batchedGlowDraws += subjects;
        }
    }

    /** Rolls the counters, from the same place {@code RenderPaths} rolls its own. */
    public static void endFrame() {
        shadowDrawsLastFrame = shadowDraws;
        shadowEntriesLastFrame = shadowEntries;
        glintDrawsLastFrame = glintDraws;
        glowDrawsLastFrame = glowDraws;
        batchedGlowDrawsLastFrame = batchedGlowDraws;
        shadowDraws = 0;
        shadowEntries = 0;
        glintDraws = 0;
        glowDraws = 0;
        batchedGlowDraws = 0;
        IrisPbrBindings.endFrame();
    }

    /**
     * @param slot the subject's deformed vertices, or null for rigid geometry. A skinned subject with no slot cannot
     *             be drawn here at all (see the return).
     * @param customData the drawn object's custom primitive data, or null for none
     * @return false when this subject cannot go through the pack's program, and the caller must then take another
     *         path: drawing nothing is the one outcome that looks like a bug in somebody else's mod.
     */
    public static boolean draw(
            Mesh mesh,
            MeshRenderData data,
            MeshSection section,
            boolean skinned,
            @Nullable DeformPool.Slot slot,
            PoseStack.Pose pose,
            DrawMaterial material,
            int packedLight,
            int packedOverlay,
            int sortedIndices,
            @Nullable float[] customData) {
        // asked once: both counters must agree about which pass this was, or "entries >= draws" stops
        // being an invariant
        boolean shadowPass = IrisCompat.isShadowPass();
        if (shadowPass) {
            shadowEntries++;
        }
        // A skinned mesh reaches a pack's program as final vertices or not at all: its vertex shader
        // has no palette and no joints. DeformPolicy forces caching on under a pack so this is
        // reachable, but the pool can still be full.
        if (skinned && slot == null) {
            IrisCompat.degrade(
                    "skinned_without_slot",
                    "a skinned mesh could not get a deformation "
                            + "pool slot, so it is drawn without the pack's shading — raise "
                            + "rendering.deformPoolBudgetMiB in es-client.toml");
            return false;
        }
        if (shadowPass && !material.castsShadow()) {
            return true;
        }
        PackPass pass = PackPass.of(material, shadowPass);
        if (pass == null) {
            return false;
        }

        int geometrySource = slot != null ? DeformScheduler.poolBufferId() : data.geometryBuffer();
        int geometryVertex = slot != null ? slot.offset() : 0;
        // not in the shadow pass, where a pack may take what is at full light for a lamp
        int light = pass.fullBright() && !shadowPass
                ? LightTexture.FULL_BRIGHT
                : packedLight & ~LevelLightVolume.PER_VERTEX;
        // lit where its vertices are (doc 82): their light written now, a dispatch having a program of its own
        long lightOffset = -1;
        if (!pass.fullBright() && !shadowPass && (packedLight & LevelLightVolume.PER_VERTEX) != 0) {
            lightOffset = IrisVertexLight.write(
                    geometrySource,
                    geometryVertex,
                    data.streams().vertexCount(),
                    pose.pose(),
                    pose.normal(),
                    packedLight);
        }
        int lightBuffer = lightOffset >= 0 ? IrisVertexLight.buffer() : 0;

        // The subject's transform is folded into ModelViewMat here, the opposite of our own programs
        // (they keep it in ModelMat so the fog distance is measured in the right space). It has to
        // be: the pack's vertex shader is written against the fixed-function builtins (ftransform(),
        // gl_ModelViewMatrix, gl_NormalMatrix), which have no second matrix for a model transform.
        //
        // It stays correct, which is not obvious: a pack recovers world space with
        // `gbufferModelViewInverse * gl_ModelViewMatrix * gl_Vertex`, and gbufferModelViewInverse is
        // the inverse of the camera matrix, not of whatever we put in ModelViewMat. Folding the model
        // in is what makes `gl_ModelViewMatrix * gl_Vertex` a true view-space position, so the round
        // trip lands in the right place; gl_NormalMatrix picks up the model rotation correctly too.
        MODEL_VIEW.set(RenderSystem.getModelViewMatrix()).mul(pose.pose());
        // a morphed subject's own copy gives only its deformed positions and normals; the rest is the mesh's, held by
        // the shared data, which outlives a copy released frames after its weights go back to zero
        MeshRenderData shared = MeshRenderCache.get(mesh);
        IrisMeshData irisMesh = IrisMeshCache.get(mesh, shared != null ? shared : data);
        int item = IrisCompat.itemId(material.packItem());
        int program = pass.shader().getId();
        boolean mirrored = Winding.mirrored(pose.pose());
        boolean drawn;
        try {
            pass.begin(MODEL_VIEW, RenderSystem.getProjectionMatrix());
            GraphSurfaceUniforms surface = pass.surface();
            if (surface != null) {
                // the graph asks where the object stands in the world: what its pose has of the pass's view taken out
                surface.alone(IrisCompat.poseView(PLACED).invert().mul(pose.pose()), customData);
            }
            Winding.begin(mirrored);
            PackBackFaces split =
                    PackBackFaces.back(material, pass.shader(), surface, shadowPass, sortedIndices >= 0, mirrored);
            drawn = irisMesh.draw(
                    section,
                    program,
                    geometrySource,
                    geometryVertex,
                    light,
                    lightBuffer,
                    lightOffset,
                    packedOverlay,
                    sortedIndices,
                    item);
            if (split != null) {
                split.front();
                irisMesh.draw(
                        section,
                        program,
                        geometrySource,
                        geometryVertex,
                        light,
                        lightBuffer,
                        lightOffset,
                        packedOverlay,
                        sortedIndices,
                        item);
            }
        } finally {
            Winding.end(mirrored);
            pass.end();
        }
        if (drawn && shadowPass) {
            shadowDraws++;
        }
        if (drawn && pass.glint()) {
            glintDraws++;
        }
        if (drawn && material.isPackGlow()) {
            glowDraws++;
        }
        return drawn;
    }
}
