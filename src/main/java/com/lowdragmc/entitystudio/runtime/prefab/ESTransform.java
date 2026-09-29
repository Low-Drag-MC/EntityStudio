package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.math.ITransform;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Where an {@link ESObject} is — Unity's {@code Transform}, Unreal's {@code USceneComponent}
 * transform face.
 *
 * <p>It exists because "where is this" was six fields and eleven accessors spread across a class
 * that also does identity, hierarchy, components and serialization. Gathering them is not tidying:
 * it is what makes a transform something you can be handed, and it is why there can now be a
 * {@link #setWorldPosition} at all — placing an object in world space needs the local TRS, the
 * parent's basis and the joint binding at once, and no single accessor on {@code ESObject} had all
 * three.
 *
 * <p>Naming follows LDLib2's {@code com.lowdragmc.lowdraglib2.math.Transform} — {@code localPosition()}
 * to read, {@code localPosition(v)} to write. It is deliberately <b>not</b> that class: LDLib2's owns
 * the hierarchy (it has its own parent and children keyed by uuid), and entity data must not require
 * an editor's scene graph to exist (doc 17 §3'.4). The hierarchy stays on {@link ESObject}.
 *
 * <h2>The matrices are recomputed, not cached</h2>
 *
 * <p>Unreal caches {@code ComponentToWorld} and pushes invalidation down the attachment tree
 * ({@code USceneComponent::PropagateTransformUpdate}); Unity does the equivalent. <b>We cannot</b>,
 * and the reason is {@link #bindToJoint}: a bone's world matrix changes every frame because the
 * {@link ModelPose} changed, and <i>nothing touches the object</i> — so a dirty flag would have to be
 * invalidated from the pose side, and a stale one is invisible (the sword simply stops following the
 * hand). Trees are units of objects deep and {@code es_bench} puts 97% of the frame in graph
 * evaluation, so recomputing is cheaper than being wrong.
 *
 * <p>What that leaves is a discipline: {@link #localMatrix()} and {@link #localToWorld()} return
 * <b>scratch instances</b>, rewritten by the next call on the same transform. A caller that keeps
 * one must copy it. Should caching ever be worth it, this class is the only place it goes.
 *
 * <p><b>Returned vectors are live too.</b> {@link #localPosition()} and friends hand back the field
 * itself so a per-frame pose flush costs no allocation.
 */
public final class ESTransform implements ITransform, IConfigurable {

    private final ESObject owner;

    /**
     * ⚠️ <b>Annotated, so the Inspector edits <i>this</i> and not a copy.</b>
     *
     * <p>The editor used to show the rows of a shadow {@code Transform} on a proxy object and copy
     * the values back every frame — which meant reconciling two transforms with no change signal, in
     * both directions, by comparing values. Reusing LDLib2's own lang keys keeps the labels identical
     * to every other transform panel in the editor.
     */
    @Configurable(name = "transform.position", tips = "transform.position.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f localPosition = new Vector3f();
    @Configurable(name = "transform.rotation", tips = "transform.rotation.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE}, wheel = 1)
    private final Quaternionf localRotation = new Quaternionf();
    @Configurable(name = "transform.scale", tips = "transform.scale.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f localScale = new Vector3f(1, 1, 1);

    /** Scratch, rewritten by every call to the matrix accessors. Valid until the next one. */
    private final Matrix4f localMatrix = new Matrix4f();
    private final Matrix4f worldMatrix = new Matrix4f();

    /**
     * Set while an animation is driving this object as a skeleton joint.
     *
     * <p>Bone objects are ordinary tree members — an import creates one per joint, you select them,
     * drag things under them, and their local TRS is the reference pose. What this binding changes
     * is only where their <i>world matrix</i> comes from while something is animating: the pose,
     * instead of their own TRS. That is the rule Unity's Animator follows, and it is what lets a
     * sword parented to {@code hand.R} follow the hand without anything special.
     */
    @Nullable
    private IPoseSource jointSource;
    private int jointIndex = -1;

    ESTransform(ESObject owner) {
        this.owner = owner;
    }

    // ---- local TRS ----
    //
    // ⚠️ Setters return nothing, including the (x, y, z) forms. They used to be fluent, which stopped
    // being tenable when the Vector3f forms became ITransform overrides and had to return void: one
    // method name answering two different conventions is worse than losing a chaining style no call
    // site was using — all 21 of them assigned nothing.
    //
    // There is deliberately no (x, y, z, w) form for the rotation. Nobody types quaternion
    // components, and it had zero callers.

    /**
     * The local translation, <b>by reference</b> — mutated in place by the setters, so a per-frame
     * pose flush costs no allocation. Callers that keep the value must copy it.
     */
    public Vector3f localPosition() {
        return localPosition;
    }

    public Quaternionf localRotation() {
        return localRotation;
    }

    public Vector3f localScale() {
        return localScale;
    }

    public void localPosition(float x, float y, float z) {
        localPosition.set(x, y, z);
    }

    @Override
    @ConfigSetter(field = "localPosition")
    public void localPosition(Vector3f value) {
        localPosition.set(value);
    }

    @Override
    @ConfigSetter(field = "localRotation")
    public void localRotation(Quaternionf value) {
        localRotation.set(value);
    }

    public void localScale(float x, float y, float z) {
        localScale.set(x, y, z);
    }

    @Override
    @ConfigSetter(field = "localScale")
    public void localScale(Vector3f value) {
        localScale.set(value);
    }

    // ---- joint binding ----

    /**
     * Binds this object to a joint of a live pose, or clears the binding with a null source.
     *
     * <p>Called by whichever component is animating the rig this object belongs to. Nothing else
     * should: a bone bound to a pose nobody is evaluating would freeze at whatever that pose last
     * held.
     */
    public void bindToJoint(@Nullable IPoseSource source, int jointIndex) {
        this.jointSource = source;
        this.jointIndex = jointIndex;
    }

    /** True while an animation is driving this object's world matrix. */
    public boolean isDrivenByPose() {
        return livePose() != null;
    }

    /**
     * True when this object <b>is a joint</b> of some rig, whether or not anything is posing it.
     *
     * <p>The difference from {@link #isDrivenByPose()} is the whole of the question "is this
     * object's position real right now": a bound joint with no live pose falls back to its reference
     * pose, which is a perfectly good matrix and completely wrong as a place to be. A collider needs
     * to tell those apart — a hurt box left at the bind pose is a sword an arrow hits where the
     * sword is not (doc 28 §5.4) — and {@code isDrivenByPose} alone cannot, because it is also false
     * for every object that was never a joint at all.
     */
    public boolean isBoundToJoint() {
        return jointSource != null && jointIndex >= 0;
    }

    @Nullable
    private ModelPose livePose() {
        if (jointSource == null || jointIndex < 0) {
            return null;
        }
        ModelPose pose = jointSource.modelPose();
        return pose != null && jointIndex < pose.size() ? pose : null;
    }

    // ---- matrices ----

    /** This object's own TRS as a matrix. Valid until the next call on this transform. */
    public Matrix4f localMatrix() {
        return localMatrix.translationRotateScale(
                localPosition.x, localPosition.y, localPosition.z,
                localRotation.x, localRotation.y, localRotation.z, localRotation.w,
                localScale.x, localScale.y, localScale.z);
    }

    /**
     * This object's matrix in the tree's root space — the entity's origin in the world, the prefab
     * root in the editor. Valid until the next call on this transform.
     *
     * <p>Ordinarily {@code parent.world × local}, the usual hierarchy composition: move a parent and
     * everything under it moves.
     *
     * <p>A bone being driven by an animation takes its matrix from the pose instead
     * ({@code rigRoot.world × modelPose.matrix(joint)}). That is not a hole in the hierarchy — it is
     * the same composition, precomputed: {@code ModelPose.computeFrom} already walked the joint
     * hierarchy in topological order, so {@code matrix(joint)} contains every ancestor joint
     * already. Reading it costs one array lookup where walking the bone chain would cost a matrix
     * multiply per level, and the value is identical. Anything parented under the bone then composes
     * off it completely normally.
     *
     * <p>With nothing animating, a bone falls back to its own local TRS — which is its reference
     * pose, and editable.
     *
     * <p>⚠️ "World" here is the tree's own, as a scene is Unity's — not the level. Where the object is in the
     * level is {@link ESObject#levelMatrix} / {@link ESObject#levelPosition}.
     */
    public Matrix4f localToWorld() {
        ModelPose pose = livePose();
        ESObject rig = pose == null ? null : jointSource.poseRoot();
        if (rig != null) {
            return worldMatrix.set(rig.transform().localToWorld()).mul(pose.matrix(jointIndex));
        }
        return parentSpace(worldMatrix).mul(localMatrix());
    }

    /**
     * The space this object's local TRS is expressed in: where its parent hangs its children
     * ({@link ESObject#childSpace} — the parent's own matrix, or the end of a spring arm), or identity.
     */
    public Matrix4f parentSpace(Matrix4f dest) {
        ESObject parent = owner.parent();
        return parent == null ? dest.identity() : parent.childSpace(dest);
    }

    /**
     * Inverse of {@link #localToWorld()}, into a fresh matrix.
     *
     * <p>Allocates rather than using a third scratch field. The scratch version existed on every
     * object in the world — 80 bytes each, at four hundred thousand objects in a loaded scene — to
     * serve <b>zero</b> callers outside a single unit test. Whoever eventually needs the inverse
     * per frame can pass a destination in; until then, nobody pays for it.
     */
    public Matrix4f worldToLocal() {
        return localToWorld().invert(new Matrix4f());
    }

    public Vector3f worldPosition(Vector3f dest) {
        return localToWorld().getTranslation(dest);
    }

    public Vector3f worldPosition() {
        return worldPosition(new Vector3f());
    }

    /**
     * Places this object at a point in the tree's root space, leaving its children where they are
     * relative to it.
     *
     * <p>Expressed against {@link #parentSpace}, which for a bone-mounted object is the joint's
     * basis and not the parent object's world — see {@link ESObject#setParent} for what conflating
     * the two costs.
     */
    public void setWorldPosition(float x, float y, float z) {
        Vector3f local = new Matrix4f(parentSpace(new Matrix4f())).invert()
                .transformPosition(new Vector3f(x, y, z));
        localPosition.set(local);
    }

    // ---- ITransform: what a scene editor's gizmo drags ----

    /**
     * The world-space position — <b>a fresh vector</b>, per {@link ITransform}.
     *
     * <p>For a bone an animation is driving this is the pose's answer, not the bone's TRS, because
     * {@link #localToWorld()} already is. That is the whole reason the editor no longer needs to fold
     * the difference into a shadow transform by hand: the gizmo asks where the object is, and this is
     * where it is.
     */
    @Override
    public Vector3f position() {
        return worldPosition();
    }

    @Override
    public Quaternionf rotation() {
        return localToWorld().getUnnormalizedRotation(new Quaternionf()).normalize();
    }

    /**
     * ⚠️ <b>Refused while an animation is driving this bone</b>, which {@link ITransform} allows for.
     *
     * <p>There is nothing to write to: whatever the drag put in the TRS would be overwritten by the
     * pose on the very next frame, so accepting it would show the object snapping back and say
     * nothing about why. Stop the transport and the bone is yours again — that is its reference pose,
     * and it is the same rule Unity applies to a live Animator.
     */
    @Override
    public void position(Vector3f position) {
        if (isDrivenByPose()) {
            return;
        }
        setWorldPosition(position.x, position.y, position.z);
    }

    /** Rotates to a world-space rotation. Refused while driven, for the reason on {@link #position}. */
    @Override
    public void rotation(Quaternionf rotation) {
        if (isDrivenByPose()) {
            return;
        }
        Quaternionf parent = parentSpace(new Matrix4f())
                .getUnnormalizedRotation(new Quaternionf()).normalize();
        localRotation.set(parent.invert().mul(rotation));
    }

    // ---- copying and serialization ----

    void copyFrom(ESTransform other) {
        localPosition.set(other.localPosition);
        localRotation.set(other.localRotation);
        localScale.set(other.localScale);
    }

    /**
     * Writes {@code t}/{@code r}/{@code s} into the object's tag.
     *
     * <p>Three packed int arrays rather than annotated fields: NBT has no float array tag, and
     * {@link FloatPacking} is what {@code ESObject}'s format has always used (doc 03 §4). Moving the
     * fields here does not move the format — the bytes are identical, which is what lets
     * {@code PrefabNbtContractTest} be the safety net for this refactor rather than a casualty of it.
     */
    void writeInto(CompoundTag tag) {
        tag.putIntArray("t", FloatPacking.pack(new float[]{localPosition.x, localPosition.y, localPosition.z}));
        tag.putIntArray("r", FloatPacking.pack(new float[]{localRotation.x, localRotation.y, localRotation.z, localRotation.w}));
        tag.putIntArray("s", FloatPacking.pack(new float[]{localScale.x, localScale.y, localScale.z}));
    }

    void readFrom(CompoundTag tag) {
        float[] t = FloatPacking.unpack(tag.getIntArray("t"));
        float[] r = FloatPacking.unpack(tag.getIntArray("r"));
        float[] s = FloatPacking.unpack(tag.getIntArray("s"));
        if (t.length == 3) {
            localPosition.set(t[0], t[1], t[2]);
        }
        if (r.length == 4) {
            localRotation.set(r[0], r[1], r[2], r[3]);
        }
        if (s.length == 3) {
            localScale.set(s[0], s[1], s[2]);
        }
    }

    @Override
    public String toString() {
        return "ESTransform(" + owner.name() + " @ " + localPosition.x + ", "
                + localPosition.y + ", " + localPosition.z + ")";
    }
}
