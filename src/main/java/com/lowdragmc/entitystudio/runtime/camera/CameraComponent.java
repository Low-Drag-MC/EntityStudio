package com.lowdragmc.entitystudio.runtime.camera;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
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
import org.joml.Vector3f;

/**
 * <b>"While you are looking through this prefab, you look through this."</b> Unreal's
 * {@code UCameraComponent}: a lens — where it is, which way it looks, how wide it sees.
 *
 * <h2>Where the lens is</h2>
 *
 * <p><b>On a spring arm</b> — this object, or one above it, carrying a {@link SpringArmComponent} —
 * the lens hangs off the end of the arm, the way the third-person template's {@code FollowCamera} is
 * attached to its {@code CameraBoom} ({@code TP_ThirdPersonCharacter.cpp:45-47}). This object's
 * transform is then <b>relative to the end of the arm</b> ({@code SpringArmComponent.childSpace}):
 * rotate it and the lens tilts while the arm keeps following the view — a camera above the
 * shoulder looking down at the body. In first person the arm folds away and the lens sits on its
 * pivot, looking where it aims.
 *
 * <p><b>With no arm</b> it is at the eyes Minecraft puts the camera at, moved by this object's
 * translation — the first-person template's camera, or a camera on a body something else looks
 * through ({@code ESCameraDriver.viewThrough}). In third person it hangs off <b>vanilla's own arm</b>
 * ({@link #vanillaThirdPerson}): no arm authored is Minecraft's F5, so a camera added for its field of
 * view or its roll changes nothing else. One that must stay on the eyes hangs off an arm of length 0.
 *
 * <h2>Which one is in charge</h2>
 *
 * <p>The first on whatever {@code Minecraft.getCameraEntity()} is wearing — usually the local player,
 * and whoever they spectate or a cutscene hands the view to.
 *
 * <h2>⚠️ Nothing here crosses the wire</h2>
 *
 * <p>Where your camera points is yours: the server reconstructs movement from the request's own yaw,
 * and other clients draw your body from the replicated orientation. Unreal draws the line in the same
 * place — {@code AController::ControlRotation} is not replicated ({@code Controller.h:92-94}).
 */
@ScriptClass(category = "es_camera")
public class CameraComponent extends ESComponent {

    public static final String TYPE = "camera";

    // ⚠️ What a script sets here is set on the copy it runs on, as Unreal's camera replicates nothing: the view is the
    // client's.

    /**
     * <b>The field of view this camera renders at</b>, in degrees; <b>0 leaves the player's own
     * setting alone</b>. Unreal's {@code UCameraComponent.FieldOfView}.
     *
     * <p>⚠️ Zero is "no opinion" rather than a value: FOV is a slider the player owns. While set it
     * also overrides vanilla's own FOV effects — the sprint widening, the pull-in underwater —
     * because it replaces the number those produced.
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
     * <b>How far the view is rolled</b>, in degrees, on top of wherever the lens points. Positive tips
     * the horizon clockwise. A banking vehicle, a hit reaction: a tilt of the shot rather than where
     * it is aimed, and Minecraft never rolls its own camera, so it shows at once.
     */
    @Configurable(name = "es.camera.roll", tips = "es.camera.roll.tip")
    @ConfigNumber(
            range = {-180f, 180f},
            wheel = 5f)
    @ScriptProperty(keywords = {"tilt", "bank"})
    public float roll = 0f;

    /**
     * <b>How far up and down the view may be aimed</b>, in degrees. Unreal's
     * {@code APlayerCameraManager.ViewPitchMin} / {@code ViewPitchMax}, which are the view's limits
     * and live here because this is the camera the view is had through.
     *
     * <p>Defaults are Minecraft's own ±90. ⚠️ Narrower works; wider does not — {@code Entity.turn}
     * clamps to ±90 itself, after we have had our say. ⚠️ Applied to the <b>result</b>, not to the
     * increment ({@link #allowedPitchDelta}).
     */
    @Configurable(name = "es.camera.pitch_min", tips = "es.camera.pitch_limit.tip")
    @ConfigNumber(
            range = {-90f, 90f},
            wheel = 5f)
    @ScriptProperty(keywords = "view pitch min")
    public float pitchMin = -90f;

    /**
     * <b>How far down the view may be aimed</b>, in degrees — Unreal's {@code APlayerCameraManager.ViewPitchMax}; the
     * other half of {@link #pitchMin}. Minecraft's own is 90, and wider does not work.
     */
    @Configurable(name = "es.camera.pitch_max", tips = "es.camera.pitch_limit.tip")
    @ConfigNumber(
            range = {-90f, 90f},
            wheel = 5f)
    @ScriptProperty(keywords = "view pitch max")
    public float pitchMax = 90f;

