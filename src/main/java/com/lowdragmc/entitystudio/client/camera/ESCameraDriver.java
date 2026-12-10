package com.lowdragmc.entitystudio.client.camera;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.input.ESClientInput;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.mixin.client.CameraAccessor;
import com.lowdragmc.entitystudio.runtime.ability.target.PlayerViewPoints;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.CameraViewer;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.runtime.riding.ESRiding;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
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
        CameraComponent camera = active();
        lastCamera = camera;
        SpringArmComponent arm = camera == null ? null : camera.arm();
        if (arm != lastArm) {
            // an arm nobody is looking through any more hangs its children off its body's own view
            if (lastArm != null) {
                lastArm.unpublish();
            }
            lastArm = arm;
        }
        if (camera == null) {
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
        Camera vanilla = event.getCamera();
        Entity entity = vanilla.getEntity();
        float partialTicks = (float) event.getPartialTick();
        CameraViewer viewer = new CameraViewer();
        Quaternionf frame = GravityView.frame(partialTicks, new Quaternionf());
        Entity rigBody = camera.hostEntity();
        if (rigBody != null && rigBody != entity) {
            // the camera of the mount being driven, placed from the mount's eyes as its own prefab was authored
            // against, not from the player sitting in it
            mountEyes(rigBody, partialTicks, frame, viewer);
            entity = rigBody;
        } else {
            eyes(vanilla, entity, partialTicks, frame, viewer);
        }
        viewer.view(event.getYaw(), event.getPitch());
        viewer.partialTicks = partialTicks;
        viewer.detached = vanilla.isDetached();
        viewer.reversed = minecraft.options.getCameraType().isMirrored();
        viewer.armScale = entity instanceof LivingEntity living ? living.getScale() : 1f;
        viewer.frame = frame;
        viewer.live = true;
        // a camera with no arm is pulled back by Camera.setup itself, as with no prefab at all
        viewer.vanillaPullsBack = true;
        viewer.lagSeconds = sinceLastSetup();
        viewer.sweep = sweep(vanilla.getEntity().level(), entity);
        viewPoint.computeFrom(camera, arm, vanilla, viewer);
        float window = ViewScreen.windowAspect();
        ViewScreen.picture(
                CameraView.pictureWidth(viewPoint.aspect(), window),
                CameraView.pictureHeight(viewPoint.aspect(), window));
        event.setYaw(viewPoint.yaw());
        event.setPitch(viewPoint.pitch());
        event.setRoll(viewPoint.roll());
        publishAim(minecraft, entity, camera, partialTicks);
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
     * The camera the last setup of the world's camera was placed from, or null — kept for the debugger, which
     * asks "is it this one" of a camera a body wears: the first one for the perspective is in charge and a second is
     * silently ignored ({@link #active}); and for what Minecraft still draws of its hands ({@code FirstPersonBody}).
     * One field store a frame.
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
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        if (lastArm != null) {
            lastArm.unpublish();
            lastArm = null;
        }
        lastCamera = null;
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
     * {@link #eyes} for a mount whose camera is looked through by its driver: where the mount is drawn, the smoothing
     * of a correction included (so the camera stays on the car the driver sees), lifted by its own eye height. Vanilla's
     * camera eases only the eye height of what it is attached to, the player, so this one is not eased.
     */
    private static void mountEyes(Entity mount, float partialTicks, @Nullable Quaternionf frame, CameraViewer dest) {
        Vec3 shown = MoverVisualOffset.of(mount, partialTicks);
        double x = Mth.lerp(partialTicks, mount.xo, mount.getX()) + shown.x;
        double y = Mth.lerp(partialTicks, mount.yo, mount.getY()) + shown.y;
        double z = Mth.lerp(partialTicks, mount.zo, mount.getZ()) + shown.z;
        Vector3f lift = new Vector3f(0f, mount.getEyeHeight(), 0f);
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
     * which is the line Unreal sweeps ({@code USpringArmComponent::UpdateDesiredArmLocation}).
     */
    private static CameraViewer.Sweep sweep(BlockGetter level, Entity entity) {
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
                    reach = Math.min(reach, hit.getLocation().distanceTo(pivot));
                }
            }
            return reach;
        };
    }

    /** Half the box vanilla sweeps its arm with ({@code Camera.getMaxZoom}: {@code 0.1F}). */
    private static final double PROBE = 0.1;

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
                sweep(entity.level(), entity),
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
     * too). Instant: Unreal's {@code SetViewTargetWithBlend} interpolates, this cuts.
     *
     * @param entity what to look through, or null to go back to the player
     */
    public static void viewThrough(@Nullable Entity entity) {
        Minecraft minecraft = Minecraft.getInstance();
        Entity target = entity != null ? entity : minecraft.player;
        if (target == null) {
            return;
        }
        // Reset the interval, or the first frame after a cut is handed however long the previous
        // camera had been alive and a lagging arm takes one enormous step toward its new target.
        lastSetupNanos = 0L;
        minecraft.setCameraEntity(target);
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
     * <p>Looking through the player while they steer what they ride ({@link ESRiding#controlledMount}), the mount's
     * camera for the perspective first, and theirs when it has none (doc 80 §4.1.4) — Unreal's view target being the
     * possessed pawn. A rider who steers nothing keeps their own.
     */
    @Nullable
    private static CameraComponent active() {
        Minecraft minecraft = Minecraft.getInstance();
        Entity looking = minecraft.getCameraEntity();
        if (looking != null && looking == minecraft.player) {
            Entity mount = ESRiding.controlledMount(minecraft.player);
            CameraComponent mounted = mount == null ? null : CameraComponent.inCharge(mount, perspective());
            if (mounted != null) {
                return mounted;
            }
        }
        return CameraComponent.inCharge(looking, perspective());
    }
}
