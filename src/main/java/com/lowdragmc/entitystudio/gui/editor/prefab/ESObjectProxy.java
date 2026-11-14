package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.ISceneInteractable;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.ISceneRendering;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.SceneObject;
import com.lowdragmc.lowdraglib2.math.Ray;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * One LDLib2 scene object standing in for one {@link ESObject}: the editor side of doc 17 §3'.4. {@code ESObject} is
 * not itself a scene object, because entity data must not depend on an editor's scene graph; what is here is what a
 * scene object is for: an identity the scene can look up, a parent/child graph it can walk, per-frame callbacks, and
 * the draw.
 *
 * <p>It carries no copy of the transform, and LDLib2 was changed for that rather than adapted to:
 * {@code ESTransform} implements LDLib2's {@code ITransform}, so the gizmo and the Inspector drive the object's own
 * transform. The shadow {@code Transform} this class used to reconcile every frame, both ways, had to compare values
 * (LDLib2's world-space setters notify before mutating, so a listener read the previous frame's value on translate
 * drags), and had to fold a pose-driven bone's world matrix back into a local TRS by hand, because a scene graph
 * cannot say "my world matrix comes from an array"; {@code ESTransform.localToWorld()} can.
 *
 * <p>Only the root proxy draws. A renderer component decides for itself which matrix it belongs at (a skinned mesh
 * at its skeleton's, a mounted one at a joint's), so the tree is drawn once by the shared {@link PrefabRenderWalk}
 * from the root's pose stack, the walk the world uses. Each proxy drawing its own object would apply the transform
 * twice for every component that is not a plain rigid mesh.
 */
public class ESObjectProxy extends SceneObject implements ISceneRendering, ISceneInteractable {

    private final ESObject data;
    /**
     * The adapter that owns the mirror. Every proxy has it (picking and selection ask it which object is selected),
     * but only the root drives the tree through it: the scene calls {@link #updateFrame} / {@link #updateTick} on
     * every object of the tree ({@code ISceneObject.executeAll} recurses), so a pump from each proxy would advance one
     * document's animation once per mirrored object per frame.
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
            // the whole tree's meshes, once, from here (see the class javadoc)
            adapter.drawContent(poseStack, bufferSource);
            // and whatever the viewport wants over them (PrefabSceneAdapter.setOverlay)
            adapter.drawOverlay(poseStack, bufferSource);
            // and every gizmo in the tree, last and with the depth test off, not each proxy its own: see
            // PrefabSceneAdapter.drawGizmos
            adapter.drawGizmos(poseStack, bufferSource, partialTicks);
        }
    }

    @Override
    public void drawInternal(PoseStack poseStack, MultiBufferSource bufferSource, float partialTicks) {}

    // ---- picking ----

    /**
     * What a click has to hit to select this object, in scene space.
     *
     * <p>Moved here rather than left where {@link ComponentGizmos#pickShape} builds it, because
     * {@link ISceneInteractable#clip} would otherwise transform the ray by this proxy's transform, which is identity.
     * The data object's {@code ESTransform} is the one that means anything, and it is not LDLib2's {@code Transform},
     * so the ray cannot be handed it.
     *
     * <p>Moved and uniformly scaled, never rotated, deliberately: a pick box that sheared with a rotated object would
     * stop agreeing with the handle drawn at its centre.
     *
     * <p>Nothing at all for the object already selected. Clicking its gizmo cannot change the selection, so the box
     * could only swallow the click, and a swallowed click here is a left-drag that does not reach the camera: a dead
     * zone exactly where the author is looking.
     */
    @Override
    public VoxelShape getCollisionShape() {
        if (EditorVisibility.isHidden(data) || (adapter != null && adapter.isSelected(data))) {
            return Shapes.empty(); // hidden means not there, for a click as much as for the eye
        }
        VoxelShape local = ComponentGizmos.pickShape(data, false);
        if (local.isEmpty()) {
            return local;
        }
        Matrix4f world = data.transform().localToWorld();
        // Scaled by the object's own scale, because that is what is drawn: a gizmo is pushed through the whole
        // transform, and a collider's volume is built at that scale too. A box at the authored size would not match
        // the outline around it.
        float scale = ColliderComponent.uniformScale(world);
        // Box by box, not their bounds: two gizmos on one object (a spring arm's pivot and its camera's lens) are
        // two targets a few blocks apart, and one box round both was a bar that stole the clicks meant for what lay
        // between them
        VoxelShape picked = Shapes.empty();
        for (var box : local.toAabbs()) {
            picked = Shapes.or(
                    picked,
                    Shapes.create(
                            box.minX * scale,
                            box.minY * scale,
                            box.minZ * scale,
                            box.maxX * scale,
                            box.maxY * scale,
                            box.maxZ * scale));
        }
        return picked.move(world.m30(), world.m31(), world.m32());
    }

    /**
     * Selects this object and consumes the click, which stops it reaching whatever the ray continues into behind this
     * gizmo: {@code ScenePicking} offers interactables nearest first and stops at the first that says yes, as
     * {@link ISceneInteractable#onMouseClick} documents (LDLib2 does so since 2.2.38.6; before, every interactable
     * heard every click and the last to act won).
     *
     * <p>Through the adapter that owns this proxy, which hands it to whoever owns the selection: in the prefab editor
     * {@code ESEditor}, because the Hierarchy, the Inspector, the transport bar and the transform gizmo move together.
     * Not {@code ESEditor.current()}: a proxy belongs to one document, so in a preview panel or with a second editor
     * open the click landed in a window the author was not clicking in. Where nobody owns a selection the click is not
     * taken, so the ray carries on to whatever is behind it.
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
