package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.material.shadergraph.SceneTextures;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.iris.GraphSurface;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.iris.IrisLateTarget;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.photon.client.compat.iris.IrisFrameTarget;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * The passes drawn later in the level than with their entity (design doc 77 §3.4):
 *
 * <ul>
 *   <li>under a shader pack, every pass drawn with a program of ours, and every section the pack's programs cannot
 *       take (skinned with no room in the deformation pool), after the particles: the pack draws the level with its own
 *       programs and lights it after, so ours are drawn over the lit frame, into a target of their own over the pack's
 *       depth, and laid over it ({@link IrisLateTarget}). A shader graph is one of ours where it reads the scene,
 *       draws past what is in front of it, or is unlit and writes no depth, and for the moments its programs in the
 *       pack are being built ({@link GraphSurface}); any other graph is the pack's to draw;
 *   <li>without one, every pass that reads what is behind it (a shader graph's Scene Color or Scene Depth), whatever
 *       its blend, drawn into the frame once there is something to read: a section whose first such pass does not
 *       blend once the opaque world is drawn ({@link #flushBeforeTranslucent}), so the translucent terrain, the
 *       particles and the last of vanilla's translucent sheets are drawn over it as over any opaque surface — drawn
 *       after them, the depth water, stained glass and vanilla's translucent particles write would hide it where they
 *       stand in front of it (doc 77 §8.7); the rest after the particles, reading all of it. What blends and writes
 *       depth while the entities are drawn — a slime's outer layer, a pass of ours whose shader was made to blend
 *       and write depth (any other that blends writes none, {@link DrawMaterial#depthWrite()}) — still hides one
 *       behind it, as it hides anything drawn after it.
 * </ul>
 *
 * <p>What such a pass samples is a copy made before the first of them is drawn, never the target being drawn into. A
 * section's passes follow its first: when that one comes here, its overlays come with it, in order, so each lands on
 * the pass under it. An overlay of ours over a pass the pack drew is drawn here alone, pulled towards the camera: the
 * pack's vertex stage is not ours, and no depth test lands one program's surface exactly on the other's.
 *
 * <p>Queued while the level is drawn ({@link #openLevel} to the flush), whoever draws the body: a studio entity, or a
 * vanilla one wearing a prefab, which vanilla's hooks draw with no word of which pass it is. An editor's viewport opens
 * a window of its own around its prefab ({@link #openViewport}), where only the passes that read the scene wait, for
 * what the viewport holds once the rest of the prefab is drawn, its particles between them as in the level. An
 * inventory doll, the first-person hands and a camera's preview are drawn outside both, and draw such a pass at once:
 * with the scene black, and under a pack into the pack's own buffers. Render thread.
 */
public final class LatePass {

    private record QueuedDraw(
            MeshRenderData data,
            MeshSection section,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot deformSlot,
            Matrix4f pose,
            Matrix3f normal,
            DrawMaterial material,
            int packedLight,
            int packedOverlay,
            int sortedIndices,
            boolean instanced,
            boolean overPack,
            boolean beforeTranslucent,
            @Nullable float[] customData,
            float depth) {

        /**
         * Depth writers first, then the passes of ours over the pack's, then the rest, which blend over both; each in
         * pass order.
         */
        int phase() {
            return overPack ? OVER_PACK : material.depthWrite() ? 0 : 2;
        }
    }

    private static final int OVER_PACK = 1;

    /**
     * Within a phase and a pass order, what does not blend first, then what blends farthest first, as the batcher
     * orders it (doc 77 §8.15.2). Only the draws made here: the batched ones go in the batcher's order.
     */
    private static final Comparator<QueuedDraw> ORDER = Comparator.comparingInt(QueuedDraw::phase)
            .thenComparingInt(draw -> draw.material().order())
            .thenComparingDouble(draw -> draw.material().blends() ? -draw.depth() : Double.NEGATIVE_INFINITY);

    private static final List<QueuedDraw> QUEUE = new ArrayList<>();
    /** The part of the queue {@link #flushBeforeTranslucent} draws, taken out of it. */
    private static final List<QueuedDraw> BEFORE_TRANSLUCENT = new ArrayList<>();

    private static final SceneCopy SCENE_COLOR = new SceneCopy(false);
    private static final SceneCopy SCENE_DEPTH = new SceneCopy(true);

    /** From {@code AFTER_SKY} to the flush: the level is being drawn, its entities among it. */
    private static boolean levelOpen;
    /** From {@link #openViewport} to {@link #flushViewport}: an editor's viewport is drawing its prefab. */
    private static boolean viewportOpen;

    private static boolean flushing;
    /** Drawing the passes of ours over the pack's: depth-tested LEQUAL, with polygon offset. */
    private static boolean overPack;
    /** What the flush draws into: the main target, or the pack's late target. */
    private static int framebuffer;

    private static int draws;
    private static int drawsLastFrame;
    private static int batches;
    private static int batchesLastFrame;

    private LatePass() {}

    /**
     * Opens the window at {@code AFTER_SKY}: after anything drawn into a target of its own before the level (a mesh's
     * thumbnail, a world UI), before the terrain and the entities.
     */
    public static void openLevel() {
        levelOpen = true;
    }

    /**
     * Opens the window around an editor viewport's draw of its prefab, drawn after the level into whatever the viewport
     * draws into; {@link #flushViewport} closes it. A pack draws nothing there, so the rule is the one without a pack.
     */
    public static void openViewport() {
        viewportOpen = true;
    }

    /** Whether a pass is drawn here rather than now. */
    public static boolean takes(DrawMaterial pass) {
        if (viewportOpen) {
            return pass.samplesScene();
        }
        return IrisCompat.isUsingShaderPack() ? takesOurs() && pass.ownUnderPack() : levelOpen && pass.samplesScene();
    }

    /**
     * Whether the passes a section queues from {@code first} on are drawn once the opaque world is, not after the
     * particles: in a viewport, or in the level without a pack, when {@code first} does not blend. Asked of the first a
     * section queues, so the passes after it follow it there, in order, whatever their own blend.
     */
    public static boolean drawsBeforeTranslucent(DrawMaterial first) {
        return !first.blends() && (viewportOpen || levelOpen && !IrisCompat.isUsingShaderPack());
    }

    /**
     * Whether a section drawn with our programs whatever its materials are — skinned with no room in the deformation
     * pool — is drawn here: under a pack, while it draws the level, it has nowhere else to go.
     */
    public static boolean takesOurs() {
        return levelOpen && IrisCompat.isUsingShaderPack() && IrisCompat.drawsLevel();
    }

    /**
     * Queues a pass to draw late.
     *
     * @param instanced whether it may share an instanced draw: its renderer allows it and its triangles are not sorted
     * @param overPack  an overlay of ours over a pass the pack drew
     * @param beforeTranslucent what {@link #drawsBeforeTranslucent} said of the first pass the section queued
     * @param customData the drawn object's custom primitive data, or null for none; copied when the pass reads it
     */
    public static void queue(
            MeshRenderData data,
            MeshSection section,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot deformSlot,
            PoseStack.Pose pose,
            DrawMaterial material,
            int packedLight,
            int packedOverlay,
            int sortedIndices,
            boolean instanced,
            boolean overPack,
            boolean beforeTranslucent,
            @Nullable float[] customData) {
        QUEUE.add(new QueuedDraw(
                data,
                section,
                palette,
                deformSlot,
                new Matrix4f(pose.pose()),
                new Matrix3f(pose.normal()),
                material,
                packedLight,
                packedOverlay,
                sortedIndices,
                instanced && sortedIndices < 0,
                overPack,
                beforeTranslucent,
                customData != null && material.customDataTexels() > 0 ? customData.clone() : null,
                InstanceBatcher.fromEye(
                        RenderSystem.getModelViewMatrix(),
                        InstanceBatcher.orthographic(),
                        pose.pose().m30(),
                        pose.pose().m31(),
                        pose.pose().m32())));
    }

    /**
     * What a pass needs once its program is applied, from {@code MeshDrawCall} and {@code InstanceBatcher}: a pack
     * locks the depth and colour masks as any program not its own is applied, and with unknown shaders allowed binds
     * its own framebuffer instead (doc 77 §1 #2, #10). Both put back for the passes drawn here.
     *
     * <p>Outside the flush only the masks, for a pass of ours drawn where the pack has nothing of ours to take (the
     * first-person layer, drawn at the pack's hand pass): into the pack's buffers, better than not at all.
     */
    public static void afterApply(DrawMaterial material) {
        if (!flushing) {
            if (IrisCompat.isUsingShaderPack()) {
                IrisCompat.unlockDepthColorIfLocked();
            }
            return;
        }
        IrisCompat.unlockDepthColorIfLocked();
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        material.applyState();
        if (overPack && material.depthTest() == ShaderDescription.DepthTest.EQUAL) {
            // the pack's vertex stage is not ours: no surface of ours lands exactly on its
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
        }
    }

    /**
     * Draws the sections queued to be drawn once the opaque world is ({@link #drawsBeforeTranslucent}): from the
     * level's {@code AFTER_BLOCK_ENTITIES} stage, where vanilla has drawn its terrain's opaque layers, its entities and
     * most of its block entities, and is yet to draw its translucent terrain and particles. What they read is that: the
     * items and the few block entities still in vanilla's shared buffers are not in it yet, though in front of them
     * the depth test still holds.
     */
    public static void flushBeforeTranslucent(Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
        if (!levelOpen || IrisCompat.isUsingShaderPack()) {
            return;
        }
        takeBeforeTranslucent();
        if (!BEFORE_TRANSLUCENT.isEmpty()) {
            drawLevel(BEFORE_TRANSLUCENT, false, modelViewMatrix, projectionMatrix);
        }
    }

    /** Moves what is drawn before the translucent world out of the queue, in order. */
    private static void takeBeforeTranslucent() {
        int kept = 0;
        for (int i = 0; i < QUEUE.size(); i++) {
            QueuedDraw draw = QUEUE.get(i);
            if (draw.beforeTranslucent()) {
                BEFORE_TRANSLUCENT.add(draw);
            } else {
                QUEUE.set(kept++, draw);
            }
        }
        QUEUE.subList(kept, QUEUE.size()).clear();
    }

    /** Draws what was queued: from the level's {@code AFTER_PARTICLES} stage, with its camera. */
    public static void flush(Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
        levelOpen = false;
        if (QUEUE.isEmpty()) {
            return;
        }
        drawLevel(QUEUE, IrisCompat.isUsingShaderPack(), modelViewMatrix, projectionMatrix);
    }

    /** Draws {@code queued} into the level's frame, or under a pack into the late target over it, and empties it. */
    private static void drawLevel(
            List<QueuedDraw> queued, boolean pack, Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
        boolean samples = false;
        for (QueuedDraw draw : queued) {
            samples |= draw.material().samplesScene();
        }
        int savedFbo = GlStateManager.getBoundFramebuffer();
        int[] savedViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, savedViewport);

        IrisFrameTarget target = null;
        int[] size = null;
        int sceneColor = 0;
        int sceneDepth = 0;
        if (pack) {
            target = IrisLateTarget.resolve();
            size = target == null ? null : IrisLateTarget.drawSize(target);
            framebuffer = size == null || size[0] <= 0 || size[1] <= 0 ? 0 : IrisLateTarget.bind(target, size);
            if (framebuffer == 0) {
                queued.clear();
                restoreFramebuffer(savedFbo, savedViewport);
                return;
            }
            if (samples) {
                // the pack's scene colour is not drawn into here, and is read as it is; its depth may be the one
                // drawn against, and then what is read is a copy
                int attached = IrisLateTarget.depthTexture(target);
                sceneColor = target.sceneColorTexture();
                sceneDepth = target.sceneDepthTexture() != 0 && target.sceneDepthTexture() != attached
                        ? target.sceneDepthTexture()
                        : SCENE_DEPTH.copy(framebuffer, attached);
            }
        } else {
            RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
            framebuffer = main.frameBufferId;
            if (samples) {
                sceneColor = SCENE_COLOR.copy(framebuffer, main.getColorTextureId());
                sceneDepth = SCENE_DEPTH.copy(framebuffer, main.getDepthTextureId());
            }
            // the main target itself, whatever the stage left bound (Fabulous! draws particles into a target of
            // their own)
            main.bindWrite(true);
        }

        var modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushMatrix();
        modelViewStack.set(modelViewMatrix);
        RenderSystem.applyModelViewMatrix();
        Matrix4f savedProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        RenderSystem.setProjectionMatrix(new Matrix4f(projectionMatrix), VertexSorting.DISTANCE_TO_ORIGIN);
        try {
            drawQueued(queued, sceneColor, sceneDepth);
        } finally {
            modelViewStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(savedProjection, VertexSorting.DISTANCE_TO_ORIGIN);
            restoreFramebuffer(savedFbo, savedViewport);
        }
        if (pack) {
            IrisLateTarget.composite(target, size);
        }
    }

    /**
     * Draws the part of what a viewport queued that goes under its particles ({@link #drawsBeforeTranslucent}), once
     * the rest of the prefab is drawn.
     */
    public static void flushViewportBeforeParticles() {
        if (viewportOpen) {
            takeBeforeTranslucent();
            drawViewport(BEFORE_TRANSLUCENT);
        }
    }

    /** Closes the viewport's window and draws what is left of what it queued, over its particles. */
    public static void flushViewport() {
        if (viewportOpen) {
            viewportOpen = false;
            drawViewport(QUEUE);
        }
    }

    /**
     * Draws {@code queued} into what is bound, with the camera the viewport drew with and still has, and empties it.
     * The scene is what that target holds: the viewport's blocks and what is drawn of the prefab, and outside the
     * viewport's rectangle whatever the screen drew before it, which a graph that offsets its scene UV reads near the
     * edge.
     *
     * <p>Read only from a target the size of the window: a pass places itself in the scene by
     * {@code gl_FragCoord / ScreenSize}, and vanilla fills ScreenSize with the window's. A viewport drawn into anything
     * else (a UI's layer, a second window) draws such a pass with the scene black, as before.
     */
    private static void drawViewport(List<QueuedDraw> queued) {
        if (queued.isEmpty()) {
            return;
        }
        int savedFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int[] savedViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, savedViewport);
        framebuffer = savedFbo;
        int color = savedFbo == 0 ? 0 : attachedTexture(GL30.GL_COLOR_ATTACHMENT0);
        int depth = savedFbo == 0 ? 0 : attachedTexture(GL30.GL_DEPTH_ATTACHMENT);
        int sceneColor = 0;
        int sceneDepth = 0;
        if (color != 0 && windowSized(color)) {
            sceneColor = SCENE_COLOR.copy(savedFbo, color);
            sceneDepth = depth == 0 ? 0 : SCENE_DEPTH.copy(savedFbo, depth);
        }
        try {
            drawQueued(queued, sceneColor, sceneDepth);
        } finally {
            restoreFramebuffer(savedFbo, savedViewport);
        }
    }

    /** The texture attached to the bound framebuffer at {@code attachment}; zero for none, or a renderbuffer. */
    private static int attachedTexture(int attachment) {
        int type = GL30.glGetFramebufferAttachmentParameteri(
                GL30.GL_FRAMEBUFFER, attachment, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE);
        return type == GL11.GL_TEXTURE
                ? GL30.glGetFramebufferAttachmentParameteri(
                        GL30.GL_FRAMEBUFFER, attachment, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME)
                : 0;
    }

    private static boolean windowSized(int texture) {
        GlStateManager._bindTexture(texture);
        int width = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int height = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        GlStateManager._bindTexture(0);
        var window = Minecraft.getInstance().getWindow();
        return width == window.getWidth() && height == window.getHeight();
    }

    private static void drawQueued(List<QueuedDraw> queued, int sceneColor, int sceneDepth) {
        SceneTextures.set(sceneColor, sceneDepth);
        flushing = true;
        try {
            queued.sort(ORDER);
            for (int phase = 0; phase <= 2; phase++) {
                drawPhase(queued, phase);
                if (phase == OVER_PACK) {
                    overPack = false;
                    RenderSystem.polygonOffset(0f, 0f);
                    RenderSystem.disablePolygonOffset();
                }
            }
        } finally {
            flushing = false;
            overPack = false;
            RenderSystem.polygonOffset(0f, 0f);
            RenderSystem.disablePolygonOffset();
            SceneTextures.clear();
            queued.clear();
        }
    }

    private static void drawPhase(List<QueuedDraw> queued, int phase) {
        overPack = phase == OVER_PACK;
        if (overPack) {
            // as vanilla draws a decal over the block under it
            RenderSystem.enablePolygonOffset();
            RenderSystem.polygonOffset(-1f, -10f);
        }
        boolean canBatch = InstanceBatcher.isAvailable();
        PoseStack scratch = new PoseStack();
        int batched = 0;
        for (QueuedDraw draw : queued) {
            if (draw.phase() != phase) {
                continue;
            }
            if (canBatch && draw.instanced()) {
                InstanceBatcher.enqueue(
                        draw.data(),
                        draw.section(),
                        draw.material(),
                        draw.pose(),
                        draw.palette(),
                        draw.deformSlot(),
                        draw.packedLight(),
                        draw.packedOverlay(),
                        draw.customData());
                batched++;
                draws++;
                continue;
            }
            scratch.pushPose();
            scratch.last().pose().set(draw.pose());
            scratch.last().normal().set(draw.normal());
            if (MeshDrawCall.draw(
                    draw.data(),
                    draw.section(),
                    draw.palette(),
                    draw.deformSlot(),
                    scratch.last(),
                    draw.material(),
                    draw.packedLight(),
                    draw.packedOverlay(),
                    draw.sortedIndices(),
                    draw.customData())) {
                draws++;
                batches++;
                RenderPaths.countDrawCall();
            }
            scratch.popPose();
        }
        if (batched > 0) {
            InstanceBatcher.flush();
            batches += InstanceBatcher.drawnOrdersLastFlush().length;
        }
    }

    /** Binds back what was bound before, as the main target binds itself when it was that. */
    public static void restoreFramebuffer(int savedFbo, int[] savedViewport) {
        var mainTarget = Minecraft.getInstance().getMainRenderTarget();
        if (savedFbo == mainTarget.frameBufferId) {
            mainTarget.bindWrite(false);
        } else {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, savedFbo);
        }
        RenderSystem.viewport(savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3]);
    }

    public static void endFrame() {
        drawsLastFrame = draws;
        batchesLastFrame = batches;
        draws = 0;
        batches = 0;
        IrisLateTarget.endFrame();
    }

    /** Passes drawn here last frame. */
    public static int drawsLastFrame() {
        return drawsLastFrame;
    }

    /** Draw calls they took last frame: a batch of instances is one. */
    public static int batchesLastFrame() {
        return batchesLastFrame;
    }

    /** Forgets everything held: a logout, or a model imported again. */
    public static void releaseAll() {
        QUEUE.clear();
        BEFORE_TRANSLUCENT.clear();
        levelOpen = false;
        viewportOpen = false;
        flushing = false;
        overPack = false;
        SCENE_COLOR.release();
        SCENE_DEPTH.release();
        IrisLateTarget.release();
        draws = 0;
        drawsLastFrame = 0;
        batches = 0;
        batchesLastFrame = 0;
    }
}
