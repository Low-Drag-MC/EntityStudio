package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.ISceneInteractable;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.ISceneRendering;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.SceneObject;
import com.lowdragmc.lowdraglib2.math.Ray;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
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
public class ESObjectProxy extends SceneObject implements ISceneRendering, ISceneInteractable {

    private final ESObject data;
    /**
     * The adapter that owns the mirror. Every proxy has it (picking and selection ask it which
     * object is selected), but <b>only the root drives the tree</b> through it — the scene calls
     * {@link #updateFrame}/{@link #updateTick} on every object of the tree
     * ({@code ISceneObject.executeAll} recurses), so a pump that ran from each proxy would advance
     * one document's animation once per mirrored object per frame.
     */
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
        if (adapter != null && adapter.isRoot(this)) {
            // partialTicks is a position between ticks; the frame pass wants an amount of time
            adapter.updateFrame(
                    com.lowdragmc.entitystudio.client.runtime.ESFrameDriver.frameSeconds());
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
            // and whatever the viewport wants over them — see PrefabSceneAdapter.setOverlay
            adapter.drawOverlay(poseStack, bufferSource);
            // ⚠️ …and every gizmo in the tree, last and with the depth test off. It used to be each
            // proxy drawing its own object's, which reads better and cannot work: the outlines went
            // into the pass's ordinary line batch and were hidden by the very mesh they describe.
            adapter.drawGizmos(poseStack, bufferSource, partialTicks);
        }
    }

    @Override
    public void drawInternal(PoseStack poseStack, MultiBufferSource bufferSource, float partialTicks) {
    }

    // ---- picking ----

    /**
     * What a click has to hit to select this object, <b>in scene space</b>.
     *
     * <p>⚠️ Moved here rather than left where {@link ComponentGizmos#pickShape} builds it, because
     * {@link ISceneInteractable#clip} would otherwise transform the ray by <i>this proxy's</i>
     * transform — which is identity. The data object's {@code ESTransform} is the one that means
     * anything, and it is not LDLib2's {@code Transform}, so the ray cannot be handed it.
     *
     * <p>⚠️ Translation only, deliberately: a pick box that sheared with a scaled or rotated object
     * would stop agreeing with the handle drawn at its centre.
     *
     * <p>⚠️⚠️ <b>Nothing at all for the object that is already selected.</b> Clicking the gizmo of
     * the thing you have selected cannot change the selection, so all such a pick box can do is
     * swallow the click — and a swallowed click in this scene editor is a left-drag that does not
     * reach the camera. With the selected object's gizmo being the one that <i>is</i> drawn, that
     * dead zone sat exactly where the author is looking.
     */
    @Override
    public VoxelShape getCollisionShape() {
        if (EditorVisibility.isHidden(data)
                || (adapter != null && adapter.isSelected(data))) {
            return Shapes.empty();   // hidden means not there, for a click as much as for the eye
        }
        VoxelShape local = ComponentGizmos.pickShape(data, false);
        if (local.isEmpty()) {
            return local;
        }
        Matrix4f world = data.transform().localToWorld();
        // ⚠️ Scaled by the object's own scale, because that is what is DRAWN: a gizmo is pushed
        // through the whole transform, and a collider's volume is built at that scale too. A pick box
        // left at the authored size would be a click target that does not match the outline around
        // it, which is the mismatch this round exists to remove.
        float scale = uniformScale(world);
        var bounds = local.bounds();
        return net.minecraft.world.phys.shapes.Shapes.create(
                bounds.minX * scale, bounds.minY * scale, bounds.minZ * scale,
                bounds.maxX * scale, bounds.maxY * scale, bounds.maxZ * scale)
                .move(world.m30(), world.m31(), world.m32());
    }

    /** The largest axis of a matrix's scale — the same rule {@code ColliderComponent} follows. */
    private static float uniformScale(Matrix4f matrix) {
        float x = (float) Math.sqrt(matrix.m00() * matrix.m00() + matrix.m01() * matrix.m01()
                + matrix.m02() * matrix.m02());
        float y = (float) Math.sqrt(matrix.m10() * matrix.m10() + matrix.m11() * matrix.m11()
                + matrix.m12() * matrix.m12());
        float z = (float) Math.sqrt(matrix.m20() * matrix.m20() + matrix.m21() * matrix.m21()
                + matrix.m22() * matrix.m22());
        float largest = Math.max(x, Math.max(y, z));
        return Float.isFinite(largest) && largest > 1.0E-4f ? largest : 1f;
    }

    /**
     * Selects this object, and <b>consumes the click</b>.
     *
     * <p>Consuming is what stops it reaching whatever the ray continues into behind this gizmo —
     * {@code ScenePicking} offers interactables nearest first and stops at the first that says yes,
     * which is what {@link ISceneInteractable#onMouseClick} has always documented. ⚠️ It did not
     * always do it: until ldlib2 2.2.38.6 every interactable was told about every click and the
     * winner was whichever acted last, so this had to collect hits and resolve them itself.
     *
     * <p>Through the adapter that owns this proxy, which hands it to whoever owns the selection — in
     * the prefab editor {@code ESEditor}, because the Hierarchy, the Inspector, the transport bar and
     * the transform gizmo move together. ⚠️ It used to ask {@code ESEditor.current()}, which is a
     * different thing: a proxy belongs to ONE document, so in a preview panel or with a second editor
     * open the click landed in a window the author was not clicking in. Where nobody owns a selection
     * the click is not taken, which lets the ray carry on to whatever is behind it.
     */
    @Override
    public boolean onMouseClick(Ray mouseRay) {
        // false: the shape above is already in scene space, so there is nothing to transform
        if (clip(mouseRay, false) == null) {
            return false;
        }
        return adapter != null && adapter.select(data);
    }
}