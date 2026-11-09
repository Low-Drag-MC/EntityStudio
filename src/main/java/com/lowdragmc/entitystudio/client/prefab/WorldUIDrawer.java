package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.core.util.Colors;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIBlendMode;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometry;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Draws a {@link WorldUIComponent} as a quad in the world, sampling the off-screen target
 * {@link WorldUIs} filled at the top of the frame.
 *
 * <h2>Why a quad and a render type, rather than drawing the interface straight into the world</h2>
 *
 * <p>Because a {@code UIElement} tree expects to be drawn into a flat, axis-aligned, screen-shaped
 * destination and three separate things in it assume so. {@code GUIContext.enableScissor} ends at
 * {@code GuiGraphics.enableScissor}, whose rectangle is in <b>window pixels</b> — the moment the
 * tree is under a 3D rotation, every {@code overflow: hidden} clip is nonsense. {@code UIVisualLayer}
 * allocates its targets at the destination's size, which in a level pass is the whole game frame.
 * And several stock elements set raw {@code RenderSystem} state. Rendering off-screen first means
 * all of that keeps working unchanged, because it is the same path an editor in its own OS window
 * already takes every frame.
 *
 * <p>It is also what Unreal does for {@code EWidgetSpace::World}: {@code FWidgetRenderer} into a
 * {@code UTextureRenderTarget2D}, then a material on a mesh.
 *
 * <h2>⚠️ Where the camera is comes from the model-view matrix, not from the entity dispatcher</h2>
 *
 * <p>This read {@code EntityRenderDispatcher.cameraOrientation()} and measured distance from the
 * pose's origin, which is what vanilla's name tag does and is right in the level pass — and wrong in
 * the editor. LDLib2's preview ({@code WorldSceneRenderer}) has a camera of its own that the
 * dispatcher never hears about: it puts a {@code lookAt} into {@code RenderSystem}'s model-view and
 * starts the pose stack at the scene origin. So a billboard in the preview turned to face wherever
 * the <i>game</i> camera happened to be pointing before the editor opened, and the draw distance was
 * measured from the middle of the scene rather than from the eye.
 *
 * <p>The model-view is where both passes keep the truth. In the level pass it is the camera's
 * rotation and nothing else ({@code GameRenderer.renderLevel} hands {@code LevelRenderer} the
 * conjugate of {@code camera.rotation()}), and the pose is camera-relative; in a preview it is the
 * {@code lookAt}, and the pose is in scene space. Its inverse therefore gives the camera's rotation
 * and position in whatever space the pose is in, in both — and in the level pass the rotation it
 * gives is exactly {@code cameraOrientation()}, so nothing there moved.
 */
@OnlyIn(Dist.CLIENT)
public final class WorldUIDrawer implements IComponentDrawer<WorldUIComponent> {

    public static final WorldUIDrawer INSTANCE = new WorldUIDrawer();

    private WorldUIDrawer() {
    }

    /**
     * A ball round its object reaching the canvas's farthest corner from the pivot, half again for a curved geometry:
     * however it faces, the canvas is in it. Drawn at its interface's desired size, it cannot say how big.
     */
    @Override
    public boolean bounds(WorldUIComponent component, RenderBox out) {
        var owner = component.owner();
        if (component.drawAtDesiredSize()) {
            return false;
        }
        if (owner != null) {
            float ppb = Math.max(1e-3f, component.pixelsPerBlock());
            float w = component.drawWidth() / ppb * Math.max(component.pivotX(), 1 - component.pivotX());
            float h = component.drawHeight() / ppb * Math.max(component.pivotY(), 1 - component.pivotY());
            out.addBall(owner.transform().localToWorld(), 0, 0, 0, 1.5f * (float) Math.hypot(w, h));
        }
        return true;
    }

    @Override
    public void draw(WorldUIComponent component, PrefabRenderContext context) {
        var owner = component.owner();
        // ⚠️ Not a component that has stopped. The walk draws by the switches alone, and a stopped
        // one reaching seen() would be given an interface and a framebuffer that the next frame
        // takes back — and again, every frame it was drawn.
        if (owner == null || !component.isActive() || !WorldUIs.hasSomethingToShow(component)) {
            return;
        }
        // Nothing to draw is not a sighting: under geometry none the picture is kept up by whatever
        // samples it (renderTarget(), a material's es:world_ui), not by this.
        if (!hasSurface(component)) {
            return;
        }
        // Not into a shader pack's shadow map. The pass re-runs entity rendering from the sun, so
        // without this a health bar would cast a rectangle on the ground — turned to face the sun,
        // since its orientation comes from the model-view — and every UI the player cannot see
        // would still count as seen and keep redrawing. IrisDrawCall skips the pass the same way.
        if (IrisCompat.isShadowPass()) {
            return;
        }
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        try {
            poseStack.mulPose(owner.transform().localToWorld());
            Matrix4f pose = poseStack.last().pose();

            Matrix4f viewInverse = RenderSystem.getModelViewMatrix().invert(new Matrix4f());
            Vector3f eye = viewInverse.getTranslation(new Vector3f());
            // the world and the editor's views have held it to its draw distances already, as every renderer
            // (RenderBounds.drawn / drawnInEditor); anything else — a prefab placed on this client alone — is measured
            // here, from the eye of the view
            double distance = Math.sqrt(eye.distanceSquared(pose.m30(), pose.m31(), pose.m32()));
            if (context.cull() == null && context.hiddenInEditor() == null
                    && !component.boundsSettings().drawnAt(distance, distance, 1)) {
                return;
            }

            // ⚠️ Only now does the interface count as seen — after the distance test, not before.
            // Registering the sighting first meant a UI half a kilometre away was still laid out and
            // rendered off-screen every frame, and WorldUITickMode.AUTOMATIC, whose whole definition
            // is "while something is drawing it", could never say no.
            WorldUIs.Live live = WorldUIs.seen(component);
            if (live == null) {
                return;   // first sight; it is filled at the top of the next frame
            }
            ResourceLocation texture = live.textureName();
            if (texture == null) {
                return;
            }

            applyFacing(component, poseStack, viewInverse);
            VertexConsumer consumer = context.bufferSource().getBuffer(renderType(component, texture));
            emit(component, poseStack.last().pose(), consumer);
        } finally {
            poseStack.popPose();
        }
    }

