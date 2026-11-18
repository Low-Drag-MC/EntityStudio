package com.lowdragmc.entitystudio.client.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.camera.ViewScreen;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.mixin.client.CameraAccessor;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.lang.ref.WeakReference;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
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
 * What this client looks through while a sequence has its view: one of the sequence's cameras, an entity a shot names,
 * or a blend between two of those and the game's own camera (doc 69 §5.2).
 *
 * <p>A sequence's camera is a tree standing in the level with no entity under it, and a view half way between two
 * cameras is nobody's at all; Minecraft looks through entities. So, as the editor's free camera does
 * ({@code FreeCamera}), a marker that is in no level stands in: put where the view is at every camera setup, turned
 * as it is turned, and given its field of view. Looked through in first person, so that nothing pulls the view back
 * from it. Only a shot that is wholly an entity's looks through that entity itself, with whatever rig it wears live.
 *
 * <p>The game's camera, blended to and from, is asked where it would be ({@code ESCameraDriver.viewOf}) for the body
 * that was looked through before the sequence took the view — wherever that body is now, so a view blends back to a
 * player the sequence has moved.
 *
 * <p>One holder at a time: the playback whose shot took it last. What was looked through before the first shot is
 * what is looked through again when the last holder lets go.
 *
 * @implNote Unreal's {@code APlayerCameraManager} blending between its view target and its pending one
 *     ({@code SetViewTargetWithBlend}); here the weight is the sequence's to say, a moment at a time.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class SequenceEye {

    private SequenceEye() {}

    /** One end of a blend: a camera's tree, or an entity; exactly one of the two. */
    public record Source(@Nullable PrefabInstance tree, @Nullable Entity entity) {

        public static Source of(PrefabInstance tree) {
            return new Source(tree, null);
        }

        public static Source of(Entity entity) {
            return new Source(null, entity);
        }
    }

    /** Who holds the view: a camera cut track's runtime. */
    @Nullable
    private static Object holder;

    /** The marker stood in for the view; null while an entity is looked through, or nothing is. */
    @Nullable
    private static Marker eye;

    /** What the marker shows: {@link #to} by {@link #weight}, the rest {@link #from}. Null is the game's camera. */
    @Nullable
    private static Source from;

    @Nullable
    private static Source to;

    private static float weight = 1f;
    private static boolean hideHud = true;

    /** What was looked through, and how, before any shot took the view. */
    @Nullable
    private static Entity before;

    @Nullable
    private static CameraType beforeType;

    /** Looked through since a cut, and not yet seen by a camera setup: see {@link #eyesAt}. */
    private static WeakReference<Entity> settling = new WeakReference<>(null);

    private static final CameraView FROM_VIEW = new CameraView();
    private static final CameraView TO_VIEW = new CameraView();
    private static final Vector3f ANGLES = new Vector3f();

    /** Whether a sequence has this client's view. */
    public static boolean isHeld() {
        return holder != null;
    }

    /** Whether the view is {@code by}'s. */
    public static boolean isHeldBy(Object by) {
        return holder == by;
    }

    /** How far the view is from its first end towards its second, 0..1; 1 for a view that is not a blend. */
    public static float weight() {
        return weight;
    }

    /**
     * Looks through {@code to} by {@code weight}, and {@code from} for the rest: a shot blending in, or out.
     *
     * @param from      null for the game's own camera
     * @param to        null for the game's own camera
     * @param hidesHud  whether the HUD is taken away meanwhile
     */
    public static void show(Object by, @Nullable Source from, @Nullable Source to, float weight, boolean hidesHud) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        Source all = weight >= 1f ? to : weight <= 0f ? from : null;
        boolean blended = weight > 0f && weight < 1f && (from != null || to != null);
        if (!blended && all == null) {
            // the game's camera, wholly
            release(by);
            return;
        }
        take(by);
        hideHud = hidesHud;
        ViewScreen.hideHud(SequenceEye.class, hidesHud);
        if (!blended && all.entity != null) {
            through(all.entity);
            return;
        }
        SequenceEye.from = blended ? from : null;
        SequenceEye.to = blended ? to : all;
        SequenceEye.weight = blended ? weight : 1f;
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

    /** Looks through the camera of {@code tree}, a prefab standing in the level by itself. */
    public static void lookThrough(Object by, PrefabInstance tree) {
        show(by, null, Source.of(tree), 1f, true);
    }

    /** Looks through {@code entity}, with whatever camera it wears. */
    public static void lookThrough(Object by, Entity entity) {
        show(by, null, Source.of(entity), 1f, true);
    }

    private static void through(Entity entity) {
        Minecraft minecraft = Minecraft.getInstance();
        from = null;
        to = null;
        weight = 1f;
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
        boolean changed = eye != null || minecraft.getCameraEntity() != was;
        holder = null;
        eye = null;
        from = null;
        to = null;
        weight = 1f;
        before = null;
        beforeType = null;
        ViewScreen.hideHud(SequenceEye.class, false);
        if (minecraft.level == null) {
            return;
        }
        ESCameraDriver.viewThrough(was != null && was.isAlive() && was.level() == minecraft.level ? was : null);
        if (minecraft.getCameraEntity() != null && changed) {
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

    /** Where one end of the view is, in the level; false for one with nothing to read. */
    private static boolean view(@Nullable Source source, float partialTicks, CameraView dest) {
        Minecraft minecraft = Minecraft.getInstance();
        if (source == null) {
            Entity body = before != null && before.isAlive() ? before : minecraft.player;
            if (body == null) {
                return false;
            }
            ESCameraDriver.viewOf(body, beforeType != null ? beforeType : CameraType.FIRST_PERSON, partialTicks, dest);
            return true;
        }
        if (source.entity != null) {
            if (!source.entity.isAlive()) {
                return false;
            }
            ESCameraDriver.viewOf(
                    source.entity, beforeType != null ? beforeType : CameraType.FIRST_PERSON, partialTicks, dest);
            return true;
        }
        return lens(source.tree, partialTicks, dest);
    }

    /** The view of a camera on a tree standing in the level by itself; false when there is none to read. */
    public static boolean lens(@Nullable PrefabInstance tree, float partialTicks, CameraView dest) {
        if (tree == null || tree.isDestroyed()) {
            return false;
        }
        CameraComponent camera = tree.root().getComponentInChildren(CameraComponent.class);
        if (camera == null) {
            return false;
        }
        Vec3 origin = tree.levelOrigin(partialTicks);
        Matrix4f matrix = camera.owner().levelMatrix(new Matrix4f(), partialTicks, origin.x, origin.y, origin.z);
        Vector3f offset = matrix.getTranslation(new Vector3f());
        dest.position.set(origin.x + offset.x, origin.y + offset.y, origin.z + offset.z);
        dest.pivot.set(dest.position);
        Rotations.of(matrix, dest.rotation);
        if (camera.roll != 0f) {
            // about the lens's own forward, as CameraComponent.view turns it
            dest.rotation.rotateZ((float) Math.toRadians(-camera.roll));
        }
        dest.fov = camera.lensFov();
        dest.aspect = camera.filmAspect();
        return true;
    }

    /** Puts the marker where the view is, and takes its angles; false with nothing to read. */
    private static boolean place(float partialTicks) {
        Marker marker = eye;
        if (marker == null || !view(to, partialTicks, TO_VIEW)) {
            return false;
        }
        boolean blended = weight < 1f && view(from, partialTicks, FROM_VIEW);
        if (blended) {
            TO_VIEW.position.set(
                    Mth.lerp(weight, FROM_VIEW.position.x, TO_VIEW.position.x),
                    Mth.lerp(weight, FROM_VIEW.position.y, TO_VIEW.position.y),
                    Mth.lerp(weight, FROM_VIEW.position.z, TO_VIEW.position.z));
            TO_VIEW.rotation.set(new Quaternionf(FROM_VIEW.rotation).slerp(TO_VIEW.rotation, weight));
        }
        blendedNow = blended;
        marker.setPos(TO_VIEW.position.x, TO_VIEW.position.y, TO_VIEW.position.z);
        marker.xo = marker.getX();
        marker.yo = marker.getY();
        marker.zo = marker.getZ();
        CameraView.lensAngles(TO_VIEW.rotation, ANGLES);
        float window = ViewScreen.windowAspect();
        float width = CameraView.pictureWidth(TO_VIEW.aspect, window);
        float height = CameraView.pictureHeight(TO_VIEW.aspect, window);
        toHeight = height;
        if (blended) {
            fromHeight = CameraView.pictureHeight(FROM_VIEW.aspect, window);
            width = Mth.lerp(weight, CameraView.pictureWidth(FROM_VIEW.aspect, window), width);
            height = Mth.lerp(weight, fromHeight, height);
        }
        ViewScreen.picture(width, height);
        return true;
    }

    /** Whether the last placement was between two views, and how much of the window's height each one's picture keeps. */
    private static boolean blendedNow;

    private static float fromHeight = 1f;
    private static float toHeight = 1f;

    private static boolean throughEye() {
        return eye != null && Minecraft.getInstance().getCameraEntity() == eye;
    }

    /** After the game's own camera has had its say ({@code ESCameraDriver}), which for a marker is nothing. */
    @SubscribeEvent(priority = EventPriority.LOW)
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

    /**
     * Each end's own angle, widened for its own bars, then blended: a camera that says nothing of its angle (0) has
     * the player's, which is what the event comes with through a marker.
     */
    @SubscribeEvent
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (!throughEye() || !event.usedConfiguredFov()) {
            return;
        }
        float own = (float) event.getFOV();
        float fov = CameraView.windowFov(TO_VIEW.fov > 0f ? TO_VIEW.fov : own, toHeight);
        if (blendedNow) {
            fov = Mth.lerp(weight, CameraView.windowFov(FROM_VIEW.fov > 0f ? FROM_VIEW.fov : own, fromHeight), fov);
        }
        if (fov != own) {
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

    /** Through the marker there is nothing to aim at, whether or not the rest of the HUD stays. */
    @SubscribeEvent
    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (throughEye() && !hideHud && event.getName().equals(VanillaGuiLayers.CROSSHAIR)) {
            event.setCanceled(true);
        }
    }
}
