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
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderBlockScreenEffectEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.util.TriState;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What this client looks through while a sequence has its view: one of the sequence's cameras, an entity a shot names,
 * or a blend between two of those and the game's own camera (doc 69 §5.2).
 *
 * <p>Minecraft can only look through an entity, but a sequence camera is a prefab with no entity under it and a
 * blended view belongs to nobody. So, as with the editor's {@code FreeCamera}, a marker in no level stands in: placed
 * and turned at every camera setup and given the view's field of view. It is looked through in first person so that
 * nothing pulls the view back from it. Only a shot that is wholly an entity's looks through that entity itself.
 *
 * <p>The game's camera at a blend end is computed ({@code ESCameraDriver.viewOf}) for the body looked through before
 * the sequence took the view, wherever that body is now, so the view blends back to a player the sequence has moved.
 *
 * <p>One holder at a time: the playback whose shot took it last. What was looked through before the first shot is
 * restored when the last holder lets go.
 *
 * <p>Never taken while the editor's fly camera ({@link FreeCamera}) is on: whichever came second would save the
 * other's stand-in as "what was looked through before", and give the view back to a marker nobody moves.
 *
 * @implNote Unreal's {@code APlayerCameraManager} blending its view target with a pending one
 *     ({@code SetViewTargetWithBlend}); here the sequence sets the weight each moment. As there, a camera cut belongs
 *     to the player's camera: an editor viewport ejected from play is not cut to.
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

    /** The camera cut runtime holding the view. */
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

    /** What was looked through, and with which camera type, before the first shot took the view. */
    @Nullable
    private static Entity before;

    @Nullable
    private static CameraType beforeType;

    /** Looked through since a cut, and not yet seen by a camera setup: see {@link #eyesAt}. */
    private static WeakReference<Entity> settling = new WeakReference<>(null);

    private static final ViewBlend BLEND = new ViewBlend();
    private static final Vector3f ANGLES = new Vector3f();

    public static boolean isHeld() {
        return holder != null;
    }

    public static boolean isHeldBy(Object by) {
        return holder == by;
    }

    /** 0..1 from the first end of the view towards the second; 1 when not blending. */
    public static float weight() {
        return weight;
    }

    /** Looks through {@code to} by {@code weight} and {@code from} for the rest; null is the game's own camera. */
    public static void show(Object by, @Nullable Source from, @Nullable Source to, float weight, boolean hidesHud) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        Source all = weight >= 1f ? to : weight <= 0f ? from : null;
        boolean blended = weight > 0f && weight < 1f && (from != null || to != null);
        if (suspended || FreeCamera.active() || !blended && all == null) {
            // wholly the game's camera, or the editor's fly camera, which no shot takes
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

    /** {@code tree} is a prefab standing in the level on its own, not one on an entity. */
    public static void lookThrough(Object by, PrefabInstance tree) {
        show(by, null, Source.of(tree), 1f, true);
    }

    /** Looks through {@code entity} with whatever camera rig it wears. */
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
        lockInput();
    }

    @Nullable
    private static ControllerComponent locked;

    /**
     * A body of ours the player steers reads input through its controller, so its move and look input are locked there
     * too: one count of each, given back in {@link #release}. Another's while the view is held: its prefab was saved.
     */
    private static void lockInput() {
        LocalPlayer player = Minecraft.getInstance().player;
        ControllerComponent driving = player == null ? null : ESEntityRuntime.drivingController(player);
        if (driving == locked) {
            return;
        }
        unlockInput();
        if (driving != null) {
            driving.setIgnoreMoveInput(true);
            driving.setIgnoreLookInput(true);
        }
        locked = driving;
    }

    private static void unlockInput() {
        if (locked != null && !locked.isDestroyed()) {
            locked.setIgnoreMoveInput(false);
            locked.setIgnoreLookInput(false);
        }
        locked = null;
    }

    /**
     * Keeps shots off this client's view: the player looks through their own eyes and walks around the sequence as it
     * plays. Only for the editor's preview, to find where a camera should stand; never used by a game.
     */
    private static boolean suspended;

    public static void setSuspended(boolean value) {
        suspended = value;
    }

    /**
     * Gives the view back now, whoever holds it: for a caller about to look through something of its own, which must
     * find the game's view to return to, not a shot's stand-in. A shot that still wants the view retakes it next frame
     * unless {@linkplain #setSuspended suspended}.
     */
    public static void letGo() {
        if (holder != null) {
            release(holder);
        }
    }

    public static boolean isSuspended() {
        return suspended;
    }

    /**
     * The player is not to play just now: a shot has their view, or a sequence puts their body somewhere. A body only
     * animated is still theirs to steer ({@code SequenceHold.places}).
     */
    private static boolean playerHeld() {
        if (suspended) {
            return false;
        }
        if (isHeld()) {
            return true;
        }
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && Sequences.places(minecraft.player);
    }

    /**
     * Whether {@code body} is this client's to move though a shot has the view off it: Minecraft takes a player's keys
     * and tells the server where the player is only while it looks through them, which a shot must not stop. Not one
     * the sequence puts somewhere, which is where the server says.
     */
    public static boolean leftToMove(LocalPlayer body) {
        return isHeld()
                && before instanceof LocalPlayer was
                // come back to life since, it is another body
                && (was == body || was.isRemoved())
                && !Sequences.places(body);
    }

    /** If {@code by} holds the view, restores what was looked through before, with its camera type. */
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
        unlockInput();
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
     * Snaps the eye height on a cut: the camera otherwise eases it towards the new entity's eyes a tick at a time, and
     * from a player's to a marker's (zero) the view would sink a block and a half. Set again at the next camera setup,
     * as {@code FreeCamera} does: until then the camera still eases towards the old entity and a tick in between
     * undoes half of it.
     */
    private static void eyesAt(Entity looked) {
        CameraAccessor camera =
                (CameraAccessor) Minecraft.getInstance().gameRenderer.getMainCamera();
        camera.entitystudio$setEyeHeight(looked.getEyeHeight());
        camera.entitystudio$setEyeHeightOld(looked.getEyeHeight());
        settling = new WeakReference<>(looked);
    }

    /** One end of the view, in level space; false when there is nothing to read. */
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
     * A tree with no camera (a prop a shot names), looked through from where it stands, the way it faces, with the
     * player's lens. Otherwise the marker would stay where it was made, at the level's origin.
     */
    private static boolean standing(@Nullable PrefabInstance tree, float partialTicks, CameraView dest) {
        if (tree == null || tree.isDestroyed()) {
            return false;
        }
        Vec3 at = tree.root().levelPosition(partialTicks);
        dest.position.set(at.x, at.y, at.z);
        dest.pivot.set(dest.position);
        // not turned: an object's front is its −Z (doc 84), the way a lens looks
        dest.rotation.set(tree.root().levelRotation(partialTicks));
        dest.fov = 0f;
        dest.aspect = 0f;
        dest.aperture = 0f;
        return true;
    }

    /** Moves the marker to the blended view and computes its angles; false with nothing to read. */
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

    /** The view the marker was last placed at; read for its focus and by tests. */
    public static ViewBlend view() {
        return BLEND;
    }

    /** Whether the frame is being drawn through the marker. */
    public static boolean throughEye() {
        return eye != null && Minecraft.getInstance().getCameraEntity() == eye;
    }

    /** Low priority: runs after {@code ESCameraDriver}, which does nothing for a marker. */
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
     * Each end's field of view, widened for its own letterbox bars, then blended. A camera with fov 0 uses the
     * player's, which is what the event carries through a marker.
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

    // While a shot holds the view the player neither walks, turns, strikes nor changes what is in their hands: they
    // cannot see where their body is going, and a cutscene is not to be walked out of, nor cut short by a weapon put
    // away. Done here, not through the body's controller, which a player with no prefab has not got; a body the
    // sequence moves is also held on the server (SequenceHold). An additive camera move over the player's own camera
    // locks nothing.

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
     * Minecraft turns the player by the mouse times {@code (sensitivity * 0.6 + 0.2)³ * 8}, which is 0 at -1/3; the
     * event offers no plainer way to say "no turning".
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

    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (playerHeld()) {
            event.setCanceled(true);
        }
    }

    /** The presses are taken before Minecraft looks for them, later in the same tick. */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        if (!playerHeld()) {
            return;
        }
        Options options = Minecraft.getInstance().options;
        for (KeyMapping slot : options.keyHotbarSlots) {
            forget(slot);
        }
        forget(options.keyDrop);
        forget(options.keySwapOffhand);
    }

    private static void forget(KeyMapping key) {
        while (key.consumeClick()) {}
    }

    // The hands, the block outline and what is over the player's eyes (fire, water, the block their head is in) are
    // drawn for the client's player in first person whatever the camera is on; none of it belongs to a view from
    // elsewhere, through the marker or through a body a shot names.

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

    /** A player never sees their own name; vanilla leaves it out only while the view is through their own eyes. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderNameTag(RenderNameTagEvent event) {
        if (elsewhere()
                && event.getEntity() == Minecraft.getInstance().player
                && event.canRender().isDefault()) {
            event.setCanRender(TriState.FALSE);
        }
    }

    /** The crosshair goes even when the rest of the HUD stays: from elsewhere there is nothing to aim at. */
    @SubscribeEvent
    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (elsewhere() && !hideHud && event.getName().equals(VanillaGuiLayers.CROSSHAIR)) {
            event.setCanceled(true);
        }
    }
}