    /**
     * The render type for a component's blend mode and depth setting.
     *
     * <p>All three draw through vanilla's <b>text shader</b>, which never shades by the normal — see
     * {@link ESRenderTypes#worldUiSolid}. That is what keeps an interface the same colour whichever
     * mode it is in, and it is why there is one vertex format below rather than two.
     */
    private static RenderType renderType(WorldUIComponent component, ResourceLocation texture) {
        if (component.blendMode() == WorldUIBlendMode.TRANSPARENT) {
            // Pre-multiplied, because the canvas is — see ESRenderTypes#worldUiTransparent.
            return ESRenderTypes.worldUiTransparent(texture, component.depthTest());
        }
        // MASKED and OPAQUE are the same draw; OPAQUE differs in how its canvas was finished.
        return ESRenderTypes.worldUiSolid(texture, component.depthTest());
    }

    /**
     * The tint, as the vertex colour for this blend mode.
     *
     * <p>⚠️ Pre-multiplied for {@code TRANSPARENT}, like the canvas it multiplies: its colour is
     * scaled by its own alpha too. Left straight, a tint at half opacity would halve the alpha and
     * leave the colour at full strength — which under pre-multiplied blending is brighter, not
     * fainter. The two solid modes do not blend, so their tint stays as authored.
     */
    private static int vertexColor(WorldUIComponent component) {
        Vector4f tint = component.tintColorAndOpacity().toVector4f();
        if (component.blendMode() != WorldUIBlendMode.TRANSPARENT) {
            return Colors.argb(tint);
        }
        float a = Math.max(0f, Math.min(1f, tint.w));
        return Colors.argb(Math.min(tint.x, 1f) * a, Math.min(tint.y, 1f) * a, Math.min(tint.z, 1f) * a, a);
    }

    /**
     * Turns the quad to face wherever {@link WorldUIComponent#facing()} says, and leaves the basis
     * in <b>canvas orientation</b>: {@code +x} right, {@code +y} down, so the geometry below can be
     * written in the same coordinates the interface laid itself out in.
     *
     * <p>⚠️ <b>Only {@code y} is negated, and the first draft negated {@code x} as well.</b> That
     * came from half-remembering vanilla's name tag; the line it actually runs is
     * {@code poseStack.mulPose(cameraOrientation()); poseStack.scale(0.025F, -0.025F, 0.025F)}
     * ({@code EntityRenderer.renderNameTag}) — <b>positive</b> on x. A camera's rotation takes its
     * local {@code +x} to its right on screen, so only the canvas counting downwards needs undoing.
     * Negating x too drew every interface <b>mirrored</b>, which a screenshot shows the moment there
     * is a letter in it and nothing else does.
     *
     * <p>Public, with the camera read here, for the editor's outline of the panel
     * ({@code WorldUIGizmo}): an outline turned any other way than the picture is an outline of
     * something else.
     */
    public static void applyFacing(WorldUIComponent component, PoseStack poseStack) {
        applyFacing(component, poseStack, RenderSystem.getModelViewMatrix().invert(new Matrix4f()));
    }

    private static void applyFacing(WorldUIComponent component, PoseStack poseStack, Matrix4f viewInverse) {
        switch (component.facing()) {
            case COMPONENT -> {
                // Nothing to do but the flip below: the object's own basis is the answer.
            }
            case BILLBOARD -> {
                keepPositionAndScale(poseStack.last());
                poseStack.mulPose(viewInverse.getNormalizedRotation(new Quaternionf()));
            }
            case BILLBOARD_Y -> {
                keepPositionAndScale(poseStack.last());
                // The camera's heading alone. Taken from its right vector rather than its forward
                // one, because a camera turns about its own right to pitch — so this stays defined
                // looking straight down, where the forward vector has no horizontal part left.
                Vector3f right = viewInverse.transformDirection(new Vector3f(1f, 0f, 0f));
                poseStack.mulPose(new Quaternionf().rotationY((float) Math.atan2(-right.z, right.x)));
            }
        }
        // One flip for all three: a canvas counts y downwards and every basis above has it up.
        poseStack.scale(1f, -1f, 1f);
    }

