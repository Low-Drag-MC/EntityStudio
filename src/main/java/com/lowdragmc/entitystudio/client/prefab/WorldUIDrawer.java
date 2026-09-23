package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIBlendMode;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometryMode;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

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

    /**
     * Columns a cylindrical panel is cut into.
     *
     * <p>Sixteen is where the silhouette of a 180-degree bend stops reading as faceted at the
     * distance a world UI is looked at; there is no gain past it, and every column is four vertices
     * on every UI on screen.
     */
    private static final int CYLINDER_SEGMENTS = 16;

    private WorldUIDrawer() {
    }

    @Override
    public void draw(WorldUIComponent component, PrefabRenderContext context) {
        var owner = component.owner();
        // ⚠️ Not a component that has stopped. The walk draws by the switches alone, and a stopped
        // one reaching seen() would be given an interface and a framebuffer that the next frame
        // takes back — and again, every frame it was drawn.
        if (owner == null || !component.isActive() || component.template().isEmpty()) {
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
            float max = component.maxDrawDistance();
            if (eye.distanceSquared(pose.m30(), pose.m31(), pose.m32()) > max * max) {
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

            applyFacing(component, poseStack, pose, viewInverse);
            VertexConsumer consumer = context.bufferSource().getBuffer(renderType(component, texture));
            emit(component, live, poseStack.last().pose(), consumer);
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
        int tint = component.tintColorAndOpacity();
        if (component.blendMode() != WorldUIBlendMode.TRANSPARENT) {
            return tint;
        }
        int a = (tint >>> 24) & 0xFF;
        int r = ((tint >> 16) & 0xFF) * a / 255;
        int g = ((tint >> 8) & 0xFF) * a / 255;
        int b = (tint & 0xFF) * a / 255;
        return (a << 24) | (r << 16) | (g << 8) | b;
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
     */
    private static void applyFacing(WorldUIComponent component, PoseStack poseStack, Matrix4f pose,
                                    Matrix4f viewInverse) {
        switch (component.facing()) {
            case COMPONENT -> {
                // Nothing to do but the flip below: the object's own basis is the answer.
            }
            case BILLBOARD -> {
                // Drop everything the bone chain accumulated and keep only where it ended up. The
                // fourth column of an affine chain is the position in the outermost space, so this
                // leaves a pure translation to the object.
                pose.set3x3(new Matrix3f());
                poseStack.mulPose(viewInverse.getNormalizedRotation(new Quaternionf()));
            }
            case BILLBOARD_Y -> {
                pose.set3x3(new Matrix3f());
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
     * Emits the surface in canvas coordinates.
     *
     * <p>⚠️ <b>{@code v} runs the other way.</b> A framebuffer's first row of texels is the bottom of
     * the image, while the interface was laid out with the origin at the top — so the canvas's top
     * edge samples {@code v = 1}. Getting this wrong draws the interface upside down, which is at
     * least the one kind of mistake a screenshot settles immediately.
     */
    private static void emit(WorldUIComponent component, WorldUIs.Live live,
                             Matrix4f pose, VertexConsumer consumer) {
        float pixelsPerBlock = component.pixelsPerBlock();
        // ⚠️ The canvas the interface got, not the one the component asked for — they differ under
        // drawAtDesiredSize, and cutting the quad to the request would show a slice of the picture.
        float width = live.canvasWidth();
        float height = live.canvasHeight();
        float left = -component.pivotX() * width / pixelsPerBlock;
        float right = (width - component.pivotX() * width) / pixelsPerBlock;
        float top = -component.pivotY() * height / pixelsPerBlock;
        float bottom = (height - component.pivotY() * height) / pixelsPerBlock;

        int tint = vertexColor(component);
        // Full bright: it is an interface, and one that dimmed at dusk would be unreadable exactly
        // when a health bar matters most. With the text shader's lack of shading, this is Unreal's
        // unlit material.
        int light = LightTexture.FULL_BRIGHT;
        // Only a panel that faces where its object points can be seen from behind. A billboard is
        // turned to face the camera, so its back strip would be culled every frame without fail.
        boolean backFace = component.twoSided() && component.facing() == WorldUIFacing.COMPONENT;

        if (component.geometryMode() != WorldUIGeometryMode.CYLINDER) {
            strip(consumer, pose, left, right, 0f, 0f, top, bottom, 0f, 1f, tint, light, false);
            if (backFace) {
                strip(consumer, pose, left, right, 0f, 0f, top, bottom, 0f, 1f, tint, light, true);
            }
            return;
        }

        // ⚠️ A real arc, which the first version was not: it spaced the columns evenly across the
        // flat width and only pushed them in depth, so the panel stayed as wide as a flat one and was
        // stretched towards its ends — and it bent the wrong way, the middle towards the viewer.
        // Unreal (UWidgetComponent, the cylinder in its scene proxy): X = R·cos(a) − apothem,
        // Y = R·sin(a), negated — the ends stay on the object's plane and the middle recedes, so
        // the panel wraps round whoever is in front of it.
        float arc = (float) Math.toRadians(Mth.clamp(component.cylinderArcAngle(), 1f, 180f));
        // The radius whose arc is as long as the panel is wide, so the interface is not stretched
        // and a wider panel bends further rather than flattening out.
        float radius = (right - left) / arc;
        float apothem = radius * Mth.cos(arc * 0.5f);
        float middle = (left + right) * 0.5f;
        for (int i = 0; i < CYLINDER_SEGMENTS; i++) {
            float u0 = (float) i / CYLINDER_SEGMENTS;
            float u1 = (float) (i + 1) / CYLINDER_SEGMENTS;
            float a0 = (u0 - 0.5f) * arc;
            float a1 = (u1 - 0.5f) * arc;
            // +z is the side the panel faces (the viewer's, for a billboard), so receding is -z.
            float x0 = middle + radius * Mth.sin(a0);
            float x1 = middle + radius * Mth.sin(a1);
            float z0 = -(radius * Mth.cos(a0) - apothem);
            float z1 = -(radius * Mth.cos(a1) - apothem);
            strip(consumer, pose, x0, x1, z0, z1, top, bottom, u0, u1, tint, light, false);
            if (backFace) {
                strip(consumer, pose, x0, x1, z0, z1, top, bottom, u0, u1, tint, light, true);
            }
        }
    }

    /**
     * One column, as a quad. The first winding is the front face — {@code es_world_ui_modes} turns a
     * one-sided panel both ways round and asserts exactly one of them is drawn.
     */
    private static void strip(VertexConsumer consumer, Matrix4f pose,
                              float x0, float x1, float z0, float z1,
                              float top, float bottom, float u0, float u1,
                              int tint, int light, boolean reversed) {
        if (reversed) {
            vertex(consumer, pose, x1, top, z1, u1, 1f, tint, light);
            vertex(consumer, pose, x1, bottom, z1, u1, 0f, tint, light);
            vertex(consumer, pose, x0, bottom, z0, u0, 0f, tint, light);
            vertex(consumer, pose, x0, top, z0, u0, 1f, tint, light);
        } else {
            vertex(consumer, pose, x0, top, z0, u0, 1f, tint, light);
            vertex(consumer, pose, x0, bottom, z0, u0, 0f, tint, light);
            vertex(consumer, pose, x1, bottom, z1, u1, 0f, tint, light);
            vertex(consumer, pose, x1, top, z1, u1, 1f, tint, light);
        }
    }

    private static void vertex(VertexConsumer consumer, Matrix4f pose,
                               float x, float y, float z, float u, float v, int tint, int light) {
        consumer.addVertex(pose, x, y, z)
                .setColor(tint)
                .setUv(u, v)
                .setLight(light);
    }
}
