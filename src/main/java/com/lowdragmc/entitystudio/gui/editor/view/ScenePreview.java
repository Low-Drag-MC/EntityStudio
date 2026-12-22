package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.client.prefab.PerspectivePass;
import com.lowdragmc.entitystudio.gui.editor.prefab.OverlayContext;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scene;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/**
 * A viewport's scene, looked at through somebody else's camera — Unreal's picture in picture
 * ({@code SLevelViewport::PreviewActors}): the same world drawn again from a view a component supplies, with the game's
 * show flags rather than the editor's: a floor, the particles, every mesh of the document, and no grid, gizmos,
 * transform handles or overlays.
 *
 * <p>The floor is a block platform in a level of its own, not the viewport's: a scene filters the level it is given
 * down to its own blocks ({@code Scene.createScene} sets the level's block filter), and the viewport, which draws a
 * grid, registers none, so a window onto that level read nothing but air. The particle manager is the viewport's, so an
 * effect plays in both; this never ticks it, since the viewport does and a second tick would double particle speed.
 *
 * <p>Not interactive: it is a picture of what the component sees, and the component is what the
 * author edits to change it.
 */
public class ScenePreview extends Scene {

    /**
     * 16 blocks out each way: a camera at eye height looking level sees floor to within about 6 degrees of the horizon,
     * where 2 left a first-person picture all backdrop. Built into one cached buffer when the preview opens, so its size
     * costs then and not every frame.
     */
    private static final int FLOOR_RANGE = 17;

    private final OverlayContext viewport;
    private final Supplier<@Nullable CameraView> view;

    /**
     * @param view the camera to look through, in the viewport's space, asked for on every frame so
     *             an edit shows at once; null draws nothing
     */
    public ScenePreview(OverlayContext viewport, Supplier<@Nullable CameraView> view) {
        this.viewport = viewport;
        this.view = view;
        setRenderFacing(false);
        setRenderSelect(false);
        setIntractable(false);
        setTickWorld(false);
        TrackedDummyWorld ground = new TrackedDummyWorld();
        TrackedDummyWorld level = viewport.level();
        // before createScene, which hands the level's particle manager to the renderer
        if (level != null && level.getParticleManager() != null) {
            ground.setParticleManager(level.getParticleManager());
        }
        buildFloor(ground);
        createScene(ground).useCacheBuffer();
        setRenderedCore(
                ground.getFilledBlocks().longStream().mapToObj(BlockPos::of).toList(), null, false);
        setAfterWorldRender(scene -> drawDocument());
    }

    /** The checker platform the prefab viewport stood on before it drew a grid: y = -1, so feet at 0 rest on it. */
    private static void buildFloor(TrackedDummyWorld ground) {
        int i = 0;
        for (int x = -FLOOR_RANGE + 1; x < FLOOR_RANGE; x++) {
            for (int z = -FLOOR_RANGE + 1; z < FLOOR_RANGE; z++) {
                var state = (i++ % 2 == 0 ? Blocks.GRAY_CONCRETE : Blocks.LIGHT_GRAY_CONCRETE).defaultBlockState();
                ground.setBlockAndUpdate(new BlockPos(x, -1, z), state);
            }
        }
    }

    /** Whether the camera looks out of the body it is on (doc 67): first person, drawn as the game draws it. */
    private BooleanSupplier firstPerson = () -> false;

    /** The first-person layer's field of view, degrees. */
    private DoubleSupplier layerFov = () -> 70.0;

    /**
     * Shows the picture as the game shows a body looked out of: in first person what the body draws in the level, then
     * what it draws in the first-person layer, over a cleared depth buffer at {@code layerFov}; otherwise what it shows
     * in third person.
     */
    public ScenePreview lookingOutOfTheBody(BooleanSupplier firstPerson, DoubleSupplier layerFov) {
        this.firstPerson = firstPerson;
        this.layerFov = layerFov;
        return this;
    }

    private void drawDocument() {
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        if (!firstPerson.getAsBoolean()) {
            viewport.drawContent(new PoseStack(), buffers, PerspectivePass.THIRD_PERSON);
            buffers.endBatch();
            viewport.drawParticles();
            return;
        }
        viewport.drawContent(new PoseStack(), buffers, PerspectivePass.FIRST_PERSON_WORLD);
        buffers.endBatch();
        viewport.drawParticles();
        // The layer as the game draws its hands: the depth cleared, a projection of its own (GameRenderer
        // renderItemInHand, whose near plane is 0.05), the same view
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting sorting = RenderSystem.getVertexSorting();
        float aspect = projection.m11() / projection.m00();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.setProjectionMatrix(
                new Matrix4f().setPerspective((float) Math.toRadians(layerFov.getAsDouble()), aspect, 0.05f, 1000f),
                sorting);
        try {
            viewport.drawContent(new PoseStack(), buffers, PerspectivePass.FIRST_PERSON_LAYER);
            buffers.endBatch();
        } finally {
            RenderSystem.setProjectionMatrix(projection, sorting);
        }
    }

    @Override
    public void drawBackgroundAdditional(GUIContext guiContext) {
        var renderer = getRenderer();
        CameraView now = view.get();
        if (renderer == null || now == null) {
            return;
        }
        Vector3f eye = now.position.get(new Vector3f());
        renderer.setFov(lensFov(now));
        // the lens's own up, not the world's: it carries the roll, and keeps a camera looking straight down from
        // asking lookAt for a basis that does not exist
        renderer.setCameraLookAt(eye, now.forward(new Vector3f()).add(eye), now.up(new Vector3f()));
        super.drawBackgroundAdditional(guiContext);
    }

    /**
     * The field of view a camera renders at in this client: its own, or — where it has no opinion,
     * {@code fov == 0} — the player's setting, which is what the game falls back to as well
     * ({@code ESCameraDriver.onComputeFov} leaves the event alone).
     */
    public static float lensFov(CameraView view) {
        return lensFov(view.fov);
    }

    /** As above, for a field of view as authored. */
    public static float lensFov(float authored) {
        if (authored > 0f) {
            return authored;
        }
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft == null ? 70f : minecraft.options.fov().get();
    }

    /**
     * The shape of the picture the game draws: its window's. What a camera's frustum and preview are
     * drawn at, because a camera has no aspect of its own here — the game shows it full screen.
     */
    public static float gameAspect() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.getWindow().getHeight() <= 0) {
            return 16f / 9f;
        }
        return (float) minecraft.getWindow().getWidth() / minecraft.getWindow().getHeight();
    }
}
