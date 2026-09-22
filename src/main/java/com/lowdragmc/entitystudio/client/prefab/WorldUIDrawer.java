package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.WorldUIBlendMode;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometryMode;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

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
 */
@OnlyIn(Dist.CLIENT)
public final class WorldUIDrawer implements IComponentDrawer<WorldUIComponent> {

    public static final WorldUIDrawer INSTANCE = new WorldUIDrawer();

    private static final float DEG_TO_RAD = (float) (Math.PI / 180.0);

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
        if (owner == null || component.template().isEmpty()) {
            return;
        }
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        try {
            poseStack.mulPose(owner.transform().localToWorld());

            // The translation of the accumulated matrix is the object position relative to the
            // camera, because that is the space the level pass hands us. So its length is the
            // distance, with nothing to look up.
            Matrix4f pose = poseStack.last().pose();
            float dx = pose.m30();
            float dy = pose.m31();
            float dz = pose.m32();
            float max = component.maxDrawDistance();
            if (dx * dx + dy * dy + dz * dz > max * max) {
                return;
            }

            // WARNING: only now does the interface count as seen - after the distance test, not
            // before. Registering the sighting first meant a UI half a kilometre away was still
            // laid out and rendered off-screen every frame, and WorldUITickMode.AUTOMATIC, whose
            // whole definition is "while something is drawing it", could never say no.
            WorldUIs.Live live = WorldUIs.seen(component);
            if (live == null) {
                return;   // first sight; it is filled at the top of the next frame
            }
            ResourceLocation texture = live.textureName();
            if (texture == null) {
                return;
            }

            applyFacing(component, poseStack, pose);
            VertexConsumer consumer = context.bufferSource().getBuffer(renderType(component, texture));
            emit(component, live, poseStack.last().pose(), consumer);
        } finally {
            poseStack.popPose();
        }
    }

    /**
     * The render type for one component blend mode and depth setting.
     *
     * <p>WARNING: <b>two vertex formats live behind this</b>. The text types are
     * {@code POSITION_COLOR_TEX_LIGHTMAP} and the entity types are {@code NEW_ENTITY}, which also
     * wants an overlay coordinate and a normal. {@link #vertex} writes both, keyed off the same
     * question, so the two can never drift apart.
     */
    private static RenderType renderType(WorldUIComponent component, ResourceLocation texture) {
        return switch (component.blendMode()) {
            // Vanilla own text types: translucent blend, and a see-through variant that is exactly
            // "ignore the depth buffer" - which is what depthTest off means here.
            case TRANSPARENT -> component.depthTest()
                    ? RenderType.text(texture)
                    : RenderType.textSeeThrough(texture);
            // A cut-out that writes depth. No-cull because a two-sided quad is the common case and
            // this mode has no separate answer for it.
            case MASKED -> RenderType.entityCutoutNoCull(texture);
            case OPAQUE -> RenderType.entitySolid(texture);
        };
    }

    /** Whether this blend mode draws through one of vanilla text types - see {@link #vertex}. */
    private static boolean isTextFormat(WorldUIComponent component) {
        return component.blendMode() == WorldUIBlendMode.TRANSPARENT;
    }

    /**
     * Turns the quad to face wherever {@link WorldUIComponent#facing()} says, and leaves the basis
     * in <b>canvas orientation</b>: {@code +x} right, {@code +y} down, so the geometry below can be
     * written in the same coordinates the interface laid itself out in.
     *
     * <p>⚠️ <b>Only {@code y} is negated, and the first draft negated {@code x} as well.</b> That
     * came from half-remembering vanilla's name tag; the line it actually runs is
     * {@code poseStack.mulPose(cameraOrientation()); poseStack.scale(0.025F, -0.025F, 0.025F)}
     * ({@code EntityRenderer.renderNameTag}) — <b>positive</b> on x. The camera quaternion is
     * {@code rotationYXZ(PI - yaw, …)}, and a half turn about y sends local {@code +x} to world
     * {@code -x}, which facing south is screen-right. So {@code +x} is already right and only the
     * canvas counting downwards needs undoing. Negating x too drew every interface <b>mirrored</b>,
     * which a screenshot shows the moment there is a letter in it and nothing else does.
     */
    private static void applyFacing(WorldUIComponent component, PoseStack poseStack, Matrix4f pose) {
        switch (component.facing()) {
            case COMPONENT -> {
                // Nothing to do but the flip below: the object's own basis is the answer.
            }
            case BILLBOARD -> {
                // Drop everything the bone chain accumulated and keep only where it ended up. The
                // fourth column of an affine chain is the position in the outermost space, so this
                // leaves a pure translation to the object.
                pose.set3x3(new Matrix3f());
                poseStack.mulPose(Minecraft.getInstance().getEntityRenderDispatcher()
                        .cameraOrientation());
            }
            case BILLBOARD_Y -> {
                pose.set3x3(new Matrix3f());
                float yaw = Minecraft.getInstance().gameRenderer.getMainCamera().getYRot();
                // The camera's own quaternion with pitch and roll dropped, so the page turns to
                // follow the viewer but never lies down.
                poseStack.mulPose(new Quaternionf().rotationYXZ(
                        (float) Math.PI - yaw * DEG_TO_RAD, 0f, 0f));
            }
        }
        // One flip for all three: a canvas counts y downwards and every basis above has it up.
        poseStack.scale(1f, -1f, 1f);
    }

    /**
     * Emits the surface in canvas coordinates.
     *
     * <p>WARNING: <b>{@code v} runs the other way.</b> A framebuffer first row of texels is the
     * bottom of the image, while the interface was laid out with the origin at the top - so the
     * canvas top edge samples {@code v = 1}. Getting this wrong draws the interface upside down,
     * which is at least the one kind of mistake a screenshot settles immediately.
     */
    private static void emit(WorldUIComponent component, WorldUIs.Live live,
                             Matrix4f pose, VertexConsumer consumer) {
        float pixelsPerBlock = component.pixelsPerBlock();
        // WARNING: the canvas the interface GOT, not the one the component asked for - they differ
        // under drawAtDesiredSize, and cutting the quad to the request would show a slice of it.
        float width = live.canvasWidth();
        float height = live.canvasHeight();
        float left = -component.pivotX() * width / pixelsPerBlock;
        float right = (width - component.pivotX() * width) / pixelsPerBlock;
        float top = -component.pivotY() * height / pixelsPerBlock;
        float bottom = (height - component.pivotY() * height) / pixelsPerBlock;

        int tint = component.tintColorAndOpacity();
        boolean textFormat = isTextFormat(component);
        // Full bright: it is an interface, and one that dimmed at dusk would be unreadable exactly
        // when a health bar matters most. The Unreal equivalent is an unlit material.
        int light = LightTexture.FULL_BRIGHT;

        int columns = component.geometryMode() == WorldUIGeometryMode.CYLINDER
                ? CYLINDER_SEGMENTS : 1;
        // Bending is about the vertical axis only - a cylinder, not a sphere - so one strip of
        // columns covers both modes and PLANE is simply the one-column case.
        float arc = (float) Math.toRadians(Mth.clamp(component.cylinderArcAngle(), 1f, 180f));
        // The radius that gives the requested arc over the panel width, so widening the panel bends
        // it further rather than flattening it.
        float radius = columns == 1 ? 0f : (right - left) / arc;

        for (int i = 0; i < columns; i++) {
            float u0 = (float) i / columns;
            float u1 = (float) (i + 1) / columns;
            float x0 = Mth.lerp(u0, left, right);
            float x1 = Mth.lerp(u1, left, right);
            float z0 = depthAt(u0, arc, radius);
            float z1 = depthAt(u1, arc, radius);
            strip(consumer, pose, x0, x1, z0, z1, top, bottom, u0, u1, tint, light, textFormat, false);
            if (component.twoSided()) {
                strip(consumer, pose, x0, x1, z0, z1, top, bottom, u0, u1, tint, light, textFormat, true);
            }
        }
    }

    /**
     * How far back a column sits on the cylinder; {@code 0} everywhere when flat.
     *
     * <p>Measured from the chord so that the panel <b>centre stays where a flat one would be</b> and
     * the ends curve away from the viewer. Bending about the middle instead would move the thing the
     * author placed, which is not what changing its shape should do.
     */
    private static float depthAt(float u, float arc, float radius) {
        if (radius == 0f) {
            return 0f;
        }
        float angle = (u - 0.5f) * arc;
        return radius * (Mth.cos(angle) - Mth.cos(arc * 0.5f));
    }

    private static void strip(VertexConsumer consumer, Matrix4f pose,
                              float x0, float x1, float z0, float z1,
                              float top, float bottom, float u0, float u1,
                              int tint, int light, boolean textFormat, boolean reversed) {
        if (reversed) {
            vertex(consumer, pose, x1, top, z1, u1, 1f, tint, light, textFormat);
            vertex(consumer, pose, x1, bottom, z1, u1, 0f, tint, light, textFormat);
            vertex(consumer, pose, x0, bottom, z0, u0, 0f, tint, light, textFormat);
            vertex(consumer, pose, x0, top, z0, u0, 1f, tint, light, textFormat);
        } else {
            vertex(consumer, pose, x0, top, z0, u0, 1f, tint, light, textFormat);
            vertex(consumer, pose, x0, bottom, z0, u0, 0f, tint, light, textFormat);
            vertex(consumer, pose, x1, bottom, z1, u1, 0f, tint, light, textFormat);
            vertex(consumer, pose, x1, top, z1, u1, 1f, tint, light, textFormat);
        }
    }

    /**
     * One vertex, in whichever format the blend mode render type wants.
     *
     * <p>WARNING: writing the wrong set of attributes is not a visual glitch, it is a buffer
     * overrun into the next vertex - vanilla builders index by the format element list. So the
     * branch is here, once, rather than at the eight call sites.
     */
    private static void vertex(VertexConsumer consumer, Matrix4f pose,
                               float x, float y, float z, float u, float v,
                               int tint, int light, boolean textFormat) {
        var builder = consumer.addVertex(pose, x, y, z)
                .setColor(tint)
                .setUv(u, v);
        if (textFormat) {
            builder.setLight(light);
        } else {
            builder.setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(light)
                    .setNormal(0f, 0f, 1f);
        }
    }
}
