package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.ComponentDrawers;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.ESShaders;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.math.Ray;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

/**
 * What a click in the prefab editor's viewport lands on, and the outline round what is selected: Unreal's hit proxies
 * and selection outline ({@code SCSEditorViewportClient::ProcessClick}, {@code PostProcessSelectionOutline.usf}). Both
 * are answered by drawing the document's renderers again, through the path that drew them on screen (skinning, cloth,
 * a cut-out's discard), into a target the size of the viewport, so what counts is what the author sees: a pixel of a
 * skinned arm, not the box its renderer is culled by.
 *
 * <p>Every pass writes depth there ({@link DrawMaterial#writeDepthForMasks}). A pick tells objects apart by the
 * stencil, a value per object, the front-most winning by the depth test; the outline needs only where the selected
 * object's depth is, against the depth the viewport was drawn with.
 *
 * <p>Run inside the viewport's own draw, the only place its camera is set up. Render thread.
 */
final class ViewportSelection implements AutoCloseable {

    /** Unreal's {@code HitProxySize}: a click this many pixels off a body still reaches it. */
    static final int REACH = 5;

    /** Unreal's selection colour, linear (0.828, 0.364, 0.003) in {@code EditorStyleClasses.cpp}, as sRGB. */
    private static final float[] COLOR = {0.920f, 0.637f, 0.039f};

    /** Objects one pass tells apart: a stencil value each, zero for none of the document's. */
    private static final int IDS = 255;

    @Nullable
    private TextureTarget target;

    private int sceneDepth;
    private int sceneDepthWidth;
    private int sceneDepthHeight;
    private int sceneDepthFormat;

    /**
     * Draws one outline round the selected objects' own renderers over the viewport, in one pass so two that touch read
     * as one shape, as Unreal's does; none round an object without one.
     */
    void outline(Collection<ESObject> selected, MultiBufferSource.BufferSource buffers) {
        ShaderInstance shader = ESShaders.selectionOutline();
        List<ESObject> drawing = new ArrayList<>(selected.size());
        for (ESObject object : selected) {
            if (drawsAnything(object)) {
                drawing.add(object);
            }
        }
        if (shader == null || drawing.isEmpty()) {
            return;
        }
        buffers.endBatch();
        GlFrame frame = new GlFrame();
        if (frame.width() <= 0 || frame.height() <= 0) {
            return;
        }
        try {
            int scene = copySceneDepth(frame);
            TextureTarget mask = target(frame.width(), frame.height());
            GlStateManager._disableScissorTest();
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            mask.bindWrite(true);
            clear();
            DrawMaterial.writeDepthForMasks(true);
            try {
                PrefabRenderContext context = context(buffers);
                for (ESObject object : drawing) {
                    PrefabRenderWalk.renderOwn(object, context);
                }
                buffers.endBatch();
            } finally {
                DrawMaterial.writeDepthForMasks(false);
            }
            // back into the viewport, clipped as it was
            frame.restore();
            composite(shader, mask.getDepthTextureId(), scene, frame);
        } finally {
            frame.restore();
        }
    }

    /**
     * The object of the document drawn where the ray ends — under the cursor — or, with nothing there, the nearest
     * drawn within {@link #REACH} pixels of it; null for none.
     *
     * @param trees what the viewport draws: the document's tree, and in a group the others, which hide what is behind
     *              them without being the document's to pick
     * @param ours  whether an object is the document's
     */
    @Nullable
    ESObject pick(Ray ray, List<ESObject> trees, Predicate<ESObject> ours, MultiBufferSource.BufferSource buffers) {
        buffers.endBatch();
        GlFrame frame = new GlFrame();
        int[] at = pixelOf(ray.endPos(), frame);
        if (at == null) {
            return null;
        }
        int x0 = Math.max(0, at[0] - REACH);
        int y0 = Math.max(0, at[1] - REACH);
        int width = Math.min(frame.width() - 1, at[0] + REACH) - x0 + 1;
        int height = Math.min(frame.height() - 1, at[1] + REACH) - y0 + 1;
        int[] found = new int[width * height];
        List<ESObject> drawn = new ArrayList<>();
        ByteBuffer read = MemoryUtil.memCalloc(width * height);
        try {
            TextureTarget pickTarget = target(frame.width(), frame.height());
            pickTarget.bindWrite(true);
            GlStateManager._enableScissorTest();
            GlStateManager._scissorBox(x0, y0, width, height);
            GL11.glEnable(GL11.GL_STENCIL_TEST);
            GlStateManager._stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
            PrefabRenderContext context = context(buffers);
            DrawMaterial.writeDepthForMasks(true);
            // a pass per 255 of the document's objects, each drawing all of them for the depth test and giving only
            // its own their values: which is in front at a pixel does not change between passes
            int passes = 1;
            for (int pass = 0; pass < passes; pass++) {
                clear();
                int first = pass * IDS;
                boolean listing = pass == 0;
                int[] counted = {0};
                Consumer<ESObject> eachObject = object -> {
                    // what the last object queued goes out under its own value; a vanilla render type may bind
                    // another target while it does (Fabulous's translucent item sheet), so this one again after
                    buffers.endBatch();
                    pickTarget.bindWrite(false);
                    int ordinal = ours.test(object) ? ++counted[0] : 0;
                    if (listing && ordinal > 0) {
                        drawn.add(object);
                    }
                    int id = ordinal > first && ordinal <= first + IDS ? ordinal - first : 0;
                    GlStateManager._stencilFunc(GL11.GL_ALWAYS, id, 0xFF);
                };
                for (ESObject root : trees) {
                    PrefabRenderWalk.render(root, context, eachObject);
                }
                buffers.endBatch();
                pickTarget.bindWrite(false);
                if (listing) {
                    passes = Math.max(1, (counted[0] + IDS - 1) / IDS);
                }
                read.clear();
                GL11.glReadPixels(x0, y0, width, height, GL11.GL_STENCIL_INDEX, GL11.GL_UNSIGNED_BYTE, read);
                for (int i = 0; i < found.length; i++) {
                    int id = read.get(i) & 0xFF;
                    if (id != 0) {
                        found[i] = first + id;
                    }
                }
            }
        } finally {
            DrawMaterial.writeDepthForMasks(false);
            MemoryUtil.memFree(read);
            frame.restore();
        }
        int ordinal = nearest(found, width, height, at[0] - x0, at[1] - y0);
        return ordinal <= 0 || ordinal > drawn.size() ? null : drawn.get(ordinal - 1);
    }

