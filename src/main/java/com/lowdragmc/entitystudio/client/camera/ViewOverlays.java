package com.lowdragmc.entitystudio.client.camera;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.mixin.client.CameraAccessor;
import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.ViewOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Offsets laid over this client's view after whatever it looks through has placed it (doc 69 §5.2): shakes, and camera
 * moves played on top of the game's own camera. The camera underneath is unaware of them (a spring arm keeps
 * following, a shot keeps blending), so a shake reads the same through any of them.
 *
 * <p>Applied at the very end of {@code Camera.setup} ({@code CameraMixin}), to the world's camera only, and to the
 * field of view after everything else.
 *
 * @implNote Unreal's {@code APlayerCameraManager} modifier list, applied in {@code ApplyCameraModifiers} once the view
 *     target has produced its view.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ViewOverlays {

    private ViewOverlays() {}

    @FunctionalInterface
    public interface Overlay {
        /** Adds this frame's offset to {@code dest}; false once it is over, and it is then dropped. */
        boolean add(float partialTicks, ViewOffset dest);
    }

    private static final List<Overlay> OVERLAYS = new ArrayList<>();
    private static final ViewOffset TOTAL = new ViewOffset();

    /** Ticks the client level has run while neither paused nor frozen; shakes are timed by it. */
    private static long ticks;

    public static void add(Overlay overlay) {
        if (!OVERLAYS.contains(overlay)) {
            OVERLAYS.add(overlay);
        }
    }

    public static void remove(Overlay overlay) {
        OVERLAYS.remove(overlay);
    }

    public static void shake(CameraShake shake, float scale) {
        if (scale <= 0f || shake.duration() <= 0f) {
            // a shake with no duration is held by whoever plays it; nothing here would ever end it
            return;
        }
        double began = now();
        // each playing picks its random ranges afresh
        int seed = ThreadLocalRandom.current().nextInt();
        add((partialTicks, dest) -> {
            float time = (float) ((now() - began) / 20.0);
            shake.sample(time, scale, seed, dest);
            return time <= shake.duration();
        });
    }

    /** The overlays' sum at the last setup of the world's camera. */
    public static ViewOffset last() {
        return TOTAL;
    }

    private static double now() {
        return ticks + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null
                && !minecraft.isPaused()
                && minecraft.level.tickRateManager().runsNormally()) {
            ticks++;
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        OVERLAYS.clear();
        TOTAL.reset();
    }

    /** Called at the end of {@code Camera.setup}, once its entity, rig or shot has placed the camera. */
    public static void apply(Camera camera, float partialTicks) {
        if (camera != Minecraft.getInstance().gameRenderer.getMainCamera()) {
            return;
        }
        TOTAL.reset();
        if (OVERLAYS.isEmpty()) {
            return;
        }
        // by index: finished overlays are removed, and an overlay may add another meanwhile
        for (int i = 0; i < OVERLAYS.size(); i++) {
            Overlay overlay = OVERLAYS.get(i);
            boolean going;
            try {
                going = overlay.add(partialTicks, TOTAL);
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("[es] a view overlay threw and is dropped", e);
                going = false;
            }
            if (!going) {
                OVERLAYS.remove(overlay);
                i--;
            }
        }
        if (FreeCamera.active()) {
            // nothing is laid over the editor's fly camera: a key set from the view must land where it is flown, not
            // where a shake or an additive shot has just pushed it
            TOTAL.reset();
        }
        if (TOTAL.isNothing()) {
            return;
        }
        CameraAccessor placed = (CameraAccessor) camera;
        Quaternionf lens = new Quaternionf(camera.rotation());
        Vector3f moved = lens.transform(new Vector3f(TOTAL.position));
        Vec3 at = camera.getPosition();
        placed.entitystudio$setPosition(at.x + moved.x, at.y + moved.y, at.z + moved.z);
        lens.mul(TOTAL.rotation);
        // vanilla builds its lens from three angles and CameraMixin turns it by the body's frame afterwards
        Vector3f angles =
                CameraView.lensAngles(lens, GravityView.frame(partialTicks, new Quaternionf()), new Vector3f());
        placed.entitystudio$setRotation(angles.x, angles.y, angles.z);
    }

    /** Lowest priority: laid over the camera's own field of view and a shot's. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (!event.usedConfiguredFov()
                || event.getCamera() != Minecraft.getInstance().gameRenderer.getMainCamera()) {
            return;
        }
        double fov = event.getFOV();
        if (TOTAL.fovWeight > 0f) {
            // the target is the film's angle: with letterbox bars the window is drawn wider, as for the camera's own
            fov = Mth.lerp(TOTAL.fovWeight, fov, CameraView.windowFov(TOTAL.fovTarget, ViewScreen.pictureHeight()));
        }
        fov += TOTAL.fov;
        if (fov != event.getFOV()) {
            event.setFOV(Mth.clamp(fov, 1.0, 170.0));
        }
    }
}