    /**
     * <b>Whether a camera with no arm looks where the player is looking.</b> Unreal's
     * {@code UCameraComponent.bUsePawnControlRotation}, which its first-person template turns on.
     * Off, it looks down this object's −Z: a fixed shot.
     *
     * <p>⚠️ <b>Only for a camera with no arm.</b> On an arm the arm follows the view and the lens turns
     * with its end — Unreal's third-person template switches its camera's own flag off for exactly
     * that ({@code TP_ThirdPersonCharacter.cpp:47}), because on it would throw away the lens's own
     * rotation, which is the reason for hanging a camera off an arm at all. Here it is simply not
     * consulted there.
     */
    @Configurable(name = "es.camera.follow_view", tips = "es.camera.follow_view.tip")
    @ScriptProperty(keywords = "use pawn control rotation")
    public boolean followViewRotation = true;

    /**
     * <b>How much of Minecraft's hurt tilt this view shows</b> as the body is struck — by anything, a mob's blow or a
     * fall as much as an ability's — on top of the player's own Damage Tilt option. 1 is Minecraft's, 0 none, above 1
     * harder.
     */
    @Configurable(name = "es.camera.hurt_tilt", tips = "es.camera.hurt_tilt.tip")
    @ConfigNumber(
            range = {0f, 4f},
            wheel = 0.1f)
    @ScriptProperty(keywords = {"hurt shake", "damage tilt", "camera shake"})
    public float hurtTilt = 1f;

    /** The hurt tilt of whatever {@code body} looks through: its camera's, Minecraft's whole for a body with none. */
    public static float hurtTiltOf(@Nullable Entity body) {
        CameraComponent camera = body == null ? null : ESEntityRuntime.find(body, CameraComponent.class);
        return camera == null ? 1f : Math.max(0f, camera.hurtTilt);
    }

    @Override
    public String type() {
        return TYPE;
    }

