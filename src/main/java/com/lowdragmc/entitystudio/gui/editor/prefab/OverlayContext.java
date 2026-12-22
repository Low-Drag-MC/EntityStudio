package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.PerspectivePass;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;

/**
 * The viewport an {@link IComponentOverlay} is shown in: what it may need to show the same scene again, from somewhere
 * else.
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
     * Draws the document as one perspective's pass sees it (doc 67): nothing the editor draws for the author (no
     * gizmos, no overlays, no transform handles), and only what the game shows in that pass. What a camera would see of
     * it.
     */
    public void drawContent(PoseStack poseStack, MultiBufferSource buffers, PerspectivePass pass) {
        content.drawContent(poseStack, buffers, pass);
    }

    /**
     * Draws the particles the scene being drawn asked for; after the meshes, which a particle that writes no depth
     * would be painted over by.
     */
    public void drawParticles() {
        content.drawParticles();
    }

    /** How tall the viewport is, in UI units — what an overlay sizes itself against the first time. */
    public float viewportHeight() {
        return viewport.scene.getSizeHeight();
    }
}
