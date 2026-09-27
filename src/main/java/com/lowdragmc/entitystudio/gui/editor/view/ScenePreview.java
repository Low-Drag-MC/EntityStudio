package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.prefab.OverlayContext;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scene;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.function.Supplier;

/**
 * <b>A viewport's scene, looked at through somebody else's camera</b> — Unreal's picture in picture
 * ({@code SLevelViewport::PreviewActors}): the same world drawn again from a view a component
 * supplies, with the game's show flags rather than the editor's.
 *
 * <p>So it draws what the game would — the floor, the particles, every mesh of the document — and
 * none of what the editor adds for the author: no gizmos, no transform handles, no overlays.
 *
 * <h2>Its own window onto the same level</h2>
 *
 * <p>A scene filters the blocks of the level it is given and keeps its own compiled copy of them, so
 * it is handed a {@link TrackedDummyWorld} wrapped round the viewport's rather than the viewport's
 * itself: the level behind it is shared, the filter and the buffers are its own. ⚠️ It never ticks
 * that level — the viewport does, and a second tick would run every particle in it at double speed.
 *
 * <p>Not interactive: it is a picture of what the component sees, and the component is what the
 * author edits to change it.
 */
public class ScenePreview extends Scene {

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
        TrackedDummyWorld level = viewport.level();
        if (level != null) {
            TrackedDummyWorld window = new TrackedDummyWorld(level);
            // ⚠️ Before createScene, which hands the level's particle manager to the renderer and
            // then back to the level behind it: a new level brings an empty manager of its own, and
            // that would have been handed to the viewport's level in place of the one it plays into.
            window.setParticleManager(level.getParticleManager());
            createScene(window).useCacheBuffer();
            setRenderedCore(level.getFilledBlocks().longStream().mapToObj(BlockPos::of).toList(),
                    null, false);
        }
        setAfterWorldRender(scene -> drawDocument());
    }

    private void drawDocument() {
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        viewport.drawContent(new PoseStack(), buffers);
        buffers.endBatch();
    }

    @Override
    public void drawBackgroundAdditional(GUIContext guiContext) {
        var renderer = getRenderer();
        CameraView now = view.get();
        if (renderer == null || now == null) {
            return;
        }
        Vector3f eye = new Vector3f((float) now.position.x, (float) now.position.y, (float) now.position.z);
        renderer.setFov(lensFov(now));
        // ⚠️ The lens's own up, not the world's: that is what carries its roll, and it also keeps a
        // camera looking straight down from asking lookAt for a basis that does not exist.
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
