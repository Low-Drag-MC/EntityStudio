package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.math.ITransform;
import java.util.Arrays;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Where an {@link ESObject} is — Unity's {@code Transform}, the transform face of Unreal's {@code USceneComponent}.
 * Its own class so a transform can be handed around, and so {@link #setWorldPosition} can exist: placing an object
 * needs the local TRS, the parent's basis and the joint binding at once.
 *
 * <p>Naming follows LDLib2's {@code com.lowdragmc.lowdraglib2.math.Transform} — {@code localPosition()} to read,
 * {@code localPosition(v)} to write — but it is not that class: LDLib2's owns a hierarchy (its own parent and children
 * keyed by uuid), and entity data must not require an editor's scene graph (doc 17 §3'.4). The hierarchy stays on
 * {@link ESObject}.
 *
 * <p>The matrices are recomputed, not cached. Unreal caches {@code ComponentToWorld} and pushes invalidation down the
 * attachment tree ({@code USceneComponent::PropagateTransformUpdate}), as Unity does; we cannot, because of
 * {@link #bindToJoint}: a bone's world matrix changes every frame because the {@link ModelPose} changed while nothing
 * touches the object, so a dirty flag would have to be invalidated from the pose side, and a stale one is invisible
 * (the sword stops following the hand). Trees are only a few objects deep and {@code es_bench} puts 97% of the frame
 * in graph evaluation, so recomputing is cheaper than being wrong.
 *
 * <p>So {@link #localMatrix()} and {@link #localToWorld()} return scratch instances, rewritten by the next call on
 * the same transform: a caller that keeps one must copy it. Should caching ever pay, this class is the only place it
 * goes. Returned vectors are live too: {@link #localPosition()} and friends hand back the field itself so a per-frame
 * pose flush allocates nothing.
 *
 * <p>From a script (doc 47) its object's transform is the target: an object, or a component meaning its object, and
 * unwired the script's own ({@code BuiltInMemberTargets}). A script's "world" is the level — see {@link #levelMatrix}
 * — and its rotations are degrees.
 */
@ScriptClass(category = "es_script")
public final class ESTransform implements ITransform, IConfigurable {

    private final ESObject owner;

    /**
     * Annotated so the Inspector edits this, not a copy: the editor used to show a shadow {@code Transform} and copy
     * values back every frame, reconciling two transforms with no change signal. LDLib2's own lang keys keep the labels
     * identical to every other transform panel.
     */
    @Configurable(name = "transform.position", tips = "transform.position.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f localPosition = new Vector3f();

    @Configurable(name = "transform.rotation", tips = "transform.rotation.tips")
    @ConfigNumber(
            range = {-Float.MAX_VALUE, Float.MAX_VALUE},
            wheel = 1)
    private final Quaternionf localRotation = new Quaternionf();

    @Configurable(name = "transform.scale", tips = "transform.scale.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f localScale = new Vector3f(1, 1, 1);

    /** Scratch, rewritten by every call to the matrix accessors. Valid until the next one. */
    private final Matrix4f localMatrix = new Matrix4f();

    private final Matrix4f worldMatrix = new Matrix4f();

    /**
     * Set while an animation is driving this object as a skeleton joint. Bone objects are ordinary tree members whose
     * local TRS is the reference pose; the binding only changes where their world matrix comes from while something
     * animates — the pose, not their TRS. Unity's Animator rule, and what lets a sword parented to {@code hand.R}
     * follow the hand without anything special.
     */
    @Nullable
    private IPoseSource jointSource;

    private int jointIndex = -1;

    ESTransform(ESObject owner) {
        this.owner = owner;
    }

    // ---- local TRS ----
    //
    // Setters return nothing, the (x, y, z) forms included: the Vector3f forms override ITransform's void ones, and one
    // name answering two conventions is worse than losing a chaining style no caller used. No (x, y, z, w) rotation
    // form: nobody types quaternion components.

    /**
     * Where this object is within its parent — the Inspector's Position row.
     *
     * @implNote By reference — mutated in place by the setters, so a per-frame pose flush costs no allocation. Callers
     * that keep the value must copy it; a script's pin gets a copy, as a struct is passed.
     */
    @ScriptCallable(name = "getLocalPosition", pure = true, keywords = "relative location")
    public Vector3f localPosition() {
        return localPosition;
    }

    public Quaternionf localRotation() {
        return localRotation;
    }

    /**
     * How this object is scaled within its parent — the Inspector's Scale row.
     *
     * @implNote By reference, as {@link #localPosition()}.
     */
    @ScriptCallable(name = "getLocalScale", pure = true, keywords = "relative scale")
    public Vector3f localScale() {
        return localScale;
    }

    public void localPosition(float x, float y, float z) {
        willSet(POSITION);
        localPosition.set(x, y, z);
        wasSet(POSITION);
        owner.stateChanged();
    }

    /** Moves this object within its parent: a move, not a teleport ({@link #setLocalPosition}). */
    @Override
    @ConfigSetter(field = "localPosition")
    public void localPosition(Vector3f position) {
        willSet(POSITION);
        localPosition.set(position);
        wasSet(POSITION);
        owner.stateChanged();
    }

    /**
     * Moves this object within its parent — the Inspector's Position row. A bone an animation is driving takes
     * the next pose over it. Set tick after tick, the object is drawn moving smoothly from one tick's place to the
     * next; set once, it is there at once.
     *
     * @param position where, in the parent's space
     * @param teleport a jump rather than a move: drawn there at once even when set tick after tick, and the physics on
     *     it and everything under it is carried there instead of being pushed, swung or dragged across the gap
     */
    @ScriptCallable(name = "setLocalPosition", keywords = "relative location")
    public void setLocalPosition(Vector3f position, @ScriptPin(defaultValue = "false") boolean teleport) {
        localPosition(position);
        if (teleport) {
            teleported(POSITION);
        }
    }

    @Override
    @ConfigSetter(field = "localRotation")
    public void localRotation(Quaternionf value) {
        willSet(ROTATION);
        localRotation.set(value);
        wasSet(ROTATION);
        owner.stateChanged();
    }

    public void localScale(float x, float y, float z) {
        willSet(SCALE);
        localScale.set(x, y, z);
        wasSet(SCALE);
        owner.stateChanged();
    }

    /**
     * Scales this object within its parent — the Inspector's Scale row.
     *
     * <p>Local only: there is no Set World Scale. Get World Scale is the product of every parent's scale, which can be
     * read but not written. Set tick after tick, the scale is drawn changing smoothly from one tick's to the next; set
     * once, it shows at once.
     *
     * @param scale the three factors
     * @implNote No world write because "set it to 2" could only be honoured by dividing the parents' product out, and
     *     the result stops meaning what it meant the moment the object is re-parented. Unity refuses the same write.
     */
    @Override
    @ConfigSetter(field = "localScale")
    @ScriptCallable(name = "setLocalScale", keywords = "relative scale 3d")
    public void localScale(Vector3f scale) {
        willSet(SCALE);
        localScale.set(scale);
        wasSet(SCALE);
        owner.stateChanged();
    }

    /**
     * This object's turn within its parent, as yaw, pitch and roll in degrees — the Inspector's three, and the same
     * three Set Local Rotation takes, so "turn another five degrees" is a read, an add and a write.
     *
     * @return x pitch, y yaw, z roll
     */
    @ScriptCallable(name = "getLocalRotation", pure = true, keywords = "relative rotation")
    public Vector3f localRotationDegrees() {
        return degrees(localRotation);
    }

    /**
     * Turns this object within its parent, in degrees around Y, then X, then Z. Set tick after tick, the object is
     * drawn turning smoothly from one tick's rotation to the next, the short way round; set once, it is turned at once.
     *
     * @param rotation x pitch, y yaw, z roll — the Inspector's three
     * @param teleport a jump rather than a turn: drawn turned at once even when set tick after tick, and the physics on
     *     it and everything under it is carried round with it instead of being swung
     */
    @ScriptCallable(name = "setLocalRotation", keywords = "relative rotation")
    public void setLocalRotationDegrees(Vector3f rotation, @ScriptPin(defaultValue = "false") boolean teleport) {
        willSet(ROTATION);
        localRotation.set(fromDegrees(rotation));
        wasSet(ROTATION);
        owner.stateChanged();
        if (teleport) {
            teleported(ROTATION);
        }
    }

    /** {@link #setLocalRotationDegrees(Vector3f, boolean)} as a turn, not a teleport. */
    public void setLocalRotationDegrees(Vector3f rotation) {
        setLocalRotationDegrees(rotation, false);
    }

    // ---- in the level (doc 47: what a script calls "world") ----
    //
    // "World" to a script is the level: this object's place in the tree, then the tree's on its host. The tree-space
    // answers below (localToWorld, worldPosition, position) stop at the tree's root and do not know the entity; mixing
    // the two once pointed "spawn it at World Position facing World Rotation" the wrong way on any body that had
    // turned. Every level answer here comes off one matrix (levelMatrix), so position, rotation, scale and the three
    // axes cannot describe different spaces.
    //
    // A level position is in doubles, as the level's own are: a float's resolution follows its magnitude, 6 cm a
    // million blocks out and a whole block past sixteen million. The matrix below stays float, so the position is
    // worked out from the tree's own origin (ESObject.levelPosition) rather than read off it.

    /** This object's matrix in the level — {@link ESObject#levelMatrix}, as of the last tick. A fresh matrix. */
    public Matrix4f levelMatrix() {
        return owner.levelMatrix(new Matrix4f(), 1f);
    }

    /** The level's space undone as far as the tree's — what a level write is brought into the tree by. */
    private Matrix4f levelToTree() {
        PrefabInstance tree = owner.tree();
        return tree == null ? new Matrix4f() : AffineInverse.invert(tree.hostToWorld(new Matrix4f(), 1f));
    }

    /**
     * Where this object is in the level, in blocks — what a particle or a raycast wants.
     *
     * <p>A bone's place comes from the pose the animation last computed, so it is only as fresh as the last frame that
     * drew the entity. A server computes no pose unless the Animation Blueprint component's Server Pose Evaluation is
     * While a Montage Plays and a montage is playing; otherwise a bone there answers its reference pose.
     */
    @ScriptCallable(
            name = "getWorldPosition",
            pure = true,
            keywords = {"world location", "position"})
    public Vector3d levelPosition() {
        Vec3 at = owner.levelPosition();
        return new Vector3d(at.x, at.y, at.z);
    }

    /**
     * Which way this object faces in the level, after every parent and the entity, as yaw, pitch and roll in
     * degrees — the same three Set World Rotation takes.
     *
     * @return x pitch, y yaw, z roll
     */
    @ScriptCallable(name = "getWorldRotation", pure = true)
    public Vector3f levelRotationDegrees() {
        return degrees(Rotations.of(levelMatrix(), new Quaternionf()).normalize());
    }

    /**
     * Every parent's scale multiplied together. A prefab mounted to fit its body's height includes the scale that fits
     * it. Read only: see Set Local Scale.
     *
     * @implNote Unity's {@code lossyScale}, Unreal's {@code GetWorldScale3D}.
     */
    @ScriptCallable(name = "getWorldScale", pure = true)
    public Vector3f levelScale() {
        return levelMatrix().getScale(new Vector3f());
    }

    /**
     * Which way this object's front points in the level, after every parent and the entity: a unit vector. An object's
     * front is its own −Z, the side the editor's Front view looks at.
     */
    @ScriptCallable(name = "getForwardVector", pure = true)
    public Vector3f levelForward() {
        return direction(levelMatrix(), 0f, 0f, -1f);
    }

    /** Where this object's own +Y points in the level: a unit vector. */
    @ScriptCallable(name = "getUpVector", pure = true)
    public Vector3f levelUp() {
        return direction(levelMatrix(), 0f, 1f, 0f);
    }

    /** Which way this object's right points in the level — its own +X, forward × up: a unit vector. */
    @ScriptCallable(name = "getRightVector", pure = true)
    public Vector3f levelRight() {
        Matrix4f level = levelMatrix();
        return direction(level, 0f, 0f, -1f).cross(direction(level, 0f, 1f, 0f)).normalize();
    }

    /**
     * Where an axis of {@code level} points: along it, or, on a bone scaled to nothing (an animation hiding a part), where
     * the matrix's turn points it — normalising the nothing left was NaN for a script to spawn or push along.
     */
    private static Vector3f direction(Matrix4f level, float x, float y, float z) {
        Vector3f along = level.transformDirection(new Vector3f(x, y, z));
        if (along.lengthSquared() > 1e-24f) {
            return along.normalize();
        }
        return Rotations.of(level, new Quaternionf()).normalize().transform(along.set(x, y, z));
    }

    /**
     * Places this object at a point in the level, leaving its children where they are relative to it. The point is in
     * the space Get World Position answers in, and is undone through the entity and every parent, so "put the sword
     * tip here" works on a body that has turned.
     *
     * <p>A bone an animation is driving cannot be moved, and says so rather than appearing to work: the next pose
     * would overwrite it. Same rule as the editor's gizmo.
     *
     * <p>Set tick after tick, the object is drawn moving smoothly from one tick's place to the next; set once, it is
     * there at once.
     *
     * @param position where, in the level
     * @param teleport a jump rather than a move: drawn there at once even when set tick after tick, and the physics on
     *     it and everything under it is carried there instead of being pushed, swung or dragged across the gap
     * @return whether it was written — false on a driven bone
     * @implNote Unreal's {@code SetWorldLocation}, Unity's {@code transform.position}.
     */
    @ScriptCallable(
            name = "setWorldPosition",
            keywords = {"world location", "position"})
    public boolean setLevelPosition(Vector3dc position, @ScriptPin(defaultValue = "false") boolean teleport) {
        if (isDrivenByPose()) {
            return false;
        }
        // undone from the tree's own origin, as levelPosition is worked out: the float matrix only ever holds what is
        // near it
        PrefabInstance tree = owner.tree();
        Vec3 origin = tree == null ? Vec3.ZERO : tree.levelOrigin(1f);
        Matrix4f toTree = tree == null
                ? new Matrix4f()
                : AffineInverse.invert(tree.hostToWorld(new Matrix4f(), 1f, origin.x, origin.y, origin.z));
        Vector3f inTree = toTree.transformPosition(
                new Vector3f((float) (position.x() - origin.x), (float) (position.y() - origin.y), (float)
                        (position.z() - origin.z)));
        setWorldPosition(inTree.x, inTree.y, inTree.z);
        if (teleport) {
            teleported(POSITION);
        }
        return true;
    }

    /**
     * Turns this object to face a direction in the level. Refused on a bone an animation is driving, as Set World
     * Position is. Set tick after tick, the object is drawn turning smoothly from one tick's rotation to the next, the
     * short way round; set once, it is turned at once.
     *
     * @param rotation x pitch, y yaw, z roll in degrees, in the level — the three Get World Rotation answers
     * @param teleport a jump rather than a turn: drawn turned at once even when set tick after tick, and the physics on
     *     it and everything under it is carried round with it instead of being swung
     * @return whether it was written — false on a driven bone
     * @implNote Unreal's {@code SetWorldRotation}.
     */
    @ScriptCallable(name = "setWorldRotation")
    public boolean setLevelRotationDegrees(Vector3f rotation, @ScriptPin(defaultValue = "false") boolean teleport) {
        if (isDrivenByPose()) {
            return false;
        }
        Quaternionf inTree =
                Rotations.of(levelToTree(), new Quaternionf()).normalize().mul(fromDegrees(rotation));
        rotation(inTree);
        if (teleport) {
            teleported(ROTATION);
        }
        return true;
    }

    /**
     * A rotation as the yaw/pitch/roll degrees the Inspector and the rotation writers use, laid out {@code x} pitch,
     * {@code y} yaw, {@code z} roll — JOML's own order for {@code getEulerAnglesYXZ}.
     *
     * <p>YXZ, matching {@link #fromDegrees} exactly: that builds with {@code rotationYXZ}, so only that order's own
     * decomposition round trips. Any other gives three numbers that rebuild a different rotation, and "read it, add
     * five degrees, write it back" drifts a little every time it runs.
     *
     * <p>Straight up or down, yaw and roll turn about the same axis, and JOML reads each from an {@code atan2} of two
     * near-zero numbers, which loses their sum: the heading. There it all goes in the yaw, read from where {@code +X}
     * ends up.
     */
    public static Vector3f degrees(Quaternionfc rotation) {
        Quaternionf q = new Quaternionf(rotation).normalize();
        Vector3f radians = q.getEulerAnglesYXZ(new Vector3f());
        Vector3f back = q.transform(new Vector3f(0f, 0f, 1f));
        if (back.x * back.x + back.z * back.z < 1e-10f) {
            Vector3f right = q.transform(new Vector3f(1f, 0f, 0f));
            radians.y = (float) Math.atan2(-right.z, right.x);
            radians.z = 0f;
        }
        return new Vector3f((float) Math.toDegrees(radians.x), (float) Math.toDegrees(radians.y), (float)
                Math.toDegrees(radians.z));
    }

    /** Yaw, pitch and roll degrees ({@link #degrees}' layout) as a rotation: around Y, then X, then Z. */
    public static Quaternionf fromDegrees(Vector3fc degrees) {
        return new Quaternionf()
                .rotationYXZ((float) Math.toRadians(degrees.y()), (float) Math.toRadians(degrees.x()), (float)
                        Math.toRadians(degrees.z()));
    }

    // ---- joint binding ----

    /**
     * Binds this object to a joint of a live pose, or clears the binding with a null source. Called by whichever
     * component animates the rig; nothing else should — a bone bound to a pose nobody evaluates freezes at whatever
     * that pose last held.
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
     * True when this object is a joint of some rig, whether or not anything is posing it.
     *
     * <p>Unlike {@link #isDrivenByPose()}, this answers "is this object's position real right now": a bound joint
     * with no live pose falls back to its reference pose, a good matrix but the wrong place to be. A collider must tell
     * those apart — a hurt box left at the bind pose is a sword an arrow hits where the sword is not (doc 28 §5.4) —
     * and {@code isDrivenByPose} alone cannot, being false for every object that was never a joint too.
     */
    public boolean isBoundToJoint() {
        return jointSource != null && jointIndex >= 0;
    }

    /** The pose this object is a joint of, or null — see {@link #bindToJoint}. */
    @Nullable
    public IPoseSource jointSource() {
        return jointSource;
    }

    /** Which joint of {@link #jointSource()} this object is; −1 for none. */
    public int jointIndex() {
        return jointIndex;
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

    /**
     * This object's own TRS as a matrix. Valid until the next call on this transform.
     *
     * <p>Between client ticks, the TRS where the frame draws it: a part set in one tick and the tick before it too is
     * drawn between the two, by how far the frame is into the tick ({@link FrameTime#partialTicks}), as an entity's
     * position is drawn between its ticks. Inside a tick, on a server, and inside {@link #beginAsOfTick}, the TRS as
     * it was set. So everything that asks during a frame — the drawing, a camera, an effect following the object, a
     * pose's root — sees the same place, and everything a tick does, or a frame does as of the tick, sees where the tick
     * put it.
     *
     * @implNote Unreal ticks on the frame, so a transform set every tick there is one set every frame and needs no
     *     interpolating; ours are set at 20 Hz and drawn at the display's rate. The TRS fields stay what was set:
     *     {@link #localPosition()} and the Inspector read them, never the drawn place.
     */
    public Matrix4f localMatrix() {
        Between between = this.between;
        if (between != null && between.movingTick == FrameTime.ticks()) {
            float along = FrameTime.tickInProgress() == FrameTime.NO_TICK
                            && AS_OF_TICK.get()[0] == 0
                    ? FrameTime.partialTicks()
                    : 1f;
            if (along < 1f) {
                return between.drawn(this, along, localMatrix);
            }
        }
        return localMatrix.translationRotateScale(
                localPosition.x,
                localPosition.y,
                localPosition.z,
                localRotation.x,
                localRotation.y,
                localRotation.z,
                localRotation.w,
                localScale.x,
                localScale.y,
                localScale.z);
    }

    /**
     * This object's matrix in the tree's root space — the entity's origin in the world, the prefab root in the editor.
     * Valid until the next call on this transform.
     *
     * <p>Ordinarily {@code parentSpace × local}: move a parent and everything under it moves. A bone driven by an
     * animation takes its matrix from the pose instead ({@code rigRoot.world × modelPose.matrix(joint)}) — the same
     * composition, precomputed: {@code ModelPose.computeFrom} already walked the joints in topological order, so
     * {@code matrix(joint)} contains every ancestor joint, for one array lookup instead of a multiply per level.
     * Anything parented under the bone composes off it normally. With nothing animating, a bone falls back to its own
     * TRS, its reference pose, which is editable.
     *
     * <p>"World" here is the tree's own, as a scene is Unity's — not the level. Where the object is in the level is
     * {@link ESObject#levelMatrix} / {@link ESObject#levelPosition}.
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
     *
     * <p>An object attached to another mount's object ({@link ESObject#attachTarget}) hangs from that one instead. The
     * two trees' spaces differ only by their host scales ({@link PrefabInstance#hostToWorld} applies it innermost), so
     * the target's matrix is carried over by their ratio, and what is drawn is the target's tree, the target, then the
     * offset: the object takes the target's scale, as an attached component does in Unreal.
     */
    public Matrix4f parentSpace(Matrix4f dest) {
        ESObject target = owner.attachTarget();
        if (target != null) {
            target.childSpace(dest);
            PrefabInstance own = owner.tree();
            PrefabInstance theirs = target.tree();
            if (own != null && theirs != null) {
                float ownScale = own.hostScale();
                float ratio = ownScale > 1e-6f ? theirs.hostScale() / ownScale : 1f;
                if (ratio != 1f) {
                    dest.scaleLocal(ratio);
                }
            }
            return dest;
        }
        ESObject parent = owner.parent();
        return parent == null ? dest.identity() : parent.childSpace(dest);
    }

    /**
     * Works the local TRS out again after {@link #parentSpace} changed under it (an attachment made or undone): each
     * part kept as it was, worked out so the object stays at {@code worldBefore}, or reset onto the new parent.
     */
    void settle(
            Matrix4f worldBefore,
            @Nullable AttachmentRule location,
            @Nullable AttachmentRule rotation,
            @Nullable AttachmentRule scale) {
        if (location == null) {
            location = AttachmentRule.KEEP_RELATIVE;
        }
        if (rotation == null) {
            rotation = AttachmentRule.KEEP_RELATIVE;
        }
        if (scale == null) {
            scale = AttachmentRule.KEEP_RELATIVE;
        }
        Matrix4f local = AffineInverse.invert(parentSpace(new Matrix4f())).mul(worldBefore);
        switch (location) {
            case KEEP_WORLD -> local.getTranslation(localPosition);
            case SNAP_TO_TARGET -> localPosition.zero();
            default -> {}
        }
        switch (rotation) {
            case KEEP_WORLD -> Rotations.of(local, localRotation).normalize();
            case SNAP_TO_TARGET -> localRotation.identity();
            default -> {}
        }
        switch (scale) {
            case KEEP_WORLD -> local.getScale(localScale);
            case SNAP_TO_TARGET -> localScale.set(1f);
            default -> {}
        }
        // hung from somewhere else, it is not on its way from where it hung before
        stopMoving();
        owner.stateChanged();
    }

    /**
     * Inverse of {@link #localToWorld()}, into a fresh matrix. Allocates rather than keeping a third scratch field on
     * every object in the world, which served no caller outside tests; whoever needs it per frame can add a
     * destination form.
     */
    public Matrix4f worldToLocal() {
        return AffineInverse.of(localToWorld(), new Matrix4f());
    }

    public Vector3f worldPosition(Vector3f dest) {
        return localToWorld().getTranslation(dest);
    }

    public Vector3f worldPosition() {
        return worldPosition(new Vector3f());
    }

    /**
     * Places this object at a point in the tree's root space, leaving its children where they are relative to it.
     * Expressed against {@link #parentSpace}, which for a bone-mounted object is the joint's basis and not the parent
     * object's world — see {@link ESObject#setParent} for what conflating the two costs.
     */
    public void setWorldPosition(float x, float y, float z) {
        Matrix4f parent = new Matrix4f();
        boolean asOfTick = beginAsOfTick();
        try {
            parentSpace(parent);
        } finally {
            endAsOfTick(asOfTick);
        }
        Vector3f local = AffineInverse.invert(parent).transformPosition(new Vector3f(x, y, z));
        willSet(POSITION);
        localPosition.set(local);
        wasSet(POSITION);
        owner.stateChanged();
    }

    // ---- ITransform: what a scene editor's gizmo drags ----

    /**
     * The tree-space position, a fresh vector per {@link ITransform}. For a bone an animation is driving this is the
     * pose's answer, not the bone's TRS, because {@link #localToWorld()} is: the gizmo asks where the object is, and
     * this is where it is.
     */
    @Override
    public Vector3f position() {
        return worldPosition();
    }

    @Override
    public Quaternionf rotation() {
        return Rotations.of(localToWorld(), new Quaternionf()).normalize();
    }

    /**
     * Refused while an animation is driving this bone, which {@link ITransform} allows for: the pose would overwrite
     * the TRS on the next frame, so the object would snap back with no explanation. Stop the transport and the bone,
     * its reference pose, is editable again — the rule Unity applies to a live Animator.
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
        Matrix4f space = new Matrix4f();
        boolean asOfTick = beginAsOfTick();
        try {
            parentSpace(space);
        } finally {
            endAsOfTick(asOfTick);
        }
        Quaternionf parent = Rotations.of(space, new Quaternionf()).normalize();
        willSet(ROTATION);
        localRotation.set(parent.invert().mul(rotation));
        wasSet(ROTATION);
        owner.stateChanged();
    }

    // ---- drawn between ticks ----

    private static final int POSITION = 0;
    private static final int ROTATION = 1;
    private static final int SCALE = 2;

    /**
     * How the TRS was set tick after tick ({@link #localMatrix}), made the first time a setter runs inside a client
     * tick: null on every transform no tick has moved, which is most of them — bones, an editor's, every server's.
     */
    @Nullable
    private Between between;

    /**
     * Position, rotation and scale as they were set tick after tick, each on its own: a rotation set once while the
     * position moves every tick turns at once. The rule is the material values' ({@code MeshRendererBase}): set in a
     * client tick when the tick before set it too, a part moves from where that tick left it; set again in the same
     * tick, it still moves from there, to the newer value; set anywhere else, or after a tick that left it alone, it
     * does not move.
     */
    private static final class Between {

        /** Per part: the client tick it was last set in, or {@link FrameTime#NO_TICK} when that was not in a tick. */
        private final long[] tick = {FrameTime.NO_TICK, FrameTime.NO_TICK, FrameTime.NO_TICK};

        /** Per part: whether the tick before its {@link #tick} set it too, which is what lets it move. */
        private final boolean[] continued = new boolean[3];

        /** Per part: whether the frames after its {@link #tick} draw it between where it was and where it is. */
        private final boolean[] moving = new boolean[3];

        /** The last client tick a part started moving in; nothing moves in the frames of any other. */
        private long movingTick = FrameTime.NO_TICK;

        /** What the tick before left each part at: what the frames after the tick move from. */
        private final Vector3f fromPosition = new Vector3f();

        private final Quaternionf fromRotation = new Quaternionf();
        private final Vector3f fromScale = new Vector3f(1f);

        /** Scratch for the drawn TRS, rewritten by every {@link #drawn}. */
        private final Vector3f position = new Vector3f();

        private final Quaternionf rotation = new Quaternionf();
        private final Vector3f scale = new Vector3f();

        private boolean movesNow(int part) {
            return moving[part] && tick[part] == movingTick;
        }

        private Matrix4f drawn(ESTransform transform, float along, Matrix4f dest) {
            Vector3f p = movesNow(POSITION)
                    ? fromPosition.lerp(transform.localPosition, along, position)
                    : transform.localPosition;
            Quaternionf r = movesNow(ROTATION)
                    ? fromRotation.slerp(transform.localRotation, along, rotation)
                    : transform.localRotation;
            Vector3f s = movesNow(SCALE) ? fromScale.lerp(transform.localScale, along, scale) : transform.localScale;
            return dest.translationRotateScale(p.x, p.y, p.z, r.x, r.y, r.z, r.w, s.x, s.y, s.z);
        }
    }

    /**
     * Whether the frames of this tick draw it between where two ticks set it ({@link #localMatrix}): its matrix then
     * differs from frame to frame while its TRS does not.
     */
    public boolean movesBetweenTicks() {
        Between between = this.between;
        return between != null && between.movingTick == FrameTime.ticks();
    }

    /** Before a setter writes {@code part}: which tick it is set in, and what it moves from if it moves. */
    private void willSet(int part) {
        long tick = FrameTime.tickInProgress();
        Between between = this.between;
        if (between == null) {
            if (tick == FrameTime.NO_TICK) {
                return;
            }
            between = this.between = new Between();
        }
        if (tick == FrameTime.NO_TICK) {
            between.continued[part] = false;
        } else if (between.tick[part] == tick - 1) {
            between.continued[part] = true;
            switch (part) {
                case POSITION -> between.fromPosition.set(localPosition);
                case ROTATION -> between.fromRotation.set(localRotation);
                default -> between.fromScale.set(localScale);
            }
        } else if (between.tick[part] != tick) {
            between.continued[part] = false;
        }
        between.tick[part] = tick;
    }

    /** After a setter wrote {@code part}: whether the frames after this tick draw it moving. */
    private void wasSet(int part) {
        Between between = this.between;
        if (between == null) {
            return;
        }
        boolean moves = between.continued[part]
                && switch (part) {
                    case POSITION -> !between.fromPosition.equals(localPosition);
                    case ROTATION -> !between.fromRotation.equals(localRotation);
                    default -> !between.fromScale.equals(localScale);
                };
        between.moving[part] = moves;
        if (moves) {
            between.movingTick = between.tick[part];
            anyMovingTick = between.movingTick;
        }
    }

    /** The last client tick any transform started moving in: while it is not the current one, nothing is between. */
    private static long anyMovingTick = FrameTime.NO_TICK;

    /** How many {@link #beginAsOfTick} stretches this thread is in. */
    private static final ThreadLocal<int[]> AS_OF_TICK = ThreadLocal.withInitial(() -> new int[1]);

    /**
     * Opens a stretch on this thread in which every transform answers where the tick put it, between ticks too: for
     * what a frame does that is not drawing — a level place asked as of the tick, a place worked out to be written
     * back, which a body at its tick and its parts between would get neither way right. Close it with
     * {@link #endAsOfTick} and what this answered; stretches nest. Costs nothing while nothing moves.
     *
     * @return whether a stretch was opened, for {@link #endAsOfTick}
     */
    static boolean beginAsOfTick() {
        if (anyMovingTick != FrameTime.ticks()) {
            return false;
        }
        AS_OF_TICK.get()[0]++;
        return true;
    }

    static void endAsOfTick(boolean begun) {
        if (begun) {
            AS_OF_TICK.get()[0]--;
        }
    }

    /**
     * {@code part} was just written as a teleport: drawn where it is from now on, a later write in the same tick moves
     * from there, and the object's components and everything under it are told ({@link ESObject#teleported}).
     *
     * @implNote Unreal's {@code bTeleport}, which is a physics flag alone: Unreal draws a component where it was put.
     *     Ours draws a part set tick after tick between the ticks, so a teleport also has to end that.
     */
    private void teleported(int part) {
        Between between = this.between;
        if (between != null) {
            between.moving[part] = false;
            if (between.tick[part] != FrameTime.NO_TICK) {
                between.continued[part] = true;
                switch (part) {
                    case POSITION -> between.fromPosition.set(localPosition);
                    case ROTATION -> between.fromRotation.set(localRotation);
                    default -> between.fromScale.set(localScale);
                }
            }
        }
        owner.teleported();
    }

    /** Written by something that is not a move — a copy, a load, a new parent: drawn where it is from now on. */
    void stopMoving() {
        Between between = this.between;
        if (between != null) {
            Arrays.fill(between.tick, FrameTime.NO_TICK);
            Arrays.fill(between.continued, false);
            Arrays.fill(between.moving, false);
        }
    }

    // ---- copying and serialization ----

    void copyFrom(ESTransform other) {
        localPosition.set(other.localPosition);
        localRotation.set(other.localRotation);
        localScale.set(other.localScale);
        stopMoving();
        owner.stateChanged();
    }

    /**
     * Writes {@code t}/{@code r}/{@code s} into the object's tag: three packed int arrays rather than annotated
     * fields, because NBT has no float array tag and {@link FloatPacking} is {@code ESObject}'s format (doc 03 §4).
     * {@code PrefabNbtContractTest} holds the bytes to it.
     */
    void writeInto(CompoundTag tag) {
        tag.putIntArray("t", FloatPacking.pack(new float[] {localPosition.x, localPosition.y, localPosition.z}));
        tag.putIntArray(
                "r",
                FloatPacking.pack(new float[] {localRotation.x, localRotation.y, localRotation.z, localRotation.w}));
        tag.putIntArray("s", FloatPacking.pack(new float[] {localScale.x, localScale.y, localScale.z}));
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
        stopMoving();
        owner.stateChanged();
    }

    @Override
    public String toString() {
        return "ESTransform(" + owner.name() + " @ " + localPosition.x + ", " + localPosition.y + ", " + localPosition.z
                + ")";
    }
}
