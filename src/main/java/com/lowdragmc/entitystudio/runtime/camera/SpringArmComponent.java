package com.lowdragmc.entitystudio.runtime.camera;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.IChildSpace;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>A camera boom</b> — Unreal's {@code USpringArmComponent}: an arm that reaches back from a pivot,
 * follows where the player looks, keeps out of walls, and carries whatever hangs off its end.
 *
 * <p>The third-person template puts a {@code CameraBoom} and a {@code FollowCamera} on the character as
 * two components, the camera attached to the boom ({@code TP_ThirdPersonCharacter.cpp:39-47}). Here
 * that is two objects: this component on one, a {@link CameraComponent} on a child of it. The child
 * hangs off the <b>end of the arm</b> ({@link #childSpace}) — so moving or rotating the camera's object
 * moves or tilts the lens relative to the arm, and the arm still follows the view.
 *
 * <h2>Where the arm starts</h2>
 *
 * <p>At the eyes Minecraft puts the camera at, moved by this object's translation — so an object
 * left where it was made is vanilla's pivot, and there is no switch to decide whether the transform
 * counts. ⚠️ Not Unreal's, whose boom starts where the component is: Minecraft's eyes move when the
 * body crouches, and the camera going down with them is what a player expects.
 *
 * <h2>⚠️ Everything under it hangs off the end</h2>
 *
 * <p>As in Unreal, whose spring arm answers every socket name with its end
 * ({@code SpringArmComponent.cpp:262-287}). So it wants an object of its own, the way the template
 * gives it a component of its own: on the root it would carry the whole rig off to the end of the arm.
 *
 * <h2>First person</h2>
 *
 * <p>The arm folds away: vanilla puts a first-person camera at the eyes and nothing about a boom
 * means anything there. What still applies is where the pivot is and where the arm aims.
 */
@ScriptClass(category = "es_camera")
public class SpringArmComponent extends ESComponent implements IChildSpace {

    public static final String TYPE = "spring_arm";

    // ⚠️ What a script sets here is set on the copy it runs on, as Unreal's arm replicates nothing: the view is the
    // client's, so an arm that should change for its player changes there — a zoom on aim, from the input's own run.

    /**
     * <b>How far back the arm reaches</b>, in blocks. Unreal's {@code TargetArmLength}. Vanilla's
     * third person is 4, and that is the default.
     */
    @Configurable(name = "es.spring_arm.length", tips = "es.spring_arm.length.tip")
    @ConfigNumber(
            range = {0f, 16f},
            wheel = 0.5f)
    @ScriptProperty(keywords = {"zoom", "distance"})
    public float targetArmLength = 4f;

    /**
     * <b>Where the end sits relative to the arm</b>, in blocks, in the arm's own space: +X right, +Y up,
     * +Z further back. Unreal's {@code SocketOffset} ({@code SpringArmComponent.cpp:187}), the
     * over-the-shoulder camera — it turns with the arm, and the sweep reaches to it.
     */
    @Configurable(name = "es.spring_arm.socket_offset", tips = "es.spring_arm.socket_offset.tip")
    @ConfigNumber(
            range = {-8f, 8f},
            wheel = 0.25f)
    @ScriptProperty(keywords = "over the shoulder")
    public Vector3f socketOffset = new Vector3f();

    /**
     * <b>Where the pivot sits, without turning with anything</b>, in blocks. Unreal's
     * {@code TargetOffset} ({@code SpringArmComponent.cpp:130}): world space there, the body's up
     * frame here — which is the level's unless something has turned the body over (doc 43).
     */
    @Configurable(name = "es.spring_arm.target_offset", tips = "es.spring_arm.target_offset.tip")
    @ConfigNumber(
            range = {-8f, 8f},
            wheel = 0.25f)
    @ScriptProperty
    public Vector3f targetOffset = new Vector3f();

    /**
     * <b>Whether the arm shortens rather than go through a wall.</b> Unreal's {@code bDoCollisionTest}.
     * Swept the way vanilla sweeps its own arm ({@code Camera.getMaxZoom}): a small box, against what
     * can be seen.
     */
    @Configurable(name = "es.spring_arm.collision_test", tips = "es.spring_arm.collision_test.tip")
    @ScriptProperty
    public boolean doCollisionTest = true;

    /**
     * <b>Whether the arm follows where the player looks.</b> Unreal's {@code bUsePawnControlRotation}
     * ({@code SpringArmComponent.h:57}), which its third-person template turns on
     * ({@code TP_ThirdPersonCharacter.cpp:42}). Off, the arm points the way its object does: a
     * fixed angle for a level, a security camera, a shot in a cutscene. The object's −Z is the arm's
     * look, the way the rig faces, so an unrotated object looks where the body does.
     */
    @Configurable(name = "es.spring_arm.follow_view", tips = "es.spring_arm.follow_view.tip")
    @ScriptProperty(keywords = "use pawn control rotation")
    public boolean followViewRotation = true;

    /**
     * <b>Per axis, whether the view decides it</b> — Unreal's {@code bInheritYaw} / {@code Pitch} /
     * {@code Roll} ({@code SpringArmComponent.h:61-69}), applied after {@link #followViewRotation} as
     * Unreal applies them ({@code SpringArmComponent.cpp:70-87}). Inherit Pitch off while following
     * is the isometric arm: it swings round with the player and keeps the angle it was set at.
     */
    @Configurable(name = "es.spring_arm.inherit_yaw", tips = "es.spring_arm.inherit.tip")
    @ScriptProperty
    public boolean inheritYaw = true;

    /**
     * <b>Whether the view decides the arm's pitch</b> — Unreal's {@code bInheritPitch}. Off while following is the
     * isometric arm: it swings round with the player and keeps the angle it was set at.
     */
    @Configurable(name = "es.spring_arm.inherit_pitch", tips = "es.spring_arm.inherit.tip")
    @ScriptProperty
    public boolean inheritPitch = true;

    /** <b>Whether the view decides the arm's roll</b> — Unreal's {@code bInheritRoll}. */
    @Configurable(name = "es.spring_arm.inherit_roll", tips = "es.spring_arm.inherit.tip")
    @ScriptProperty
    public boolean inheritRoll = true;

    /**
     * <b>How fast the arm catches up with where the body is looking</b>, per second. Unreal's
     * {@code CameraRotationLagSpeed}; <b>0 is instant and is the default</b>, one number where Unreal
     * has a speed and an enable flag that both say the same thing.
     *
     * <p>The catch-up is exponential and does not depend on the frame rate. ⚠️ While it is catching
     * up the crosshair and what a click hits point different ways, because the game aims from the
     * body rather than from the camera.
     */
    @Configurable(name = "es.spring_arm.rotation_lag", tips = "es.spring_arm.rotation_lag.tip")
    @ConfigNumber(
            range = {0f, 100f},
            wheel = 0.5f)
    @ScriptProperty(name = "rotationLag", keywords = "camera rotation lag speed")
    public float rotationLagSpeed = 0f;

    /**
     * <b>How fast the pivot catches up with where the body is</b>, per second. Unreal's
     * {@code CameraLagSpeed} ({@code SpringArmComponent.h:101}); 0 is instant.
     *
     * <p>⚠️ <b>The pivot lags, not the camera</b> — Unreal's own comment: "we lag the target, not the
     * actual camera position, so rotating the camera around does not have lag". The sweep starts from
     * the lagged pivot, so a lagging arm still shortens against the wall it is really behind.
     */
    @Configurable(name = "es.spring_arm.position_lag", tips = "es.spring_arm.position_lag.tip")
    @ConfigNumber(
            range = {0f, 100f},
            wheel = 0.5f)
    @ScriptProperty(name = "positionLag", keywords = "camera lag speed")
    public float positionLagSpeed = 0f;

    /** How far the pivot may fall behind, in blocks; 0 is no limit. Unreal's {@code CameraLagMaxDistance}. */
    @Configurable(name = "es.spring_arm.lag_max_distance", tips = "es.spring_arm.lag_max_distance.tip")
    @ConfigNumber(
            range = {0f, 16f},
            wheel = 0.5f)
    @ScriptProperty(keywords = "camera lag max distance")
    public float lagMaxDistance = 0f;

    @Override
    public String type() {
        return TYPE;
    }

    // ---- placing the arm ----

    /**
     * <b>Places the arm for a viewer</b> — Unreal's {@code UpdateDesiredArmLocation}
     * ({@code SpringArmComponent.cpp:93-225}), in its order: the aim, its lag, the pivot, its lag, the
     * arm back along the aim, the socket offset, the sweep from the pivot to where the end wants to be.
     *
     * <p>{@code dest.pivot} is where the arm starts, {@code dest.position} where it ends and
     * {@code dest.rotation} which way it looks — the end's frame, in the viewer's space. Folded in
     * first person: the end is the pivot.
     *
     * <p>Only a {@linkplain CameraViewer#live live} placement moves the lag along; any other asks where
     * the arm would be and leaves it alone.
     */
    public CameraView place(CameraViewer viewer, CameraView dest) {
        Vector3f aimed = aimedRotation(viewer.viewYaw, viewer.viewPitch, viewer.partialTicks, new Vector3f());
        float yaw = aimed.x;
        float pitch = aimed.y;
        float roll = aimed.z;
        if (viewer.live) {
            followTowards(yaw, pitch, viewer.lagSeconds);
            yaw = this.yaw;
            pitch = this.pitch;
        }
        if (viewer.detached && viewer.reversed) {
            // vanilla turns its own third-person camera round the same way (Camera.setup:64)
            yaw += 180f;
            pitch = -pitch;
            roll = -roll;
        }
        viewer.inFrame(CameraView.lensRotation(yaw, pitch, roll, dest.rotation));

        // ⚠️ Recomputed rather than cached: an arm bound to a joint rides the joint, and a bone moving
        // under a still object has to be seen
        Vector3f offset = CameraComponent.offsetFromEyes(owner(), tree(), viewer.partialTicks, new Vector3f());
        Vector3f target =
                viewer.frame == null ? new Vector3f(targetOffset) : viewer.frame.transform(new Vector3f(targetOffset));
        dest.pivot.set(
                viewer.eyeX + offset.x + target.x,
                viewer.eyeY + offset.y + target.y,
                viewer.eyeZ + offset.z + target.z);
        if (viewer.live) {
            followPivotTowards(dest.pivot, viewer.lagSeconds, dest.pivot);
        }

        dest.position.set(dest.pivot);
        dest.fov = 0f;
        if (!viewer.detached) {
            if (viewer.live) {
                lastReach = 0f;
                lastClearReach = 0f;
            }
            return dest;
        }
        // back along the aim and across by the socket offset, in the arm's own space: +Z is behind a lens
        Vector3f local = new Vector3f(socketOffset).add(0f, 0f, targetArmLength * viewer.armScale);
        CameraViewer.Sweep sweep = doCollisionTest ? viewer.sweep : null;
        float full = viewer.live ? local.length() : 0f;
        reachBack(dest, local, sweep);
        if (viewer.live) {
            lastReach = full;
            lastClearReach = sweep == null ? Float.NaN : (float) dest.position.distance(dest.pivot);
        }
        return dest;
    }

    /**
     * <b>Reaches from the pivot to the end</b>: {@code local} turned by the view's rotation, then
     * shortened to where {@code sweep} says something is in the way — Unreal's sweep from the arm's
     * origin to where it wants the end ({@code SpringArmComponent.cpp:191-213}), and vanilla's
     * {@code getMaxZoom} for its own arm.
     *
     * @param local the reach in the lens's own space: +X right, +Y up, +Z behind it
     * @param sweep what may not be reached through, or null for nothing
     */
    static CameraView reachBack(CameraView dest, Vector3f local, @Nullable CameraViewer.Sweep sweep) {
        Vector3f reach = dest.rotation.transform(local);
        dest.position.set(dest.pivot).add(reach.x, reach.y, reach.z);
        if (sweep != null) {
            double full = reach.length();
            if (full > 1e-6) {
                double clear = sweep.reach(dest.pivot, dest.position);
                if (clear < full) {
                    dest.position.set(dest.pivot).fma(clear / full, new Vector3d(reach));
                }
            }
        }
        return dest;
    }

    // ---- what hangs off it ----

    /** The end the game last placed this arm at, in the tree's space; null before it has placed it. */
    @Nullable
    private Matrix4f live;

    /**
     * <b>The end of the arm, as the tree sees it</b> — where every child of this object hangs.
     *
     * <p>Where the game last placed the arm, when it is the one being looked through; the arm at rest
     * in the editor, which has nobody to look through; and otherwise where the arm would be for the
     * body's own view — a server, or somebody else's body — without the lag or the sweep, which only
     * the one drawing it keeps.
     */
    @Override
    @Nullable
    public Matrix4f childSpace(Matrix4f dest) {
        PrefabInstance tree = tree();
        if (tree == null || owner() == null) {
            return null;
        }
        Entity host = tree.host();
        if (host != null && live != null) {
            return dest.set(live);
        }
        CameraViewer viewer =
                host == null ? CameraComponent.restViewer(tree, true, lens()) : CameraComponent.bodyViewer(host, 1f);
        return endInTree(place(viewer, new CameraView()), 1f, dest);
    }

    /**
     * <b>Where this arm is for a body standing still</b>, in the prefab's own space — what the editor
     * draws; {@link CameraComponent#restView}'s arm, aimed within the limits of the camera it carries.
     */
    public CameraView restView(CameraView dest) {
        return CameraComponent.inPrefabSpace(place(CameraComponent.restViewer(tree(), true, lens()), dest));
    }

    /** The camera this arm carries — on its object or under it — or null. */
    @Nullable
    private CameraComponent lens() {
        ESObject object = owner();
        return object == null ? null : object.getComponentInChildren(CameraComponent.class);
    }

    /**
     * <b>Hangs this arm's children off where it was just placed</b> — Unreal's
     * {@code UpdateChildTransforms} after a placement ({@code SpringArmComponent.cpp:220-224}).
     * Called by whoever placed it for the frame being drawn.
     */
    void publish(CameraView placed, float partialTicks) {
        if (live == null) {
            live = new Matrix4f();
        }
        endInTree(placed, partialTicks, live);
    }

    /**
     * Forgets the last placement — the arm is no longer the one being looked through — and where its
     * lag had got to: looked through again after a cut, it starts where the body is rather than
     * swinging over from wherever it was left, which a body that moved in the meantime is not.
     */
    public void unpublish() {
        live = null;
        placed = false;
        pivotPlaced = false;
    }

    /**
     * An arm's end, placed in the viewer's space, as a matrix in the tree's space — carrying the
     * scale of the arm's object and of the tree, so what hangs off it scales with the rest of the
     * rig as a child of a spring arm does in Unreal (the socket is composed with the component's
     * transform, {@code SpringArmComponent.cpp:268-271}).
     */
    Matrix4f endInTree(CameraView placed, float partialTicks, Matrix4f dest) {
        Matrix4f rig = CameraComponent.rigFromTree(
                tree(), partialTicks, placed.position.x, placed.position.y, placed.position.z, new Matrix4f());
        float scale = endScale();
        // origin at the end itself, so the level-sized numbers cancel before anything is a float
        return dest.set(rig)
                .invert()
                .mul(new Matrix4f()
                        .translationRotateScale(
                                0f,
                                0f,
                                0f,
                                placed.rotation.x,
                                placed.rotation.y,
                                placed.rotation.z,
                                placed.rotation.w,
                                scale,
                                scale,
                                scale));
    }

    /** The scale what hangs off the end is drawn at: the tree's, and this object's in it. */
    float endScale() {
        PrefabInstance tree = tree();
        ESObject object = owner();
        return (tree == null ? 1f : tree.hostScale())
                * (object == null
                        ? 1f
                        : ColliderComponent.uniformScale(object.transform().localToWorld()));
    }

    // ---- where it aims ----

    /**
     * <b>Where this arm points</b>, in yaw/pitch/roll — Unreal's
     * {@code USpringArmComponent::GetTargetRotation} ({@code SpringArmComponent.cpp:54-90}) in its
     * three stages: start from the object's own rotation; if {@link #followViewRotation}, replace it
     * with the view; per axis, take back what is not inherited. ⚠️ The third stage runs whether or not
     * the second did, which is what makes "follow the yaw, keep my pitch" expressible at all.
     *
     * @param dest receives {@code (yaw, pitch, roll)} in degrees
     */
    public Vector3f aimedRotation(float viewYaw, float viewPitch, float partialTicks, Vector3f dest) {
        if (followViewRotation && inheritYaw && inheritPitch && inheritRoll) {
            return dest.set(viewYaw, viewPitch, 0f); // the ordinary case, and no matrices for it
        }
        Vector3f own = ownRotation(partialTicks, dest);
        if (!followViewRotation) {
            return own;
        }
        float yaw = inheritYaw ? viewYaw : own.x;
        float pitch = inheritPitch ? viewPitch : own.y;
        float roll = inheritRoll ? 0f : own.z;
        return dest.set(yaw, pitch, roll);
    }

    /**
     * The way this object looks, in angles against the body's up — its rotation as a lens
     * ({@link CameraComponent#ownLens}), read back by {@link CameraView#lensAngles}.
     *
     * <p>⚠️⚠️ <b>As a lens, which looks down −Z</b>: the arm looks down the object's −Z, the way the rig
     * faces, and {@code lensAngles} reads that axis as forward. Read with
     * {@link Orientation#yawPitchRollOf}, which takes +Z, an unrotated fixed arm looked straight back
     * at the body.
     */
    private Vector3f ownRotation(float partialTicks, Vector3f dest) {
        Quaternionf own = CameraComponent.ownLens(owner(), tree(), partialTicks, new Quaternionf());
        if (own == null) {
            return dest.set(0f, 0f, 0f);
        }
        return CameraView.lensAngles(own, dest);
    }

    // ---- lag ----

    /** Where the arm aims, once eased; meaningful after a live placement. */
    private float yaw;

    private float pitch;

    /**
     * Whether {@link #yaw}/{@link #pitch} hold anything yet. ⚠️ Without it a lagging arm would spend
     * its first seconds swinging round from zero, because "catch up" and "have never been anywhere"
     * are the same state in the fields alone. The first placement jumps; every one after it eases.
     */
    private boolean placed;

    public float yaw() {
        return yaw;
    }

    public float pitch() {
        return pitch;
    }

    // ---- what the last live placement did, for the debugger ----
    //
    // Unreal keeps the same two answers on the arm for the same reason (bIsCameraFixed /
    // UnfixedCameraPosition, SpringArmComponent.h:128-136, written in UpdateDesiredArmLocation,
    // .cpp:190-206): the sweep's verdict is otherwise gone the moment the end is placed. A field store
    // or two per live placement, and nothing for any other.

    /** Where the arm was last told to aim, before its lag — what {@link #followTowards} was handed. */
    private float aimYaw;

    private float aimPitch;
    /** How far the arm wanted to reach at the last live placement, blocks; 0 folded in first person. */
    private float lastReach;
    /** How far it got before the level was in the way; NaN when nothing was swept (collision test off). */
    private float lastClearReach = Float.NaN;

    /** The yaw the arm was last told to aim at, degrees — {@link #yaw} is where its lag has got to. */
    public float aimYaw() {
        return aimYaw;
    }

    /** The pitch the arm was last told to aim at, degrees — {@link #pitch} is where its lag has got to. */
    public float aimPitch() {
        return aimPitch;
    }

    /** Whether a live placement has put the arm anywhere yet; before one, the lag has nothing to ease from. */
    public boolean isPlaced() {
        return placed;
    }

    /**
     * <b>How far the arm wanted to reach</b> at the last live placement — the arm's length times the body's
     * scale, with the socket offset — in blocks; 0 while it is folded in first person. Unreal's distance to
     * {@code GetUnfixedCameraPosition}.
     */
    public float lastReach() {
        return lastReach;
    }

    /**
     * <b>How far it got</b> before something was in the way, in blocks — less than {@link #lastReach} is
     * Unreal's {@code IsCollisionFixApplied}; NaN when nothing was swept.
     */
    public float lastClearReach() {
        return lastClearReach;
    }

    /**
     * <b>How far the pivot is behind where the body puts it</b>, in blocks — 0 with no position lag; at
     * {@link #lagMaxDistance} when that is holding it, which is when Unreal's lag markers turn red
     * ({@code SpringArmComponent.cpp:157-176}).
     */
    public double pivotLag() {
        return pivotPlaced ? pivot.distance(body) : 0.0;
    }

    /**
     * <b>Eases toward where the view is</b>, or jumps there with no lag — {@code FMath::QInterpTo}
     * ({@code UnrealMath.cpp:2752}): a speed at or below zero returns the target, otherwise
     * interpolate by {@code clamp(speed · dt, 0, 1)}. ⚠️ The yaw the short way round: 179° to −179°
     * is two degrees, not 358.
     */
    public void followTowards(float targetYaw, float targetPitch, float deltaSeconds) {
        aimYaw = targetYaw;
        aimPitch = targetPitch;
        if (rotationLagSpeed <= 0f || !placed) {
            yaw = targetYaw;
            pitch = targetPitch;
            placed = true;
            return;
        }
        float alpha = Math.min(1f, Math.max(0f, rotationLagSpeed * deltaSeconds));
        yaw = net.minecraft.util.Mth.rotLerp(alpha, yaw, targetYaw);
        pitch = net.minecraft.util.Mth.lerp(alpha, pitch, targetPitch);
    }

    /**
     * <b>Carries the eased aim across a turn of the body's up</b> (doc 43): the view's yaw has just
     * taken the twist between the old frame and the new ({@code GravityView}), and without the same
     * twist here a lagging arm would swing through it.
     */
    public void twistYaw(float degrees) {
        if (placed) {
            yaw += degrees;
        }
    }

    /** Where the pivot was left, in the viewer's space, and whether it has been anywhere. */
    private final Vector3d pivot = new Vector3d();

    private boolean pivotPlaced;
    /** Where the body was last time — the teleport test's reference, and only that. */
    private final Vector3d body = new Vector3d();

    /**
     * <b>Eases the pivot toward where the body puts it</b> — {@code FMath::VInterpTo}
     * ({@code UnrealMath.cpp:2584}), then Unreal's distance clamp ({@code SpringArmComponent.cpp:157-164}).
     *
     * <p>⚠️ Doubles: a level reaches ±30,000,000, and a pivot lagged in floats jitters out there.
     *
     * @param target where the pivot wants to be; may be {@code dest}
     */
    public Vector3d followPivotTowards(Vector3d target, float deltaSeconds, Vector3d dest) {
        boolean teleported = pivotPlaced && target.distanceSquared(body) > SNAP_DISTANCE * SNAP_DISTANCE;
        body.set(target);
        if (positionLagSpeed <= 0f || !pivotPlaced || teleported) {
            pivot.set(target);
            pivotPlaced = true;
            return dest.set(pivot);
        }
        double alpha = Math.min(1f, Math.max(0f, positionLagSpeed * deltaSeconds));
        pivot.lerp(target, alpha);
        if (lagMaxDistance > 0f) {
            double behind = pivot.distance(target);
            if (behind > lagMaxDistance) {
                pivot.sub(target).mul(lagMaxDistance / behind).add(target);
            }
        }
        return dest.set(pivot);
    }

    /**
     * ⚠️ <b>Further than anything moves under its own power between two frames</b> — a respawn, a
     * portal, a pearl, or looking through another body. Minecraft has nothing like Unreal's
     * {@code ApplyWorldOffset} for it, and without this the pivot flies the whole way through the
     * terrain between. Measured against where the body was, not where the pivot is: a slow lag
     * legitimately sits far behind a fast body, and snapping then would pop exactly when it works.
     */
    private static final double SNAP_DISTANCE = 16.0;

    @Override
    public String toString() {
        return "SpringArmComponent{length=" + targetArmLength + ", socket=" + socketOffset + ", lag=" + rotationLagSpeed
                + "/" + positionLagSpeed + "}";
    }
}
