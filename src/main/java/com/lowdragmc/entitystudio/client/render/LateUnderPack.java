package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.render.LatePass.QueuedDraw;
import com.lowdragmc.entitystudio.client.render.iris.IrisLateTarget;
import com.lowdragmc.photon.client.compat.iris.IrisCompat;
import com.lowdragmc.photon.client.compat.iris.IrisCompositeMode;
import com.lowdragmc.photon.client.compat.iris.IrisFrameTarget;
import com.lowdragmc.photon.client.compat.iris.PackScene;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

/**
 * The late pass under a shader pack ({@link LatePass}): the layers it is drawn into, and when they go over the pack's
 * picture.
 *
 * <p>In a pack whose particles ours can join, at once, before the pack goes on with that picture. In the others ({@link
 * IrisCompositeMode#AFTER_PACK}) they are handed to Photon ({@link PackScene}): they become part of the picture once it
 * is lit and before the pack's bloom and tone mapping, or go over the finished frame where Photon cannot tell how. There
 * the effects lie over them, but for what blends and reads what is behind it, the effects too. For ours to hide what is
 * behind them their depth goes into the pack's before the particles ({@link #layDepths}), and into that of the effects
 * already drawn with the opaque world by then, before those ({@link PackScene#hideEffects}); their colours are drawn
 * after, behind whatever of those the pack drew before them.
 *
 * <p>A pass that reads the colours behind it (Scene Color) waits for them there: it is drawn right before its layer is
 * laid over the picture, over all of ours that did not wait. With it waits whatever blends, which may stand before it
 * or behind it. What blends and writes depth waits always. The depth of those that wait is in the pack's while the
 * particles are drawn and no longer ({@link #giveBackDepth}): behind all that is in its depth a pack leaves the sky and
 * its haze out of its picture, which is to be seen through them. Render thread.
 */
final class LateUnderPack {

    private static final ScreenPass GIVE_BACK = new ScreenPass("es_give_back_depth");

    private static final Part BENEATH_EFFECTS = new Part(PackScene.EFFECTS - 100);
    private static final Part OVER_EFFECTS = new Part(PackScene.EFFECTS + 100);
    /** Of the bend ({@link Refraction}): over everything, which it moves. */
    private static final int BEND = PackScene.EFFECTS + 200;

    // copies of the pack's depth, of the part the level is drawn into: before the depths that go again were laid in,
    // with them in it, and as it was when they went
    private static final SceneCopy BEFORE_LAID = new SceneCopy(true);
    private static final SceneCopy LAID = new SceneCopy(true);
    private static final SceneCopy AFTER_PARTICLES = new SceneCopy(true);
    /** What those that wait are drawn over and write their own into. */
    private static final SceneCopy WAITED = new SceneCopy(true);

    // of the level being drawn
    /** The first of those copies, or 0 while nothing is to go again. */
    private static int beforeLaid;

    private static int waited;

    private static int layers;
    private static int layersLastFrame;

    private LateUnderPack() {}

    /** Lets go of a level, one that broke off too. */
    static void forgetLevel() {
        beforeLaid = 0;
        waited = 0;
        BENEATH_EFFECTS.drop();
        OVER_EFFECTS.drop();
    }

    /** The resources were read again: its shader is too, when next drawn with. */
    static void reloadShader() {
        GIVE_BACK.release();
    }

    /** Whether the layers go over a picture that the particles are not in yet, wherever those are drawn. */
    static boolean goesOverPicture() {
        return overPicture(IrisLateTarget.resolve());
    }

    private static boolean overPicture(@Nullable IrisFrameTarget target) {
        return target != null && target.compositeMode() == IrisCompositeMode.AFTER_PACK;
    }

    /** Whether a pass is drawn only once the picture is lit; those of its section over it are too. */
    static boolean waits(DrawMaterial pass) {
        return pass.readsSceneColor() || pass.blends() && pass.depthWrite();
    }

