package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.ISceneRendering;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.SceneObject;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;

/**
 * One LDLib2 scene object standing in for one {@link ESObject} — the editor side of design doc
 * 17 §3'.4.
 *
 * <p>{@code ESObject} no longer <i>is</i> a scene object, because entity data must not depend on an
 * editor's scene graph. What is left here is what a scene object is actually for: an identity the
 * scene can look up, a parent/child graph it can walk, per-frame callbacks, and the draw.
 *
 * <p><b>It no longer carries a copy of the transform</b>, and that half went away by changing LDLib2
 * rather than by adapting to it. {@code ESTransform} implements LDLib2's {@code ITransform}, so the
 * gizmo and the Inspector drive the object's own transform; this class used to hold a shadow
 * {@code Transform} and reconcile the two every frame, in both directions, by comparing values.
 * Comparing was not a shortcut — LDLib2's world-space setters fire their change notification
 * <i>before</i> mutating, so a listener read the previous frame's value on every translate drag and
 * only on translate drags. It also had to fold a pose-driven bone's world matrix back into a local
 * TRS by hand, because a scene graph cannot express "my world matrix comes from an array" — and
 * {@code ESTransform.localToWorld()} always could.
 *
 * <p><b>Only the root proxy draws.</b> A renderer component decides for itself which matrix it
 * belongs at (a skinned mesh sits at its skeleton's, a mounted one at a joint's), so the tree is
 * drawn once, by the shared {@link PrefabRenderWalk}, from the root's pose stack — the same walk
 * the world uses. Letting each proxy draw its own object would apply the transform twice for every
 * component that is not a plain rigid mesh.
 */
public class ESObjectProxy extends SceneObject implements ISceneRendering {

    private final ESObject data;
    /** Non-null only on the tree root: the adapter that owns the mirror and drives it per frame. */
    @Nullable
    private PrefabSceneAdapter adapter;

    public ESObjectProxy(ESObject data) {
        this.data = data;
        // the scene indexes objects by transform uuid; keeping the data object's own identity is
        // what lets a saved reference still resolve after a reload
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
        if (adapter != null) {
            // partialTicks is a position between ticks; the frame pass wants an amount of time
            adapter.updateFrame(
                    com.lowdragmc.entitystudio.client.runtime.ESFrameDriver.frameSeconds());
        }
    }

    @Override
    public void updateTick() {
        super.updateTick();
        if (adapter != null) {
            adapter.updateTick();
        }
    }

    /**
     * Overrides the interface default, which would push this object's transform before drawing.
     *
     * <p>The walk's matrices are already root-relative — {@code ESObject.transform().localToWorld()}
     * includes the root's own TRS — so pushing it here would apply the root transform twice.
     */
    @Override
    public void draw(PoseStack poseStack, MultiBufferSource bufferSource, float partialTicks) {
        if (adapter == null) {
            return;
        }
        if (adapter.isRoot(this)) {
            // the whole tree's meshes, once, from here — see the class javadoc
            PrefabRenderWalk.render(data, new PrefabRenderContext(poseStack, bufferSource,
                    LightTexture.FULL_BRIGHT, false, EditorVisibility::isHidden));
        }
        // ⚠️ Gizmos are the other way round: every proxy draws its OWN object's, because a gizmo is
        // about the object it is on rather than about where a renderer wants to be. Hidden objects
        // draw none, so the eye toggle hides the helper along with the thing it helps with.
        if (!EditorVisibility.isHidden(data)) {
            poseStack.pushPose();
            // root-relative, like every other matrix here: the incoming stack is at the scene root
            // because a proxy's own transform is identity (the data's is the one that means anything)
            poseStack.mulPose(data.transform().localToWorld());
            ComponentGizmos.draw(data, new GizmoContext(poseStack, bufferSource, partialTicks,
                    adapter.isSelected(data)));
            poseStack.popPose();
        }
    }

    @Override
    public void drawInternal(PoseStack poseStack, MultiBufferSource bufferSource, float partialTicks) {
    }
}
