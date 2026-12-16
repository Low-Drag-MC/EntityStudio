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
 * The LDLib2 scene object standing in for a document's tree, its root's: the editor side of doc 17 §3'.4.
 * {@code ESObject} is not itself a scene object, because entity data must not depend on an editor's scene graph; what
 * is here is what the scene needs of the tree: per-frame and per-tick callbacks, and the draw. The objects under the
 * root have none of their own (see {@link PrefabSceneAdapter}).
 *
 * <p>It carries no copy of the transform, and LDLib2 was changed for that rather than adapted to:
 * {@code ESTransform} implements LDLib2's {@code ITransform}, so the gizmo and the Inspector drive the object's own
 * transform. The shadow {@code Transform} this class used to reconcile every frame, both ways, had to compare values
 * (LDLib2's world-space setters notify before mutating, so a listener read the previous frame's value on translate
 * drags), and had to fold a pose-driven bone's world matrix back into a local TRS by hand, because a scene graph
 * cannot say "my world matrix comes from an array"; {@code ESTransform.localToWorld()} can.
 *
 * <p>The whole tree is drawn from here. A renderer component decides for itself which matrix it belongs at (a skinned
 * mesh at its skeleton's, a mounted one at a joint's), so the tree is drawn once by the shared {@link PrefabRenderWalk}
 * from the root's pose stack, the walk the world uses. A proxy per object drawing its own would apply the transform
 * twice for every component that is not a plain rigid mesh.
 *
 * <p>Not one of LDLib2's interactables: a click is answered from what is drawn, by the adapter
 * ({@link PrefabSceneAdapter#click}), where a scene object's shape could only be a box round it.
 */
public class ESObjectProxy extends SceneObject implements ISceneRendering {

    private final ESObject data;
    /**
     * The adapter that put it in the scene: it drives and draws the tree through it, while it is the adapter's root
     * (a document closed or replaced takes its proxy out of the scene).
     */
    @Nullable
    private PrefabSceneAdapter adapter;

    public ESObjectProxy(ESObject data) {
        this.data = data;
        // the scene indexes objects by transform uuid: the root's own rather than a fresh one each time it is shown
        transform()._setInternalID(data.uuid());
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
            // the whole tree's meshes, once, from here (see the class javadoc); a pass that reads the scene behind it
            // waits for the rest, so it reads them and the viewport's blocks
            LatePass.openViewport();
            try {
                adapter.drawContent(poseStack, bufferSource);
                if (bufferSource instanceof MultiBufferSource.BufferSource source) {
                    source.endBatch();
                }
            } finally {
                LatePass.flushViewport();
            }
            // the selected object's outline over the meshes, under what follows (PrefabSceneAdapter)
            adapter.drawSelectionOutline(bufferSource);
            // and whatever the viewport wants over them (PrefabSceneAdapter.setOverlay)
            adapter.drawOverlay(poseStack, bufferSource);
            // and every gizmo in the tree, last and with the depth test off, not each proxy its own: see
            // PrefabSceneAdapter.drawGizmos
            adapter.drawGizmos(poseStack, bufferSource, partialTicks);
            // a click waiting for this frame's pixels
            adapter.pickIfAsked(bufferSource);
        }
    }

    @Override
    public void drawInternal(PoseStack poseStack, MultiBufferSource bufferSource, float partialTicks) {}
}