    // ---- where it is ----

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
     * <b>Where this camera looks from, for a viewer</b> — the whole rig: the arm placed
     * ({@link SpringArmComponent#place}), the lens hung off its end by this object's transform
     * relative to it, the authored roll on top. Unreal's {@code UpdateDesiredArmLocation} followed by
     * the camera's {@code GetCameraView}, in the viewer's space.
     *
     * <p>The game asks this once a frame for the body it looks through ({@code ESCameraDriver}); the
     * editor asks it for a body standing still ({@link #restView}). One function, so the camera the
     * editor draws and previews is the one the game has.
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
                lens.getUnnormalizedRotation(dest.rotation);
            }
        } else {
            Vector3f offset = offsetFromEyes(owner(), tree(), viewer.partialTicks, new Vector3f());
            dest.pivot.set(viewer.eyeX + offset.x, viewer.eyeY + offset.y, viewer.eyeZ + offset.z);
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
        dest.fov = fov;
        return dest;
    }

    /**
     * How far back vanilla's own third person reaches, before the body's scale — the 4 in
     * {@code Camera.setup:68}.
     */
    public static final float VANILLA_ARM_LENGTH = 4f;

    /**
     * <b>Third person for a camera with no arm of its own: vanilla's</b> ({@code Camera.setup:62-68}) —
     * turned round for the front view ({@code setRotation(yRot + 180, -xRot, -roll)}, on the angles the
     * lens was handed to vanilla as), then back along the lens by {@link #VANILLA_ARM_LENGTH} times the
     * body's scale, swept the way vanilla sweeps it. So a camera added for its field of view or its roll
     * leaves the player's F5 as it was; one that should stay on the eyes hangs off an arm of length 0.
     *
     * <p>⚠️ The game does not come here: it leaves the lens on the eyes and lets {@code Camera.setup}
     * do this itself ({@link CameraViewer#vanillaPullsBack}), so the distance event still fires and a
     * mod that changes the distance still does. This is the same arithmetic for whoever asks where
     * the camera ends up; {@code CameraViewTest} holds it to vanilla's own {@code Camera}.
     */
    private static void vanillaThirdPerson(CameraViewer viewer, CameraView dest) {
        if (viewer.reversed) {
            Vector3f angles = CameraView.lensAngles(dest.rotation, viewer.frame, new Vector3f());
            viewer.inFrame(CameraView.lensRotation(angles.x + 180f, -angles.y, -angles.z, dest.rotation));
        }
        SpringArmComponent.reachBack(dest, new Vector3f(0f, 0f, VANILLA_ARM_LENGTH * viewer.armScale), viewer.sweep);
    }

    /**
     * <b>Where this camera is for a body standing still</b> — what the editor draws and looks
     * through, in the prefab's own space.
     *
     * <p>The body stands at the tree's origin with its eyes {@link #restEyeHeight} up, faces the way
     * the rig faces, and looks level — as level as {@link #pitchMin}/{@link #pitchMax} let it. Unreal's
     * answer to the same question: with no controller to ask, {@code APawn::GetViewRotation} is the
     * actor's own rotation ({@code Pawn.cpp:360-381}), so an arm in the editor points along its actor.
     */
    public CameraView restView(boolean detached, CameraView dest) {
        return inPrefabSpace(view(restViewer(tree(), detached, this), dest));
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
     * <b>A body standing still at the tree's origin</b> — the editor's viewer, in its rig space (the
     * prefab's space turned the half turn back to the way a body faces).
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
     * <b>A body's own view</b>, in the level — for a rig nobody is drawing: a server, or somebody else's
     * body. Where the body looks, from its eyes (which already rise along a turned body's up, doc 43),
     * in the frame it stands in; no lag and nothing swept.
     *
     * <p>⚠️ Always with the arm reached out: which perspective a player picked is their client's alone
     * (the F5 option never reaches a server), so what hangs off an arm is placed for third person here
     * even while its player looks through the folded arm in first.
     */
    static CameraViewer bodyViewer(Entity host, float partialTicks) {
        Vec3 eyes = host.getEyePosition(partialTicks);
        CameraViewer viewer = new CameraViewer();
        viewer.eyes(eyes.x, eyes.y, eyes.z).view(host.getViewYRot(partialTicks), host.getViewXRot(partialTicks));
        viewer.partialTicks = partialTicks;
        viewer.armScale = host instanceof LivingEntity living ? living.getScale() : 1f;
        IESEntity body = IESEntity.of(host);
        if (body.esBodyFrame() != null) {
            viewer.frame = body.esGravityFrame(partialTicks, new Quaternionf());
        }
        return viewer;
    }

    /**
     * How high the eyes are on the body {@link #restViewer} imagines: the standing eye height of the
     * prefab's own {@link BodyShapeComponent} — the box the game gives a body the prefab drives — or a
     * player's ({@code Player.DEFAULT_EYE_HEIGHT}) when the prefab leaves the body its own.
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
     * <b>From the tree's space to the rig's</b>, measured from an origin near the camera so the
     * numbers stay small: the body in the level ({@link PrefabInstance#hostToWorld}), or — with no
     * body — the editor's, which faces the way a body does, half a turn from the prefab.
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
     * <b>An object's own way of looking</b>, as a lens, against the body's up: its rotation in the
     * tree, through the half turn Minecraft's models are authored against, and the body's orientation
     * without its frame (doc 43 — the frame is applied to a whole aim afterwards). The object's −Z is
     * the lens's look, the way the rig faces. Null when the object is in no tree.
     */
    @Nullable
    static Quaternionf ownLens(
            @Nullable ESObject object, @Nullable PrefabInstance tree, float partialTicks, Quaternionf dest) {
        if (object == null || tree == null) {
            return null;
        }
        Quaternionf rotation = object.transform().localToWorld().getUnnormalizedRotation(new Quaternionf());
        Entity host = tree.host();
        if (host == null) {
            dest.identity();
        } else {
            IESEntity.of(host).esLocalOrientation(partialTicks, dest);
        }
        return dest.rotateY((float) Math.toRadians(PrefabInstance.MODEL_HALF_TURN))
                .mul(rotation);
    }

    /**
     * <b>How far an object sits from the eyes</b>, in the rig's space: its translation in the tree,
     * through the tree's scale, the half turn and the body's orientation — exactly what the renderer
     * puts a mesh on the object through, so a camera and the mesh it is anchored to agree.
     *
     * <p>⚠️ An offset from vanilla's eyes rather than from the body's feet: an object where it was made
     * is vanilla's camera, so there is no switch to decide whether the transform counts.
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
     * <b>How much of an asked-for pitch change this camera's limits allow.</b>
     *
     * <p>⚠️ <b>The limit is on the resulting angle, not on the increment</b>: {@code Entity.turn}
     * multiplies what it is handed by {@link #TURN_SCALE} and adds that, so clamping the increment
     * would cap how <i>fast</i> the view pitches while still letting it reach straight up.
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
     * What {@code Entity.turn} multiplies its arguments by before adding them
     * ({@code Entity.turn}: {@code (float) xRot * 0.15F}). Copied rather than derived — there is
     * nothing to derive it from.
     */
    public static final float TURN_SCALE = 0.15f;

    @Override
    public String toString() {
        return "CameraComponent{fov=" + fov + ", roll=" + roll + ", pitch=" + pitchMin + ".." + pitchMax + "}";
    }
}