    /**
     * How much of its buffers the pack draws the level into, from the lower left corner on. Where Photon is to lay the
     * layers over the picture it has measured it, and goes on doing so only while it is asked.
     */
    static float levelScale() {
        PackScene.Plan plan = goesOverPicture() ? PackScene.planned() : null;
        return plan != null ? plan.depthScale() : IrisCompat.gbufferRenderScale();
    }

    // ---- from before the particles until after them

    /** The depths alone of those of {@code queued} that write one and that the particles and effects go by. */
    static List<QueuedDraw> depths(List<QueuedDraw> queued) {
        List<QueuedDraw> depths = new ArrayList<>();
        for (QueuedDraw draw : queued) {
            if (draw.beforeParticles() && draw.leavesDepth()) {
                depths.add(draw.depthAlone());
            }
        }
        return depths;
    }

    /**
     * Puts the depth of those of {@code queued} that write one into the pack's, before the particles are drawn, with the
     * matrices now set. Leaves another framebuffer bound.
     */
    static void layDepths(List<QueuedDraw> queued) {
        IrisFrameTarget target = IrisLateTarget.resolve();
        if (!overPicture(target)) {
            return;
        }
        List<QueuedDraw> stay = new ArrayList<>();
        List<QueuedDraw> go = new ArrayList<>();
        for (QueuedDraw depth : depths(queued)) {
            (depth.waits() ? go : stay).add(depth);
        }
        if (stay.isEmpty() && go.isEmpty()) {
            return;
        }
        boolean samplesScene = queued.stream()
                .anyMatch(draw -> draw.beforeParticles() && draw.material().samplesScene());
        Region region = Region.ofLevel();
        IrisLateTarget layer = BENEATH_EFFECTS.layer;
        if (!layer.bind(target, region.width(), region.height())) {
            return;
        }
        int depth = IrisLateTarget.depthTexture(target);
        int behind = samplesScene ? BENEATH_EFFECTS.copyBehind(depth, region) : 0;
        boolean unchanged = stay.isEmpty();
        if (!unchanged) {
            LatePass.drawInto(layer, stay, 0, behind, true);
        }
        if (!go.isEmpty()) {
            beforeLaid = behind != 0 && unchanged ? behind : region.copy(BEFORE_LAID, layer.framebuffer(), depth);
            LatePass.drawInto(layer, go, 0, behind, true);
            region.copy(LAID, layer.framebuffer(), depth);
        }
    }

    /** Takes what waits for the picture out of the pack's depth, once all it hides there is drawn. */
    static void giveBackDepth() {
        ShaderInstance shader = beforeLaid == 0 ? null : GIVE_BACK.shader();
        IrisFrameTarget target = shader == null ? null : IrisLateTarget.resolve();
        IrisLateTarget layer = BENEATH_EFFECTS.layer;
        Region region = new Region(layer.width(), layer.height());
        if (target != null && layer.bind(target, region.width(), region.height())) {
            // in front of them may be what was drawn since: that stays
            int now = region.copy(AFTER_PARTICLES, layer.framebuffer(), IrisLateTarget.depthTexture(target));
            shader.setSampler("Now", now);
            shader.setSampler("Laid", LAID.texture());
            shader.setSampler("Before", beforeLaid);
            ScreenPass.draw(shader, layer.framebuffer(), 0, 0, region.width(), region.height(), () -> {
                GlStateManager._colorMask(false, false, false, false);
                GlStateManager._enableDepthTest();
                GlStateManager._depthFunc(GL11.GL_ALWAYS);
                GlStateManager._depthMask(true);
            });
            GlStateManager._depthFunc(GL11.GL_LEQUAL);
        }
        beforeLaid = 0;
    }

    // ---- after the particles

