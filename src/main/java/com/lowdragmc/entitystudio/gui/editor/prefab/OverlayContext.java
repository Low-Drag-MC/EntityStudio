package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The viewport an {@link IComponentOverlay} is shown in</b> — what it may need to show the same
 * scene again, from somewhere else.
 *
 * @param viewport the scene editor the overlay sits over
 * @param content  the document it shows, and how the viewport draws it
 */
public record OverlayContext(SceneEditor viewport, PrefabSceneAdapter content) {

    /** The world the viewport draws: its floor, and the particles anything in it has emitted. */
    @Nullable
    public TrackedDummyWorld level() {
        return viewport.scene.getDummyWorld();
    }

    /**
     * Draws the document the way the viewport does — every mesh, and nothing the editor draws for
     * the author: no gizmos, no overlays, no transform handles. What a camera would see of it.
     */
    public void drawContent(PoseStack poseStack, MultiBufferSource buffers) {
        content.drawContent(poseStack, buffers);
    }

    /** How tall the viewport is, in UI units — what an overlay scales itself against. */
    public float viewportHeight() {
        return viewport.scene.getSizeHeight();
    }

    /** And how wide — what an overlay has to fit inside. */
    public float viewportWidth() {
        return viewport.scene.getSizeWidth();
    }
}
