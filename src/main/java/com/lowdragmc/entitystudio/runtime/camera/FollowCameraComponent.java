package com.lowdragmc.entitystudio.runtime.camera;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>"While you are looking through this prefab, the camera behaves like this."</b>
 *
 * <p>Unreal's {@code UCameraComponent} + {@code USpringArmComponent}, which the third-person
 * template likewise hangs on the character as two ordinary components
 * ({@code TP_ThirdPersonCharacter.h:28,32}) rather than building into the pawn.
 *
 * <h2>It follows the body, and the only reason it remembers where it was is lag</h2>
 *
 * <p>{@link #yaw}/{@link #pitch} are this camera's own copy of where it is pointing, eased toward
 * the host's angles every frame — {@link #rotationLagSpeed} is the whole reason they exist, because
 * "approach the target" needs somewhere to approach it from.
 *
 * <p>⚠️ <b>They are not a way to aim the camera somewhere the body is not.</b> There was a switch
 * for that for two commits, on the theory that free look and cutscenes needed the camera off the
 * body. They do not:
 *
 * <ul>
 *   <li><b>A cutscene or a finisher changes which entity the viewport is</b> —
 *       {@code APlayerController::SetViewTarget} in Unreal, {@code Minecraft.setCameraEntity} here
 *       (what {@code /spectate} uses). See {@code ESCameraDriver.viewThrough}. ⭐ That keeps the
 *       crosshair and what a click hits in agreement, because {@code GameRenderer.pick} raycasts
 *       from the camera entity too — which aiming the camera away from its body cannot do.</li>
 *   <li><b>Free look wants the movement reference frame frozen, not the camera detached.</b> What a
 *       player holding Alt is asking for is "do not change where I walk", and that is the input
 *       layer's to say.</li>
 * </ul>
 *
 * <p>⚠️ Rotation lag does briefly point the camera somewhere the body is not, and pays exactly that
 * price: while it is catching up, the crosshair and the raycast disagree. Its tooltip says so.
 *
 * <h2>⚠️ Nothing here crosses the wire</h2>
 *
 * <p>Where your camera points is <b>yours</b>. The server reconstructs movement from the request's
 * own yaw ({@code CharacterIntentBlock.yaw}, which travels), and other clients draw your body from
 * the replicated {@code MoveState} orientation. Neither needs to know where you are looking, which
 * is why none of this is {@code ESStateField.NET} and why the whole layer is a client-side reader
 * of an authored asset.
 *
 * <p>Unreal draws the line in the same place: {@code AController::ControlRotation} is a bare
 * {@code UPROPERTY()} with no {@code Replicated} ({@code Controller.h:92-94}) — it reaches the
 * server inside the input command, exactly as ours does.
 *
 * <h2>Which one is in charge</h2>
 *
 * <p>The component on whatever {@code Minecraft.getCameraEntity()} is wearing. Usually that is the
 * local player; under {@code /spectate}, or on a future cutscene entity, it follows by itself.
 *
 * <p>⚠️ <b>That is a different question from the one the input layer asks.</b>
 * {@code PlayerInputComponent} asks "am I <i>steering</i> this body"
 * ({@code MovementRole.simulates()}); this asks "am I <i>looking through</i> it". They agree for an
 * ordinary player and come apart the moment anything spectates.
 *
 * <h2>Fields that only mean something in third person</h2>
 *
 * <p>{@link #distance} is one: in first person the camera sits at the eyes and there is nothing to
 * pull back from. {@code Camera.setup}'s own {@code detached} flag is the switch, and the driver
 * reads it rather than this component guessing.
 */
public class FollowCameraComponent extends ESComponent {

    public static final String TYPE = "camera";

    /**
     * <b>How far back the camera sits in third person</b>, in blocks. Unreal's
     * {@code USpringArmComponent.TargetArmLength}.
     *
     * <p>Vanilla's is 4, and that is the default here so that adding the component changes nothing
     * until somebody moves the slider.
     *
     * <p>⚠️ <b>The collision pull-in is not ours and does not need to be.</b> {@code Camera.getMaxZoom}
     * already raycasts eight corner points against {@code ClipContext.Block.VISUAL} and shortens to
     * the nearest hit — a spring arm's whole reason for existing, already in the game. This number
     * is the length it starts from.
     */
    @Configurable(name = "es.camera.distance", tips = "es.camera.distance.tip")
    @ConfigNumber(range = {0f, 16f}, wheel = 0.5f)
    public float distance = 4f;

    /**
     * <b>How far the view is rolled</b>, in degrees. Positive tips the horizon clockwise.
     *
     * <p>⚠️ <b>Vanilla has this and never uses it.</b> {@code Camera.setup} builds its
     * {@code ComputeCameraAngles} event with a hard-coded {@code 0} for roll and then applies
     * whatever comes back, so a banking vehicle or a hit reaction costs one number rather than a
     * mixin. It is here in the first round precisely because it is the cheapest proof that the
     * angle path works end to end.
     */
    @Configurable(name = "es.camera.roll", tips = "es.camera.roll.tip")
    @ConfigNumber(range = {-180f, 180f}, wheel = 5f)
    public float roll = 0f;

    /**
     * <b>How far up and down the view may be aimed</b>, in degrees. Unreal's
     * {@code APlayerCameraManager.ViewPitchMin} / {@code ViewPitchMax}.
     *
     * <p>Defaults are Minecraft's own ±90 — straight up and straight down — so a fresh component
     * changes nothing. Narrowing them is what a vehicle, a mounted gun or a fixed-angle level wants.
     *
     * <p>⚠️ <b>Narrower than vanilla works; wider does not.</b> {@code Entity.turn} clamps to ±90
     * itself, after we have had our say, so a value outside that range is silently ignored. Going
     * wider would need a mixin on that method and nothing has asked for it — a camera that can look
     * past straight up is a somersault, not a setting.
     *
     * <p>⚠️ Applied to the <b>result</b>, not to the increment — see {@link #allowedPitchDelta},
     * which is where that conversion lives. {@code PlayerInputComponent.applyControlRotation} is the
     * one caller.
     */
    @Configurable(name = "es.camera.pitch_min", tips = "es.camera.pitch_limit.tip")
    @ConfigNumber(range = {-90f, 90f}, wheel = 5f)
    public float pitchMin = -90f;

    @Configurable(name = "es.camera.pitch_max", tips = "es.camera.pitch_limit.tip")
    @ConfigNumber(range = {-90f, 90f}, wheel = 5f)
    public float pitchMax = 90f;

    /**
     * <b>Sideways offset of the camera</b>, in blocks, positive to the right. Unreal's
     * {@code USpringArmComponent.SocketOffset} on its Y — the over-the-shoulder camera.
     *
     * <p>Applied in <b>camera space</b>, at the far end of the arm, so it slides with the view
     * rather than along a world axis. That is Unreal's choice too, and its own comment says why:
     * offsetting the camera component instead would move it out from under the collision trace that
     * shortens the arm.
     *
     * <p>⚠️ Third person only, like {@link #distance} — {@code Camera.setup} does not move the
     * camera at all when it is attached to the eyes.
     */
    @Configurable(name = "es.camera.side_offset", tips = "es.camera.side_offset.tip")
    @ConfigNumber(range = {-8f, 8f}, wheel = 0.25f)
    public float sideOffset = 0f;

    /** Vertical offset, in blocks, positive upward. {@link #sideOffset}'s other axis. */
    @Configurable(name = "es.camera.height_offset", tips = "es.camera.height_offset.tip")
    @ConfigNumber(range = {-8f, 8f}, wheel = 0.25f)
    public float heightOffset = 0f;

    /**
     * <b>How fast the camera catches up with where the body is looking</b>, per second. Unreal's
     * {@code USpringArmComponent.CameraRotationLagSpeed}.
     *
     * <p>⚠️ <b>Zero means instant, and is the default</b> — same convention as Unreal's
     * ({@code "zero is instant (no lag)"}), so a fresh component behaves exactly like vanilla and
     * lag is something an author turns on rather than off.
     *
     * <p>⭐ <b>One number where Unreal has two.</b> It pairs {@code CameraRotationLagSpeed} with a
     * {@code bEnableCameraRotationLag} bool, and then has to say in the tooltip that zero also
     * disables it. A speed of zero already means "no lag"; the bool is a second way to say the same
     * thing and a second thing to get wrong.
     *
     * <p>⚠️ This used to cite {@code SharedSettings.bodyLookLeash} as the same reasoning — one angle
     * collapsing Unreal's two orientation bools. That collapse has since been undone: Unreal has no
     * leash, and {@code bOrientRotationToMovement} is a flag on its input producer, kept as a flag
     * on ours ({@code PlayerInputComponent}). The argument above stands on
     * its own; the precedent it claimed does not.
     *
     * <p>The catch-up is exponential, so how far it gets in a given time is
     * {@code 1 − e^(−speed·seconds)} and <b>does not depend on the frame rate</b>: 1.0 covers about
     * 63% of the gap in one second whether the client is drawing at 30 fps or 240.
     */
    @Configurable(name = "es.camera.rotation_lag", tips = "es.camera.rotation_lag.tip")
    @ConfigNumber(range = {0f, 100f}, wheel = 0.5f)
    public float rotationLagSpeed = 0f;

    /**
     * <b>How fast the camera catches up with where the body <i>is</i></b>, per second. Unreal's
     * {@code USpringArmComponent.CameraLagSpeed} ({@code SpringArmComponent.h:101}), and the other
     * half of a spring arm's lag — {@link #rotationLagSpeed} is the one that turns.
     *
     * <p>⭐ This is the one that reads as weight: a body that starts, stops or lands leaves the
     * camera behind for a moment and is caught up with. Zero is instant, and is vanilla.
     *
     * <p>⚠️ <b>The pivot is lagged, not the camera</b> — Unreal's own comment says why
     * ({@code "We lag the target, not the actual camera position, so rotating the camera around does
     * not have lag"}), and it is the difference between a camera that trails a moving body and one
     * that swings drunkenly whenever the mouse moves. Everything downstream follows: the collision
     * sweep starts from the lagged pivot, so an arm that is lagging still shortens against the wall
     * it is actually behind.
     */
    @Configurable(name = "es.camera.position_lag", tips = "es.camera.position_lag.tip")
    @ConfigNumber(range = {0f, 100f}, wheel = 0.5f)
    public float positionLagSpeed = 0f;

    /**
     * <b>How far the pivot may fall behind</b>, in blocks; 0 means no limit. Unreal's
     * {@code CameraLagMaxDistance} ({@code SpringArmComponent.h:113}), which likewise treats 0 as
     * off.
     *
     * <p>What it is for: lag is a fraction per second, so a body that keeps accelerating keeps
     * gaining. A cap turns "the camera is somewhere behind me" into a bounded amount of behind.
     */
    @Configurable(name = "es.camera.lag_max_distance", tips = "es.camera.lag_max_distance.tip")
    @ConfigNumber(range = {0f, 16f}, wheel = 0.5f)
    public float lagMaxDistance = 0f;

    /**
     * <b>The field of view this camera renders at</b>, in degrees; <b>0 leaves the player's own
     * setting alone</b>. Unreal's {@code UCameraComponent.FieldOfView}
     * ({@code FollowCameraComponent.h:44}).
     *
     * <p>⚠️ <b>Zero is "no opinion" rather than a value</b>, and unlike the other defaults here it
     * cannot be "whatever vanilla uses" — there is no such number. FOV is a slider the player owns,
     * and a prefab that set it unconditionally would take it away from them. Setting it is
     * therefore a deliberate act: a scope, a fixed-angle level, a vehicle.
     *
     * <p>⚠️ While set it also overrides vanilla's own FOV effects — the sprint widening and the
     * pull-in underwater — because it replaces the number those produced.
     */
    @Configurable(name = "es.camera.fov", tips = "es.camera.fov.tip")
    @ConfigNumber(range = {0f, 170f}, wheel = 5f)
    public float fov = 0f;

    /**
     * <b>Whether this camera looks where the player is looking.</b> Unreal's
     * {@code USpringArmComponent.bUsePawnControlRotation} ({@code SpringArmComponent.h:57}), which
     * its third-person template turns on ({@code TP_ThirdPersonCharacter.cpp:41}).
     *
     * <p>On — the default, and what a follow camera is — the object's own rotation is ignored and
     * the view decides. <b>Off</b>, the camera points wherever the object it is on points: a fixed
     * angle for a level, a security camera, a shot in a cutscene. It looks down the object's
     * <b>−Z</b>, the way the rig it sits in faces, so an unrotated object looks where the body does.
     *
     * <p>⚠️ Until this existed the object's rotation did nothing at all, which made rotating it in
     * the editor look broken rather than deliberate.
     */
    @Configurable(name = "es.camera.follow_view", tips = "es.camera.follow_view.tip")
    public boolean followViewRotation = true;

    /**
     * <b>Per axis, whether the view decides it</b>. Unreal's
     * {@code bInheritYaw} / {@code bInheritPitch} / {@code bInheritRoll}
     * ({@code SpringArmComponent.h:61-69}), applied <i>after</i> {@link #followViewRotation} exactly
     * as Unreal applies them after {@code bUsePawnControlRotation}
     * ({@code SpringArmComponent.cpp:70-87}).
     *
     * <p>So they are how a camera follows on one axis and not on another. Turning
     * {@link #inheritPitch} off with {@link #followViewRotation} on is the isometric case: the
     * camera swings round with the player and keeps the angle the author set it at.
     *
     * <p>⚠️ With {@link #followViewRotation} off they do nothing — every axis already comes from the
     * object, which is what they would set it to.
     */
    @Configurable(name = "es.camera.inherit_yaw", tips = "es.camera.inherit.tip")
    public boolean inheritYaw = true;

    @Configurable(name = "es.camera.inherit_pitch", tips = "es.camera.inherit.tip")
    public boolean inheritPitch = true;

    @Configurable(name = "es.camera.inherit_roll", tips = "es.camera.inherit.tip")
    public boolean inheritRoll = true;

    @Override
    public String type() {
        return TYPE;
    }

    // ---- the camera's own rotation ----

    private float yaw;
    private float pitch;

    /**
     * Whether {@link #yaw}/{@link #pitch} hold anything yet.
     *
     * <p>⚠️ Without it a lagging camera would spend its first seconds swinging round from zero,
     * because "catch up with the body" and "have never been anywhere" are the same state in the
     * fields alone. The first frame jumps; every frame after it eases.
     */
    private boolean placed;

    /** Where the camera looks. Meaningful in both camera modes. */
    public float yaw() {
        return yaw;
    }

    public float pitch() {
        return pitch;
    }

    /**
     * Points the camera. Called by the client driver every frame, from the host's angles.
     */
    public void setRotation(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
        this.placed = true;
    }

    /**
     * <b>Eases toward where the body is looking</b>, or jumps there if there is no lag to apply.
     *
     * <p>{@code FMath::QInterpTo} transcribed ({@code UnrealMath.cpp:2752}): a speed at or below
     * zero returns the target, otherwise interpolate by {@code clamp(speed · dt, 0, 1)}. Doing it
     * here rather than in the driver keeps the one piece of arithmetic that can be wrong in the
     * layer a test can reach without a window.
     *
     * <p>⚠️ <b>The yaw is interpolated the short way round.</b> Straight lerp from 179° to −179°
     * travels 358° — the camera would whip most of a full turn to cover two degrees, and only when
     * the player happens to be facing that way.
     *
     * @param deltaSeconds real seconds since the previous frame
     */
    /**
     * <b>Carries what this camera has eased toward across a turn of the body's up</b> (doc 43): its
     * angles are measured against that up, and the view's yaw has just taken the twist between the
     * old frame and the new ({@code GravityView}). Without the same twist here a lagging camera
     * would swing through it.
     */
    public void twistYaw(float degrees) {
        if (placed) {
            yaw += degrees;
        }
    }

    public void followTowards(float targetYaw, float targetPitch, float deltaSeconds) {
        if (rotationLagSpeed <= 0f || !placed) {
            setRotation(targetYaw, targetPitch);
            return;
        }
        float alpha = Math.min(1f, Math.max(0f, rotationLagSpeed * deltaSeconds));
        setRotation(net.minecraft.util.Mth.rotLerp(alpha, yaw, targetYaw),
                net.minecraft.util.Mth.lerp(alpha, pitch, targetPitch));
    }

    // ---- where the arm is anchored ----

    /**
     * <b>Where this camera's pivot sits, offset from the host's own position</b>, in level space.
     *
     * <p>Unreal's {@code ArmOrigin = GetComponentLocation() + TargetOffset}
     * ({@code SpringArmComponent.cpp:130}) — the boom is a scene component, so <b>the object it is
     * attached to is what places it</b>. Ours is attached to an {@link ESObject}, so the same is
     * true: drag the object in the editor and the camera's pivot goes with it.
     *
     * <p>⭐ Which also means a camera <b>bound to a joint</b> rides that joint — Unreal's socket
     * attachment, and the shape a cutscene camera on a head wants — with nothing here to arrange it.
     * {@code ESTransform.localToWorld} recomputes rather than caches precisely so that a bone moving
     * under a still object is not missed.
     *
     * <p>⚠️ <b>An offset from vanilla's placement, not a replacement for it.</b> Minecraft puts the
     * camera at the eyes; Unreal's boom at a relative zero sits at the capsule's centre. Keeping
     * vanilla's as the base is what makes an identity transform mean "unchanged" — so there is no
     * switch to decide whether the transform counts, which is the kind of switch this layer keeps
     * deleting.
     *
     * <p>⚠️ <b>Translation only.</b> Where the arm points is {@link #aimedRotation}'s business —
     * the view's by default, Unreal's {@code bUsePawnControlRotation} as its third-person template
     * sets it ({@code TP_ThirdPersonCharacter.cpp:41}) — and the object's rotation reaches it only
     * through {@link #followViewRotation} and the per-axis switches.
     *
     * @param partialTicks where between the last tick and this one the frame is being drawn
     */
    public Vector3f pivotOffset(float partialTicks, Vector3f dest) {
        dest.set(0f, 0f, 0f);
        ESObject object = owner();
        PrefabInstance tree = tree();
        if (object == null || tree == null) {
            return dest;
        }
        // Copied out immediately: localToWorld hands back the transform's own scratch instance.
        Matrix4f local = object.transform().localToWorld();
        dest.set(local.m30(), local.m31(), local.m32());
        if (dest.lengthSquared() < 1e-10f) {
            return dest;   // on the tree root, the ordinary case, and vanilla's placement stands
        }
        tree.toHostSpace(dest, dest);
        Entity host = tree.host();
        if (host != null) {
            // The whole orientation and not just the yaw: a body that banks carries its camera with
            // it. Allocated per frame rather than kept, because a shared scratch on a component that
            // also exists server-side is a field waiting to be used from two threads.
            IESEntity.of(host).esOrientation(partialTicks, new Quaternionf()).transform(dest);
        }
        return dest;
    }

    /**
     * <b>Where this camera points</b>, in world yaw/pitch/roll — Unreal's
     * {@code USpringArmComponent::GetTargetRotation} ({@code SpringArmComponent.cpp:54-90}),
     * transcribed in its three stages:
     *
     * <ol>
     *   <li>start from the <b>object's own</b> rotation;</li>
     *   <li>if {@link #followViewRotation}, replace it wholesale with where the view is looking;</li>
     *   <li>per axis, if that axis is not inherited, take it back from the object.</li>
     * </ol>
     *
     * <p>⚠️ The order is Unreal's and matters: stage 3 runs whether or not stage 2 did, which is
     * what makes "follow the yaw, keep my pitch" expressible at all.
     *
     * <p>⚠️ {@link #roll} is <b>not</b> here. It is an offset added on top of whatever this answers
     * — a hit reaction or a banking vehicle tilts the shot without being the shot's orientation —
     * and folding it in would make an authored tilt indistinguishable from an aimed one.
     *
     * @param dest receives {@code (yaw, pitch, roll)} in degrees
     */
    public Vector3f aimedRotation(float viewYaw, float viewPitch, float partialTicks, Vector3f dest) {
        if (followViewRotation && inheritYaw && inheritPitch && inheritRoll) {
            return dest.set(viewYaw, viewPitch, 0f);   // the ordinary case, and no matrices for it
        }
        Vector3f own = ownRotation(partialTicks, dest);
        if (!followViewRotation) {
            return own;
        }
        // the view, then whatever the object takes back from it
        float yaw = inheritYaw ? viewYaw : own.x;
        float pitch = inheritPitch ? viewPitch : own.y;
        float roll = inheritRoll ? 0f : own.z;
        return dest.set(yaw, pitch, roll);
    }

    /**
     * The rotation of the object this component is on, as the body's up sees it.
     *
     * <p>The same chain the pivot's position goes through ({@link #pivotOffset}) minus the scale:
     * the object's own rotation, the half turn Minecraft's models are authored against, and the
     * body's orientation. ⚠️ All three, or a camera on a turned body points somewhere else.
     *
     * <p>⚠️⚠️ <b>And the half turn once more, on the object's side</b>: the lens looks down the
     * object's <b>−Z</b>, the way the rig it sits in faces and the way the editor's gizmo has always
     * drawn its nose. {@link Orientation#yawPitchRollOf} reads a rotation's <b>+Z</b> as forward, so
     * without it an unrotated fixed camera looked straight back at the face of the body it was on.
     *
     * <p>⚠️ <b>The body's orientation without its frame</b> (doc 43): a camera's angles are measured
     * against the up of the body it is behind, like the view's they stand in for, and
     * {@code CameraMixin} turns the camera by that frame afterwards. A world rotation here would be
     * turned twice.
     */
    private Vector3f ownRotation(float partialTicks, Vector3f dest) {
        ESObject object = owner();
        PrefabInstance tree = tree();
        if (object == null || tree == null) {
            return dest.set(0f, 0f, 0f);
        }
        Quaternionf rotation = object.transform().localToWorld().getNormalizedRotation(new Quaternionf());
        Quaternionf halfTurn = new Quaternionf().rotationY((float) Math.toRadians(PrefabInstance.MODEL_HALF_TURN));
        Entity host = tree.host();
        Quaternionf world = host == null ? new Quaternionf()
                : IESEntity.of(host).esLocalOrientation(partialTicks, new Quaternionf());
        world.mul(halfTurn).mul(rotation).mul(halfTurn);
        return Orientation.yawPitchRollOf(world, dest);
    }

    // ---- the whole view, at once ----

    /**
     * <b>Where this camera puts the view</b>, before any lag and before the arm is shortened against
     * the world — Unreal's {@code USpringArmComponent::UpdateDesiredArmLocation} with its three flags
     * off ({@code SpringArmComponent.cpp:93-225}), which is how it places itself when it is
     * registered in the editor ({@code :248}).
     *
     * <p>The composition the game makes across {@code Camera.setup} and the seams
     * {@code ViewPoint} feeds: the aim ({@link #aimedRotation}) with the authored {@link #roll} on
     * top, the pivot ({@code eye} moved by {@link #pivotOffset}), and — detached — vanilla's
     * {@code move(-zoom, dy, dx)}, which slides the lens back along the arm and across by the
     * shoulder offsets in camera space. {@code es_camera} holds this to the camera the game draws.
     *
     * @param eyeX     where vanilla puts the camera before any arm — the eyes — in this view's frame
     * @param viewYaw  where the view looks: the body's control rotation, as vanilla hands it over
     * @param detached third person, where the arm applies. In first person the lens is on the pivot
     * @param armScale what vanilla multiplies the arm by: the body's scale ({@code Camera.setup:67})
     */
    public CameraView desiredView(float eyeX, float eyeY, float eyeZ, float viewYaw, float viewPitch,
                                  float partialTicks, boolean detached, float armScale, CameraView dest) {
        Vector3f aimed = aimedRotation(viewYaw, viewPitch, partialTicks, new Vector3f());
        CameraView.lensRotation(aimed.x, aimed.y, aimed.z + roll, dest.rotation);
        pivotOffset(partialTicks, dest.pivot).add(eyeX, eyeY, eyeZ);
        dest.position.set(dest.pivot);
        if (detached) {
            // Camera.move(zoom, dy, dx) moves by (dx, dy, -zoom) in camera space, and setup calls it
            // with zoom = -arm; CameraMixin adds the two offsets to that same call
            dest.position.add(dest.rotation.transform(
                    new Vector3f(sideOffset, heightOffset, distance * armScale)));
        }
        dest.fov = fov;
        return dest;
    }

    /**
     * <b>Where this camera sits for a body standing still</b> — what the editor draws and looks
     * through, in the prefab's own space.
     *
     * <p>The body stands at the tree's origin with its eyes {@link #restingEyeHeight} up, faces the
     * way the rig faces, and looks level — as level as {@link #pitchMin}/{@link #pitchMax} let it.
     * That is Unreal's answer to the same question: with no controller to ask,
     * {@code APawn::GetViewRotation} is the actor's own rotation ({@code Pawn.cpp:360-381}), so a
     * spring arm in the editor points along its actor.
     *
     * <p>⚠️ The editor's question: for a tree that rides nothing. A tree on a body has a real camera,
     * and {@link #desiredView} is how to ask about it.
     */
    public CameraView restingView(boolean detached, CameraView dest) {
        float pitch = Math.max(pitchMin, Math.min(pitchMax, 0f));
        desiredView(0f, restingEyeHeight(), 0f, 0f, pitch, 1f, detached, 1f, dest);
        // computed in the body's frame, which faces +Z; a prefab is drawn a half turn round from it
        // (PrefabInstance.toHostSpace), so undoing that turn puts the view in the prefab's space
        return dest.rotate(new Quaternionf().rotationY(
                (float) Math.toRadians(-PrefabInstance.MODEL_HALF_TURN)));
    }

    /**
     * How high the eyes are on the body {@link #restingView} imagines: the standing eye height of the
     * prefab's own {@link BodyShapeComponent} — the box the game gives a body the prefab drives — or a
     * player's ({@code Player.DEFAULT_EYE_HEIGHT}) when the prefab leaves the body its own.
     */
    public float restingEyeHeight() {
        PrefabInstance tree = tree();
        BodyShapeComponent shape = tree == null ? null
                : tree.root().getComponentInChildren(BodyShapeComponent.class);
        return shape != null && shape.isActive() ? shape.shape(Stance.STANDING).eyeHeight
                : Player.DEFAULT_EYE_HEIGHT;
    }

    /** Where the pivot was left last frame, in level space, and whether it has been anywhere. */
    private double pivotX;
    private double pivotY;
    private double pivotZ;
    private boolean pivotPlaced;

    /**
     * <b>Eases the pivot toward where the body is</b>, or puts it there when there is no lag.
     *
     * <p>{@code FMath::VInterpTo} transcribed ({@code UnrealMath.cpp:2584}), the position twin of
     * {@link #followTowards}: a speed at or below zero returns the target, otherwise move by
     * {@code clamp(speed · dt, 0, 1)} of the gap. Then Unreal's distance clamp
     * ({@code SpringArmComponent.cpp:157-164}), which likewise treats zero as no limit.
     *
     * <p>⚠️ <b>Doubles.</b> Minecraft levels reach ±30,000,000 and a float has seven digits, so a
     * camera lagged in single precision would jitter by tens of centimetres out at the world edge —
     * far from anywhere anybody tests.
     *
     * @param deltaSeconds real seconds since the previous camera setup
     */
    public Vec3 followPivotTowards(Vec3 target, float deltaSeconds) {
        boolean teleported = pivotPlaced && target.distanceToSqr(bodyX, bodyY, bodyZ)
                > SNAP_DISTANCE * SNAP_DISTANCE;
        bodyX = target.x;
        bodyY = target.y;
        bodyZ = target.z;
        if (positionLagSpeed <= 0f || !pivotPlaced || teleported) {
            return placePivot(target.x, target.y, target.z);
        }
        double alpha = Math.min(1f, Math.max(0f, positionLagSpeed * deltaSeconds));
        double x = pivotX + (target.x - pivotX) * alpha;
        double y = pivotY + (target.y - pivotY) * alpha;
        double z = pivotZ + (target.z - pivotZ) * alpha;
        if (lagMaxDistance > 0f) {
            double behindX = x - target.x;
            double behindY = y - target.y;
            double behindZ = z - target.z;
            double behind = behindX * behindX + behindY * behindY + behindZ * behindZ;
            double limit = (double) lagMaxDistance * lagMaxDistance;
            if (behind > limit) {
                double shrink = lagMaxDistance / Math.sqrt(behind);
                x = target.x + behindX * shrink;
                y = target.y + behindY * shrink;
                z = target.z + behindZ * shrink;
            }
        }
        return placePivot(x, y, z);
    }

    private Vec3 placePivot(double x, double y, double z) {
        pivotX = x;
        pivotY = y;
        pivotZ = z;
        pivotPlaced = true;
        return new Vec3(x, y, z);
    }

    /** Where the body was last frame — the teleport test's reference, and only that. */
    private double bodyX;
    private double bodyY;
    private double bodyZ;

    /**
     * ⚠️ <b>Further than anything moves under its own power between two frames</b>, which is how a
     * teleport is told from travelling: a respawn, a portal, an ender pearl, or looking through a
     * different entity than last frame. Unreal has {@code ApplyWorldOffset} for the equivalent;
     * Minecraft has nothing, and without this the camera flies the whole distance through the
     * terrain in between.
     *
     * <p>⚠️ <b>Measured against where the body was, not against where the camera is.</b> Those are
     * different tests and only the first one is right: a slow lag behind a fast body legitimately
     * sits tens of blocks back — that is what the setting <i>does</i> — and a camera that snapped
     * whenever it fell far enough behind would pop precisely when the effect was working hardest.
     */
    private static final double SNAP_DISTANCE = 16.0;

    /**
     * <b>How much of an asked-for pitch change this camera's limits allow.</b>
     *
     * <p>⚠️ <b>The limit is on the resulting angle, not on the increment</b>, so it cannot simply be
     * applied to the ask. {@code Entity.turn} multiplies what it is handed by {@link #TURN_SCALE} and
     * adds that — clamping the increment would cap how <i>fast</i> the view pitches while still
     * letting it reach straight up, and the number in the inspector would mean nothing like what it
     * says.
     *
     * <p>Here rather than in the caller because it is a property of the camera's limits, and because
     * a private method taking an {@code Entity} is a piece of arithmetic no test can reach.
     *
     * @param currentPitch the angle now, degrees
     * @param asked        the increment about to be handed to {@code Entity.turn}
     */
    public float allowedPitchDelta(float currentPitch, float asked) {
        if (pitchMin <= -90f && pitchMax >= 90f) {
            return asked;   // vanilla's own limits; nothing to add
        }
        float wanted = currentPitch + asked * TURN_SCALE;
        float clamped = Math.max(pitchMin, Math.min(pitchMax, wanted));
        return (clamped - currentPitch) / TURN_SCALE;
    }

    /**
     * What {@code Entity.turn} multiplies its arguments by before adding them
     * ({@code Entity.turn}: {@code (float) xRot * 0.15F}).
     *
     * <p>⚠️ Copied rather than derived — there is nothing to derive it from — and stated here so the
     * one piece of code depending on it says which line it depends on.
     */
    public static final float TURN_SCALE = 0.15f;

    @Override
    public String toString() {
        return "FollowCameraComponent{distance=" + distance + ", side=" + sideOffset
                + ", height=" + heightOffset + ", roll=" + roll
                + ", lag=" + rotationLagSpeed + "}";
    }
}
