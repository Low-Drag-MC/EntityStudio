package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.util.Colors;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIBlendMode;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometry;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Draws a {@link WorldUIComponent} as a quad in the world, sampling the off-screen target {@link WorldUIs} filled at
 * the top of the frame.
 *
 * <p>A quad and a render type rather than drawing the interface straight into the world, because a {@code UIElement}
 * tree assumes a flat, axis-aligned, screen-shaped destination in three places: {@code GUIContext.enableScissor} ends
 * at {@code GuiGraphics.enableScissor}, whose rectangle is in window pixels, so under a 3D rotation every
 * {@code overflow: hidden} clip is nonsense; {@code UIVisualLayer} allocates its targets at the destination's size,
 * in a level pass the whole game frame; and several stock elements set raw {@code RenderSystem} state. Off-screen,
 * all of that keeps working, as for an editor in its own OS window. Unreal does the same for
 * {@code EWidgetSpace::World}: {@code FWidgetRenderer} into a {@code UTextureRenderTarget2D}, then a material on a
 * mesh.
 *
 * <p>Two ways to draw the quad. With no material, a vanilla render type through the text shader, which a shader pack
 * draws as it draws a name tag. With one ({@link WorldUIComponent#resolvedMaterial()}), the geometry as a mesh
 * ({@link WorldUIPanel}) drawn as a mesh renderer's section is, which samples the picture through the World UI texture
 * source.
 *
 * <p>The camera comes from the model-view matrix, not the entity dispatcher.
 * {@code EntityRenderDispatcher.cameraOrientation()} and distance from the pose's origin (vanilla's name tag) are
 * right in the level pass and wrong in the editor: LDLib2's preview ({@code WorldSceneRenderer}) has its own camera the
 * dispatcher never hears about — a {@code lookAt} in {@code RenderSystem}'s model-view, with the pose stack starting
 * at the scene origin — so a billboard faced wherever the game camera had pointed before the editor opened, and the
 * draw distance was measured from the middle of the scene. In the level pass the model-view is the camera's rotation
 * alone ({@code GameRenderer.renderLevel} hands {@code LevelRenderer} the conjugate of {@code camera.rotation()}) and
 * the pose is camera-relative; in a preview it is the {@code lookAt} and the pose is in scene space. Its inverse gives
 * the camera's rotation and position in the pose's space in both, and in the level pass that rotation is exactly
 * {@code cameraOrientation()}.
 */
@OnlyIn(Dist.CLIENT)
public final class WorldUIDrawer implements IComponentDrawer<WorldUIComponent> {

    public static final WorldUIDrawer INSTANCE = new WorldUIDrawer();

    private WorldUIDrawer() {}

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
        if (component.materialRef().isEmpty()) {
            WorldUIPanel.forget(component);
        }
        // Not a component that has stopped: the walk draws by the switches alone, and a stopped one reaching seen()
        // would be given an interface and a framebuffer that the next frame takes back, every frame it was drawn.
        if (owner == null || !component.isActive() || !WorldUIs.hasSomethingToShow(component)) {
            return;
        }
        // Nothing to draw is not a sighting: under geometry none the picture is kept up by whatever
        // samples it (renderTarget(), a material's es:world_ui), not by this.
        if (!hasSurface(component)) {
            return;
        }
        // A shader pack's shadow pass re-runs entity rendering from the sun; a panel goes into it only when it casts.
        // Drawn there, it counts as seen: its shadow is its picture's shape.
        boolean shadowPass = IrisCompat.isShadowPass();
        if (shadowPass && !component.castsShadow()) {
            return;
        }
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        try {
            poseStack.mulPose(owner.transform().localToWorld());
            Matrix4f pose = poseStack.last().pose();

            Matrix4f viewInverse = RenderSystem.getModelViewMatrix().invert(new Matrix4f());
            Vector3f eye = viewInverse.getTranslation(new Vector3f());
            // the world and the editor have culled it by distance already; a client-local placed prefab has not
            double distance = Math.sqrt(eye.distanceSquared(pose.m30(), pose.m31(), pose.m32()));
            if (context.cull() == null
                    && context.hiddenInEditor() == null
                    && !component.boundsSettings().drawnAt(distance, distance, Entity.getViewScale())) {
                return;
            }
            Quaternionf camera = shadowPass
                    // the shadow pass's view is the sun's: turned to it, a billboard's shadow would be of a panel
                    // nobody sees
                    ? new Quaternionf(
                            Minecraft.getInstance().gameRenderer.getMainCamera().rotation())
                    : viewInverse.getNormalizedRotation(new Quaternionf());
            Matrix4f shadowView = shadowPass ? IrisCompat.poseView(new Matrix4f()) : null;

            if (!component.materialRef().isEmpty()) {
                // drawn as a mesh is: the picture is the material's to sample (the World UI source), which is what
                // counts it as seen; one that has not resolved draws as an unassigned slot does
                applyFacing(component.facing(), poseStack, camera, shadowView);
                Mesh panel = WorldUIPanel.mesh(component, canvas(component));
                if (panel != null) {
                    MeshDrawing.drawWithMaterial(
                            context,
                            component,
                            panel,
                            component.resolvedMaterial(),
                            new MaterialDrawContext(
                                    VanillaDrawing.hostFor(component), owner, component.isEditorTree(), component),
                            pass -> WorldUIPanel.tinted(component, pass),
                            component.castsShadow());
                }
                return;
            }

            // Only now, after the distance test, does the interface count as seen: otherwise a UI half a kilometre
            // away is still laid out and rendered off-screen every frame, and WorldUITickMode.AUTOMATIC ("while
            // something is drawing it") can never say no.
            WorldUIs.Live live = WorldUIs.seen(component);
            if (live == null) {
                return; // first sight; it is filled at the top of the next frame
            }
            ResourceLocation texture = live.textureName();
            if (texture == null) {
                return;
            }

            applyFacing(component.facing(), poseStack, camera, shadowView);
            RenderType type = renderType(component, texture, shadowPass);
            if (!shadowPass && !component.depthTest() && (context.allowInstancing() || levelOpen)) {
                OVER_BODIES.add(
                        new Deferred(component, new Matrix4f(poseStack.last().pose()), context.bufferSource(), type));
                return;
            }
            // a pack may take what is at full light in its shadow pass for a lamp
            int light = shadowPass ? context.packedLight() & ~LevelLightVolume.PER_VERTEX : LightTexture.FULL_BRIGHT;
            emit(component, poseStack.last().pose(), context.bufferSource().getBuffer(type), light);
        } finally {
            poseStack.popPose();
        }
    }

    /** A panel drawn through everything, held for {@link #drawOverBodies}. */
    private record Deferred(WorldUIComponent component, Matrix4f pose, MultiBufferSource buffers, RenderType type) {}

    private static final List<Deferred> OVER_BODIES = new ArrayList<>();

    /**
     * From the level's sky to its entities' flush: a living entity's mounts are drawn without the batcher (they are
     * drawn in an inventory too, where nothing would flush it), but in here they are the level's, and their panels can
     * wait for its flush like the rest.
     */
    private static boolean levelOpen;

    /** The level has begun drawing; what an earlier frame left held back is dropped. */
    public static void openLevel() {
        OVER_BODIES.clear();
        levelOpen = true;
    }

    /**
     * Draws the panels with the depth test off that the pass just walked, over the bodies it has just drawn. Called
     * straight after the pass's batch is flushed (the level's at {@code AFTER_ENTITIES}, an editor viewport's when it
     * has drawn its document), under the same matrices.
     *
     * <p>Held back because the bodies are drawn at that flush, after every panel the walk drew as it went: a panel
     * through walls was through the terrain but under every body, a prompt over a car door hidden by the door it was
     * about and by the player in front of it. Ended at once rather than left in the buffer source, which would draw it
     * at whatever asks the source for another render type next.
     */
    public static void drawOverBodies() {
        levelOpen = false;
        if (OVER_BODIES.isEmpty()) {
            return;
        }
        for (Deferred each : OVER_BODIES) {
            emit(each.component(), each.pose(), each.buffers().getBuffer(each.type()), LightTexture.FULL_BRIGHT);
            if (each.buffers() instanceof MultiBufferSource.BufferSource source) {
                source.endBatch(each.type());
            }
        }
        OVER_BODIES.clear();
    }

    /**
     * The render type for a component's blend mode and depth setting. All three draw through vanilla's text shader,
     * which never shades by the normal ({@link ESRenderTypes#worldUiSolid}): an interface keeps its colour whichever
     * mode it is in, and there is one vertex format below rather than two.
     *
     * <p>Always depth-tested in a shadow pass: drawn through everything there, it would overwrite the depth of whatever
     * stands nearer the sun, and cut a hole in that one's shadow.
     */
    private static RenderType renderType(WorldUIComponent component, ResourceLocation texture, boolean shadowPass) {
        boolean depthTest = component.depthTest() || shadowPass;
        if (component.blendMode() == WorldUIBlendMode.TRANSPARENT) {
            // Pre-multiplied, because the canvas is — see ESRenderTypes#worldUiTransparent.
            return ESRenderTypes.worldUiTransparent(texture, depthTest);
        }
        // MASKED and OPAQUE are the same draw; OPAQUE differs in how its canvas was finished.
        return ESRenderTypes.worldUiSolid(texture, depthTest);
    }

    /**
     * The tint, as the vertex colour for this blend mode. Pre-multiplied for {@code TRANSPARENT}, like the canvas it
     * multiplies: left straight, a tint at half opacity would halve the alpha and leave the colour at full strength,
     * which under pre-multiplied blending is brighter, not fainter. The solid modes do not blend, so their tint stays
     * as authored.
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
     * Turns the quad to face wherever {@link WorldUIComponent#facing()} says, and leaves the basis in canvas
     * orientation: {@code +x} right, {@code +y} down, the coordinates the interface laid itself out in. A
     * {@code component} panel faces its object's front, {@code -z}.
     *
     * <p>Only {@code y} is negated. Vanilla's name tag runs {@code poseStack.mulPose(cameraOrientation());
     * poseStack.scale(0.025F, -0.025F, 0.025F)} ({@code EntityRenderer.renderNameTag}), positive on x: a camera's
     * rotation takes its local {@code +x} to its right on screen, so only the canvas counting downwards needs undoing.
     * Negating x too draws every interface mirrored, which only a screenshot with a letter in it shows.
     *
     * <p>Public, with the camera read here, for the editor's outline of the panel ({@code WorldUIGizmo}): an outline
     * turned any other way than the picture is an outline of something else.
     */
    public static void applyFacing(WorldUIComponent component, PoseStack poseStack) {
        applyFacing(
                component.facing(),
                poseStack,
                RenderSystem.getModelViewMatrix().invert(new Matrix4f()).getNormalizedRotation(new Quaternionf()),
                null);
    }

    /**
     * @param camera     the camera's rotation in the pose's space, which a billboard turns to
     * @param shadowView a shader pack's shadow view the pose has in it ({@code IrisCompat.poseView}): a
     *                   billboard is turned inside of it, as it stands in the level
     */
    static void applyFacing(
            WorldUIFacing facing, PoseStack poseStack, Quaternionf camera, @Nullable Matrix4f shadowView) {
        if (facing == WorldUIFacing.COMPONENT) {
            // the canvas faces its +z, an object its -z (doc 84): turned round, it reads from the object's front
            poseStack.mulPose(new Quaternionf().rotationY((float) Math.PI));
        } else {
            PoseStack.Pose last = poseStack.last();
            if (shadowView != null) {
                last.pose().set(new Matrix4f(shadowView).invert().mul(last.pose()));
            }
            keepPositionAndScale(last);
            if (facing == WorldUIFacing.BILLBOARD) {
                poseStack.mulPose(camera);
            } else {
                // The camera's heading alone, from its right vector rather than its forward one: a camera pitches
                // about its own right, so this stays defined looking straight down, where forward has no horizontal
                // part left.
                Vector3f right = camera.transform(new Vector3f(1f, 0f, 0f));
                poseStack.mulPose(new Quaternionf().rotationY((float) Math.atan2(-right.z, right.x)));
            }
            if (shadowView != null) {
                last.pose().set(new Matrix4f(shadowView).mul(last.pose()));
                last.normal().set(new Matrix3f(shadowView).mul(last.normal()));
            }
        }
        // One flip for all three: a canvas counts y downwards and every basis above has it up.
        poseStack.scale(1f, -1f, 1f);
    }

    /**
     * Drops the rotation the bone chain accumulated, keeping where it ended up and how big it is. The fourth column of
     * an affine chain is the position in the outermost space, so only the 3×3 part is replaced.
     *
     * <p>The scale is kept (clearing the 3×3 to identity made scaling the object grow a {@code component} panel and
     * leave a billboard as it was), as one number, the largest axis's — what Unreal's camera-facing sprite does
     * ({@code FSpriteSceneProxy}: {@code GetComponentTransform().GetMaximumAxisScale()}): a picture turned to the
     * camera has no axis of the object's left for a non-uniform scale to mean anything along.
     *
     * <p>The normal matrix goes with it. The quad never reads a normal (the text shader does not shade), but the
     * editor's outline is drawn in this basis, and vanilla's line shader widens a line across the direction its normal
     * points on screen: with the turn left in the normals, the outline's lines would be widened along themselves.
     */
    private static void keepPositionAndScale(PoseStack.Pose last) {
        Matrix4f pose = last.pose();
        Vector3f scale = pose.getScale(new Vector3f());
        pose.set3x3(new Matrix3f().scaling(Math.max(scale.x, Math.max(scale.y, scale.z))));
        // a uniform scale's normal matrix is the identity: lengths aside, it turns nothing
        last.normal().identity();
    }

    /**
     * The flat canvas the component's geometry maps, for the canvas the interface actually got:
     * {@code currentDrawWidth()}, not {@code drawWidth()}, which differ under {@code drawAtDesiredSize} — cut to the
     * request, the surface would show a slice of the picture. The editor's outline asks for the same canvas.
     */
    public static WorldUIGeometry.Canvas canvas(WorldUIComponent component) {
        return WorldUIGeometry.Canvas.of(component, component.currentDrawWidth(), component.currentDrawHeight());
    }

    /**
     * Whether the geometry has a surface to draw — {@code none}, or a mod's shape that emits nothing, has not.
     */
    private static boolean hasSurface(WorldUIComponent component) {
        boolean[] any = {false};
        component.geometry().emit(canvas(component), (x, y, z, u, v) -> any[0] = true);
        return any[0];
    }

    /**
     * Emits the component's geometry in canvas coordinates, and its back as well, reversed, for a two-sided panel that
     * faces along its object. A billboard is turned to face the camera, so its back would always be culled.
     */
    private static void emit(WorldUIComponent component, Matrix4f pose, VertexConsumer consumer, int light) {
        boolean backFace = component.twoSided() && component.facing() == WorldUIFacing.COMPONENT;
        component
                .geometry()
                .emit(canvas(component), new Quads(consumer, pose, vertexColor(component), light, backFace));
    }

    /**
     * A geometry's quads, as vertices. The winding a geometry emits is the front face ({@code es_world_ui_modes}
     * turns a one-sided panel both ways round and asserts exactly one is drawn).
     *
     * <p>{@code v} runs the other way: a framebuffer's first row of texels is the bottom of the image, while the
     * interface was laid out from the top, so a geometry's {@code v} (0 at the top of the canvas) is drawn as
     * {@code 1 - v}. Wrong, the interface draws upside down.
     */
    private static final class Quads implements WorldUIGeometry.Sink {

        private final VertexConsumer consumer;
        private final Matrix4f pose;
        private final int tint;
        private final int light;
        private final boolean backFace;
        private final float[] corners = new float[20];
        private int count;

        Quads(VertexConsumer consumer, Matrix4f pose, int tint, int light, boolean backFace) {
            this.consumer = consumer;
            this.pose = pose;
            this.tint = tint;
            this.light = light;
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
            // Full bright where it is seen: an interface that dimmed at dusk would be unreadable when a health bar
            // matters most. With the text shader's lack of shading, this is Unreal's unlit material.
            consumer.addVertex(pose, corners[at], corners[at + 1], corners[at + 2])
                    .setColor(tint)
                    .setUv(corners[at + 3], corners[at + 4])
                    .setLight(light);
        }
    }
}
