package com.lowdragmc.entitystudio.client.camera;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.input.ESClientInput;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.client.runtime.LeavingWorldEvent;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.mixin.client.CameraAccessor;
import com.lowdragmc.entitystudio.runtime.ability.target.PlayerViewPoints;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.CameraViewer;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.camera.ViewBlend;
import com.lowdragmc.entitystudio.runtime.camera.ViewTransition;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.TraceQuery;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * The camera, as a prefab says it should be.
 *
 * <p>{@code ESClientInput}'s counterpart at the other end of the loop: that one turns a device into a request, this
 * one turns an authored {@link CameraComponent} — and the {@link SpringArmComponent} it hangs off — into what the
 * frame is drawn from. Both exist because {@code runtime} may not name {@code net.minecraft.client}, so a component
 * that describes a camera cannot be the thing that performs it.
 *
 * <p>Placed once, applied in several places. Minecraft asks for the camera at several moments of
 * {@code Camera.setup} (see {@link ViewPoint}). The whole rig is placed at the first of them, the angle event, from the
 * same eyes vanilla is about to use ({@link CameraAccessor}); the others only read the answer. Placing it here, rather
 * than letting vanilla pull its own arm back, is what lets a lens hang tilted off the end of an arm: vanilla pulls back
 * along the lens.
 *
 * <p>Which entity's camera: whatever {@link Minecraft#getCameraEntity()} is: the local player almost always, and not
 * while spectating. Deliberately not the question the input layer asks ("do I steer this body").
 *
 * <p>Nothing here is authoritative. The angles this hands back are for drawing: the movement request carries the
 * entity's own {@code yRot}, and none of this is replicated, as Unreal's {@code AController::ControlRotation} is not.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESCameraDriver {

    private ESCameraDriver() {}

    /**
     * Where the rig is placed, and where the camera's angles come from: the first hook inside {@code Camera.setup},
     * so everything after it in the same setup reads what this leaves behind.
     */
    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        // The world's camera and nothing else: this event is fired by whatever Camera is being set
        // up, and rolling an inventory doll with the player is nobody's intent. Returns without
        // invalidating, because the stamp is the Camera instance and a GUI one cannot be confused with it.
        Minecraft minecraft = Minecraft.getInstance();
        if (event.getCamera() != minecraft.gameRenderer.getMainCamera()) {
            return;
        }
        Camera vanilla = event.getCamera();
        Entity looking = vanilla.getEntity();
        CameraComponent camera = active();
        Entity host = hostOf(camera, looking);
        noticeSteering(camera, host, looking, vanilla);
        noticeHandOver(camera, host, looking, vanilla);
        lastCamera = camera;
        lastHost = host;
        lastLooking = looking;
        lastType = minecraft.options.getCameraType();
        SpringArmComponent arm = camera == null ? null : camera.arm();
        if (arm != lastArm) {
            // an arm nobody is looking through any more hangs its children off its body's own view; one the view is
            // still blending away from goes on being placed until the blend is over
            if (lastArm != null && lastArm != outgoingArm()) {
                lastArm.unpublish();
            }
            lastArm = arm;
        }
        // timed on every setup, ours or not: a blend that starts after frames with no camera of ours steps from the
        // frame before, not from the last one we placed
        float lagSeconds = sinceLastSetup();
        if (camera == null && transition == null) {
            // Load-bearing: the main camera is one long-lived instance, so a view point left stamped
            // with it would keep being applied after the prefab that authored it was gone.
            viewPoint.invalidate();
            ViewScreen.picture(1f, 1f);
            PlayerViewPoints.setLocalCamera(null, null, null, 0f);
            return;
        }
        // The rig reads the tree's transforms, and an arm or a lens on a bone reads a pose, which
        // the animation workers submitted at the top of this frame may still be writing: Camera.setup
        // runs before the first mount is drawn, which is where they are otherwise joined
        ESAnimParallel.await();
        float partialTicks = (float) event.getPartialTick();
        Quaternionf frame = GravityView.frame(partialTicks, new Quaternionf());
        CameraViewer viewer = viewer(vanilla, host, event.getYaw(), event.getPitch(), partialTicks, frame, lagSeconds);
        if (transition == null) {
            // a camera with no arm is pulled back by Camera.setup itself, as with no prefab at all
            viewer.vanillaPullsBack = true;
            viewPoint.computeFrom(camera, arm, vanilla, viewer);
            float window = ViewScreen.windowAspect();
            ViewScreen.picture(
                    CameraView.pictureWidth(viewPoint.aspect(), window),
                    CameraView.pictureHeight(viewPoint.aspect(), window));
        } else {
            blendFrame(camera, viewer, vanilla, event.getYaw(), event.getPitch(), partialTicks, frame, lagSeconds);
        }
        lastEyes.set(viewer.eyeX, viewer.eyeY, viewer.eyeZ);
        lookOf(viewer, lastLook);
        lastFollows = camera == null || camera.followsView();
        event.setYaw(viewPoint.yaw());
        event.setPitch(viewPoint.pitch());
        event.setRoll(viewPoint.roll());
        if (camera != null) {
            publishAim(minecraft, host, camera, partialTicks);
        } else {
            PlayerViewPoints.setLocalCamera(null, null, null, 0f);
        }
    }

    /**
     * The body a camera is placed from: the one it is on — the vehicle being driven, whose camera is placed from the
     * vehicle's eyes as its own prefab was authored against, not from the player sitting in it — else what is looked
     * through.
     */
    private static Entity hostOf(@Nullable CameraComponent camera, Entity looking) {
        Entity rigBody = camera == null ? null : camera.hostEntity();
        return rigBody != null ? rigBody : looking;
    }

    private static CameraViewer viewer(
            Camera vanilla,
            Entity host,
            float yaw,
            float pitch,
            float partialTicks,
            @Nullable Quaternionf frame,
            float lagSeconds) {
        CameraViewer viewer = new CameraViewer();
        if (host != vanilla.getEntity()) {
            vehicleEyes(host, partialTicks, frame, viewer);
        } else {
            eyes(vanilla, host, partialTicks, frame, viewer);
        }
        viewer.view(yaw, pitch);
        viewer.partialTicks = partialTicks;
        viewer.detached = vanilla.isDetached();
        viewer.reversed = Minecraft.getInstance().options.getCameraType().isMirrored();
        viewer.armScale = host instanceof LivingEntity living ? living.getScale() : 1f;
        viewer.frame = frame;
        viewer.live = true;
        viewer.lagSeconds = lagSeconds;
        viewer.sweep = sweep(vanilla.getEntity().level(), host, partialTicks);
        return viewer;
    }

    // ---- blending from one camera to another ----

    /**
     * The view blended away from and towards, while {@link #transition} runs. The outgoing end follows the camera it
     * came from ({@link #outgoingHost}), placed every frame as the one in charge is; or, with no camera behind it, is
     * taken along by the body it was of ({@link #carried}); or, when it was of another body, stays where the blend
     * found it.
     *
     * @implNote Unreal's {@code APlayerCameraManager} with a {@code PendingViewTarget}: both ends updated each frame
     *     ({@code DoUpdateCamera}), the outgoing one starting from the last frame's view ({@code SetViewTarget}:
     *     {@code GetLastFrameCameraCacheView}). One deliberate difference: a blend started while another runs starts
     *     from what was on screen and holds it, where Unreal goes on updating the first blend's outgoing target, which
     *     makes the view jump back to it.
     */
    private static final ViewBlend blend = new ViewBlend();

    @Nullable
    private static ViewTransition transition;

    private static float blendElapsed;

    /**
     * The camera the view is blending away from (null for vanilla's view), the body it is placed on, and the body whose
     * look aims it; with a null host {@link ViewBlend#from} is carried ({@link #carried}) or held.
     */
    @Nullable
    private static CameraComponent outgoingCamera;

    @Nullable
    private static Entity outgoingHost;

    @Nullable
    private static Entity outgoingLooking;

    /** The entity the running blend is going to. */
    @Nullable
    private static Entity blendTarget;

    /** What the last setup placed from, looked through and steered, which a change of camera is noticed against. */
    @Nullable
    private static Entity lastHost;

    @Nullable
    private static Entity lastLooking;

    @Nullable
    private static Entity lastSteered;

    /**
     * The same body looked through, the player having started or stopped steering something with a camera of its own
     * (doc 80 §4.1.4): the steered body's camera says how to get there and back.
     */
    private static void noticeSteering(@Nullable CameraComponent camera, Entity host, Entity looking, Camera vanilla) {
        Entity vehicle = steeredBy(looking);
        boolean steeringChanged = vehicle != lastSteered;
        lastSteered = vehicle;
        if (lastHost == null || looking != lastLooking || host == lastHost || !steeringChanged) {
            return;
        }
        CameraComponent steered = host != looking ? camera : lastCamera;
        ViewTransition how = steered == null ? ViewTransition.CUT : steered.steerTransition();
        if (!how.blends()) {
            endBlend();
            return;
        }
        startBlend(how, vanilla, lastCamera, lastHost, looking);
        blendTarget = looking;
    }

    /** The perspective of the last setup: a change of it cuts. */
    @Nullable
    private static CameraType lastType;

    /** Whether the running blend is between two cameras of one body ({@link #noticeHandOver}). */
    private static boolean handingOver;

    /**
     * Another camera in charge of the same body in the same perspective: a weapon's own as it is drawn, the body's or
     * vanilla's as it is put away. The two cameras say how ({@link CameraComponent#handOver}).
     */
    private static void noticeHandOver(@Nullable CameraComponent camera, Entity host, Entity looking, Camera vanilla) {
        boolean sameView = looking == lastLooking
                && host == lastHost
                && lastType == Minecraft.getInstance().options.getCameraType();
        if (!sameView) {
            if (handingOver) {
                endBlend();
            }
            return;
        }
        if (camera == lastCamera) {
            return;
        }
        ViewTransition how = CameraComponent.handOver(lastCamera, camera);
        if (!how.blends()) {
            if (handingOver) {
                endBlend();
            }
            return;
        }
        // a view caught part of the way from another body is not this one's to take along: it is held in the level
        boolean wasItsOwn = transition == null || (handingOver && (carried || outgoingHost != null));
        startBlend(how, vanilla, lastCamera, lastHost, looking);
        blendTarget = looking;
        handingOver = true;
        carriedFollows = lastCamera == null || lastFollows;
        if (outgoingHost == null && wasItsOwn) {
            carryFrom();
        }
    }

    /**
     * The view being left with no camera behind it any more, as it stood to the body's eyes and look: taken along as the
     * body moves and turns, where one held in the level would be walked away from. A camera is gone the moment the
     * weapon it was on is put away.
     */
    private static boolean carried;

    private static final Vector3f carriedOffset = new Vector3f();
    private static final Quaternionf carriedTurn = new Quaternionf();

    /** The eyes and the look of the last setup that placed a camera, which {@link ViewBlend#from} was seen from. */
    private static final Vector3d lastEyes = new Vector3d();

    private static final Quaternionf lastLook = new Quaternionf();

    /** Whether the camera of that setup turned with the view: one that did not is carried along but not turned. */
    private static boolean lastFollows;

    private static boolean carriedFollows;

    private static Quaternionf lookOf(CameraViewer viewer, Quaternionf dest) {
        return viewer.inFrame(CameraView.lensRotation(viewer.viewYaw, viewer.viewPitch, 0f, dest));
    }

    private static void carryFrom() {
        Quaternionf back = carriedFollows ? lastLook.conjugate(new Quaternionf()) : new Quaternionf();
        Vector3d offset = new Vector3d(blend.from.position).sub(lastEyes);
        carriedOffset.set((float) offset.x, (float) offset.y, (float) offset.z);
        back.transform(carriedOffset);
        back.mul(blend.from.rotation, carriedTurn);
        carried = true;
        carriedSweeps = null;
    }

    /**
     * Whether the view taken along is stopped by what comes between it and the eyes: not one that was past a wall as it
     * was left, whose camera did not mind. Null until it is first placed, which finds out.
     */
    @Nullable
    private static Boolean carriedSweeps;

    /** How much nearer than the view a wall is to count as before it, rather than what it was stopped by. */
    private static final double PAST_A_WALL = 0.2;

    private static void placeCarried(CameraViewer viewer) {
        Quaternionf look = carriedFollows ? lookOf(viewer, new Quaternionf()) : new Quaternionf();
        look.mul(carriedTurn, blend.from.rotation);
        Vector3f offset = look.transform(new Vector3f(carriedOffset));
        Vector3d eyes = new Vector3d(viewer.eyeX, viewer.eyeY, viewer.eyeZ);
        blend.from.position.set(eyes).add(offset.x, offset.y, offset.z);
        double full = offset.length();
        if (viewer.sweep != null && full > 1e-6 && carriedSweeps != Boolean.FALSE) {
            double clear = viewer.sweep.reach(eyes, blend.from.position);
            if (carriedSweeps == null) {
                carriedSweeps = clear > full - PAST_A_WALL;
            }
            if (carriedSweeps && clear < full) {
                blend.from.position.sub(eyes).mul(clear / full).add(eyes);
            }
        }
        blend.from.pivot.set(blend.from.position);
    }

    @Nullable
    private static Entity steeredBy(@Nullable Entity looking) {
        LocalPlayer player = Minecraft.getInstance().player;
        return looking != null && looking == player ? player.getControlledVehicle() : null;
    }

    private static void startBlend(
            ViewTransition how,
            Camera vanilla,
            @Nullable CameraComponent fromCamera,
            @Nullable Entity fromHost,
            @Nullable Entity fromLooking) {
        boolean interrupted = transition != null;
        SpringArmComponent wasOutgoing = outgoingArm();
        lastFrame(vanilla, blend.from);
        transition = how;
        blendElapsed = 0f;
        handingOver = false;
        carried = false;
        boolean follows = !how.lockOutgoing() && !interrupted && fromHost != null;
        outgoingCamera = follows ? fromCamera : null;
        outgoingHost = follows ? fromHost : null;
        outgoingLooking = follows ? fromLooking : null;
        if (wasOutgoing != null && wasOutgoing != outgoingArm() && wasOutgoing != lastArm) {
            wasOutgoing.unpublish();
        }
    }

    /** Stops blending, wherever it had got to: what is in charge has the view alone from the next setup. */
    private static void endBlend() {
        SpringArmComponent out = outgoingArm();
        transition = null;
        blendElapsed = 0f;
        handingOver = false;
        carried = false;
        outgoingCamera = null;
        outgoingHost = null;
        outgoingLooking = null;
        blendTarget = null;
        if (out != null && out != lastArm) {
            out.unpublish();
        }
    }

    @Nullable
    private static SpringArmComponent outgoingArm() {
        return outgoingCamera == null || outgoingHost == null ? null : outgoingCamera.arm();
    }

    /**
     * The view the last frame was drawn from, read before this setup moves it: ours without what the overlays added
     * (they go on adding it to the blend), or, where vanilla's pull-back had the last word, the camera's as it stands.
     * The lens is the one our camera had, or the player's own.
     */
    private static void lastFrame(Camera vanilla, CameraView dest) {
        if (viewPoint.isFor(vanilla) && viewPoint.placedInFull()) {
            dest.position.set(viewPoint.view().position);
            dest.rotation.set(viewPoint.view().rotation);
        } else {
            Vec3 at = vanilla.getPosition();
            dest.position.set(at.x, at.y, at.z);
            dest.rotation.set(vanilla.rotation());
        }
        dest.pivot.set(dest.position);
        ViewBlend shown = viewPoint.isFor(vanilla) ? viewPoint.blend() : null;
        if (shown != null) {
            blendShown(shown, dest);
            return;
        }
        CameraView lens = viewPoint.isFor(vanilla) ? viewPoint.view() : null;
        dest.fov = lens == null ? 0f : lens.fov;
        dest.aspect = lens == null ? 0f : lens.aspect;
        dest.aperture = lens == null ? 0f : lens.aperture;
        dest.focusDistance = lens == null ? 0f : lens.focusDistance;
        dest.sensorHeight = lens == null ? 14f : lens.sensorHeight;
    }

    /**
     * The lens a blend cut short had got to, as one lens: the angle and the bars part of the way, and the blur. An end
     * with the player's own angle, or no bars, at both ends stays so, and goes on following the player's setting.
     */
    private static void blendShown(ViewBlend shown, CameraView dest) {
        boolean blended = shown.isBlended();
        boolean ownFov = shown.to.fov <= 0f && (!blended || shown.from.fov <= 0f);
        float own = blendOwnFov > 0f
                ? blendOwnFov
                : Minecraft.getInstance().options.fov().get();
        dest.fov = ownFov ? 0f : shown.filmFov(own);
        boolean noBars = shown.to.aspect <= 0f && (!blended || shown.from.aspect <= 0f);
        dest.aspect = noBars ? 0f : shown.pictureWidth * ViewScreen.windowAspect() / shown.pictureHeight;
        // dest is shown's own from: everything read before any of it is written
        float blur = shown.blur();
        float sensor = shown.sensorHeight();
        // a lens part of the way to sharp is one stopped down by as much: the blur goes as one over the f-number
        dest.aperture = blur > 0f ? shown.aperture / blur : 0f;
        dest.focusDistance = shown.focusDistance;
        dest.sensorHeight = sensor;
    }

    /** The player's own angle the last blended frame was drawn with, for an end that has none. */
    private static float blendOwnFov;

    /**
     * One frame of a blend: both ends placed in full, vanilla's pull-back worked out here for an end that has no arm,
     * and the view the share of the way between them the time says.
     */
    private static void blendFrame(
            @Nullable CameraComponent camera,
            CameraViewer viewer,
            Camera vanilla,
            float yaw,
            float pitch,
            float partialTicks,
            @Nullable Quaternionf frame,
            float lagSeconds) {
        ViewTransition how = transition;
        viewer.vanillaPullsBack = false;
        CameraComponent.viewOrVanilla(camera, viewer, blend.to);
        if (outgoingHost != null && !stillThere(outgoingHost, outgoingCamera)) {
            // gone from under the blend: the view it was leaving stays where it was last seen, to the body's eyes when
            // it is the same body's, else in the level
            if (handingOver) {
                carryFrom();
            }
            SpringArmComponent out = outgoingArm();
            outgoingCamera = null;
            outgoingHost = null;
            outgoingLooking = null;
            if (out != null && out != lastArm) {
                out.unpublish();
            }
        }
        if (outgoingHost != null) {
            Entity aim = outgoingLooking != null && stillThere(outgoingLooking, null) ? outgoingLooking : outgoingHost;
            boolean ours = aim == vanilla.getEntity();
            CameraViewer from = viewer(
                    vanilla,
                    outgoingHost,
                    ours ? yaw : aim.getViewYRot(partialTicks),
                    ours ? pitch : aim.getViewXRot(partialTicks),
                    partialTicks,
                    frame,
                    // an arm both cameras hang off has taken this frame's step already
                    outgoingArm() == lastArm ? 0f : lagSeconds);
            from.vanillaPullsBack = false;
            CameraComponent.viewOrVanilla(outgoingCamera, from, blend.from);
        } else if (carried) {
            placeCarried(viewer);
        }
        blendElapsed += lagSeconds;
        blend.blend(true, how.alpha(blendElapsed), ViewScreen.windowAspect(), frame);
        viewPoint.computeBlended(blend, camera == null ? 0f : camera.firstPersonFov, frame, vanilla);
        ViewScreen.picture(blend.pictureWidth, blend.pictureHeight);
        if (blendElapsed >= how.blendTime()) {
            endBlend();
        }
    }

    private static boolean stillThere(Entity body, @Nullable CameraComponent camera) {
        return !body.isRemoved()
                && body.level() == Minecraft.getInstance().level
                && (camera == null || (!camera.isDestroyed() && camera.isActive()));
    }

    public static boolean isBlending() {
        return transition != null;
    }

    /** 0..1 of the way the blend has got, by its pace; 1 when not blending. */
    public static float blendWeight() {
        return transition == null ? 1f : blend.weight();
    }

    /**
     * Where the crosshair is aimed from, for the aim ({@code PlayerViewPoints}): this camera, in third person from
     * behind on the player's own body, while it turns with the view — a shoulder camera puts the crosshair off the line
     * from the eyes. First person, the view from the front (which looks back at the player), a camera at a fixed angle
     * (top-down, side-on: its picture's middle is the body, and the body's facing is the aim), and anything else looked
     * through leave the aim at the eyes, as before.
     */
    private static void publishAim(Minecraft minecraft, Entity entity, CameraComponent camera, float partialTicks) {
        CameraType type = minecraft.options.getCameraType();
        if (entity != minecraft.player || type.isFirstPerson() || type.isMirrored() || !camera.followsView()) {
            PlayerViewPoints.setLocalCamera(null, null, null, 0f);
            return;
        }
        CameraView view = viewPoint.view();
        Vector3f forward = view.forward(new Vector3f());
        PlayerViewPoints.setLocalCamera(
                minecraft.player,
                new Vec3(view.position.x, view.position.y, view.position.z),
                new Vec3(forward.x, forward.y, forward.z),
                partialTicks);
    }

    /**
     * The camera this client last told its controller of, and which controller — a body changed, or one built again, has
     * heard nothing yet.
     */
    @Nullable
    private static PlayerViewPoints.LocalCamera sentCamera;

    @Nullable
    private static ControllerComponent sentTo;

    /**
     * Tells the server where this player's camera is when it has moved from what it was last told: an aim worked out on
     * the server starts from it ({@code ControllerComponent.serverUpdateCamera}). Kept in the look's frame, so a shoulder
     * camera is told once and not as the view turns; a tick's worth of messages at most.
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        LocalPlayer player = Minecraft.getInstance().player;
        ControllerComponent controller = player == null ? null : ESEntityRuntime.drivingController(player);
        if (controller != sentTo) {
            sentTo = controller;
            sentCamera = null;
            if (controller == null) {
                return;
            }
            // the server's copy starts at the eyes: only a camera is news to it
            PlayerViewPoints.LocalCamera now = PlayerViewPoints.localCamera();
            if (now != null && controller.serverUpdateCamera(now)) {
                sentCamera = now;
            }
            return;
        }
        if (controller == null) {
            return;
        }
        PlayerViewPoints.LocalCamera now = PlayerViewPoints.localCamera();
        if (!sameCamera(now, sentCamera) && controller.serverUpdateCamera(now)) {
            sentCamera = now;
        }
    }

    /** Within what the aim could tell apart: a hundredth of a block, a thousandth of a radian. */
    private static boolean sameCamera(
            @Nullable PlayerViewPoints.LocalCamera a, @Nullable PlayerViewPoints.LocalCamera b) {
        if (a == null || b == null) {
            return a == b;
        }
        return a.offset().distanceSquared(b.offset()) < 1e-4f && a.direction().distanceSquared(b.direction()) < 1e-6f;
    }

    /** The arm last placed for the frame, so it can be let go when another takes over. */
    @Nullable
    private static SpringArmComponent lastArm;

    /**
     * The camera the last setup of the world's camera was placed from, or null: what a change of camera is noticed
     * against and a blend leaves from, what the debugger asks "is it this one" of (the first one for the perspective is
     * in charge, a second silently ignored: {@link #active}), and what Minecraft still draws of its hands by
     * ({@code FirstPersonBody}).
     */
    @Nullable
    private static CameraComponent lastCamera;

    /**
     * The camera the frame was placed from (the first for the perspective on whatever this client looks through), or
     * null when none of ours placed it.
     */
    @Nullable
    public static CameraComponent placedCamera() {
        return lastCamera;
    }

    /** The arm that camera hangs off, placed live for the frame, or null. For the debugger. */
    @Nullable
    public static SpringArmComponent placedArm() {
        return lastArm;
    }

    /**
     * Leaving a world lets go of its arm: nothing places a camera without a level, so the reference
     * would otherwise hold the whole torn-down prefab until the next world draws a frame. The camera too.
     */
    @SubscribeEvent
    public static void onLeavingWorld(LeavingWorldEvent event) {
        if (lastArm != null) {
            lastArm.unpublish();
            lastArm = null;
        }
        lastCamera = null;
        endBlend();
        lastHost = null;
        lastLooking = null;
        lastSteered = null;
        lastType = null;
        viewPoint.invalidate();
        lastSetupNanos = 0L;
        PlayerViewPoints.setLocalCamera(null, null, null, 0f);
        sentTo = null;
        sentCamera = null;
    }

    /**
     * The eyes vanilla is about to put the camera at (in {@code Camera.setup}): the body where the frame draws it,
     * lifted by the camera's own eased eye height — along the body's up when something has turned it over (doc 43),
     * which is what {@code CameraMixin} does for a camera with no prefab in charge. And the feet the body is drawn
     * standing on.
     */
    private static void eyes(
            Camera vanilla, Entity entity, float partialTicks, @Nullable Quaternionf frame, CameraViewer dest) {
        CameraAccessor eased = (CameraAccessor) vanilla;
        float eyeHeight = Mth.lerp(partialTicks, eased.entitystudio$eyeHeightOld(), eased.entitystudio$eyeHeight());
        double x = Mth.lerp(partialTicks, entity.xo, entity.getX());
        double y = Mth.lerp(partialTicks, entity.yo, entity.getY());
        double z = Mth.lerp(partialTicks, entity.zo, entity.getZ());
        Vector3f lift = new Vector3f(0f, eyeHeight, 0f);
        if (frame != null) {
            frame.transform(lift);
        }
        dest.eyes(x + lift.x, y + lift.y, z + lift.z);
        // Where the body is drawn, as EntityRenderDispatcherMixin places it: the mover's visual offset, and the
        // renderer's own inside the body's frame (a crouching player sinks 0.125). A camera anchored to an object in
        // the body is placed from here, so it stays where that object is drawn.
        Vec3 shown = MoverVisualOffset.of(entity, partialTicks);
        Vec3 own = Minecraft.getInstance()
                .getEntityRenderDispatcher()
                .getRenderer(entity)
                .getRenderOffset(entity, partialTicks);
        Vector3f sink = new Vector3f((float) own.x, (float) own.y, (float) own.z);
        if (frame != null) {
            frame.transform(sink);
        }
        dest.feet(x + shown.x + sink.x, y + shown.y + sink.y, z + shown.z + sink.z);
    }

    /**
     * {@link #eyes} for a body the camera is not attached to — a vehicle whose camera its driver looks through, or the
     * body a blend is leaving: where it is drawn, the smoothing of a correction included (so the camera stays on the car
     * the driver sees), lifted by its own eye height. Vanilla's camera eases only the eye height of what it is attached
     * to, the player, so this one is not eased.
     */
    private static void vehicleEyes(
            Entity vehicle, float partialTicks, @Nullable Quaternionf frame, CameraViewer dest) {
        Vec3 shown = MoverVisualOffset.of(vehicle, partialTicks);
        double x = Mth.lerp(partialTicks, vehicle.xo, vehicle.getX()) + shown.x;
        double y = Mth.lerp(partialTicks, vehicle.yo, vehicle.getY()) + shown.y;
        double z = Mth.lerp(partialTicks, vehicle.zo, vehicle.getZ()) + shown.z;
        Vector3f lift = new Vector3f(0f, vehicle.getEyeHeight(), 0f);
        if (frame != null) {
            frame.transform(lift);
        }
        dest.eyes(x + lift.x, y + lift.y, z + lift.z);
        dest.feet(x, y, z);
    }

    /**
     * How far an arm reaches before the level is in the way: vanilla's own sweep ({@code Camera.getMaxZoom}),
     * transcribed — eight rays from the corners of a box a fifth of a block across, against what can be seen, keeping
     * the nearest hit's distance from the pivot. From the pivot to where the end wants to be, socket offset included,
     * which is the line Unreal sweeps ({@code USpringArmComponent::UpdateDesiredArmLocation}). Then no further than the
     * models' colliders let it ({@link #clearOfModels}).
     */
    private static CameraViewer.Sweep sweep(Level level, Entity entity, float partialTicks) {
        return (from, to) -> {
            Vec3 pivot = new Vec3(from.x(), from.y(), from.z());
            double reach = from.distance(to);
            for (int i = 0; i < 8; i++) {
                double dx = ((i & 1) * 2 - 1) * PROBE;
                double dy = ((i >> 1 & 1) * 2 - 1) * PROBE;
                double dz = ((i >> 2 & 1) * 2 - 1) * PROBE;
                HitResult hit = level.clip(new ClipContext(
                        pivot.add(dx, dy, dz),
                        new Vec3(to.x() + dx, to.y() + dy, to.z() + dz),
                        ClipContext.Block.VISUAL,
                        ClipContext.Fluid.NONE,
                        entity));
                if (hit.getType() != HitResult.Type.MISS) {
                    Vec3 at = Ships.inFrame(level, hit.getLocation(), partialTicks);
                    reach = Math.min(reach, at.distanceTo(pivot));
                }
            }
            return clearOfModels(level, entity, pivot, new Vec3(to.x(), to.y(), to.z()), reach);
        };
    }

    /** Half the box vanilla sweeps its arm with ({@code Camera.getMaxZoom}: {@code 0.1F}). */
    private static final double PROBE = 0.1;

    /** Past the near plane's corners (0.05 ahead, 0.09 off at the default angle, 0.15 at the widest). */
    private static final float LENS_RADIUS = 0.15f;

    private static final EsShape LENS = EsShape.sphere(LENS_RADIUS);

    /**
     * {@code reach} along the way {@code from → to}, or less where the scenery's colliders are in the way: those of the
     * world's object type that block sight, as blocks do. Not creatures nor crates, which vanilla's camera goes through
     * too, nor the looker, what it rides and who rides along.
     *
     * @implNote Unreal sweeps the arm's {@code ProbeChannel}, {@code ECC_Camera}, with a sphere of {@code ProbeSize}.
     *     There is no camera channel here: sight's is asked, which is what vanilla's own sweep asks of blocks
     *     ({@code ClipContext.Block.VISUAL}).
     */
    private static double clearOfModels(Level level, Entity entity, Vec3 from, Vec3 to, double reach) {
        double full = from.distanceTo(to);
        if (reach <= 0 || full < 1e-6) {
            return reach;
        }
        Vec3 end = reach < full ? from.lerp(to, reach / full) : to;
        // a small body's eyes are nearer the top of it than the lens is wide
        float scale = entity instanceof LivingEntity living ? living.getScale() : 1f;
        EsShape lens = scale < 1f ? EsShape.sphere(LENS_RADIUS * scale) : LENS;
        TraceQuery query = Collision.sweep(level, lens, Collision.NO_TURN, from, end)
                .byChannel(CollisionChannels.VISIBILITY_ID)
                .onlyObjectTypes(CollisionChannels.WORLD_ID)
                .world(false)
                .bodies(false)
                .physicsBodies(false)
                .ignoreTouches();
        entity.getRootVehicle().getSelfAndPassengers().forEach(query::ignore);
        var hit = query.single();
        return hit == null ? reach : Math.min(reach, hit.distance());
    }

    /**
     * How far vanilla's own third person may pull {@code vanilla} back of the {@code zoom} its blocks left it, for a
     * camera no arm of ours holds ({@code CameraMixin}).
     */
    public static float clearOfModels(Camera vanilla, float zoom) {
        Entity looking = vanilla.getEntity();
        if (zoom <= 0f || vanilla != Minecraft.getInstance().gameRenderer.getMainCamera()) {
            return zoom;
        }
        Vec3 from = vanilla.getPosition();
        Vec3 to = from.subtract(new Vec3(vanilla.getLookVector()).scale(zoom));
        return (float) clearOfModels(looking.level(), looking, from, to, zoom);
    }

    /**
     * What was computed for {@code vanilla}'s current setup, or null to leave vanilla alone.
     * Public for {@code CameraMixin}, which applies it at points no event reaches.
     */
    @Nullable
    public static ViewPoint viewPointFor(@Nullable Camera vanilla) {
        return viewPoint.isFor(vanilla) ? viewPoint : null;
    }

    /** One camera, one view point. Rebuilt every setup rather than allocated. */
    private static final ViewPoint viewPoint = new ViewPoint();

    /**
     * Seconds since the previous camera setup, measured here and nowhere else: the interval the lag eases by. Not
     * {@code ESFrameDriver}'s, which times its own event; an interpolation has to run on the clock of the event it
     * runs on. Clamped, so a stalled client does not hand the arm one enormous step.
     */
    private static float sinceLastSetup() {
        long now = Util.getNanos(); // the game's clock, which a video recording steps per frame
        long previous = lastSetupNanos;
        lastSetupNanos = now;
        if (previous == 0L) {
            return 0f; // the first placement jumps anyway
        }
        return Math.min((now - previous) / 1_000_000_000f, MAX_STEP_SECONDS);
    }

    /** A stalled frame is worth at most this much catch-up. */
    private static final float MAX_STEP_SECONDS = 0.25f;

    private static long lastSetupNanos;

    /**
     * How wide the lens is. Fired at the end of {@code GameRenderer.getFov}, after {@code Camera.setup}, so the view
     * point of that setup is still current. Zero says nothing, and the player's slider, the sprint widening and the
     * pull-in underwater all stay.
     *
     * <p>Asked twice a frame: for the level ({@code usedConfiguredFov}: the player's slider went in), and for the
     * hands' own pass, which starts from a fixed 70 ({@code renderItemInHand}). Each gets its own number — the camera's
     * Field Of View would otherwise widen the hands with it.
     */
    @SubscribeEvent
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        ViewPoint pose = viewPointFor(event.getCamera());
        if (pose == null) {
            return;
        }
        if (!event.usedConfiguredFov()) {
            if (pose.firstPersonFov() > 0f) {
                event.setFOV(pose.firstPersonFov());
            }
            return;
        }
        ViewBlend blended = pose.blend();
        if (blended != null) {
            float own = (float) event.getFOV();
            blendOwnFov = own;
            if (blended.blur() > 0f) {
                DepthOfField.lens(
                        blended.focusDistance,
                        blended.aperture,
                        blended.blur(),
                        blended.sensorHeight(),
                        blended.filmFov(own),
                        blended.pictureHeight);
            }
            float fov = blended.windowFov(own);
            if (fov != own) {
                event.setFOV(fov);
            }
            return;
        }
        double fov = pose.fov() > 0f ? pose.fov() : event.getFOV();
        CameraView lens = pose.view();
        if (lens.aperture > 0f) {
            DepthOfField.lens(
                    lens.focusDistance,
                    lens.aperture,
                    1f,
                    lens.sensorHeight,
                    (float) fov,
                    CameraView.pictureHeight(pose.aspect(), ViewScreen.windowAspect()));
        }
        if (pose.aspect() > 0f) {
            // letterboxed: the window shows more than the film, above and below the bars
            fov = CameraView.windowFov((float) fov, CameraView.pictureHeight(pose.aspect(), ViewScreen.windowAspect()));
        }
        if (fov != event.getFOV()) {
            event.setFOV(fov);
        }
    }

    /** {@link CameraComponent#viewOf} for {@code type}, with this client's sweep. */
    public static CameraView viewOf(Entity entity, CameraType type, float partialTicks, CameraView dest) {
        ESAnimParallel.await();
        return CameraComponent.viewOf(
                entity,
                ESClientInput.perspectiveOf(type),
                type.isFirstPerson(),
                type.isMirrored(),
                partialTicks,
                sweep(entity.level(), entity, partialTicks),
                dest);
    }

    /** The perspective this client is looking through: the player's F5, which a prefab's camera follows. */
    public static ViewPerspective perspective() {
        return ESClientInput.perspectiveOf(Minecraft.getInstance().options.getCameraType());
    }

    /**
     * Look through something else: Unreal's {@code APlayerController::SetViewTarget}, for a cutscene, a finisher, a
     * security camera. One {@code Minecraft.setCameraEntity}, and the new body's whole camera takes effect, while the
     * crosshair and what a click hits stay in agreement ({@code GameRenderer.pick} raycasts from the camera entity
     * too). A cut; {@link #viewThrough(Entity, ViewTransition)} blends.
     *
     * @param entity what to look through, or null to go back to the player
     */
    public static void viewThrough(@Nullable Entity entity) {
        viewThrough(entity, ViewTransition.CUT);
    }

    /**
     * {@link #viewThrough(Entity)}, getting there as {@code transition} says: blended over its time from the view on
     * screen, which goes on following the camera it came from unless the transition locks it. Vanilla's crosshair and
     * click go with the new body at once; the aim scripts read follows the blended picture, as Unreal's does.
     *
     * <p>Looking through what the view is already blending to changes nothing; anything else starts a new blend from
     * what is on screen, or cuts.
     *
     * @implNote Unreal's {@code APlayerController::SetViewTargetWithBlend}.
     */
    public static void viewThrough(@Nullable Entity entity, ViewTransition transition) {
        Minecraft minecraft = Minecraft.getInstance();
        Entity target = entity != null ? entity : minecraft.player;
        if (target == null) {
            return;
        }
        if (transition.blends() && isBlending() && blendTarget == target) {
            return;
        }
        Entity was = minecraft.getCameraEntity();
        if (transition.blends() && was != null && was != target && lastHost != null) {
            startBlend(transition, minecraft.gameRenderer.getMainCamera(), lastCamera, lastHost, lastLooking);
            blendTarget = target;
        } else {
            endBlend();
        }
        // the next setup steps nothing: a lagging arm takes no step toward its new target, and a blend's first frame is
        // exactly the view on screen
        lastSetupNanos = 0L;
        minecraft.setCameraEntity(target);
        // what the next setup looks through is meant, not a change of steering to notice
        CameraComponent now = active();
        lastCamera = now;
        lastLooking = target;
        lastHost = hostOf(now, target);
        lastSteered = steeredBy(target);
    }

    /** Back to the player's own eyes. */
    public static void restoreView() {
        viewThrough(null);
    }

    /**
     * The camera of whatever this client is looking through, for the perspective it is looking through it in, or null.
     * The first one found over every prefab on that entity: two cameras for the same perspective is an authoring
     * mistake with no sensible answer, and picking one quietly is better than blending two.
     *
     * <p>Looking through the player while they steer what they ride ({@code getControlledVehicle}), the vehicle's
     * camera for the perspective first, and theirs when it has none (doc 80 §4.1.4) — Unreal's view target being the
     * possessed pawn. A rider who steers nothing keeps their own.
     */
    @Nullable
    private static CameraComponent active() {
        Minecraft minecraft = Minecraft.getInstance();
        Entity looking = minecraft.getCameraEntity();
        if (looking != null && looking == minecraft.player) {
            Entity vehicle = minecraft.player.getControlledVehicle();
            CameraComponent ridden = vehicle == null ? null : CameraComponent.inCharge(vehicle, perspective());
            if (ridden != null) {
                return ridden;
            }
        }
        return CameraComponent.inCharge(looking, perspective());
    }
}
