package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.material.shadergraph.SceneTextures;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.iris.IrisLateTarget;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.photon.client.compat.iris.PackScene;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * The passes drawn later in the level than with their entity (design doc 77 §3.4):
 *
 * <ul>
 *   <li>under a shader pack, every pass our own programs draw ({@link DrawMaterial#ownUnderPack}), and every section the
 *       pack's cannot take (skinned with no room in the deformation pool): the pack lights the level once it has drawn
 *       it, so ours go over the lit frame, into layers of their own over the pack's depth ({@link LateUnderPack}). With
 *       them goes what the pack leaves out of a pass it draws: a glow it cannot be told of ({@link
 *       DrawMaterial#glowsLate}), and the glow and glints of one it draws with what is see-through ({@link
 *       DrawMaterial#waitsUnderPack});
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
 * pack's vertex stage is not ours, and no depth test lands one program's surface exactly on the other's. Where one has to
 * (a glint, a decal; a pass the pack drew over one of ours), our programs draw that pass's depth first ({@link
 * DrawMaterial#depthFor}).
 *
 * <p>Queued while the level is drawn ({@link #openLevel} to the flush), whoever draws the body: a studio entity, or a
 * vanilla one wearing a prefab, which vanilla's hooks draw with no word of which pass it is. An editor's viewport opens
 * a window of its own around its prefab ({@link #openViewport}), where only the passes that read the scene wait, for
 * what the viewport holds once the rest of the prefab is drawn, its particles between them as in the level. A pass that
 * {@linkplain DrawMaterial#refracts refracts} is drawn wherever it would be, and queued here once more besides, for the
 * offsets the finished picture is bent by ({@link Refraction}). A pack draws the first-person hands within the level's
 * window, and their passes wait with its own; without one Minecraft draws them after it. Those hands, an inventory doll
 * and a camera's preview draw such a pass at once: with the scene black, and a doll under a pack into the pack's own
 * buffers. Render thread.
 */
public final class LatePass {

    record QueuedDraw(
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
            Lift lift,
            int phase,
            boolean waits,
            boolean aside,
            boolean beforeParticles,
            @Nullable float[] customData,
            float depth,
            @Nullable KeptPlace inHands,
            @Nullable DrawFog fog) {

        /** Whether it is drawn among those that do, before all that blend over them. */
        boolean writesDepth() {
            return phase % PHASES == WRITE_DEPTH;
        }

        /**
         * Whether that depth is one nothing under it is sure to have left: a pack's program for what glows may leave out
         * what is nearly black.
         */
        boolean leavesDepth() {
            return writesDepth()
                    && (!lift.any() || material.standIn() != null)
                    && material.depthTest() != ShaderDescription.DepthTest.EQUAL;
        }

        /** The depth of its pass alone, in its place. */
        QueuedDraw depthAlone() {
            return new QueuedDraw(
                    data,
                    section,
                    palette,
                    deformSlot,
                    pose,
                    normal,
                    material.depthAlone(),
                    packedLight,
                    packedOverlay,
                    sortedIndices,
                    instanced,
                    lift,
                    phase,
                    waits,
                    aside,
                    beforeParticles,
                    customData,
                    depth,
                    inHands,
                    fog);
        }

        /** Whether it may be drawn along with {@code other}, over the pack's: a depth goes before what it is for. */
        boolean goesWith(QueuedDraw other) {
            return lift.equals(other.lift)
                    && material.order() == other.material.order()
                    && material.isDepthOnly() == other.material.isDepthOnly()
                    && aside == other.aside;
        }
    }

    /**
     * A section of a body to be drawn, whatever pass of it is.
     *
     * @param first      the first of its passes drawn here: the rest go with it ({@link #drawsBeforeParticles})
     * @param palette    as it is now: a mesh's bodies share one, refilled for the next before any of them is drawn here
     * @param instanced  whether it may share an instanced draw: its renderer allows it and its triangles are not sorted
     * @param customData the drawn object's custom primitive data, or null for none; copied when a pass reads it
     */
    public record Body(
            DrawMaterial first,
            MeshRenderData data,
            MeshSection section,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot deformSlot,
            PoseStack.Pose pose,
            int packedLight,
            int packedOverlay,
            int sortedIndices,
            boolean instanced,
            @Nullable float[] customData) {

        public Body {
            palette = palette == null ? null : palette.snapshot();
        }
    }

    /**
     * How much nearer than a surface, in polygon offset units, what lies over it is drawn when another program drew it:
     * vanilla's own, for a decal over a block.
     */
    public static final int STEP = 10;

    /** The same between two passes of ours, which put a vertex at the same depth. */
    private static final int OWN_STEP = 4;

    /**
     * How much nearer again, in clip space, all is drawn that goes over what the pack drew: a pack can draw what glows,
     * which stands in for ours ({@link DrawMaterial#standIn}), nearer than the rest by half as much, that way. A
     * centimetre at fifty blocks.
     */
    private static final float PAST_GLOWING = 2e-5f;

    /**
     * How far a pass is pulled over those of its section the pack drew: a polygon offset.
     *
     * @param pixels as far as the surface comes nearer over that many: a pack that smooths its edges over the frames
     *               moves all it draws by part of one, each frame another way, and nothing moves ours
     */
    public record Lift(int pixels, int units) {

        public static final Lift NONE = new Lift(0, 0);

        /**
         * That of a pass of that {@code order}, {@code last} the order of the last the pack drew: past the depth each
         * of them left, a {@link #STEP} nearer than the one under it at most and all but the first a pixel, and over the
         * passes of ours under this one.
         */
        public static Lift over(int last, int order) {
            return new Lift(last > 0 ? 2 : 1, STEP * (last + 1) + OWN_STEP * order);
        }

        /**
         * That of the depth of a pass the pack drew that goes over ours: past those of ours under it, short of those
         * over it.
         */
        public static Lift hiding(int last, int order) {
            Lift over = over(last, order);
            return new Lift(over.pixels, over.units - OWN_STEP / 2);
        }

        boolean any() {
            return units > 0;
        }

        /** Whether it is over what a pack drew, not over a pass of ours alone. */
        boolean overPack() {
            return pixels > 0;
        }
    }

    /**
     * Depth writers with nothing of their section under them here first, then the rest of ours over the pack's, then
     * what blends over both; each in pass order. Those in the hands after all of the level's, in front of which they are.
     */
    private static final int WRITE_DEPTH = 0;

    private static final int OVER_PACK = 1;
    private static final int BLEND = 2;
    /** How many the level's are drawn in, and the hands' again. */
    private static final int PHASES = 3;

    /**
     * Within a phase and a pass order, depths before the passes they are for, together what is pulled as far, then what
     * does not blend, then what blends farthest first, as the batcher orders it (doc 77 §8.15.2): of sections with as
     * many passes. Only the draws made here: the batched ones go in the batcher's order.
     */
    private static final Comparator<QueuedDraw> ORDER = Comparator.comparingInt(QueuedDraw::phase)
            .thenComparingInt(draw -> draw.material().order())
            .thenComparingInt(draw -> draw.material().isDepthOnly() ? 0 : 1)
            .thenComparing(QueuedDraw::aside)
            .thenComparingInt(draw -> draw.lift().units())
            .thenComparingDouble(draw -> draw.material().blends() ? -draw.depth() : Double.NEGATIVE_INFINITY);

    private static final List<QueuedDraw> QUEUE = new ArrayList<>();
    /** The part of the queue drawn before the particles, taken out of it. */
    private static final List<QueuedDraw> BEFORE_PARTICLES = new ArrayList<>();
    /** What is drawn into the offsets of {@link Refraction}, once the queue has been drawn. */
    private static final List<QueuedDraw> REFRACTIONS = new ArrayList<>();
    /** Whether the surface of one of those writes its own depth. */
    private static boolean refractionInDepth;
    /** The depths of what leaves none, or one too far away, for {@link #tellDepths}. */
    private static final List<QueuedDraw> DEPTHS = new ArrayList<>();

    static final SceneCopy SCENE_COLOR = new SceneCopy(false);
    static final SceneCopy SCENE_DEPTH = new SceneCopy(true);
    /** The depth as it was, and as what is drawn {@linkplain #queueAside aside} leaves it. */
    private static final SceneCopy ASIDE = new SceneCopy(true);

    /** From {@code AFTER_SKY} to the flush: the level is being drawn, its entities among it. */
    private static boolean levelOpen;
    /** From {@link #openViewport} to {@link #flushViewport}: an editor's viewport is drawing its prefab. */
    private static boolean viewportOpen;

    private static boolean flushing;
    private static Lift lift = Lift.NONE;

    /** The alpha what is being drawn is multiplied by ({@link #leftByFog}). */
    private static float faded = 1f;
    /** The projection to put back once nothing over the pack's is drawn any more, or null. */
    @Nullable
    private static Matrix4f unlifted;
    /** What the flush draws into: the main target, or a layer that goes over a pack's picture. */
    private static int framebuffer;
    /** That layer, or null. */
    @Nullable
    private static IrisLateTarget layer;

    private static boolean aside;
    /** The layer over {@link #ASIDE}, or 0 where that was not copied yet. */
    private static int asideFramebuffer;

    private static boolean overPicture;

    private static int draws;
    private static int drawsLastFrame;
    private static int batches;
    private static int batchesLastFrame;

    private LatePass() {}

    /**
     * Opens the window at {@code AFTER_SKY}: after anything drawn into a target of its own before the level (a mesh's
     * thumbnail, a world UI), before the terrain and the entities. What a frame that broke off left queued goes: it
     * holds a stretch of the deformation pool that is another body's by now.
     */
    public static void openLevel() {
        QUEUE.clear();
        BEFORE_PARTICLES.clear();
        REFRACTIONS.clear();
        refractionInDepth = false;
        DEPTHS.clear();
        LateUnderPack.forgetLevel();
        FarAsNear.forgetLevel();
        DistantTerrain.forgetLevel();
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
     * Whether the passes a section queues from {@code first} on are drawn before the particles where there is a time
     * for it: but for one that blends and reads what is behind it, the particles too. Asked of the first a section
     * queues, so the passes after it follow it there, in order, whatever their own blend.
     */
    public static boolean drawsBeforeParticles(DrawMaterial first) {
        return (viewportOpen || levelOpen) && !(first.blends() && first.samplesScene());
    }

    /**
     * Whether a section drawn with our programs whatever its materials are — skinned with no room in the deformation
     * pool — is drawn here: under a pack, while it draws the level or the hands, it has nowhere else to go.
     */
    public static boolean takesOurs() {
        return levelOpen && IrisCompat.isUsingShaderPack() && (IrisCompat.drawsLevel() || IrisCompat.drawsHands());
    }

    /**
     * Whether what is seen through a pass that {@linkplain DrawMaterial#refracts refracts} is bent where it is being
     * drawn: in the level or a viewport, not in the hands, a doll or a preview, with no picture behind them to bend.
     */
    public static boolean takesRefraction() {
        return viewportOpen || levelOpen && (!IrisCompat.isUsingShaderPack() || IrisCompat.drawsLevel());
    }

    /** Queues a section to be drawn late whole, in all its {@code passes}. */
    public static void queue(Body body, List<DrawMaterial> passes) {
        boolean overBlended = false;
        boolean waits = false;
        for (DrawMaterial pass : passes) {
            waits |= LateUnderPack.waits(pass);
            queue(body, pass, Lift.NONE, overBlended, waits);
            overBlended |= !pass.depthWrite();
        }
    }

    /**
     * Queues a pass to draw late.
     *
     * @param after whether it goes after another of its section drawn here: one under it that writes no depth and would
     *              be drawn over it, or a depth it is to be tested against; for a depth itself, true
     */
    public static void queue(Body body, DrawMaterial material, Lift lift, boolean after) {
        queue(body, material, lift, after, LateUnderPack.waits(material));
    }

    /**
     * Queues a glow over what the pack drew, or a depth for one to go by: what is pulled towards the camera so far that
     * no other thing is to go by its depth, close in front of which there may be glass. It is drawn against a copy, and
     * so are all that are queued here, of whatever body.
     */
    public static void queueAside(Body body, DrawMaterial material, Lift lift) {
        QUEUE.add(queued(body, material, lift, OVER_PACK, LateUnderPack.waits(material), true));
    }

    private static void queue(Body body, DrawMaterial material, Lift lift, boolean after, boolean waits) {
        int phase = material.depthWrite() && !after ? WRITE_DEPTH : lift.any() ? OVER_PACK : BLEND;
        QUEUE.add(queued(body, material, lift, phase, waits, false));
    }

    /**
     * Queues what a pass bends of what is seen through it ({@link Refraction}), whoever draws the pass itself. Pulled
     * towards the camera even where that is a program of ours, whose depth it might not meet exactly.
     *
     * @param last the order of the last pass of its section
     */
    public static void queueRefraction(Body body, DrawMaterial pass, int last) {
        boolean overPack = takesOurs();
        // into the pack's own depth every pass writes one, whatever it blends (DrawMaterial#applyState)
        refractionInDepth |= pass.depthWrite() || overPack && !(pass.ownUnderPack() && LateUnderPack.goesOverPicture());
        Lift lift = overPack ? Lift.over(last, pass.order()) : new Lift(0, OWN_STEP);
        REFRACTIONS.add(queued(body, pass.refraction(), lift, OVER_PACK, false, false));
    }

    /**
     * Whether, once all of the level but its particles is drawn, another mod covers what the depth has far away with
     * terrain of its own ({@link DistantTerrain}). It does not under a pack.
     */
    public static boolean takesDepths() {
        return levelOpen && DistantTerrain.now() != null && !IrisCompat.isUsingShaderPack();
    }

    /** Whether the depth a section leaves, whose {@code first} pass that is, does not keep it from being covered. */
    public static boolean needsDepth(DrawMaterial first) {
        if (first.samplesScene()) {
            // drawn after all of that, or after the bodies seen from afar were told nearer (FarAsNear)
            return !first.blends() && DrawFog.now() != null;
        }
        return !first.depthWrite();
    }

    /** Queues the depth of a section alone, for {@link #tellDepths}. */
    public static void queueDepth(Body body) {
        // before the very depth it may have left
        Lift lift = DrawFog.now() != null ? new Lift(1, STEP) : Lift.NONE;
        DEPTHS.add(queued(body, body.first().depthAlone(), lift, WRITE_DEPTH, false, false));
    }

    private static QueuedDraw queued(
            Body body, DrawMaterial material, Lift lift, int phase, boolean waits, boolean aside) {
        PoseStack.Pose pose = body.pose();
        float[] customData = body.customData();
        // the flush draws with the level's matrices, which are not the hands'
        KeptPlace inHands = IrisCompat.drawsHands() ? KeptPlace.of(pose) : null;
        return new QueuedDraw(
                body.data(),
                body.section(),
                body.palette(),
                body.deformSlot(),
                inHands != null ? inHands.pose() : new Matrix4f(pose.pose()),
                inHands != null ? inHands.normal() : new Matrix3f(pose.normal()),
                material,
                body.packedLight(),
                body.packedOverlay(),
                body.sortedIndices(),
                body.instanced() && body.sortedIndices() < 0 && inHands == null,
                lift,
                inHands != null ? PHASES + phase : phase,
                waits,
                aside,
                drawsBeforeParticles(body.first()),
                customData != null && material.customDataTexels() > 0 ? customData.clone() : null,
                InstanceBatcher.fromEye(
                        RenderSystem.getModelViewMatrix(),
                        InstanceBatcher.orthographic(),
                        pose.pose().m30(),
                        pose.pose().m31(),
                        pose.pose().m32()),
                inHands,
                DrawFog.now());
    }

    /**
     * What a pass's program is to know before it is applied, from {@code MeshDrawCall} and {@code InstanceBatcher}: a
     * layer that goes over a pack's picture is as large as the part of its buffers the pack draws into, and what is
     * read of the scene there is as large as the layer.
     */
    public static void beforeApply(ShaderInstance shader) {
        if (overPicture && layer != null && shader.SCREEN_SIZE != null) {
            shader.SCREEN_SIZE.set((float) layer.width(), (float) layer.height());
        }
    }

    /**
     * What a pass needs once its program is applied, from {@code MeshDrawCall} and {@code InstanceBatcher}: a pack
     * locks the depth and colour masks as any program not its own is applied, and with unknown shaders allowed binds
     * its own framebuffer instead (doc 77 §1 #2, #10). Both put back for the passes drawn here.
     *
     * <p>Outside the flush only the masks, for a pass of ours drawn where the pack has nothing of ours to take (a body
     * drawn into a screen): into the pack's buffers, better than not at all.
     */
    public static void afterApply(DrawMaterial material) {
        if (!flushing) {
            if (IrisCompat.isUsingShaderPack()) {
                IrisCompat.unlockDepthColorIfLocked();
            }
            return;
        }
        IrisCompat.unlockDepthColorIfLocked();
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, aside ? asideFramebuffer : framebuffer);
        material.applyState();
        if (layer != null) {
            material.applyLayerAlpha();
        }
        if (lift.any()) {
            RenderSystem.polygonOffset(-lift.pixels(), -lift.units());
        }
    }

    /**
     * Without a pack, draws the sections queued to be drawn before the particles ({@link #drawsBeforeParticles}): from
     * the level's {@code AFTER_BLOCK_ENTITIES} stage, where vanilla has drawn its terrain's opaque layers, its entities
     * and most of its block entities, and is yet to draw its translucent terrain and particles. What they read is that:
     * the items and the few block entities still in vanilla's shared buffers are not in it yet, though in front of them
     * the depth test still holds.
     *
     * <p>Under a pack whose particles do not go into the picture ours are laid over, has them hide the effects drawn
     * with the opaque world, right after this stage; what is drawn later goes by {@link #layDepths}.
     */
    public static void flushBeforeTranslucent(Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
        if (!levelOpen) {
            return;
        }
        if (IrisCompat.isUsingShaderPack()) {
            if (!QUEUE.isEmpty() && LateUnderPack.goesOverPicture()) {
                Matrix4f modelView = new Matrix4f(modelViewMatrix);
                Matrix4f projection = new Matrix4f(projectionMatrix);
                PackScene.hideEffects(
                        () -> inLevel(modelView, projection, () -> drawDepths(LateUnderPack.depths(QUEUE))));
            }
            return;
        }
        takeBeforeParticles();
        if (!BEFORE_PARTICLES.isEmpty()) {
            inLevel(
                    modelViewMatrix,
                    projectionMatrix,
                    () -> inTerrain(projectionMatrix, () -> drawIntoMain(BEFORE_PARTICLES)));
        }
    }

    /**
     * Under a pack whose particles do not go into the picture ours are laid over, has ours hide those behind them: from
     * {@code AFTER_TRIPWIRE_BLOCKS}, the last stage before the particles ({@link LateUnderPack#layDepths}).
     */
    public static void layDepths(Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
        if (levelOpen && !QUEUE.isEmpty() && IrisCompat.isUsingShaderPack() && LateUnderPack.goesOverPicture()) {
            inLevel(modelViewMatrix, projectionMatrix, () -> LateUnderPack.layDepths(QUEUE));
        }
    }

    /**
     * Where {@linkplain #takesDepths another mod} is about to cover what the level's depth has far away, tells it of
     * ours ({@link FarAsNear}, which takes it back after): from {@code AFTER_TRANSLUCENT_BLOCKS}.
     */
    public static void tellDepths(Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
        if (!takesDepths()) {
            return;
        }
        List<QueuedDraw> afar = new ArrayList<>(), others = new ArrayList<>();
        for (QueuedDraw depth : DEPTHS) {
            (depth.fog() != null ? afar : others).add(depth);
        }
        DEPTHS.clear();
        inLevel(modelViewMatrix, projectionMatrix, () -> FarAsNear.tell(intoMain(afar), intoMain(others)));
    }

    @Nullable
    private static Runnable intoMain(List<QueuedDraw> depths) {
        return depths.isEmpty()
                ? null
                : () -> {
                    Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
                    drawDepths(depths);
                };
    }

    /** Moves what is drawn before the particles out of the queue, in order. */
    private static void takeBeforeParticles() {
        int kept = 0;
        for (int i = 0; i < QUEUE.size(); i++) {
            QueuedDraw draw = QUEUE.get(i);
            if (draw.beforeParticles()) {
                BEFORE_PARTICLES.add(draw);
            } else {
                QUEUE.set(kept++, draw);
            }
        }
        QUEUE.subList(kept, QUEUE.size()).clear();
    }

    /** Draws what is left of what was queued: from the level's {@code AFTER_PARTICLES} stage, with its camera. */
    public static void flush(Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
        levelOpen = false;
        if (QUEUE.isEmpty() && REFRACTIONS.isEmpty()) {
            return;
        }
        boolean pack = IrisCompat.isUsingShaderPack();
        inLevel(modelViewMatrix, projectionMatrix, () -> {
            if (pack && LateUnderPack.goesOverPicture()) {
                // what refracts lies behind all of ours that is in the pack's depth for as long as it is
                refractLevel(true);
                LateUnderPack.giveBackDepth();
                inTerrain(projectionMatrix, () -> LateUnderPack.draw(QUEUE));
            } else if (pack) {
                inTerrain(projectionMatrix, () -> {
                    LateUnderPack.draw(QUEUE);
                    refractLevel(true);
                });
            } else {
                inTerrain(projectionMatrix, () -> {
                    drawIntoMain(QUEUE);
                    refractLevel(false);
                });
            }
        });
        QUEUE.clear();
    }

    /**
     * Draws the offsets of what refracts in the level, and bends the frame by them: now without a pack, which leaves
     * unbent what vanilla draws after this, its clouds, its weather and the hands; under one once its picture is lit
     * ({@link LateUnderPack#bendPicture}).
     */
    private static void refractLevel(boolean pack) {
        if (REFRACTIONS.isEmpty()) {
            return;
        }
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        // a pack's depth is the main target's too, the level in the corner of it that the pack draws into
        float scale = pack ? LateUnderPack.levelScale() : 1f;
        boolean drawn = drawRefractions(
                main.frameBufferId,
                main.getDepthTextureId(),
                main.width,
                main.height,
                0,
                0,
                IrisLateTarget.drawn(main.width, scale),
                IrisLateTarget.drawn(main.height, scale));
        if (drawn && pack) {
            LateUnderPack.bendPicture();
        } else if (drawn) {
            Refraction.bend(Refraction.Picture.of(main, main.getDepthTextureId()));
        }
    }

    /**
     * Draws what refracts into the offsets, with the projection now set, and empties its queue. Leaves another
     * framebuffer bound.
     *
     * @param sceneFramebuffer has {@code depth} attached, of size {@code width} and {@code height}
     * @param x                the corner and the size of the part of it the scene is drawn into
     * @return whether there is something to bend by
     */
    private static boolean drawRefractions(
            int sceneFramebuffer, int depth, int width, int height, int x, int y, int drawnWidth, int drawnHeight) {
        boolean ownDepths = refractionInDepth;
        refractionInDepth = false;
        int sceneDepth = samplesScene(REFRACTIONS) ? SCENE_DEPTH.copy(sceneFramebuffer, depth) : 0;
        framebuffer = Refraction.begin(width, height, depth, x, y, drawnWidth, drawnHeight, ownDepths);
        if (framebuffer == 0) {
            REFRACTIONS.clear();
            return false;
        }
        try {
            drawQueued(REFRACTIONS, 0, sceneDepth);
        } finally {
            Refraction.end();
        }
        return true;
    }

    static boolean samplesScene(List<QueuedDraw> queued) {
        return queued.stream().anyMatch(draw -> draw.material().samplesScene());
    }

    /** Runs what draws while the level's depth has the terrain some of it may stand in ({@link DistantTerrain}). */
    private static void inTerrain(Matrix4f projectionMatrix, Runnable drawing) {
        DistantTerrain.layAgain(projectionMatrix);
        try {
            drawing.run();
        } finally {
            DistantTerrain.takeOut();
        }
    }

    /** Runs what draws with the level's matrices, into whatever it binds, and binds back what was bound. */
    private static void inLevel(Matrix4f modelViewMatrix, Matrix4f projectionMatrix, Runnable drawing) {
        int savedFbo = GlStateManager.getBoundFramebuffer();
        int[] savedViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, savedViewport);
        Matrix4f savedProjection = RenderSystem.getProjectionMatrix();
        useMatrices(modelViewMatrix, projectionMatrix);
        try {
            drawing.run();
        } finally {
            doneWithMatrices(savedProjection);
            restoreFramebuffer(savedFbo, savedViewport);
        }
    }

    /** Draws {@code queued} into the level's frame, and empties it. */
    private static void drawIntoMain(List<QueuedDraw> queued) {
        if (queued.isEmpty()) {
            return;
        }
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        framebuffer = main.frameBufferId;
        int sceneColor = 0;
        int sceneDepth = 0;
        if (samplesScene(queued)) {
            sceneColor = SCENE_COLOR.copy(framebuffer, main.getColorTextureId());
            sceneDepth = SCENE_DEPTH.copy(framebuffer, main.getDepthTextureId());
        }
        // the main target itself, whatever the stage left bound (Fabulous! draws particles into a target of their own)
        main.bindWrite(true);
        drawQueued(queued, sceneColor, sceneDepth);
    }

    /** Draws depths alone into what is bound, a target of the window's size with a texture for its depth. */
    private static void drawDepths(List<QueuedDraw> depths) {
        framebuffer = GlStateManager.getBoundFramebuffer();
        int sceneDepth =
                samplesScene(depths) ? SCENE_DEPTH.copy(framebuffer, attachedTexture(GL30.GL_DEPTH_ATTACHMENT)) : 0;
        drawQueued(depths, 0, sceneDepth);
    }

    /**
     * Draws {@code queued} into a layer that goes over a pack's picture, with the matrices now set, and empties it.
     * Leaves the layer bound.
     *
     * @param overPicture whether it goes over what the pack is done lighting ({@link #overPicture()})
     */
    static void drawInto(
            IrisLateTarget target, List<QueuedDraw> queued, int sceneColor, int sceneDepth, boolean overPicture) {
        target.bindAgain();
        framebuffer = target.framebuffer();
        layer = target;
        LatePass.overPicture = overPicture;
        try {
            drawQueued(queued, sceneColor, sceneDepth);
        } finally {
            layer = null;
            LatePass.overPicture = false;
        }
    }

    /**
     * Whether what is being drawn goes over a pack's picture when it is lit, not into one the pack has yet to finish:
     * the pack then asks nothing more of the depth it leaves.
     */
    static boolean overPicture() {
        return overPicture;
    }

    private static void useMatrices(Matrix4f modelView, Matrix4f projection) {
        RenderSystem.getModelViewStack().pushMatrix().set(modelView);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
    }

    private static void doneWithMatrices(Matrix4f projection) {
        RenderSystem.getModelViewStack().popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
    }

    /**
     * Draws the part of what a viewport queued that goes under its particles ({@link #drawsBeforeParticles}), once the
     * rest of the prefab is drawn.
     */
    public static void flushViewportBeforeParticles() {
        if (viewportOpen) {
            takeBeforeParticles();
            drawViewport(BEFORE_PARTICLES);
        }
    }

    /** Closes the viewport's window and draws what is left of what it queued, over its particles, then bends it all. */
    public static void flushViewport() {
        if (viewportOpen) {
            viewportOpen = false;
            drawViewport(QUEUE);
            refractViewport();
        }
    }

    /**
     * Bends what is within the viewport's rectangle, and nothing outside it, by what refracts in it. Only in a target
     * whose depth is a texture and that is the size of the window, as for what reads the scene ({@link #drawViewport}).
     */
    private static void refractViewport() {
        if (REFRACTIONS.isEmpty()) {
            return;
        }
        int savedFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int color = savedFbo == 0 ? 0 : attachedTexture(GL30.GL_COLOR_ATTACHMENT0);
        int depth = savedFbo == 0 ? 0 : attachedTexture(GL30.GL_DEPTH_ATTACHMENT);
        if (color == 0 || depth == 0 || !windowSized(color)) {
            REFRACTIONS.clear();
            refractionInDepth = false;
            return;
        }
        int[] viewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        var window = Minecraft.getInstance().getWindow();
        boolean drawn;
        try {
            drawn = drawRefractions(
                    savedFbo,
                    depth,
                    window.getWidth(),
                    window.getHeight(),
                    viewport[0],
                    viewport[1],
                    viewport[2],
                    viewport[3]);
        } finally {
            restoreFramebuffer(savedFbo, viewport);
        }
        if (drawn) {
            Refraction.bend(
                    new Refraction.Picture(savedFbo, color, depth, viewport[0], viewport[1], viewport[2], viewport[3]));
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
        IrisCompat.settleBlendFunc();
        flushing = true;
        try {
            queued.sort(ORDER);
            for (int phase = 0; phase < 2 * PHASES; phase++) {
                if (phase == PHASES) {
                    asideFramebuffer = 0; // the hands go by what the level has drawn by now
                }
                drawPhase(queued, phase);
                DrawFog.set(null);
                fade(1f);
                if (lift.any()) {
                    lift(Lift.NONE);
                }
                aside(false);
            }
        } finally {
            flushing = false;
            aside = false;
            asideFramebuffer = 0;
            lift(Lift.NONE);
            DrawFog.set(null);
            fade(1f);
            SceneTextures.clear();
            queued.clear();
        }
    }

    /** The polygon offset itself is {@link #afterApply}'s to set, of each draw. */
    private static void lift(Lift now) {
        lift = now;
        if (now.any()) {
            RenderSystem.enablePolygonOffset();
        } else {
            RenderSystem.polygonOffset(0f, 0f);
            RenderSystem.disablePolygonOffset();
        }
        if (now.overPack() == (unlifted != null)) {
            return;
        }
        if (now.overPack()) {
            unlifted = RenderSystem.getProjectionMatrix();
            Matrix4f nearer = new Matrix4f(unlifted);
            RenderSystem.setProjectionMatrix(nearer.m32(nearer.m32() - PAST_GLOWING), VertexSorting.DISTANCE_TO_ORIGIN);
        } else {
            RenderSystem.setProjectionMatrix(unlifted, VertexSorting.DISTANCE_TO_ORIGIN);
            unlifted = null;
        }
    }

    /** Has the draws from here on go by the copy of the depth, or no longer; {@link #afterApply} binds what they need. */
    private static void aside(boolean now) {
        if (now == aside || layer == null) {
            return;
        }
        aside = now;
        if (now && asideFramebuffer == 0) {
            int depth = ASIDE.copy(layer.framebuffer(), layer.depthTexture(), layer.width(), layer.height());
            asideFramebuffer = layer.overCopy(depth, ASIDE.version());
        } else if (!now) {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        }
    }

    private static void drawPhase(List<QueuedDraw> queued, int phase) {
        boolean canBatch = InstanceBatcher.isAvailable();
        PoseStack scratch = new PoseStack();
        int batched = 0;
        QueuedDraw last = null;
        for (QueuedDraw draw : queued) {
            if (draw.phase() != phase) {
                continue;
            }
            if ((draw.lift().any() || lift.any()) && (last == null || !draw.goesWith(last))) {
                if (batched > 0) {
                    flushBatched();
                    batched = 0;
                }
                lift(draw.lift());
                aside(draw.aside());
            }
            float left = leftByFog(draw);
            DrawFog fog = left < 1f ? DrawFog.NONE : draw.fog();
            if (left != faded || !Objects.equals(fog, DrawFog.now())) {
                if (batched > 0) {
                    flushBatched();
                    batched = 0;
                }
                DrawFog.set(fog);
                fade(left);
            }
            last = draw;
            int counted = draw.material().isDepthOnly() ? 0 : 1;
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
                draws += counted;
                continue;
            }
            scratch.pushPose();
            scratch.last().pose().set(draw.pose());
            scratch.last().normal().set(draw.normal());
            KeptPlace inHands = draw.inHands();
            Matrix4f projection = RenderSystem.getProjectionMatrix();
            if (inHands != null) {
                useMatrices(inHands.modelView(), inHands.projection());
            }
            try {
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
                    draws += counted;
                    batches++;
                    RenderPaths.countDrawCall();
                }
            } finally {
                if (inHands != null) {
                    doneWithMatrices(projection);
                }
            }
            scratch.popPose();
        }
        if (batched > 0) {
            flushBatched();
        }
    }

    /**
     * How much is left of something seen from afar over a pack's picture, 1 for all else: it goes out of sight by its
     * alpha, a pack's sky being of another colour than the level's fog.
     */
    private static float leftByFog(QueuedDraw draw) {
        return layer == null || draw.fog() == null || draw.material().blend() != BlendMode.TRANSLUCENT
                ? 1f
                : draw.fog().leaves((float) Math.sqrt(draw.depth()));
    }

    private static void fade(float left) {
        if (left != faded) {
            faded = left;
            RenderSystem.setShaderColor(1f, 1f, 1f, left);
        }
    }

    private static void flushBatched() {
        InstanceBatcher.flush();
        batches += InstanceBatcher.drawnOrdersLastFlush().length;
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

    /** Once nothing of a level waits to be drawn any more: from its {@code AFTER_LEVEL} stage, after a pack's passes. */
    public static void endFrame() {
        drawsLastFrame = draws;
        batchesLastFrame = batches;
        draws = 0;
        batches = 0;
        SCENE_COLOR.endFrame();
        SCENE_DEPTH.endFrame();
        ASIDE.endFrame();
        LateUnderPack.endFrame();
        FarAsNear.endFrame();
        DistantTerrain.endFrame();
        Dissolve.endFrame();
        Refraction.endFrame();
    }

    /** The resources were read again, and with them the shaders of ours drawn over a whole frame. */
    static void reloadShaders() {
        IrisLateTarget.reloadShader();
        LateUnderPack.reloadShader();
        FarAsNear.reloadShaders();
        DistantTerrain.reloadShaders();
        Dissolve.reloadShaders();
        Refraction.reloadShader();
    }

    /** Passes drawn here last frame, but for the depths drawn for them ({@link DrawMaterial#depthFor}). */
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
        BEFORE_PARTICLES.clear();
        REFRACTIONS.clear();
        refractionInDepth = false;
        DEPTHS.clear();
        levelOpen = false;
        viewportOpen = false;
        flushing = false;
        lift = Lift.NONE;
        SCENE_COLOR.release();
        SCENE_DEPTH.release();
        ASIDE.release();
        LateUnderPack.release();
        FarAsNear.release();
        DistantTerrain.release();
        Dissolve.release();
        Refraction.release();
        draws = 0;
        drawsLastFrame = 0;
        batches = 0;
        batchesLastFrame = 0;
    }
}
