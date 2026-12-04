package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.RenderBox;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.ISceneInteractable;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.ISceneRendering;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.SceneObject;
import com.lowdragmc.lowdraglib2.math.Ray;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.AABB;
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
        return Shapes.or(gizmoShape(false), boundsShape());
    }

    /** What this object's gizmos can be clicked on, in scene space. */
    VoxelShape gizmoShape(boolean selected) {
        VoxelShape local = ComponentGizmos.pickShape(data, selected);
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
     * Where this object's renderers draw, in scene space: each one's culling box ({@link RenderBounds#boxOf}), so a
     * click on the model itself selects it, not only one on its gizmos. A box rather than the triangles, which is why
     * a hit on it gives way to anything more specific under the cursor ({@link #onMouseClick}).
     */
    VoxelShape boundsShape() {
        VoxelShape shape = Shapes.empty();
        for (AABB box : rendererBoxes()) {
            shape = Shapes.or(shape, Shapes.create(box));
        }
        return shape;
    }

    /** The volume of the smallest of this object's renderer boxes the ray passes through; infinite for none. */
    double smallestBoxHit(Ray ray) {
        double smallest = Double.POSITIVE_INFINITY;
        for (AABB box : rendererBoxes()) {
            if (ray.clip(Shapes.create(box)) != null) {
                smallest = Math.min(smallest, box.getXsize() * box.getYsize() * box.getZsize());
            }
        }
        return smallest;
    }

    private List<AABB> rendererBoxes() {
        if (!data.isVisibleInTree() || EditorVisibility.isHiddenInTree(data)) {
            return List.of();
        }
        List<AABB> boxes = new ArrayList<>();
        RenderBox box = new RenderBox();
        for (ESComponent component : data.components()) {
            if (component.isActive() && RenderBounds.boxOf(component, box) && !box.isEmpty()) {
                AABB aabb = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
                if (aabb.getXsize() > 1e-6 && aabb.getYsize() > 1e-6 && aabb.getZsize() > 1e-6) {
                    boxes.add(aabb);
                }
            }
        }
        return boxes;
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
        if (clip(mouseRay, false) == null || adapter == null) {
            return false;
        }
        // A gizmo hit is taken at once. A renderer's box is only a stand-in for the model, and the nearest face along
        // the ray is usually a body's box round everything it carries, so a box hit passes when a gizmo or a smaller
        // box is under the cursor too (a sword in a hand, a collider inside the body).
        if (mouseRay.clip(gizmoShape(false)) == null && adapter.hasMoreSpecificHit(this, mouseRay)) {
            return false;
        }
        return adapter.select(data);
    }
}
