package com.lowdragmc.entitystudio.client.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.camera.DepthOfField;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.camera.ViewScreen;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.mixin.client.CameraAccessor;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.ViewBlend;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import java.lang.ref.WeakReference;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderBlockScreenEffectEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;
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
 * <p>Never while the editor's own camera is flown ({@link FreeCamera}): a shot takes the game's view, and that one
 * is the editor's. So whichever comes second, the other has nothing of it saved to come back to — a shot that saved
 * the fly camera's stand-in as "what was looked through before" gave the view back to a marker nobody moves.
 *
 * @implNote Unreal's {@code APlayerCameraManager} blending between its view target and its pending one
 *     ({@code SetViewTargetWithBlend}); here the weight is the sequence's to say, a moment at a time. And as there, a
 *     camera cut is the player's camera's: an editor viewport ejected from the play session is not cut to.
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

    private static final ViewBlend BLEND = new ViewBlend();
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
        if (suspended || FreeCamera.active() || !blended && all == null) {
            // the game's camera, wholly — or the editor's own, which no shot takes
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
            // and a body of ours the player steers reads its keys by a path of its own, through its controller: its
            // walking and its looking are locked there, one count taken here and given back in release
            locked = minecraft.player == null ? null : ESEntityRuntime.drivingController(minecraft.player);
            if (locked != null) {
                locked.setIgnoreMoveInput(true);
                locked.setIgnoreLookInput(true);
            }
        }
        holder = by;
    }

    /** The controller whose input this took while a shot has the view. */
    @Nullable
    private static ControllerComponent locked;

    /** Whether this client's player is not to play just now: a shot has their view, or a sequence has their body. */
    /**
     * The shots are not to take this client's view for now: its player looks through their own eyes and walks about
     * the sequence as it plays, held or going. For whoever is making the sequence — the editor's preview, to find where
     * a camera should stand — and for nothing a game does.
     */
    private static boolean suspended;

    public static void setSuspended(boolean value) {
        suspended = value;
    }

    /**
     * Gives the view back now, whoever of the shots holds it: for what is about to look through something of its own
     * and is to find the game's view there, not a shot's stand-in, to come back to. A shot that still wants the view
     * takes it again at its next frame unless it is {@linkplain #setSuspended kept from it}.
     */
    public static void letGo() {
        if (holder != null) {
            release(holder);
        }
    }

    public static boolean isSuspended() {
        return suspended;
    }

    private static boolean playerHeld() {
        if (suspended) {
            return false;
        }
        if (isHeld()) {
            return true;
        }
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && Sequences.holds(minecraft.player);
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
        if (locked != null) {
            locked.setIgnoreMoveInput(false);
            locked.setIgnoreLookInput(false);
            locked = null;
        }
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
        return CameraComponent.standingView(source.tree, partialTicks, dest)
                || standing(source.tree, partialTicks, dest);
    }

    /**
     * A tree with no camera on it (a prop a shot names), looked through all the same: from where it stands, the way it
     * faces, with the player's own lens. Left with nothing to read, the marker would stand where it was made — the
     * level's zero.
     */
    private static boolean standing(@Nullable PrefabInstance tree, float partialTicks, CameraView dest) {
        if (tree == null || tree.isDestroyed()) {
            return false;
        }
        Vec3 at = tree.root().levelPosition(partialTicks);
        dest.position.set(at.x, at.y, at.z);
        dest.pivot.set(dest.position);
        // a body faces +Z and a lens looks down −Z
        tree.root().levelRotation(partialTicks).rotateY((float) Math.PI, dest.rotation);
        dest.fov = 0f;
        dest.aspect = 0f;
        dest.aperture = 0f;
        return true;
    }

    /** Puts the marker where the view is, and takes its angles; false with nothing to read. */
    private static boolean place(float partialTicks) {
        Marker marker = eye;
        if (marker == null || !view(to, partialTicks, BLEND.to)) {
            return false;
        }
        BLEND.blend(weight < 1f && view(from, partialTicks, BLEND.from), weight, ViewScreen.windowAspect());
        marker.setPos(BLEND.position.x, BLEND.position.y, BLEND.position.z);
        marker.xo = marker.getX();
        marker.yo = marker.getY();
        marker.zo = marker.getZ();
        CameraView.lensAngles(BLEND.rotation, ANGLES);
        ViewScreen.picture(BLEND.pictureWidth, BLEND.pictureHeight);
        return true;
    }

    /** The view the marker was last put at: for what draws by it (its focus), and for a test. */
    public static ViewBlend view() {
        return BLEND;
    }

    /** Whether the frame is being drawn through the marker. */
    public static boolean throughEye() {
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
        if (BLEND.blur() > 0f) {
            DepthOfField.lens(
                    BLEND.focusDistance,
                    BLEND.aperture,
                    BLEND.blur(),
                    BLEND.sensorHeight(),
                    BLEND.filmFov(own),
                    BLEND.pictureHeight);
        }
        float fov = BLEND.windowFov(own);
        if (fov != own) {
            event.setFOV(fov);
        }
    }

    // ---- a viewer does not play while a shot has their view ----
    //
    // Whoever looks through one of a sequence's shots cannot see where their own body is going, and a cutscene is not
    // to be walked out of. So for as long as a shot holds the view this client's player neither walks, nor turns, nor
    // strikes. Here and not through the body's controller, which a player with no prefab on them has not got; a body
    // the sequence itself moves is held on the server besides (SequenceHold). A camera move laid over the player's own
    // camera holds nothing, and locks nothing.

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!playerHeld()) {
            return;
        }
        Input input = event.getInput();
        input.forwardImpulse = 0f;
        input.leftImpulse = 0f;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;
    }

    /**
     * Minecraft turns the player by the mouse times {@code (sensitivity * 0.6 + 0.2)³ * 8}: at a third below nothing
     * that is nothing, and the event offers no plainer way to say "not at all".
     */
    private static final double NO_TURN = -1.0 / 3.0;

    @SubscribeEvent
    public static void onPlayerTurn(CalculatePlayerTurnEvent event) {
        if (playerHeld()) {
            event.setMouseSensitivity(NO_TURN);
        }
    }

    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (playerHeld()) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    // ---- what Minecraft draws of the player over the picture, whoever is looked through ----
    //
    // The hands, the block aimed at, and what is over the player's own eyes (fire, water, the block their head is in)
    // are drawn for the client's player in first person whatever the camera is on: none of it is of a view from
    // somewhere else, through the marker or through a body a shot names.

    /** Whether a shot has the view and it is not from the player's own eyes. */
    private static boolean elsewhere() {
        Minecraft minecraft = Minecraft.getInstance();
        return holder != null && minecraft.getCameraEntity() != minecraft.player;
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (elsewhere()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderHighlight(RenderHighlightEvent.Block event) {
        if (elsewhere()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderScreenEffect(RenderBlockScreenEffectEvent event) {
        if (elsewhere()) {
            event.setCanceled(true);
        }
    }

    /** From elsewhere there is nothing to aim at, whether or not the rest of the HUD stays. */
    @SubscribeEvent
    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (elsewhere() && !hideHud && event.getName().equals(VanillaGuiLayers.CROSSHAIR)) {
            event.setCanceled(true);
        }
    }
}