    /**
     * Which of {@code found} (row by row from the bottom, zero for nothing) a click at {@code (x, y)} means: what is
     * there, else the nearest. Unreal takes the first it meets reading the rows; the nearest is ours.
     */
    static int nearest(int[] found, int width, int height, int x, int y) {
        int there = found[y * width + x];
        if (there != 0) {
            return there;
        }
        int best = 0;
        int bestDistance = Integer.MAX_VALUE;
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                int at = found[row * width + column];
                int distance = (column - x) * (column - x) + (row - y) * (row - y);
                if (at != 0 && distance < bestDistance) {
                    best = at;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    /** Lets go of the target and the depth copy; the next use makes them again. */
    @Override
    public void close() {
        if (target != null) {
            target.destroyBuffers();
            target = null;
        }
        if (sceneDepth != 0) {
            GlStateManager._deleteTexture(sceneDepth);
            sceneDepth = 0;
        }
        sceneDepthWidth = 0;
        sceneDepthHeight = 0;
        sceneDepthFormat = 0;
    }

    private static boolean drawsAnything(ESObject object) {
        for (ESComponent component : object.components()) {
            if (component.isEnabled() && ComponentDrawers.draws(component)) {
                return true;
            }
        }
        return false;
    }

    /**
     * As the viewport draws its document: what the editor hides for the session left out, and what its view culls
     * (nothing out of view can be picked or outlined in it).
     */
    private static PrefabRenderContext context(MultiBufferSource.BufferSource buffers) {
        return new PrefabRenderContext(
                new PoseStack(), buffers, LightTexture.FULL_BRIGHT, false, EditorVisibility::isHidden, null, null);
    }

    /** The pixel of the viewport, from its lower left corner, a point of the scene is drawn at; null for none. */
    @Nullable
    private static int[] pixelOf(Vector3f point, GlFrame frame) {
        Vector4f clip = new Matrix4f(RenderSystem.getProjectionMatrix())
                .mul(RenderSystem.getModelViewMatrix())
                .transform(new Vector4f(point, 1f));
        if (clip.w <= 1e-6f) {
            return null;
        }
        // the ray ends where the renderer unprojected the cursor's pixel corner, so this lands back on it give or take
        // a rounding error: rounded, not floored
        int x = Math.round((clip.x / clip.w * 0.5f + 0.5f) * frame.width());
        int y = Math.round((clip.y / clip.w * 0.5f + 0.5f) * frame.height());
        return x < 0 || y < 0 || x >= frame.width() || y >= frame.height() ? null : new int[] {x, y};
    }

    private TextureTarget target(int width, int height) {
        if (target == null) {
            target = new TextureTarget(width, height, true, Minecraft.ON_OSX);
            target.enableStencil();
        } else if (target.width != width || target.height != height) {
            target.resize(width, height, Minecraft.ON_OSX);
        }
        return target;
    }

    private static void clear() {
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthMask(true);
        GlStateManager._stencilMask(0xFF);
        RenderSystem.clearColor(0f, 0f, 0f, 0f);
        RenderSystem.clearDepth(1.0);
        GlStateManager._clearStencil(0);
        RenderSystem.clear(
                GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_STENCIL_BUFFER_BIT, Minecraft.ON_OSX);
    }

    /**
     * The depth the viewport was drawn with, its rectangle copied into a texture of this object's (a pass never
     * samples what it draws into); zero where it cannot be read — a renderbuffer, a multisampled target — and then
     * the whole outline counts as in view.
     */
    private int copySceneDepth(GlFrame frame) {
        if (frame.framebuffer == 0 || GL11.glGetInteger(GL13.GL_SAMPLE_BUFFERS) != 0) {
            return 0;
        }
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, frame.framebuffer);
        try {
            int type = GL30.glGetFramebufferAttachmentParameteri(
                    GL30.GL_READ_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE);
            if (type != GL11.GL_TEXTURE) {
                return 0;
            }
            GlStateManager._bindTexture(GL30.glGetFramebufferAttachmentParameteri(
                    GL30.GL_READ_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME));
            int format = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT);
            if (sceneDepth == 0) {
                sceneDepth = GlStateManager._genTexture();
            }
            GlStateManager._bindTexture(sceneDepth);
            int[] viewport = frame.viewport;
            if (viewport[2] != sceneDepthWidth || viewport[3] != sceneDepthHeight || format != sceneDepthFormat) {
                GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL30.GL_CLAMP_TO_EDGE);
                GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL30.GL_CLAMP_TO_EDGE);
                GL11.glCopyTexImage2D(
                        GL11.GL_TEXTURE_2D, 0, format, viewport[0], viewport[1], viewport[2], viewport[3], 0);
                sceneDepthWidth = viewport[2];
                sceneDepthHeight = viewport[3];
                sceneDepthFormat = format;
            } else {
                GL11.glCopyTexSubImage2D(
                        GL11.GL_TEXTURE_2D, 0, 0, 0, viewport[0], viewport[1], viewport[2], viewport[3]);
            }
            return sceneDepth;
        } finally {
            GlStateManager._bindTexture(0);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, frame.readFramebuffer);
        }
    }

    private static void composite(ShaderInstance shader, int selection, int scene, GlFrame frame) {
        shader.setSampler("SelectionDepth", selection);
        shader.setSampler("SceneDepth", scene != 0 ? scene : selection);
        shader.safeGetUniform("SceneProj").set(RenderSystem.getProjectionMatrix());
        shader.safeGetUniform("TexelSize").set(1f / frame.width(), 1f / frame.height());
        shader.safeGetUniform("OutlineColor").set(COLOR[0], COLOR[1], COLOR[2]);
        shader.safeGetUniform("HasSceneDepth").set(scene != 0 ? 1f : 0f);
        shader.apply();
        try {
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            // the viewport's own alpha left as it was
            RenderSystem.blendFuncSeparate(
                    GlStateManager.SourceFactor.SRC_ALPHA,
                    GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ZERO,
                    GlStateManager.DestFactor.ONE);
            BufferBuilder buffer =
                    Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION);
            buffer.addVertex(-1f, -1f, 0f);
            buffer.addVertex(3f, -1f, 0f);
            buffer.addVertex(-1f, 3f, 0f);
            BufferUploader.draw(buffer.buildOrThrow());
        } finally {
            shader.clear();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
        }
    }

    /** The state the viewport's draw had when this took over, put back after. */
    private static final class GlFrame {

        final int framebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        final int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        final int[] viewport = new int[4];
        final boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        final int[] scissorBox = new int[4];
        final boolean stencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
        final int stencilFunc = GL11.glGetInteger(GL11.GL_STENCIL_FUNC);
        final int stencilRef = GL11.glGetInteger(GL11.GL_STENCIL_REF);
        final int stencilValueMask = GL11.glGetInteger(GL11.GL_STENCIL_VALUE_MASK);
        final int stencilFail = GL11.glGetInteger(GL11.GL_STENCIL_FAIL);
        final int stencilDepthFail = GL11.glGetInteger(GL11.GL_STENCIL_PASS_DEPTH_FAIL);
        final int stencilPass = GL11.glGetInteger(GL11.GL_STENCIL_PASS_DEPTH_PASS);
        final int stencilWriteMask = GL11.glGetInteger(GL11.GL_STENCIL_WRITEMASK);
        final int packAlignment = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        final int packBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);

        GlFrame() {
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissorBox);
        }

        int width() {
            return viewport[2];
        }

        int height() {
            return viewport[3];
        }

        void restore() {
            LatePass.restoreFramebuffer(framebuffer, viewport);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            if (scissor) {
                GlStateManager._enableScissorTest();
                GlStateManager._scissorBox(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3]);
            } else {
                GlStateManager._disableScissorTest();
            }
            if (stencil) {
                GL11.glEnable(GL11.GL_STENCIL_TEST);
            } else {
                GL11.glDisable(GL11.GL_STENCIL_TEST);
            }
            GlStateManager._stencilFunc(stencilFunc, stencilRef, stencilValueMask);
            GlStateManager._stencilOp(stencilFail, stencilDepthFail, stencilPass);
            GlStateManager._stencilMask(stencilWriteMask);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, packAlignment);
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, packBuffer);
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
        }
    }
}
