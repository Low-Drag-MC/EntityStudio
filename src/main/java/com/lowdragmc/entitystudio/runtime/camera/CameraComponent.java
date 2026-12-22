package com.lowdragmc.entitystudio.runtime.camera;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.input.ActionSource;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * "While you are looking through this prefab, you look through this." Unreal's {@code UCameraComponent}: where the
 * lens is, which way it looks, how wide it sees.
 *
 * <p>On a spring arm (a {@link SpringArmComponent} on this object or one above it) the lens hangs off the end of the
 * arm, as the third-person template's {@code FollowCamera} is attached to its {@code CameraBoom}. This object's
 * transform is then relative to the arm's end ({@code SpringArmComponent.childSpace}): rotate it and the lens tilts
 * while the arm keeps following the view, e.g. a camera above the shoulder looking down at the body. In first person
 * the arm folds away and the lens sits on its pivot.
 *
 * <p>With no arm the lens is at the eyes Minecraft puts the camera at, moved by this object's translation: the
 * first-person template's camera, or a camera on a body something else looks through
 * ({@code ESCameraDriver.viewThrough}). Or, {@link #anchor anchored} to this object, exactly where the object is in
 * the drawn body, e.g. on a head bone. In third person it hangs off vanilla's own arm ({@link #vanillaThirdPerson}),
 * so a camera added only for its field of view or roll leaves F5 as it was. One that must stay on the eyes hangs off
 * an arm of length 0.
 *
 * <p>The one in charge is the first made for the player's current perspective ({@link #perspective}), else the first
 * for any, on whatever {@code Minecraft.getCameraEntity()} is wearing: usually the local player, or whoever they spectate or a cutscene
 * hands the view to. One camera to an object, so a body with one for each perspective carries them on two objects.
 *
 * <p>Nothing here crosses the wire. The server rebuilds movement from the request's own yaw, and other clients draw
 * the body from the replicated orientation. Unreal draws the line in the same place: {@code ControlRotation} is not
 * replicated.
 */
@ScriptClass(category = "es_camera")
public class CameraComponent extends ESComponent {

    public static final String TYPE = "camera";

    // What a script sets here is set only on the copy it runs on: the view is the client's, and Unreal's camera
    // replicates nothing either.

    /**
     * Which perspective this camera is looked through in. A body may wear one for each: a first-person camera on the
     * head, a third-person one on a spring arm. Of the running cameras on the body being looked through, the first
     * made for the player's perspective is the one in charge, else the first for any ({@link #inCharge}). Any is
     * the one for whichever perspective has none of its own, and folds its arm away in first person.
     *
     * @implNote Unreal has no perspective: the view target's first active camera is the view
     *           ({@code AActor::CalcCamera}), and a game switches perspective by switching which camera is active.
     *           Minecraft's player switches it at will (F5), so the camera says which it is for and the switch picks
     *           it. Switching cameras by enabling and disabling them still works.
     */
    @Configurable(name = "es.camera.perspective", tips = "es.camera.perspective.tip")
    @ScriptProperty(keywords = {"first person", "third person", "view mode"})
    public PerspectiveFilter perspective = PerspectiveFilter.ANY;

    /**
     * Where a camera with no spring arm sits: at Minecraft's eyes moved by this object's offset in the body (the
     * default — left where it was made, it is Minecraft's own camera), or exactly where this object is, which on a
     * head bone is wherever the animation puts the head. Not read on an arm, whose pivot is its own.
     *
     * @implNote Unreal's camera is always where its component is ({@link CameraAnchor#OBJECT}); the eyes are the
     *           default here so that a camera added for its field of view leaves the player's view where it was, eye
     *           height and crouch included. The first-person template's camera on its mesh's head is the other one.
     */
    @Configurable(name = "es.camera.anchor", tips = "es.camera.anchor.tip")
    @ScriptProperty(keywords = {"head", "bone", "socket", "eyes"})
    public CameraAnchor anchor = CameraAnchor.EYES;

    /**
     * The field of view this camera renders at, in degrees; 0 leaves the player's own
     * setting alone.
     *
     * <p>Zero is "no opinion" rather than a value: FOV is a slider the player owns. While set it
     * also overrides vanilla's own FOV effects — the sprint widening, the pull-in underwater —
     * because it replaces the number those produced.
     *
     * @implNote Unreal's {@code UCameraComponent.FieldOfView}.
     */
    @Configurable(name = "es.camera.fov", tips = "es.camera.fov.tip")
    @ConfigNumber(
            range = {0f, 170f},
            wheel = 5f)
    @ScriptProperty(
            name = "fieldOfView",
            keywords = {"fov", "zoom"})
    public float fov = 0f;

    /**
     * The lens's focal length, in millimetres; 0 leaves the angle to Field Of View. Set, the angle is worked out from
     * it and the film's height, as a real lens's is: longer is narrower. 35 on the default film is about 23°, 12 about
     * 60°.
     *
     * @implNote Unreal's {@code UCineCameraComponent.CurrentFocalLength}. Unreal's angle is across the film and
     *           Minecraft's up it, so the height is read here: the same lens on the same film frames the same picture.
     */
    @Configurable(name = "es.camera.focal_length", tips = "es.camera.focal_length.tip")
    @ConfigNumber(
            range = {0f, 1000f},
            wheel = 1f)
    @ScriptProperty(keywords = {"lens", "zoom", "mm", "cine"})
    public float focalLength = 0f;

    /**
     * The film (or sensor) the lens throws its picture on, in millimetres: with Focal Length, the angle; with Constrain
     * Aspect Ratio, the picture's shape.
     *
     * @implNote Unreal's {@code FCameraFilmbackSettings}; the default is its 16:9 Digital Film.
     */
    @Configurable(name = "es.camera.sensor_width", tips = "es.camera.sensor.tip")
    @ConfigNumber(
            range = {1f, 100f},
            wheel = 1f)
    @ScriptProperty(
            displayName = "Film Width",
            keywords = {"filmback", "film", "aspect"})
    public float sensorWidth = 24.89f;

    /**
     * The film's height, in millimetres: what Focal Length is measured against for the angle, and with Film Width the
     * picture's shape.
     */
    @Configurable(name = "es.camera.sensor_height", tips = "es.camera.sensor.tip")
    @ConfigNumber(
            range = {1f, 100f},
            wheel = 1f)
    @ScriptProperty(
            displayName = "Film Height",
            keywords = {"filmback", "film", "aspect"})
    public float sensorHeight = 14f;

    /**
     * Whether the picture keeps the film's shape whatever the window's is: black bars above and below a window that is
     * not as wide as the film, at the sides of one that is wider. The angle is then the film's, so what is framed
     * between the bars is the same in every window.
     *
     * @implNote Unreal's {@code UCameraComponent.bConstrainAspectRatio}.
     */
    @Configurable(name = "es.camera.constrain_aspect", tips = "es.camera.constrain_aspect.tip")
    @ScriptProperty(keywords = {"letterbox", "black bars", "widescreen"})
    public boolean constrainAspectRatio = false;

    /**
     * The lens's f-number; 0 leaves the whole picture sharp. Set, what is nearer or further than Focus Distance blurs,
     * and the smaller the number the more: 1.4 isolates a face, 8 keeps most of a room sharp. A longer Focal Length
     * (or a narrower Field Of View) blurs more at the same number, as a real lens does.
     *
     * <p>Drawn by a pass over the finished picture; under a shader pack, or with Fabulous graphics, by a coarser one
     * that works there.
     *
     * @implNote Unreal's {@code UCineCameraComponent.CurrentAperture}.
     */
    @Configurable(name = "es.camera.aperture", tips = "es.camera.aperture.tip")
    @ConfigNumber(
            range = {0f, 32f},
            wheel = 0.2f)
    @ScriptProperty(keywords = {"f-stop", "depth of field", "dof", "bokeh", "blur"})
    public float aperture = 0f;

    /**
     * How far in front of the lens the picture is sharp, in blocks. Read while Aperture is above 0.
     *
     * @implNote Unreal's {@code FCameraFocusSettings.ManualFocusDistance}.
     */
    @Configurable(name = "es.camera.focus_distance", tips = "es.camera.focus_distance.tip")
    @ConfigNumber(
            range = {0.05f, 512f},
            wheel = 0.5f)
    @ScriptProperty(keywords = {"focus", "depth of field", "dof"})
    public float focusDistance = 5f;

    /** Vertical angle in degrees: from the focal length when set, else Field Of View (0 for the player's own). */
    public float lensFov() {
        if (focalLength > 0f && sensorHeight > 0f) {
            return (float) Math.toDegrees(2.0 * Math.atan(sensorHeight / (2.0 * focalLength)));
        }
        return fov;
    }

    /** Picture aspect (width over height) when constrained; 0 for the window's own. */
    public float filmAspect() {
        return constrainAspectRatio && sensorHeight > 0f && sensorWidth > 0f ? sensorWidth / sensorHeight : 0f;
    }

    /**
     * The field of view of what is drawn in front of everything in first person — Minecraft's hands and held items,
     * and whatever a prefab draws there — in degrees; 0 is Minecraft's own 70. Separate from Field Of View, as
     * Minecraft keeps it separate: the hands do not widen with the player's slider or with sprinting.
     *
     * @implNote Unreal's {@code UCameraComponent.FirstPersonFieldOfView} (with {@code bEnableFirstPersonFieldOfView}:
     *           zero here is that switch off). Unreal applies it in the vertex shader; Minecraft draws its hands in a
     *           pass of their own with their own projection ({@code GameRenderer.renderItemInHand}), and this is that
     *           projection's angle.
     */
    @Configurable(name = "es.camera.first_person_fov", tips = "es.camera.first_person_fov.tip")
    @ConfigNumber(
            range = {0f, 170f},
            wheel = 5f)
    @ScriptProperty(
            name = "firstPersonFieldOfView",
            keywords = {"hand fov", "viewmodel fov", "first person fov"})
    public float firstPersonFov = 0f;

    /**
     * What Minecraft still draws of its own hands while this camera is looked through in first person: its arm and
     * the held items, the items alone, or nothing. A body that draws its own arms there (renderers set to draw in the
     * first-person layer) turns Minecraft's off, or keeps the items, which then move as Minecraft moves them while
     * eating, drawing a bow or blocking.
     */
    @Configurable(name = "es.camera.vanilla_hands", tips = "es.camera.vanilla_hands.tip")
    @ScriptProperty(
            displayName = "Minecraft's Hands",
            keywords = {"hands", "view model", "arms"})
    public VanillaHands vanillaHands = VanillaHands.HANDS_AND_ITEMS;

    /**
     * How far the view is rolled, in degrees, on top of wherever the lens points. Positive leans the
     * view the way a head leans to the right, so the horizon tips counterclockwise. A banking vehicle,
     * a hit reaction: a tilt of the shot rather than where it is aimed, and Minecraft never rolls its
     * own camera, so it shows at once.
     */
    @Configurable(name = "es.camera.roll", tips = "es.camera.roll.tip")
    @ConfigNumber(
            range = {-180f, 180f},
            wheel = 5f)
    @ScriptProperty(keywords = {"tilt", "bank"})
    public float roll = 0f;

    /**
     * How far up the view may be aimed, in degrees; with Pitch Max, the view's pitch limits. In
     * Minecraft's pitch, where negative is up: -90 is straight up.
     *
     * <p>Defaults are Minecraft's own ±90. Narrower works; wider does not, as Minecraft clamps the
     * view to ±90 itself. Only where the prefab turns the view itself (its controls bind the mouse to Look): with the
     * mouse left to Minecraft, Minecraft turns the view and this is not asked.
     *
     * @implNote Unreal's {@code APlayerCameraManager.ViewPitchMin} / {@code ViewPitchMax}, in
     *           Minecraft's pitch. On the camera rather than a camera manager because this is the camera
     *           the view is had through. Applied to the resulting angle, not to the increment
     *           ({@link #allowedPitchDelta}), after which {@code Entity.turn} clamps to ±90 itself.
     */
    @Configurable(name = "es.camera.pitch_min", tips = "es.camera.pitch_limit.tip")
    @ConfigNumber(
            range = {-90f, 90f},
            wheel = 5f)
    @ScriptProperty(keywords = "view pitch min")
    public float pitchMin = -90f;

    /**
     * How far down the view may be aimed, in degrees, in Minecraft's pitch, where positive is down; the other half of
     * Pitch Min. Minecraft's own is 90, and wider does not work.
     */
    @Configurable(name = "es.camera.pitch_max", tips = "es.camera.pitch_limit.tip")
    @ConfigNumber(
            range = {-90f, 90f},
            wheel = 5f)
    @ScriptProperty(keywords = "view pitch max")
    public float pitchMax = 90f;

    /**
     * Whether a camera with no arm looks where the player is looking, as a first-person camera does.
     * Off, it looks down this object's −Z: a fixed shot.
     *
     * <p>Only for a camera with no arm. On a spring arm the arm follows the view and the lens turns
     * with its end, and this is not consulted.
     *
     * @implNote Unreal's {@code UCameraComponent.bUsePawnControlRotation}, which its first-person
     *           template turns on. Its third-person template switches its camera's own flag off for exactly
     *           that (the {@code ATP_ThirdPersonCharacter} constructor), because on it would throw away the
     *           lens's own rotation, which is the reason for hanging a camera off an arm at all.
     */
    @Configurable(name = "es.camera.follow_view", tips = "es.camera.follow_view.tip")
    @ScriptProperty(keywords = "use pawn control rotation")
    public boolean followViewRotation = true;

    /**
     * How much of Minecraft's hurt tilt this view shows as the body is struck — by anything, a mob's blow or a
     * fall as much as an ability's — on top of the player's own Damage Tilt option. 1 is Minecraft's, 0 none, above 1
     * harder.
     */
    @Configurable(name = "es.camera.hurt_tilt", tips = "es.camera.hurt_tilt.tip")
    @ConfigNumber(
            range = {0f, 4f},
            wheel = 0.1f)
    @ScriptProperty(keywords = {"hurt shake", "damage tilt", "camera shake"})
    public float hurtTilt = 1f;

    /**
     * Seconds the view blends over when this camera takes the view over from another on the same body, and when it hands
     * it on — a weapon's shoulder camera as the weapon is drawn and put away. 0 cuts. Where both cameras name a time, the
     * one being left decides ({@link #handOver}). Changing perspective always cuts.
     *
     * @implNote Unreal's Gameplay Cameras: a camera rig's enter and exit transitions, the exit's asked first
     *     ({@code FTransientBlendStackCameraNodeEvaluator::FindTransition}); one setting serves for both here. Its plain
     *     {@code UCameraComponent}s cut ({@code AActor::CalcCamera} takes the first active one).
     */
    @Configurable(name = "es.camera.blend_time", tips = "es.camera.blend_time.tip")
    @ConfigNumber(
            range = {0f, 10f},
            wheel = 0.1f)
    @ScriptProperty(keywords = {"blend", "transition", "smooth", "switch camera"})
    public float blendTime = 0f;

    /** How the view paces that blend. */
    @Configurable(name = "es.camera.blend_function", tips = "es.camera.blend_function.tip")
    @ScriptProperty(keywords = {"blend curve", "ease"})
    public ViewBlendFunction blendFunction = ViewBlendFunction.CUBIC;

    /** How strongly Ease In, Ease Out and Ease In Out ease that blend: 1 is an even pace, higher eases more. */
    @Configurable(name = "es.camera.blend_exponent", tips = "es.camera.blend_exponent.tip")
    @ConfigNumber(
            range = {0.1f, 10f},
            wheel = 0.1f)
    @ScriptProperty(keywords = {"blend exponent", "ease"})
    public float blendExponent = 2f;

    /**
     * How the view gets from one of a body's cameras to another: as the one being left says, or the one taking over when
     * that says nothing; a cut when neither does. Null is Minecraft's own view, which has nothing to say.
     */
    public static ViewTransition handOver(@Nullable CameraComponent from, @Nullable CameraComponent to) {
        CameraComponent says = from != null && from.blendTime > 0f ? from : to;
        return says == null || says.blendTime <= 0f
                ? ViewTransition.CUT
                : new ViewTransition(says.blendTime, says.blendFunction, says.blendExponent, false);
    }

    /**
     * For a camera on something a rider steers, such as a vehicle: seconds the view blends over from the rider's own
     * camera to this one as they start steering it, and back as they stop. 0 cuts.
     *
     * @implNote Ours: Unreal cuts to a possessed pawn's camera ({@code APlayerController::AutoManageActiveCameraTarget}
     *     hands {@code SetViewTarget} no transition), and a game that wants a blend calls
     *     {@code SetViewTargetWithBlend} itself. Here steering it is what looks through it (doc 80 §4.1.4), with no call
     *     to make, so the camera says how. The blend is {@code ESCameraDriver}'s, as for a view target.
     */
    @Configurable(name = "es.camera.steer_blend_time", tips = "es.camera.steer_blend_time.tip")
    @ConfigNumber(
            range = {0f, 10f},
            wheel = 0.1f)
    @ScriptProperty(keywords = {"blend", "transition", "vehicle camera", "enter vehicle"})
    public float steerBlendTime = 0f;

    /** How the view paces its blend to this camera as a rider starts steering its body, and back as they stop. */
    @Configurable(name = "es.camera.steer_blend_function", tips = "es.camera.steer_blend_function.tip")
    @ScriptProperty(keywords = {"blend curve", "ease"})
    public ViewBlendFunction steerBlendFunction = ViewBlendFunction.CUBIC;

    /** How strongly Ease In, Ease Out and Ease In Out ease the steering blend: 1 is an even pace, higher eases more. */
    @Configurable(name = "es.camera.steer_blend_exponent", tips = "es.camera.steer_blend_exponent.tip")
    @ConfigNumber(
            range = {0.1f, 10f},
            wheel = 0.1f)
    @ScriptProperty(keywords = {"blend exponent", "ease"})
    public float steerBlendExponent = 2f;

    /** How the view gets to this camera as a rider starts steering its body, and away as they stop. */
    public ViewTransition steerTransition() {
        return new ViewTransition(Math.max(0f, steerBlendTime), steerBlendFunction, steerBlendExponent, false);
    }

    /**
     * The hurt tilt of whatever {@code body} looks through in {@code perspective}: its camera's, Minecraft's whole for
     * a body with none.
     */
    public static float hurtTiltOf(@Nullable Entity body, ViewPerspective perspective) {
        CameraComponent camera = inCharge(body, perspective);
        return camera == null ? 1f : Math.max(0f, camera.hurtTilt);
    }

    /**
     * The camera {@code body} is looked through with in {@code perspective}: the first running one made for that
     * perspective, else the first running one for any, mount by mount as {@code ESEntityRuntime.find} ranks them. A
     * camera for any perspective is what a body has for the perspective it has nothing of its own for, wherever the
     * two sit in the tree. Null when it wears neither, which leaves the view to Minecraft. With no camera on this side
     * ({@link ViewPerspective#NONE}) only a camera for any perspective answers.
     */
    @Nullable
    public static CameraComponent inCharge(@Nullable Entity body, ViewPerspective perspective) {
        ESEntityRuntime runtime = body == null ? null : ESEntityRuntime.of(body);
        if (runtime == null) {
            return null;
        }
        CameraComponent own = runtime.find(
                CameraComponent.class,
                camera -> camera.perspective != PerspectiveFilter.ANY && camera.perspective.matches(perspective));
        return own != null
                ? own
                : runtime.find(CameraComponent.class, camera -> camera.perspective == PerspectiveFilter.ANY);
    }

    /**
     * The camera {@code root}'s tree would be looked through with in {@code perspective}, by {@link #inCharge}'s rule
     * within one tree: what the editor's camera preview asks of the prefab it shows. Running ones, as there.
     */
    @Nullable
    public static CameraComponent inChargeIn(ESObject root, ViewPerspective perspective) {
        CameraComponent own = root.getComponentInChildren(
                CameraComponent.class,
                camera -> camera.isActive()
                        && camera.perspective != PerspectiveFilter.ANY
                        && camera.perspective.matches(perspective));
        return own != null
                ? own
                : root.getComponentInChildren(
                        CameraComponent.class,
                        camera -> camera.isActive() && camera.perspective == PerspectiveFilter.ANY);
    }

    /**
     * The camera whose opinion counts for {@code body} on the side asking: on a client the one it is looked through in
     * that client's perspective; on a server, which has no perspective, the first running camera whatever it is for.
     *
     * <p>Both halves matter. The perspective is a client's, and the holder it is read from is one per process, so a
     * single-player server thread would otherwise follow the host's F5; and a server asking only for cameras of any
     * perspective would find none on a body that wears one for each.
     */
    @Nullable
    public static CameraComponent onThisSide(@Nullable Entity body) {
        if (body == null) {
            return null;
        }
        return body.level().isClientSide()
                ? inCharge(body, ActionSource.viewPerspective())
                : ESEntityRuntime.find(body, CameraComponent.class);
    }

    @Override
    public String type() {
        return TYPE;
    }

    // ---- where it is ----

    /**
     * Whether this camera turns with the view — an arm following the view in yaw and pitch, or a camera with no arm
     * looking where the player looks — so the middle of its picture is where the player aims. Not a fixed angle for a
     * level (top-down, side-on), whose picture's middle is wherever the body stands: an aim there goes the way the
     * body faces ({@code PlayerViewPoints}).
     */
    public boolean followsView() {
        SpringArmComponent arm = arm();
        return arm != null ? arm.followViewRotation && arm.inheritYaw && arm.inheritPitch : followViewRotation;
    }

    /** The spring arm this lens hangs off — on its own object or the nearest above it — or null. */
    @Nullable
    public SpringArmComponent arm() {
        for (ESObject object = owner(); object != null; object = object.parent()) {
            SpringArmComponent arm = object.getComponent(SpringArmComponent.class);
            if (arm != null && arm.isActive()) {
                return arm;
            }
        }
        return null;
    }

    /**
     * Where this camera looks from, for a viewer: the arm placed ({@link SpringArmComponent#place}), the lens hung off
     * its end by this object's transform, the roll on top. Unreal's {@code UpdateDesiredArmLocation} followed by the
     * camera's {@code GetCameraView}, in the viewer's space.
     *
     * <p>The game asks this once a frame ({@code ESCameraDriver}), the editor for a body standing still
     * ({@link #restView}): one function, so the camera the editor previews is the one the game has.
     */
    public CameraView view(CameraViewer viewer, CameraView dest) {
        SpringArmComponent arm = arm();
        if (arm != null) {
            arm.place(viewer, dest);
            if (viewer.live) {
                arm.publish(dest, viewer.partialTicks);
            }
            if (viewer.detached) {
                // hung off the end: the end's frame, at the arm's scale, then this object relative to it
                Matrix4f lens = new Matrix4f()
                        .rotation(dest.rotation)
                        .scale(arm.endScale())
                        .mul(chainBelow(arm.owner()));
                Vector3f offset = lens.getTranslation(new Vector3f());
                dest.position.add(offset.x, offset.y, offset.z);
                Rotations.of(lens, dest.rotation);
            }
        } else {
            Vector3f offset = offsetFromEyes(owner(), tree(), viewer.partialTicks, new Vector3f());
            if (anchor == CameraAnchor.OBJECT) {
                // the object's own place: the same offset from where the renderer stands the body, its feet
                dest.pivot.set(viewer.feetX + offset.x, viewer.feetY + offset.y, viewer.feetZ + offset.z);
                notThroughWalls(viewer, dest.pivot);
            } else {
                dest.pivot.set(viewer.eyeX + offset.x, viewer.eyeY + offset.y, viewer.eyeZ + offset.z);
            }
            dest.position.set(dest.pivot);
            Quaternionf own = followViewRotation ? null : ownLens(owner(), tree(), viewer.partialTicks, dest.rotation);
            if (own == null) {
                CameraView.lensRotation(viewer.viewYaw, viewer.viewPitch, 0f, dest.rotation);
            }
            viewer.inFrame(dest.rotation);
        }
        if (roll != 0f) {
            // about the lens's own forward, the axis vanilla's own roll turns it about
            dest.rotation.rotateZ((float) Math.toRadians(-roll));
        }
        if (arm == null && viewer.detached && !viewer.vanillaPullsBack) {
            vanillaThirdPerson(viewer, dest);
        }
        lens(dest);
        return dest;
    }

    /**
     * The view of the camera on {@code tree}, a prefab standing in the level by itself (a sequence's camera): at its
     * object, looking down its −Z, with no body's eyes under it. False when the tree is gone or has no camera.
     */
    public static boolean standingView(@Nullable PrefabInstance tree, float partialTicks, CameraView dest) {
        if (tree == null || tree.isDestroyed()) {
            return false;
        }
        CameraComponent camera = tree.root().getComponentInChildren(CameraComponent.class);
        if (camera == null || camera.owner() == null) {
            return false;
        }
        Vec3 origin = tree.levelOrigin(partialTicks);
        Matrix4f matrix = camera.owner().levelMatrix(new Matrix4f(), partialTicks, origin.x, origin.y, origin.z);
        Vector3f offset = matrix.getTranslation(new Vector3f());
        dest.position.set(origin.x + offset.x, origin.y + offset.y, origin.z + offset.z);
        dest.pivot.set(dest.position);
        Rotations.of(matrix, dest.rotation);
        if (camera.roll != 0f) {
            // about the lens's own forward, as view() turns it
            dest.rotation.rotateZ((float) Math.toRadians(-camera.roll));
        }
        camera.lens(dest);
        return true;
    }

    private void lens(CameraView dest) {
        dest.fov = lensFov();
        dest.aspect = filmAspect();
        dest.aperture = Math.max(0f, aperture);
        dest.focusDistance = focusDistance;
        dest.sensorHeight = sensorHeight;
    }

    /** Default camera on no object: vanilla's view, for a body that wears no camera. */
    private static final CameraComponent PLAIN = new CameraComponent();

    /**
     * Where {@code body} would be looked from in {@code perspective} (by its camera for it, else vanilla's view), for a
     * body not being looked through, such as what a shot blends to and from. Asking moves nothing of the rig along.
     *
     * @param firstPerson whether the perspective is first person: arms fold away
     * @param reversed    third person from the front
     * @param sweep       what an arm may not reach through, or null
     */
    public static CameraView viewOf(
            Entity body,
            ViewPerspective perspective,
            boolean firstPerson,
            boolean reversed,
            float partialTicks,
            @Nullable CameraViewer.Sweep sweep,
            CameraView dest) {
        CameraComponent camera = inCharge(body, perspective);
        CameraViewer viewer = bodyViewer(body, partialTicks);
        viewer.detached = !firstPerson;
        viewer.reversed = reversed;
        viewer.sweep = sweep;
        return viewOrVanilla(camera, viewer, dest);
    }

    /**
     * {@code camera}'s view for {@code viewer}, or vanilla's for a body that wears none — worked out here in full,
     * third person's pull-back included, when the viewer says vanilla will not pull back itself.
     */
    public static CameraView viewOrVanilla(@Nullable CameraComponent camera, CameraViewer viewer, CameraView dest) {
        return (camera != null ? camera : PLAIN).view(viewer, dest);
    }

    /**
     * Keeps a camera anchored to its object on the eyes' side of the level: a head leans out of the body's box in a
     * swing or a lunge, and against a wall the view would go through it. Swept from the eyes as an arm is swept from
     * its pivot, and kept {@link #WALL_STAND_OFF} short of what it meets.
     */
    private static void notThroughWalls(CameraViewer viewer, Vector3d at) {
        if (viewer.sweep == null) {
            return;
        }
        Vector3d eyes = new Vector3d(viewer.eyeX, viewer.eyeY, viewer.eyeZ);
        Vector3d along = new Vector3d(at).sub(eyes);
        double full = along.length();
        if (full < 1e-6) {
            return;
        }
        double reach = full + WALL_STAND_OFF;
        double clear = viewer.sweep.reach(eyes, new Vector3d(eyes).fma(reach / full, along));
        if (clear < reach) {
            at.set(eyes).fma(Math.max(0.0, clear - WALL_STAND_OFF) / full, along);
        }
    }

    /**
     * How far short of a wall a camera on its object stops: past the near plane (0.05), and past what the sweep's
     * probes, a tenth of a block off the line, measure a little long.
     */
    private static final double WALL_STAND_OFF = 0.1;

    /** How far back vanilla's own third person reaches, before the body's scale: the 4 in {@code Camera.setup}. */
    public static final float VANILLA_ARM_LENGTH = 4f;

    /**
     * Third person for a camera with no arm, as vanilla's {@code Camera.setup} does it: turned round for the front
     * view ({@code setRotation(yRot + 180, -xRot, -roll)}, on the angles vanilla is handed), then pulled back along the
     * lens by {@link #VANILLA_ARM_LENGTH} times the body's scale and swept as vanilla sweeps.
     *
     * <p>The game does not come here: it leaves the lens on the eyes and lets {@code Camera.setup} do this itself
     * ({@link CameraViewer#vanillaPullsBack}), so the distance event still fires and mods that change the distance
     * still work. This is the same arithmetic for anyone else asking where the camera ends up; {@code CameraViewTest}
     * holds it to vanilla's {@code Camera}.
     */
    private static void vanillaThirdPerson(CameraViewer viewer, CameraView dest) {
        if (viewer.reversed) {
            Vector3f angles = CameraView.lensAngles(dest.rotation, viewer.frame, new Vector3f());
            viewer.inFrame(CameraView.lensRotation(angles.x + 180f, -angles.y, -angles.z, dest.rotation));
        }
        SpringArmComponent.reachBack(dest, new Vector3f(0f, 0f, VANILLA_ARM_LENGTH * viewer.armScale), viewer.sweep);
    }

    /**
     * Where this camera is for a body standing still, in the prefab's own space: what the editor draws and looks
     * through.
     *
     * <p>The body stands at the tree's origin with its eyes {@link #restEyeHeight} up, faces the way the rig faces,
     * and looks level, or as near level as {@link #pitchMin}/{@link #pitchMax} allow. Unreal does the same: with no
     * controller, {@code APawn::GetViewRotation} is the actor's own rotation, so an arm in the editor points along its
     * actor.
     */
    public CameraView restView(boolean detached, CameraView dest) {
        return restView(detached, false, dest);
    }

    /** The same, from the front when {@code reversed}: the game's second F5 view. */
    public CameraView restView(boolean detached, boolean reversed, CameraView dest) {
        CameraViewer viewer = restViewer(tree(), detached, this);
        viewer.reversed = reversed;
        return inPrefabSpace(view(viewer, dest));
    }

    /**
     * A view placed for {@link #restViewer}, turned into the prefab's own space: the editor's body
     * faces +Z and a prefab is drawn a half turn round from it ({@code PrefabInstance.toHostSpace}),
     * so this undoes that turn.
     */
    static CameraView inPrefabSpace(CameraView rest) {
        return rest.rotate(new Quaternionf().rotationY((float) Math.toRadians(-PrefabInstance.MODEL_HALF_TURN)));
    }

    /** The product of the local transforms from just below {@code top} down to this object. */
    private Matrix4f chainBelow(@Nullable ESObject top) {
        List<ESObject> path = new ArrayList<>();
        for (ESObject object = owner(); object != null && object != top; object = object.parent()) {
            path.add(object);
        }
        Matrix4f chain = new Matrix4f();
        for (int i = path.size() - 1; i >= 0; i--) {
            chain.mul(path.get(i).transform().localMatrix());
        }
        return chain;
    }

    // ---- the viewers the rig is placed for ----

    /**
     * A body standing still at the tree's origin: the editor's viewer, in its rig space (the prefab's space turned the
     * half turn back to the way a body faces).
     *
     * @param lookingThrough the camera whose pitch limits the view rests within — the one being
     *                       drawn, or the one an arm carries — or null for level
     */
    static CameraViewer restViewer(
            @Nullable PrefabInstance tree, boolean detached, @Nullable CameraComponent lookingThrough) {
        CameraViewer viewer = new CameraViewer();
        viewer.eyes(0.0, restEyeHeight(tree), 0.0).view(0f, restPitch(lookingThrough));
        viewer.detached = detached;
        return viewer;
    }

    /**
     * A body's own view, in the level, for a rig nobody is drawing: a server, or somebody else's body. Where the body
     * looks, from its eyes (which already rise along a turned body's up, doc 43), in the frame it stands in; no lag,
     * no sweep.
     *
     * <p>Always with the arm reached out: the perspective a player picked is their client's alone (F5 never reaches a
     * server), so what hangs off an arm is placed for third person here even while its player looks through the
     * folded arm in first.
     */
    static CameraViewer bodyViewer(Entity host, float partialTicks) {
        Vec3 eyes = host.getEyePosition(partialTicks);
        CameraViewer viewer = new CameraViewer();
        viewer.eyes(eyes.x, eyes.y, eyes.z).view(host.getViewYRot(partialTicks), host.getViewXRot(partialTicks));
        Vec3 feet = host.getPosition(partialTicks);
        viewer.feet(feet.x, feet.y, feet.z);
        viewer.partialTicks = partialTicks;
        viewer.armScale = host instanceof LivingEntity living ? living.getScale() : 1f;
        IESEntity body = IESEntity.of(host);
        if (body.esBodyFrame() != null) {
            viewer.frame = body.esGravityFrame(partialTicks, new Quaternionf());
        }
        return viewer;
    }

    /**
     * The eye height of the body {@link #restViewer} imagines: the standing eye height of the prefab's
     * {@link BodyShapeComponent}, or a player's when the prefab leaves the body its own shape.
     */
    private static float restEyeHeight(@Nullable PrefabInstance tree) {
        BodyShapeComponent shape = tree == null ? null : tree.root().getComponentInChildren(BodyShapeComponent.class);
        return shape != null && shape.isActive() ? shape.standing().eyeHeight : Player.DEFAULT_EYE_HEIGHT;
    }

    /** Level, or as near it as the camera's own limits let the view be aimed. */
    private static float restPitch(@Nullable CameraComponent camera) {
        return camera == null ? 0f : Math.max(camera.pitchMin, Math.min(camera.pitchMax, 0f));
    }

    // ---- the tree and the rig ----

    /**
     * From the tree's space to the rig's, measured from an origin near the camera so the numbers stay small: the body
     * in the level ({@link PrefabInstance#hostToWorld}), or with no body the editor's, which faces the way a body
     * does, half a turn from the prefab.
     */
    static Matrix4f rigFromTree(
            @Nullable PrefabInstance tree,
            float partialTicks,
            double originX,
            double originY,
            double originZ,
            Matrix4f dest) {
        if (tree != null && tree.host() != null) {
            return tree.hostToWorld(dest, partialTicks, originX, originY, originZ);
        }
        return dest.translation((float) -originX, (float) -originY, (float) -originZ)
                .rotateY((float) Math.toRadians(PrefabInstance.MODEL_HALF_TURN));
    }

    /**
     * An object's own way of looking, as a lens, against the body's up: {@link #lensInTree} turned by the body's
     * orientation without its frame (doc 43: the frame is applied to the whole aim afterwards). Null when the object
     * is in no tree.
     */
    @Nullable
    static Quaternionf ownLens(
            @Nullable ESObject object, @Nullable PrefabInstance tree, float partialTicks, Quaternionf dest) {
        Entity host = tree == null ? null : tree.host();
        Quaternionf lens = lensInTree(object, tree, dest);
        return lens == null || host == null
                ? lens
                : lens.premul(IESEntity.of(host).esLocalOrientation(partialTicks, new Quaternionf()));
    }

    /**
     * An object's rotation in its tree, as a lens: through the half turn Minecraft's models are authored against, so
     * the object's −Z is the lens's look, the way the rig faces. No body in it — what a spring arm reads for an axis it
     * does not inherit. Unreal's {@code GetRelativeRotation()} is relative to the attach parent only; this is relative
     * to the prefab root, the same for an arm directly under the root, but it turns with a rotated or animated parent.
     * Null when the object is in no tree.
     */
    @Nullable
    static Quaternionf lensInTree(@Nullable ESObject object, @Nullable PrefabInstance tree, Quaternionf dest) {
        if (object == null || tree == null) {
            return null;
        }
        Quaternionf rotation = Rotations.of(object.transform().localToWorld(), new Quaternionf());
        return dest.rotationY((float) Math.toRadians(PrefabInstance.MODEL_HALF_TURN))
                .mul(rotation);
    }

    /**
     * How far an object sits from the eyes, in the rig's space: its translation in the tree, through the tree's scale,
     * the half turn and the body's orientation, the same path the renderer puts a mesh on the object through, so a
     * camera and the mesh it is anchored to agree.
     *
     * <p>Measured from vanilla's eyes rather than the body's feet by default: an object left where it was made is
     * vanilla's camera, so no switch is needed to decide whether the transform counts. A camera
     * {@linkplain CameraAnchor#OBJECT anchored to its object} adds it to the feet instead.
     */
    static Vector3f offsetFromEyes(
            @Nullable ESObject object, @Nullable PrefabInstance tree, float partialTicks, Vector3f dest) {
        dest.set(0f, 0f, 0f);
        if (object == null || tree == null) {
            return dest;
        }
        // copied out at once: localToWorld hands back the transform's own scratch instance
        Matrix4f local = object.transform().localToWorld();
        dest.set(local.m30(), local.m31(), local.m32());
        if (dest.lengthSquared() < 1e-10f) {
            return dest;
        }
        tree.toHostSpace(dest, dest);
        Entity host = tree.host();
        if (host != null) {
            // the whole orientation, so a body that banks carries its camera with it
            IESEntity.of(host).esOrientation(partialTicks, new Quaternionf()).transform(dest);
        }
        return dest;
    }

    // ---- pitch limits ----

    /**
     * How much of an asked-for pitch change this camera's limits allow.
     *
     * <p>The limit is on the resulting angle, not the increment: {@code Entity.turn} adds the increment times
     * {@link #TURN_SCALE}, so clamping the increment would cap how fast the view pitches and still let it reach
     * straight up.
     *
     * @param currentPitch the angle now, degrees
     * @param asked        the increment about to be handed to {@code Entity.turn}
     */
    public float allowedPitchDelta(float currentPitch, float asked) {
        if (pitchMin <= -90f && pitchMax >= 90f) {
            return asked; // vanilla's own limits; nothing to add
        }
        float wanted = currentPitch + asked * TURN_SCALE;
        float clamped = Math.max(pitchMin, Math.min(pitchMax, wanted));
        return (clamped - currentPitch) / TURN_SCALE;
    }

    /**
     * What {@code Entity.turn} multiplies its arguments by before adding them ({@code (float) xRot * 0.15F}). Copied:
     * vanilla has no constant to read it from.
     */
    public static final float TURN_SCALE = 0.15f;

    @Override
    public String toString() {
        return "CameraComponent{fov=" + fov + ", roll=" + roll + ", pitch=" + pitchMin + ".." + pitchMax + "}";
    }
}
