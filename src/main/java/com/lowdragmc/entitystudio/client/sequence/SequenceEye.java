package com.lowdragmc.entitystudio.client.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.mixin.client.CameraAccessor;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.lang.ref.WeakReference;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What this client looks through while a sequence has its camera: a shot's own camera, or an entity a shot names.
 *
 * <p>A sequence's camera is a tree standing in the level with no entity under it, and Minecraft looks through
 * entities. So, as the editor's free camera does ({@code FreeCamera}), a marker that is in no level stands in for it:
 * put where the camera's lens is at every camera setup, turned as the lens is turned, and given the lens's field of
 * view. Looked through in first person, so that nothing pulls the view back from it.
 *
 * <p>One holder at a time: the playback whose shot took it last. What was looked through before the first shot is
 * what is looked through again when the last holder lets go.
 *
 * @implNote A cut, where Unreal's camera cut track can blend ({@code bCanBlend}); blending is doc 69 §5.2.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class SequenceEye {

    private SequenceEye() {}

    /** Who holds the view: a camera cut track's runtime. */
    @Nullable
    private static Object holder;

    /** The marker stood in for a camera with no entity; null while an entity is looked through, or nothing is. */
    @Nullable
    private static Marker eye;

    /** The tree whose camera the marker stands in for. */
    @Nullable
    private static PrefabInstance lens;

    /** What was looked through, and how, before any shot took the view. */
    @Nullable
    private static Entity before;

    @Nullable
    private static CameraType beforeType;

    /** Looked through since a cut, and not yet seen by a camera setup: see {@link #eyesAt}. */
    private static WeakReference<Entity> settling = new WeakReference<>(null);

    private static float fov;

    /** Whether a sequence has this client's view. */
    public static boolean isHeld() {
        return holder != null;
    }

    /** Whether the view is {@code by}'s. */
    public static boolean isHeldBy(Object by) {
        return holder == by;
    }

    /** Looks through the camera of {@code tree}, a prefab standing in the level by itself. */
    public static void lookThrough(Object by, PrefabInstance tree) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        take(by);
        lens = tree;
        if (eye == null || eye.level() != minecraft.level) {
            eye = new Marker(EntityType.MARKER, minecraft.level);
        }
        place(minecraft.getTimer().getGameTimeDeltaPartialTick(false));
        if (minecraft.getCameraEntity() != eye) {
            minecraft.options.setCameraType(CameraType.FIRST_PERSON);
            ESCameraDriver.viewThrough(eye);
            eyesAt(eye);
        }
    }

    /** Looks through {@code entity}, with whatever camera it wears. */
    public static void lookThrough(Object by, Entity entity) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        take(by);
        lens = null;
        eye = null;
        if (minecraft.getCameraEntity() != entity) {
            if (beforeType != null) {
                minecraft.options.setCameraType(beforeType);
            }
            ESCameraDriver.viewThrough(entity);
            eyesAt(entity);
        }
    }

    private static void take(Object by) {
        if (holder == null) {
            Minecraft minecraft = Minecraft.getInstance();
            before = minecraft.getCameraEntity();
            beforeType = minecraft.options.getCameraType();
        }
        holder = by;
    }

    /** Gives the view back, if it is {@code by}'s: to what was looked through before, as it was looked through. */
    public static void release(Object by) {
        if (holder != by) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Entity was = before;
        CameraType wasType = beforeType;
        Marker stoodIn = eye;
        holder = null;
        eye = null;
        lens = null;
        before = null;
        beforeType = null;
        if (minecraft.level == null) {
            return;
        }
        ESCameraDriver.viewThrough(was != null && was.isAlive() && was.level() == minecraft.level ? was : null);
        if (minecraft.getCameraEntity() != null && stoodIn != null) {
            eyesAt(minecraft.getCameraEntity());
        }
        if (wasType != null) {
            minecraft.options.setCameraType(wasType);
        }
    }

    /**
     * A cut, not a glide: the camera eases its eye height towards the eyes of what it looks through, a tick at a
     * time, and from a player's to a marker's nothing the view would sink a block and a half. Set again at the
     * camera's next setup, as {@code FreeCamera} does and for its reason.
     */
    private static void eyesAt(Entity looked) {
        CameraAccessor camera =
                (CameraAccessor) Minecraft.getInstance().gameRenderer.getMainCamera();
        camera.entitystudio$setEyeHeight(looked.getEyeHeight());
        camera.entitystudio$setEyeHeightOld(looked.getEyeHeight());
        settling = new WeakReference<>(looked);
    }

    private static final Vector3f ANGLES = new Vector3f();

    /** Puts the marker where the lens is, and takes the lens's angles and field of view; false with no lens to read. */
    private static boolean place(float partialTicks) {
        PrefabInstance tree = lens;
        Marker marker = eye;
        if (tree == null || marker == null || tree.isDestroyed()) {
            return false;
        }
        CameraComponent camera = tree.root().getComponentInChildren(CameraComponent.class);
        if (camera == null) {
            return false;
        }
        Vec3 origin = tree.levelOrigin(partialTicks);
        Matrix4f matrix = camera.owner().levelMatrix(new Matrix4f(), partialTicks, origin.x, origin.y, origin.z);
        Vector3f offset = matrix.getTranslation(new Vector3f());
        marker.setPos(origin.x + offset.x, origin.y + offset.y, origin.z + offset.z);
        marker.xo = marker.getX();
        marker.yo = marker.getY();
        marker.zo = marker.getZ();
        Quaternionf rotation = Rotations.of(matrix, new Quaternionf());
        if (camera.roll != 0f) {
            // about the lens's own forward, as CameraComponent.view turns it
            rotation.rotateZ((float) Math.toRadians(-camera.roll));
        }
        CameraView.lensAngles(rotation, ANGLES);
        fov = camera.fov;
        return true;
    }

    private static boolean throughEye() {
        return eye != null && Minecraft.getInstance().getCameraEntity() == eye;
    }

    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Camera camera = event.getCamera();
        Minecraft minecraft = Minecraft.getInstance();
        if (camera != minecraft.gameRenderer.getMainCamera()) {
            return;
        }
        Entity cut = settling.get();
        if (cut != null) {
            if (camera.getEntity() == cut) {
                eyesAt(cut);
            }
            settling = new WeakReference<>(null);
        }
        if (eye == null || camera.getEntity() != eye) {
            return;
        }
        if (minecraft.options.getCameraType() != CameraType.FIRST_PERSON) {
            // the player's F5 in the middle of a shot would have the game pull back from the marker
            minecraft.options.setCameraType(CameraType.FIRST_PERSON);
        }
        if (place((float) event.getPartialTick())) {
            event.setYaw(ANGLES.x);
            event.setPitch(ANGLES.y);
            event.setRoll(ANGLES.z);
        }
    }

    @SubscribeEvent
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (throughEye() && fov > 0f && event.usedConfiguredFov()) {
            event.setFOV(fov);
        }
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (throughEye()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderHighlight(RenderHighlightEvent.Block event) {
        if (throughEye()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (throughEye() && event.getName().equals(VanillaGuiLayers.CROSSHAIR)) {
            event.setCanceled(true);
        }
    }
}