    /**
     * Draws {@code queued} with the matrices now set, or keeps what of it has to wait. Leaves another framebuffer bound.
     */
    static void draw(List<QueuedDraw> queued) {
        IrisFrameTarget target = IrisLateTarget.resolve();
        if (target == null) {
            return;
        }
        if (!overPicture(target)) {
            if (target.width() > 0 && target.height() > 0) {
                drawAtOnce(queued, target, Region.of(target.width(), target.height()));
            }
            return;
        }
        Region region = Region.ofLevel();
        List<QueuedDraw> beneath = new ArrayList<>();
        List<QueuedDraw> over = new ArrayList<>();
        for (QueuedDraw draw : queued) {
            (draw.beforeParticles() ? beneath : over).add(draw);
        }
        BENEATH_EFFECTS.draw(beneath, target, region, false);
        OVER_EFFECTS.draw(over, target, region, BENEATH_EFFECTS.isWaiting());
        if (BENEATH_EFFECTS.isWaiting() || OVER_EFFECTS.isWaiting()) {
            Part any = BENEATH_EFFECTS.isWaiting() ? BENEATH_EFFECTS : OVER_EFFECTS;
            waited = region.copy(WAITED, any.layer.framebuffer(), IrisLateTarget.depthTexture(target));
            boolean stencil = target.depthTexture() != 0 && target.depthStencil();
            BENEATH_EFFECTS.submitWaiting(stencil, region);
            OVER_EFFECTS.submitWaiting(stencil, region);
        }
    }

    /** Draws it over the picture as it is, before the pack has finished with it. */
    private static void drawAtOnce(List<QueuedDraw> queued, IrisFrameTarget target, Region region) {
        IrisLateTarget layer = BENEATH_EFFECTS.layer;
        if (!layer.bind(target, region.width(), region.height())) {
            return;
        }
        layer.clear();
        int sceneColor = 0;
        int sceneDepth = 0;
        if (LatePass.samplesScene(queued)) {
            // the pack's scene colour is not drawn into here, and is read as it is; its depth may be the one drawn
            // against, and then what is read is a copy
            int attached = IrisLateTarget.depthTexture(target);
            sceneColor = target.sceneColorTexture();
            sceneDepth = target.sceneDepthTexture() != 0 && target.sceneDepthTexture() != attached
                    ? target.sceneDepthTexture()
                    : LatePass.SCENE_DEPTH.copy(layer.framebuffer(), attached);
        }
        LatePass.drawInto(layer, queued, sceneColor, sceneDepth, false);
        int pack = IrisCompat.compositeFramebuffer(target);
        if (pack != 0) {
            layer.layOver(pack, region.width(), region.height(), !target.primaryIsSceneColor());
            layers++;
        }
    }

    /** Has the level's picture bent by the offsets just drawn, once it is lit and all of ours is in it. */
    static void bendPicture() {
        PackScene.Plan plan = goesOverPicture() ? PackScene.planned() : null;
        if (plan == null) {
            PackScene.drawOver(BEND, Refraction::bendFrame);
        } else {
            PackScene.drawInto(
                    BEND, picture -> Refraction.bend(picture, plan.width(), plan.height()), Refraction::bendFrame);
        }
    }

    /** The level's depth with what waited, from its lower left corner on, or 0 where nothing did. */
    static int waitedDepth() {
        return waited;
    }

    static void endFrame() {
        layersLastFrame = layers;
        layers = 0;
        forgetLevel();
        BENEATH_EFFECTS.endFrame();
        OVER_EFFECTS.endFrame();
        BEFORE_LAID.endFrame();
        LAID.endFrame();
        AFTER_PARTICLES.endFrame();
        WAITED.endFrame();
    }

    static void release() {
        forgetLevel();
        BENEATH_EFFECTS.release();
        OVER_EFFECTS.release();
        BEFORE_LAID.release();
        LAID.release();
        AFTER_PARTICLES.release();
        WAITED.release();
        GIVE_BACK.release();
        layers = 0;
        layersLastFrame = 0;
    }

    static int layersLastFrame() {
        return layersLastFrame;
    }

    /** The part of its buffers a pack draws the level into, from the lower left corner on. */
    private record Region(int width, int height) {

        static Region of(int width, int height) {
            float scale = levelScale();
            return new Region(IrisLateTarget.drawn(width, scale), IrisLateTarget.drawn(height, scale));
        }

        static Region ofLevel() {
            RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
            return of(main.width, main.height);
        }

