package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.ISceneRendering;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.SceneObject;
import com.lowdragmc.lowdraglib2.math.Transform;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One LDLib2 scene object standing in for one {@link ESObject} — the editor side of design doc
 * 17 §3'.4.
 *
 * <p>{@code ESObject} no longer <i>is</i> a scene object, because entity data must not depend on an
 * editor's scene graph. Everything the editor wants from that graph — a gizmo target, a uuid the
 * scene can look up, per-frame callbacks — is provided by these proxies instead, and LDLib2 is not
 * modified.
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

    /**
     * Last values pushed into the LDLib transform. Anything else there was written by someone else
     * — the gizmo or the inspector — and has to travel back into the data (see {@link #sync()}).
     */
    private final Vector3f pushedPosition = new Vector3f();
    private final Quaternionf pushedRotation = new Quaternionf();
    private final Vector3f pushedScale = new Vector3f(1, 1, 1);
    /** Until the first push, "what is in the transform" is a default, not somebody's edit. */
    private boolean initialised;
    /** Handed to the transform's setters, which store the reference — so the sync never allocates. */
    private final Vector3f scratchPosition = new Vector3f();
    private final Quaternionf scratchRotation = new Quaternionf();
    private final Vector3f scratchScale = new Vector3f();
    /** The local TRS the proxy should carry — the object's own, with any mount folded in. */
    private final Vector3f effectivePosition = new Vector3f();
    private final Quaternionf effectiveRotation = new Quaternionf();
    private final Vector3f effectiveScale = new Vector3f(1, 1, 1);
    private final Matrix4f scratchMatrix = new Matrix4f();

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

    /**
     * Reconciles the proxy's transform with the data object's, in whichever direction actually
     * changed.
     *
     * <p>Comparing values rather than listening for change events is deliberate. The gizmo writes
     * world-space position and rotation but local-space scale, and LDLib's world setters fire their
     * change notification <i>before</i> mutating — so a listener-based sync reads the previous
     * frame's value on every translate drag and only on translate drags. Comparing what we last
     * wrote against what is there now cannot get that wrong.
     */
    void sync() {
        Transform transform = transform();
        computeEffectiveLocal();
        if (!initialised) {
            // a fresh proxy's transform is identity, which is not an edit — seed it from the data
            // before comparing anything, or the first sync would pull identity into the object
            initialised = true;
            push(transform);
        } else if (!transform.localPosition().equals(pushedPosition)
                || !transform.localRotation().equals(pushedRotation)
                || !transform.localScale().equals(pushedScale)) {
            pull(transform);
        } else if (!effectivePosition.equals(pushedPosition)
                || !effectiveRotation.equals(pushedRotation)
                || !effectiveScale.equals(pushedScale)) {
            push(transform);
        }
    }

    private void push(Transform transform) {
        transform.localPosition(scratchPosition.set(effectivePosition));
        transform.localRotation(scratchRotation.set(effectiveRotation));
        transform.localScale(scratchScale.set(effectiveScale));
        pushedPosition.set(effectivePosition);
        pushedRotation.set(effectiveRotation);
        pushedScale.set(effectiveScale);
    }

    /**
     * Writes an edited proxy transform back through the same conversion, so a gizmo drag on a
     * mounted object means "move it relative to the joint" instead of "move it relative to the
     * parent, and then let the joint move it again".
     */
    private void pull(Transform transform) {
        pushedPosition.set(transform.localPosition());
        pushedRotation.set(transform.localRotation());
        pushedScale.set(transform.localScale());
        if (isDriven()) {
            // the animation owns this bone's transform while it is running, so a drag on it has
            // nothing to write to — the next frame would overwrite it anyway. Stop the transport
            // and the bone is yours: that is its reference pose (Unity's rule for a live Animator).
            return;
        }
        data.transform().localPosition(pushedPosition);
        data.transform().localRotation(pushedRotation);
        data.transform().localScale(pushedScale);
    }

    /**
     * The local TRS the proxy has to carry for its world matrix to equal the object's.
     *
     * <p>For an ordinary object that is just its own local TRS, because the proxy tree mirrors the
     * data tree exactly. For a bone an animation is driving it is not: that bone's world matrix
     * comes from the pose rather than from its TRS, and a scene graph has no notion of that — so
     * the difference is folded into the proxy's local transform here. Without it the gizmo sits at
     * the bone's reference pose while the character is somewhere else entirely.
     */
    private void computeEffectiveLocal() {
        if (!isDriven()) {
            effectivePosition.set(data.transform().localPosition());
            effectiveRotation.set(data.transform().localRotation());
            effectiveScale.set(data.transform().localScale());
            return;
        }
        Matrix4f local = scratchMatrix.set(data.parent().transform().localToWorld()).invert()
                .mul(data.transform().localToWorld());
        local.getTranslation(effectivePosition);
        local.getScale(effectiveScale);
        local.getUnnormalizedRotation(effectiveRotation).normalize();
    }

    /** A bone an animation is driving: its world matrix comes from the pose, not from its TRS. */
    private boolean isDriven() {
        return data.transform().isDrivenByPose() && data.parent() != null;
    }

    @Override
    public void updateFrame(float partialTicks) {
        super.updateFrame(partialTicks);
        if (adapter != null) {
            adapter.updateFrame(partialTicks);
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
            return;   // the root draws the whole tree; a child proxy draws nothing
        }
        PrefabRenderWalk.render(data, new PrefabRenderContext(poseStack, bufferSource,
                LightTexture.FULL_BRIGHT, false, EditorVisibility::isHidden));
    }

    @Override
    public void drawInternal(PoseStack poseStack, MultiBufferSource bufferSource, float partialTicks) {
    }
}
