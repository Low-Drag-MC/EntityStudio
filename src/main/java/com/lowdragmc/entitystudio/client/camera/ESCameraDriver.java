package com.lowdragmc.entitystudio.client.camera;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CalculateDetachedCameraDistanceEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The camera, as a prefab says it should be.</b>
 *
 * <p>{@code ESClientInput}'s counterpart for the other end of the loop: that one turns a device into
 * a request, this one turns an authored {@link CameraComponent} into what the frame is drawn from.
 * Both exist because {@code runtime} may not name {@code net.minecraft.client}, so a component that
 * describes camera behaviour cannot be the thing that performs it.
 *
 * <h2>⚠️ Two vanilla hooks, and no mixin</h2>
 *
 * <p>Both of these are events NeoForge already provides, and between them they cover most of what a
 * spring arm is:
 *
 * <table>
 *   <tr><th>hook</th><th>what it decides</th></tr>
 *   <tr><td>{@code ViewportEvent.ComputeCameraAngles}</td>
 *       <td>yaw, pitch and <b>roll</b>. {@code Camera.setup:54} builds it from
 *           {@code entity.getViewYRot/XRot} and a hard-coded {@code 0} roll, then applies whatever
 *           comes back — so roll is a capability the game has and never uses.</td></tr>
 *   <tr><td>{@code CalculateDetachedCameraDistanceEvent}</td>
 *       <td>how far back third person sits ({@code ClientHooks:374}). ⚠️ The <b>collision pull-in
 *           is vanilla's</b> and runs after this: {@code Camera.getMaxZoom} raycasts eight corner
 *           points and shortens to the nearest hit.</td></tr>
 * </table>
 *
 * <h2>Which entity's component</h2>
 *
 * <p>Whatever {@link Minecraft#getCameraEntity()} is, which is the local player almost always and
 * is not while spectating. ⚠️ That is deliberately <b>not</b> the question the input layer asks —
 * {@code PlayerInputComponent.steeredHere} asks whether this machine <i>steers</i> the body, and
 * these two come apart the moment anything spectates. Reading the camera entity is the honest
 * answer to "whose eyes am I behind".
 *
 * <h2>⚠️ Nothing here is authoritative</h2>
 *
 * <p>The angles this hands back are for <b>drawing</b>. They do not feed the movement request — that
 * carries the entity's own {@code yRot} ({@code PlayerInputComponent.produceInput}) — and they are
 * not replicated, because where a player is looking is not something the server or anyone else has
 * to agree about. Unreal's {@code ControlRotation} is likewise unreplicated
 * ({@code Controller.h:92-94}) and reaches the server inside the input command.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESCameraDriver {

    private ESCameraDriver() {
    }

    /**
     * <b>Where the camera looks.</b>
     *
     * <p>The event arrives holding the entity's own angles, so with no lag configured this is
     * "hand them straight back" and the only thing that changes is the roll vanilla left at zero.
     * With lag it is the same angles, approached rather than snapped to.
     */
    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        // ⚠️ The world's camera and nothing else. This event is fired by whatever Camera is being
        // set up, and rolling one that is not the player's view would tilt it — an inventory doll
        // banking with the player is the kind of thing nobody connects back to a camera setting.
        // It also keeps the interval below measuring the thing it is named after.
        if (event.getCamera() != Minecraft.getInstance().gameRenderer.getMainCamera()) {
            return;
        }
        CameraComponent camera = active();
        if (camera == null) {
            return;
        }
        camera.followTowards(event.getYaw(), event.getPitch(), sinceLastSetup());
        event.setYaw(camera.yaw());
        event.setPitch(camera.pitch());
        event.setRoll(camera.roll);
    }


    /**
     * <b>Real seconds since the previous camera setup</b>, measured here and nowhere else.
     *
     * <p>⚠️⚠️ <b>This used to read {@code ESFrameDriver.lastDeltaSeconds()}, and the two clocks are
     * not the same one.</b> That driver times the interval between its own {@code RenderFrameEvent}
     * passes; this runs from {@code Camera.setup}, and measurement showed the camera being set up 43
     * times across 3.3 seconds while the number handed over said 7 ms — so a lag speed of 1 was
     * catching up about eight times slower than it was asked to, and nothing anywhere said so. The
     * only clock that can be right for an interpolation is one that ticks on the same event the
     * interpolation runs on.
     *
     * <p>⚠️ It also removes the need for a once-per-frame stamp: a second setup inside one frame
     * measures very nearly zero, so it advances the easing by very nearly nothing. Timing the real
     * event is self-correcting where counting frames was not.
     *
     * <p>Clamped like {@code ESFrameDriver}'s own, and for the same reason: a paused or stalled
     * client must not hand the camera a single enormous step that teleports it.
     */
    private static float sinceLastSetup() {
        long now = System.nanoTime();
        long previous = lastSetupNanos;
        lastSetupNanos = now;
        if (previous == 0L) {
            return 0f;   // the first setup jumps anyway; see CameraComponent#followTowards
        }
        return Math.min((now - previous) / 1_000_000_000f, MAX_STEP_SECONDS);
    }

    /** A stalled frame is worth at most this much catch-up. */
    private static final float MAX_STEP_SECONDS = 0.25f;

    private static long lastSetupNanos;

    /**
     * <b>How far back third person sits.</b>
     *
     * <p>⚠️ Only reached when the camera is detached, so a first-person player never pays for this
     * and {@link CameraComponent#distance} silently means nothing there — which is vanilla's own
     * distinction ({@code Camera.setup}'s {@code detached} flag) rather than one this has to make.
     */
    @SubscribeEvent
    public static void onCameraDistance(CalculateDetachedCameraDistanceEvent event) {
        CameraComponent camera = active();
        if (camera != null) {
            event.setDistance(camera.distance);
        }
    }

    /**
     * <b>Look through something else.</b> Unreal's
     * {@code APlayerController::SetViewTarget} — a cutscene, a finisher, a security camera.
     *
     * <p>⚠️ <b>This, and not detaching the camera's rotation, is how a cutscene camera is pointed.</b>
     * Unreal changes <i>which actor the viewport is</i>; Minecraft has the same call and
     * {@code /spectate} already uses it. Two things fall out for free:
     *
     * <ul>
     *   <li>the whole {@link CameraComponent} on the new entity takes effect — distance, roll, lag,
     *       shoulder offset — because {@link #active()} reads the camera entity;</li>
     *   <li>⭐ <b>the crosshair and what a click hits stay in agreement</b>, because
     *       {@code GameRenderer.pick} raycasts from {@code getCameraEntity()} too. Rotating a camera
     *       away from its body cannot do that.</li>
     * </ul>
     *
     * <p>⚠️ <b>Instant.</b> Unreal's {@code SetViewTargetWithBlend} interpolates between the old and
     * new view over a time and a curve; this cuts. A blend needs a third, transient camera state to
     * live in and nothing has needed one yet — the finisher case cuts, plays and cuts back.
     *
     * <p>⚠️ <b>It does not stop the player acting.</b> Looking through a cutscene camera while still
     * able to mine is a decision for whatever started the cutscene, not for this call.
     *
     * @param entity what to look through, or null to go back to the player
     */
    public static void viewThrough(@Nullable Entity entity) {
        Minecraft minecraft = Minecraft.getInstance();
        Entity target = entity != null ? entity : minecraft.player;
        if (target == null) {
            return;
        }
        // ⚠️ Reset the interval, or the first frame after a cut is handed however long the previous
        // camera had been alive and a lagging camera takes one enormous step toward its new target.
        lastSetupNanos = 0L;
        minecraft.setCameraEntity(target);
    }

    /** Back to the player's own eyes. */
    public static void restoreView() {
        viewThrough(null);
    }

    /**
     * The camera component of whatever this client is looking through, or null.
     *
     * <p>Public through {@link #activeCamera()} for {@code CameraMixin}, which needs the same
     * answer at a point no event reaches — see there.
     *
     * <p>⚠️ <b>The first one found</b>, over every prefab on that entity. An entity wearing two
     * prefabs that both describe a camera is an authoring mistake with no sensible resolution — a
     * camera cannot be in two places — and picking one quietly is better than blending two.
     */
    @Nullable
    public static CameraComponent activeCamera() {
        return active();
    }

    @Nullable
    private static CameraComponent active() {
        Entity looking = Minecraft.getInstance().getCameraEntity();
        return looking == null ? null : ESEntityRuntime.find(looking, CameraComponent.class);
    }
}