        int copy(SceneCopy copy, int framebuffer, int depth) {
            return copy.copy(framebuffer, depth, width, height);
        }
    }

    /** What of a level lies between the same things in the picture: up to two layers, one over the other. */
    private static final class Part {

        private final int order;
        /** Over the pack's own depth, for what does not wait. */
        private final IrisLateTarget layer = new IrisLateTarget();

        private final IrisLateTarget waitingLayer = new IrisLateTarget();
        /** The depth before any of its own, for them to read. */
        private final SceneCopy depthBehind = new SceneCopy(true);

        private int behind;
        private boolean overWaiting;
        private final List<QueuedDraw> waiting = new ArrayList<>();

        private Part(int order) {
            this.order = order;
        }

        /** With the layer over that depth. */
        int copyBehind(int depth, Region region) {
            behind = region.copy(depthBehind, layer.framebuffer(), depth);
            return behind;
        }

        /**
         * Draws what of {@code queued} does not wait, and keeps the rest until {@link #submitWaiting}.
         *
         * @param overWaiting whether there is a part beneath that waits: so does all of this then, which may stand
         *                    behind it, and which reads its depth
         */
        void draw(List<QueuedDraw> queued, IrisFrameTarget target, Region region, boolean overWaiting) {
            this.overWaiting = overWaiting;
            if (overWaiting) {
                waiting.addAll(queued);
                return;
            }
            if (queued.isEmpty() || !layer.bind(target, region.width(), region.height())) {
                return;
            }
            if (behind == 0 && LatePass.samplesScene(queued)) {
                copyBehind(IrisLateTarget.depthTexture(target), region);
            }
            List<QueuedDraw> now = queued;
            if (queued.stream().anyMatch(QueuedDraw::waits)) {
                now = new ArrayList<>();
                for (QueuedDraw draw : queued) {
                    (draw.waits() || !draw.writesDepth() ? waiting : now).add(draw);
                }
            }
            if (!now.isEmpty()) {
                layer.clear();
                LatePass.drawInto(layer, now, 0, behind, true);
                submit(layer);
            }
        }

        boolean isWaiting() {
            return !waiting.isEmpty();
        }

        /** Once {@link #WAITED} is made. */
        void submitWaiting(boolean stencil, Region region) {
            if (waiting.isEmpty()
                    || !waitingLayer.bind(waited, stencil, WAITED.version(), region.width(), region.height())) {
                return;
            }
            boolean reads = waiting.stream().anyMatch(draw -> draw.material().readsSceneColor());
            PackScene.drawInto(order, picture -> drawWaiting(reads ? picture.shown() : 0, region), () -> {
                RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
                int shown = reads ? LatePass.SCENE_COLOR.copy(main.frameBufferId, main.getColorTextureId()) : 0;
                drawWaiting(shown, region);
            });
            submit(waitingLayer);
        }

        private void submit(IrisLateTarget layer) {
            PackScene.submit(order, layer.colorTexture(), PackScene.LayerAlpha.SEEN_THROUGH, () -> {
                RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
                layer.layOver(main.frameBufferId, main.width, main.height, false);
            });
            layers++;
        }

        /** @param sceneColor the picture as it shows, all it has under this layer in it */
        private void drawWaiting(int sceneColor, Region region) {
            int savedFbo = GlStateManager.getBoundFramebuffer();
            int[] savedViewport = new int[4];
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, savedViewport);
            try {
                waitingLayer.bindAgain();
                waitingLayer.clear();
                if (overWaiting && LatePass.samplesScene(waiting)) {
                    behind = region.copy(depthBehind, waitingLayer.framebuffer(), waited);
                }
                LatePass.drawInto(waitingLayer, waiting, sceneColor, behind, true);
            } finally {
                LatePass.restoreFramebuffer(savedFbo, savedViewport);
            }
        }

        void drop() {
            behind = 0;
            waiting.clear();
        }

        void endFrame() {
            layer.endFrame();
            waitingLayer.endFrame();
            depthBehind.endFrame();
        }

        void release() {
            layer.release();
            waitingLayer.release();
            depthBehind.release();
        }
    }
}