    /**
     * Drops the rotation the bone chain accumulated, keeping where it ended up and how big it is.
     * The fourth column of an affine chain is the position in the outermost space, so only the
     * 3×3 part has to be replaced.
     *
     * <p>⚠️ <b>The scale is kept</b>, and the first version did not keep it: it cleared the 3×3 to
     * identity, so scaling the object grew a {@code component} panel and left a billboard exactly as
     * it was. One number, the largest axis's — what Unreal's camera-facing sprite does
     * ({@code FSpriteSceneProxy}: {@code GetComponentTransform().GetMaximumAxisScale()}), because a
     * picture turned to the camera has no axis of the object's left for a non-uniform scale to mean
     * anything along.
     *
     * <p>⚠️ <b>The normal matrix goes with it.</b> The quad never reads a normal (the text shader does
     * not shade), so leaving the chain's rotation in it would be invisible here — but the editor's
     * outline is drawn in this basis, and vanilla's line shader widens a line across the direction
     * its <i>normal</i> points on screen. On a turned object the turn would stay in the normals after
     * it had left the positions, and the outline's lines would be widened along themselves.
     */
    private static void keepPositionAndScale(PoseStack.Pose last) {
        Matrix4f pose = last.pose();
        Vector3f scale = pose.getScale(new Vector3f());
        pose.set3x3(new Matrix3f().scaling(Math.max(scale.x, Math.max(scale.y, scale.z))));
        // a uniform scale's normal matrix is the identity: lengths aside, it turns nothing
        last.normal().identity();
    }

    /**
     * The flat canvas the component's geometry maps, for the canvas the interface actually got.
     *
     * <p>⚠️ {@code currentDrawWidth()}, not {@code drawWidth()}: they differ under
     * {@code drawAtDesiredSize}, and cutting the surface to the request would show a slice of the
     * picture. The editor's outline asks for the same canvas, so it is where the picture is.
     */
    public static WorldUIGeometry.Canvas canvas(WorldUIComponent component) {
        return WorldUIGeometry.Canvas.of(component, component.currentDrawWidth(), component.currentDrawHeight());
    }

    /** Whether the geometry has a surface to draw — {@code none}, or a mod's shape that emits nothing, has not. */
    private static boolean hasSurface(WorldUIComponent component) {
        boolean[] any = {false};
        component.geometry().emit(canvas(component), (x, y, z, u, v) -> any[0] = true);
        return any[0];
    }

    /**
     * Emits the component's geometry in canvas coordinates — and its back as well, reversed, for a
     * two-sided panel that faces along its object. A billboard is turned to face the camera, so its
     * back would be culled every frame without fail.
     */
    private static void emit(WorldUIComponent component, Matrix4f pose, VertexConsumer consumer) {
        boolean backFace = component.twoSided() && component.facing() == WorldUIFacing.COMPONENT;
        component.geometry().emit(canvas(component), new Quads(consumer, pose, vertexColor(component), backFace));
    }

    /**
     * A geometry's quads, as vertices. The winding a geometry emits is the front face —
     * {@code es_world_ui_modes} turns a one-sided panel both ways round and asserts exactly one of
     * them is drawn.
     *
     * <p>⚠️ <b>{@code v} runs the other way.</b> A framebuffer's first row of texels is the bottom of
     * the image, while the interface was laid out from the top — so a geometry's {@code v} (0 at the
     * top of the canvas) is drawn as {@code 1 - v}. Getting this wrong draws the interface upside
     * down.
     */
    private static final class Quads implements WorldUIGeometry.Sink {

        private final VertexConsumer consumer;
        private final Matrix4f pose;
        private final int tint;
        private final boolean backFace;
        private final float[] corners = new float[20];
        private int count;

        Quads(VertexConsumer consumer, Matrix4f pose, int tint, boolean backFace) {
            this.consumer = consumer;
            this.pose = pose;
            this.tint = tint;
            this.backFace = backFace;
        }

        @Override
        public void vertex(float x, float y, float z, float u, float v) {
            int at = count * 5;
            corners[at] = x;
            corners[at + 1] = y;
            corners[at + 2] = z;
            corners[at + 3] = u;
            corners[at + 4] = 1f - v;
            if (++count < 4) {
                return;
            }
            count = 0;
            for (int i = 0; i < 4; i++) {
                put(i);
            }
            if (backFace) {
                for (int i = 3; i >= 0; i--) {
                    put(i);
                }
            }
        }

        private void put(int corner) {
            int at = corner * 5;
            // Full bright: it is an interface, and one that dimmed at dusk would be unreadable exactly
            // when a health bar matters most. With the text shader's lack of shading, this is
            // Unreal's unlit material.
            consumer.addVertex(pose, corners[at], corners[at + 1], corners[at + 2])
                    .setColor(tint)
                    .setUv(corners[at + 3], corners[at + 4])
                    .setLight(LightTexture.FULL_BRIGHT);
        }
    }
}
