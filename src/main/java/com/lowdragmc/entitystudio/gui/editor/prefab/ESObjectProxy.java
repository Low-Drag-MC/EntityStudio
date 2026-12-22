package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.ISceneRendering;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.SceneObject;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;

/**
 * The one LDLib2 scene object of a document's tree, its root's: the editor side of doc 17 §3'.4, where
 * {@code ESObject} is not a scene object so that entity data does not depend on an editor's scene graph. It gives the
 * tree the scene's per-frame and per-tick callbacks and draws it, once, with the walk the world uses
 * ({@link PrefabRenderWalk}): a renderer decides for itself which matrix it belongs at (a skeleton's, a joint's).
 *
 * <p>No copy of the transform: {@code ESTransform} implements LDLib2's {@code ITransform}, so the gizmo and the
 * Inspector drive the object's own.
 *
 * <p>Not one of LDLib2's interactables: a click is answered from what is drawn, by the adapter
 * ({@link PrefabSceneAdapter#click}), where a scene object's shape could only be a box round it.
 */
public class ESObjectProxy extends SceneObject implements ISceneRendering {

    private final ESObject data;
    /**
     * The adapter that put it in the scene. Asked whether this is still its root before each call: a proxy replaced
     * this frame is still walked from the scene's root list until the next frame.
     */
    @Nullable
    private PrefabSceneAdapter adapter;

    public ESObjectProxy(ESObject data) {
        this.data = data;
    }

    public ESObject data() {
        return data;
    }

    void setAdapter(@Nullable PrefabSceneAdapter adapter) {
        this.adapter = adapter;
    }

    @Override
    public void updateFrame(float partialTicks) {
        super.updateFrame(partialTicks);
        if (adapter != null && adapter.isRoot(this)) {
            // partialTicks is a position between ticks; the frame pass wants an amount of time
            adapter.updateFrame(ESFrameDriver.frameSeconds());
        }
    }

    @Override
    public void updateTick() {
        super.updateTick();
        if (adapter != null && adapter.isRoot(this)) {
            adapter.updateTick();
        }
    }

    /**
     * Overrides the interface default, which would push this object's transform before drawing. The walk's matrices
     * are already root-relative ({@code ESObject.transform().localToWorld()} includes the root's own TRS), so pushing
     * it here would apply the root transform twice.
     */
    @Override
    public void draw(PoseStack poseStack, MultiBufferSource bufferSource, float partialTicks) {
        if (adapter == null) {
            return;
        }
        if (adapter.isRoot(this)) {
            // a pass that reads the scene behind it waits for the rest, so it reads them and the viewport's blocks
            LatePass.openViewport();
            try {
                adapter.drawContent(poseStack, bufferSource);
                if (bufferSource instanceof MultiBufferSource.BufferSource source) {
                    source.endBatch();
                }
                LatePass.flushViewportBeforeParticles();
                adapter.drawParticles();
            } finally {
                LatePass.flushViewport();
            }
            // over the meshes in this order; the gizmos last, with the depth test off
            adapter.drawSelectionOutline(bufferSource);
            adapter.drawOverlay(poseStack, bufferSource);
            adapter.drawGizmos(poseStack, bufferSource, partialTicks);
            // a click waiting for this frame's pixels
            adapter.pickIfAsked(bufferSource);
        }
    }

    @Override
    public void drawInternal(PoseStack poseStack, MultiBufferSource bufferSource, float partialTicks) {}
}
