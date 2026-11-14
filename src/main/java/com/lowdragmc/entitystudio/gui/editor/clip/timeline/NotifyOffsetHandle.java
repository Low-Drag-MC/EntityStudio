package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.client.fx.BoneAnchor;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.notify.PlacedNotify;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.gui.editor.clip.AdditiveBake;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.math.ITransform;
import java.util.function.BooleanSupplier;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A {@link PlacedNotify}'s offset, as the thing the viewport gizmo drags.
 *
 * <p>The notify's world transform is {@code bone × T(offset) × R(rotation) × S(scale)} — the same
 * composition the effect is spawned with — where the bone is whatever the notify names on the
 * previewed rig, falling back to the body as the spawn does ({@link BoneAnchor}). The gizmo reads
 * that and writes world position and rotation and local scale back; each write is inverted through
 * the bone's matrix into the notify's own fields, so the author drags the effect to the hand and the
 * offset comes out in the hand's frame.
 *
 * <p>Same shape as {@link com.lowdragmc.entitystudio.gui.editor.clip.JointPoseHandle}, for the same
 * reason that class exists: the notify is not a scene object and has no {@code Transform} to hand
 * the gizmo, and it must not need one.
 *
 * <p>Writes go through {@code changed} so the document hears about each one; they are not
 * history entries — a drag writes many times a frame, and the viewport's bracket
 * ({@code GizmoDragBracket}) turns the whole drag into one. The rotation field is euler degrees and
 * stays the authority: it is decomposed only when the gizmo turns the notify, never re-read from
 * itself, so there is no round trip to make a typed value jump.
 */
public final class NotifyOffsetHandle implements ITransform {

    private final PlacedNotify placed;
    private final BoneLocator bones;

    @Nullable
    private final ESObject body;

    private final BooleanSupplier writable;
    private final Runnable changed;

    private final Matrix4f anchorMatrix = new Matrix4f();
    private final Matrix4f scratch = new Matrix4f();
    private final Quaternionf localRotation = new Quaternionf();
    private String anchoredBone = null;
    private BoneAnchor anchor;

    /**
     * @param placed   the notify being placed
     * @param bones    the previewed rig's pose
     * @param body     the previewed body's root — what an empty or unknown bone name falls back to
     * @param writable whether the document takes edits; a read-only clip's gizmo reads and refuses
     * @param changed  told after every write, so the document and the preview follow the drag
     */
    public NotifyOffsetHandle(
            PlacedNotify placed,
            BoneLocator bones,
            @Nullable ESObject body,
            BooleanSupplier writable,
            Runnable changed) {
        this.placed = placed;
        this.bones = bones;
        this.body = body;
        this.writable = writable;
        this.changed = changed;
    }

    public PlacedNotify placed() {
        return placed;
    }

    /** The matrix of what the notify hangs from — the bone, else the body; false when there is neither. */
    private boolean anchorWorld(Matrix4f dest) {
        String bone = placed.bone();
        if (anchor == null || !bone.equals(anchoredBone)) {
            anchoredBone = bone;
            anchor = new BoneAnchor(bones, bone, null, body);
        }
        return anchor.world(dest);
    }

    private boolean anchored() {
        if (anchorWorld(anchorMatrix)) {
            return true;
        }
        anchorMatrix.identity();
        return false;
    }

    // ---- local: the notify's own fields ----

    @Override
    public Vector3f localPosition() {
        return placed.locationOffset();
    }

    @Override
    public Quaternionf localRotation() {
        Vector3f degrees = placed.rotationOffset();
        return localRotation.set(AdditiveBake.eulerToQuaternion(new float[] {degrees.x, degrees.y, degrees.z}));
    }

    @Override
    public Vector3f localScale() {
        return placed.scale();
    }

    @Override
    public void localPosition(Vector3f localPosition) {
        if (!writable.getAsBoolean()) {
            return;
        }
        placed.setLocationOffset(localPosition);
        changed.run();
    }

    @Override
    public void localRotation(Quaternionf rotation) {
        if (!writable.getAsBoolean()) {
            return;
        }
        float[] euler = AdditiveBake.quaternionToEuler(rotation);
        placed.setRotationOffset(new Vector3f(euler[0], euler[1], euler[2]));
        changed.run();
    }

    @Override
    public void localScale(Vector3f localScale) {
        if (!writable.getAsBoolean()) {
            return;
        }
        placed.setScale(localScale);
        changed.run();
    }

    // ---- world: bone × local, the space the gizmo drags in ----

    @Override
    public Vector3f position() {
        anchored();
        return anchorMatrix.transformPosition(new Vector3f(placed.locationOffset()));
    }

    @Override
    public Quaternionf rotation() {
        anchored();
        return Rotations.of(anchorMatrix, new Quaternionf()).mul(localRotation());
    }

    @Override
    public void position(Vector3f worldPosition) {
        if (!writable.getAsBoolean()) {
            return;
        }
        anchored();
        Vector3f local = AffineInverse.of(anchorMatrix, scratch).transformPosition(new Vector3f(worldPosition));
        placed.setLocationOffset(local);
        changed.run();
    }

    @Override
    public void rotation(Quaternionf worldRotation) {
        if (!writable.getAsBoolean()) {
            return;
        }
        anchored();
        Quaternionf anchorRotation = Rotations.of(anchorMatrix, new Quaternionf());
        Quaternionf local =
                anchorRotation.invert().mul(worldRotation, new Quaternionf()).normalize();
        float[] euler = AdditiveBake.quaternionToEuler(local);
        placed.setRotationOffset(new Vector3f(euler[0], euler[1], euler[2]));
        changed.run();
    }
}
