package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.sequence.SequenceEye;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviewScene;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The sequence editor's preview is the game itself: the server plays the edited sequence where it is laid out
 * ({@link SequencePreviews}), steered from the timeline (held at the playhead, dragged with it, played by the
 * transport) and sent again whenever it changes.
 *
 * <p>Nothing is predicted: while playing, the playhead is where this client's copy of the playback is, which is what is
 * on the screen.
 *
 * <p>One at a time: the server shows a player one sequence, so a tab switching its preview on switches off whichever
 * tab had it.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class SequenceEditorPreview implements TimelineHost.Preview {

    /** The one preview that is on, across all open tabs. */
    @Nullable
    private static SequenceEditorPreview active;

    /** Request counter: the server answers each request by its number. */
    private static int requests;

    /** A changed sequence is resent no sooner than this many ticks after the last: a drag is many changes. */
    private static final int RESEND_TICKS = 4;

    private final SequenceEditorState state;

    private boolean on;

    /** Shown on the toolbar until the preview is tried again. */
    private boolean refused;

    /** The document version and playhead last sent. */
    private int sentVersion = -1;

    private float sentPlayhead = -1f;

    /** The unanswered request; -1 when none. */
    private int awaiting = -1;

    private static final WeakReference<Level> NOWHERE = new WeakReference<>(null);

    /** The level the preview was switched on in; weak, so a tab left open does not keep a level the player left. */
    private WeakReference<Level> shownIn = NOWHERE;

    private int sinceSent;

    public SequenceEditorPreview(SequenceEditorState state) {
        this.state = state;
    }

    public boolean isOn() {
        return on;
    }

    /** The server refused the last try: this player may not preview here, or the sequence could not be played. */
    public boolean wasRefused() {
        return refused;
    }

    public void setOn(boolean value) {
        if (value == on) {
            return;
        }
        if (value) {
            if (active != null && active != this) {
                active.dropped();
            }
            active = this;
            on = true;
            refused = false;
            show(false);
        } else {
            dropped();
            send(new SequencePreviews.Close());
        }
    }

    /** Only while connected: a tab can outlive the world it was opened in (an editor in its own window). */
    private static void send(CustomPacketPayload payload) {
        if (Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(payload);
        }
    }

    // Watched by a client tick, not the tab's: a preview that is on holds the player's view (a shot), their movement
    // and a server session, but the tab ticks only while drawn, and a minimised editor is neither drawn nor closed.
    // Left to the tab, the player would be back in the game looking through a held shot, unable to move.

    /** Whether the tab's editor is on the screen; supplied by the tab. */
    private BooleanSupplier editorShown = () -> true;

    private int hiddenFor;

    /**
     * An editor moving between hosts (out to its own window and back) is off screen for a tick or two; longer than
     * this and it has been put away.
     */
    private static final int HIDDEN_TICKS = 5;

    void editorShownBy(BooleanSupplier shown) {
        this.editorShown = shown;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        SequenceEditorPreview watched = active;
        if (SequencePreviews.takeClosed() && watched != null) {
            // the server ended it (the scene's editor changed what it played on): off, not waiting on what is gone
            watched.dropped();
            return;
        }
        if (watched == null || watched.leftItsLevel()) {
            return;
        }
        watched.hiddenFor = watched.editorShown.getAsBoolean() ? 0 : watched.hiddenFor + 1;
        if (watched.hiddenFor > HIDDEN_TICKS) {
            watched.setOn(false);
        }
    }

    /**
     * Ends the preview once out of the level it was shown in (another dimension, a simulation's sandbox, no world):
     * left on, it would take the fly camera again in the new level at the old one's coordinates. The server is told
     * anyway, since not every way out ends its side: a respawn into another dimension is no dimension change to it.
     */
    private boolean leftItsLevel() {
        Level level = Minecraft.getInstance().level;
        if (!on || level != null && shownIn.get() == level) {
            return false;
        }
        dropped();
        send(new SequencePreviews.Close());
        return true;
    }

    /** Off without telling the server: another tab took the preview, or the server refused or ended it. */
    private void dropped() {
        land();
        flyFrom = null;
        shownIn = NOWHERE;
        on = false;
        hiddenFor = 0;
        state.setPlaying(false);
        awaiting = -1;
        sentVersion = -1;
        sentCast = -1;
        sentPlace = -1;
        origin = null;
        ownOrigins.clear();
        piloted = null;
        if (active == this) {
            active = null;
            SequenceEye.setSuspended(false);
        }
    }

    /** The sequence still plays, but its shots leave the view alone: it is looked at from the fly camera. */
    public boolean isFreeView() {
        return on && SequenceEye.isSuspended();
    }

    /**
     * Free view starts where the shot's camera stands. Going back, the game's own view is restored first, since the
     * shots take theirs from it.
     */
    public void setFreeView(boolean free) {
        if (!on || free == SequenceEye.isSuspended()) {
            return;
        }
        if (free) {
            Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            if (SequenceEye.isHeld() && camera.isInitialized()) {
                flyFrom = camera.getPosition();
                flyYaw = camera.getYRot();
                flyPitch = camera.getXRot();
            } else {
                // no shot at this moment: from behind the player, as the Game view's flight begins
                flyFrom = null;
            }
            SequenceEye.setSuspended(true);
            // now, not next tick: a frame in between would be drawn from the player's own eyes
            takeOff();
        } else {
            land();
            SequenceEye.setSuspended(false);
        }
    }

    // Free view is the Game view's Edit Mode fly camera (FreeCamera), since the player cannot walk with the editor up.
    // There is one for the game window, so it is taken only when nobody has it and given back only while it is still
    // this preview's (FreeCamera.isWantedBy): Edit Mode switched on over a flight takes it over and must not be ended
    // from here. While free view is on no shot takes the view (SequenceEye), whoever flies.

    /** Whether the scene pane the flight is seen in is on the screen; supplied by the pane. */
    private BooleanSupplier sceneShown = () -> true;

    /** The one object FreeCamera knows this preview's flight by. */
    private final BooleanSupplier flight = this::wantsFlight;

    /** Where to resume flying: last flown, or the shot's camera as free view came on. */
    @Nullable
    private Vec3 flyFrom;

    private float flyYaw;
    private float flyPitch;

    void sceneShownBy(BooleanSupplier shown) {
        this.sceneShown = shown;
    }

    /** The fly camera that is on is this preview's, not one somebody else began or took over. */
    public boolean isFlying() {
        return FreeCamera.isWantedBy(flight);
    }

    /** Notes where the flight is, and resumes one given up while free view stayed on (the pane was hidden). */
    private void fly() {
        if (FreeCamera.isWantedBy(flight)) {
            flyFrom = FreeCamera.position();
            flyYaw = FreeCamera.yaw();
            flyPitch = FreeCamera.pitch();
        } else if (wantsFlight() && !FreeCamera.active()) {
            takeOff();
        }
    }

    /**
     * Takes the fly camera if nobody has it. The shots let go first: on exit the fly camera returns to whatever was
     * looked through when it was taken, which must be the game's own view, not a shot's stand-in.
     */
    private void takeOff() {
        if (!wantsFlight() || FreeCamera.active()) {
            return;
        }
        SequenceEye.letGo();
        FreeCamera.enter(flight);
        if (FreeCamera.isWantedBy(flight) && flyFrom != null) {
            FreeCamera.put(flyFrom, flyYaw, flyPitch);
        }
    }

    private boolean wantsFlight() {
        return on && active == this && SequenceEye.isSuspended() && sceneShown.getAsBoolean();
    }

    /** Gives the game its own view back, if the flight is still this preview's. */
    private void land() {
        if (FreeCamera.isWantedBy(flight)) {
            flyFrom = FreeCamera.position();
            flyYaw = FreeCamera.yaw();
            flyPitch = FreeCamera.pitch();
            FreeCamera.exit();
        }
    }

    // Flying a camera or light: the view is its view, keyed from and put back by SequenceWorldView#pilot. The tab's, as
    // a cast is: nothing of it is saved.

    @Nullable
    private UUID piloted;

    /**
     * Flies {@code slot}, a camera or a light, or with that one flown already stops flying it. The preview and free
     * view come on with it: the view flown is free view's.
     */
    public void togglePilot(SequenceDocument.Slot slot) {
        if (slot.id.equals(piloted)) {
            piloted = null;
            return;
        }
        if (!slot.kind.isBuiltIn() || !state.writable) {
            return;
        }
        if (!on) {
            setOn(true);
        }
        setFreeView(true);
        piloted = slot.id;
    }

    public boolean isPiloting(SequenceDocument.Slot slot) {
        return slot.id.equals(piloted) && piloted() != null;
    }

    /**
     * The camera or light the view is flown as; null for none. Over once free view is left, or the slot is gone or
     * made something that is not looked along.
     */
    @Nullable
    public SequenceDocument.Slot piloted() {
        SequenceDocument.Slot slot = piloted == null ? null : state.document.slot(piloted);
        if (slot == null || !slot.kind.isBuiltIn() || !isFreeView()) {
            piloted = null;
            return null;
        }
        return slot;
    }

    /** How far ahead a body keyed from a flown view is looked for, and where it is put with nothing met. */
    private static final double REACH = 64;

    private static final double AHEAD = 4;

    /** How far off a wall a body met by one is stood, and how far down a floor is looked for under it. */
    private static final double CLEAR = 0.5;

    private static final double DROP = 16;

    /**
     * Keys {@code slot} at the playhead from the view, measured from the preview's origin. Flying: a camera or light
     * where the view is, looking as it looks; a body where the middle of the picture meets the level, facing as the
     * view faces. Not flying: from this client's player, at their eyes or at their feet.
     *
     * @return false with no preview laid out, as there is nowhere to measure from
     */
    public boolean keyFromView(SequenceDocument.Slot slot) {
        return keyFromView(slot, state.playhead());
    }

    /** @param time where the key goes: the playhead, or for a flight where the playhead was as it began */
    public boolean keyFromView(SequenceDocument.Slot slot, float time) {
        var player = Minecraft.getInstance().player;
        // From what it follows, when it follows something at this moment. Laid out is enough, with nothing playing
        // just now: an edited sequence is between its playbacks for a few ticks, and a key asked for then is still one
        SequenceOrigin origin = frameOf(slot);
        if (origin == null || player == null) {
            return false;
        }
        boolean eyes = slot.kind.isBuiltIn();
        Vec3 where;
        float yaw;
        float pitch;
        if (FreeCamera.active()) {
            yaw = FreeCamera.yaw();
            pitch = FreeCamera.pitch();
            where = eyes ? FreeCamera.position() : ahead(player.level(), FreeCamera.position(), yaw, pitch);
        } else {
            yaw = player.getYRot();
            pitch = player.getXRot();
            where = eyes ? player.getEyePosition() : player.position();
        }
        Vector3f at = origin.fromLevel(where);
        // the view's facing as what the keys are measured from has it: that may be tipped or rolled (a head, a hand)
        Quaternionf level = Orientation.toQuaternion(yaw, eyes ? pitch : 0f, 0f, new Quaternionf());
        Vector3f angles = Orientation.yawPitchRollOf(origin.fromLevel(level, level), new Vector3f());
        // unwound to the short way round from the keyed facing: facing is a curve, and a value across ±180 from its
        // neighbours would turn the long way round between them
        SequencePoses.Track keyed = new SequencePoses(state.document).of(slot);
        float facing = keyed == null ? 0f : keyed.yaw(time);
        float local = facing + Mth.wrapDegrees(angles.x - facing);
        state.document.keyTransform(slot, time, at.x, at.y, at.z, local, eyes ? Mth.clamp(angles.y, -90f, 90f) : 0f);
        // A roll only where what it is measured from is itself tipped or rolled, and the view would not be level
        // without one. Measured from the level, the view says nothing of roll (it has none), and a roll that is keyed
        // is the author's: writing the view's zero over it would flatten a Dutch angle at every key flown through
        if (eyes && Math.abs(angles.z) > SequencePoses.NO_ROLL) {
            state.document.keyRoll(slot, time, angles.z);
        }
        return true;
    }

    /**
     * Where the view's centre meets a floor. A wall or ceiling hit, or a miss (taken a little way out along the view),
     * is dropped to the floor below, so a body is neither half in a wall nor hanging in the air.
     */
    private static Vec3 ahead(Level level, Vec3 from, float yaw, float pitch) {
        Vec3 look = Vec3.directionFromRotation(pitch, yaw);
        BlockHitResult met = level.clip(new ClipContext(
                from,
                from.add(look.scale(REACH)),
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                CollisionContext.empty()));
        Vec3 point;
        if (met.getType() == HitResult.Type.MISS) {
            point = from.add(look.scale(AHEAD));
        } else if (met.getDirection() == Direction.UP) {
            return met.getLocation();
        } else {
            var out = met.getDirection().getNormal();
            point = met.getLocation().add(out.getX() * CLEAR, out.getY() * CLEAR, out.getZ() * CLEAR);
        }
        BlockHitResult floor = level.clip(new ClipContext(
                point,
                point.subtract(0, DROP, 0),
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                CollisionContext.empty()));
        return floor.getType() == HitResult.Type.MISS ? point : floor.getLocation();
    }

    // Where the preview is laid out (doc 69 §32). In a preview scene, the sequence's own: the scene's origin unless the
    // author put it on an anchor or somewhere else, in the scene's numbers, saved with it — a scene's numbers stay put.
    // Anywhere else the tab's, as a cast is: left to the server, a few blocks in front of the player as they stood when
    // it was first shown, or a place the tab asks for; nothing of it saved, since a world's numbers are that world's.
    // Kept while the preview is off, so that switched on again it is laid out in the same place.

    @Nullable
    private SequencePreviews.Placed place;

    /** Bumped on every change to {@link #place}; compared with what was last sent, like the document version. */
    private int placeVersion;

    private int sentPlace = -1;

    /** A body is being picked in the picture to lay the preview out on. */
    private boolean placing;

    /** Where this tab asks its preview to be laid out; null for in front of the player. */
    @Nullable
    public SequencePreviews.Placed place() {
        return place;
    }

    /**
     * Lays the preview out where the view is: flying, where the middle of the picture meets the level, facing as the
     * view faces; else where this client's player stands.
     */
    public void layOutHere() {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (FreeCamera.active()) {
            laidOutAt(
                    ahead(player.level(), FreeCamera.position(), FreeCamera.yaw(), FreeCamera.pitch()),
                    FreeCamera.yaw(),
                    null);
        } else {
            laidOutAt(player.position(), player.getYRot(), null);
        }
    }

    /**
     * Where {@code body} stands at this moment, facing as it faces; it is not followed after. In the preview scene, an
     * anchor of it is the anchor itself, which goes with the sequence wherever the anchor is moved to.
     */
    public void layOutOn(Entity body) {
        placing = false;
        if (!mayMoveOrigin()) {
            return;
        }
        if (inScene() && body instanceof SceneAnchor) {
            edit.edit("es.sequence.edit.preview_origin", null, () -> state.document.setPreviewAnchor(body.getUUID()));
            return;
        }
        laidOutAt(body.position(), Simulations.yawOf(body), null);
    }

    /** Back where it starts: the preview scene's origin, or in front of the player from where they stand next. */
    public void layOutInFront() {
        if (!mayMoveOrigin()) {
            return;
        }
        if (inScene()) {
            edit.edit("es.sequence.edit.preview_origin", null, () -> state.document.setPreviewAnchor(null));
        } else {
            lay(null);
        }
    }

    /** Laid out somewhere other than where it starts: there is somewhere to go back to. */
    public boolean isLaidOutElsewhere() {
        return inScene() ? !state.document.previewScene().atSceneOrigin() : place != null;
    }

    /**
     * Whether the origin may be moved now: always the tab's own outside a preview scene; in one, the sequence's,
     * written only into a sequence that can be, and only from inside that scene — anywhere else the level's numbers
     * are no place of it.
     */
    public boolean mayMoveOrigin() {
        return !inScene() || state.writable && atScene();
    }

    /** In the preview scene one step of History, merged with the one before from {@code source}; else the tab's. */
    private void laidOutAt(Vec3 at, float yaw, @Nullable Object source) {
        if (!mayMoveOrigin()) {
            return;
        }
        if (inScene()) {
            edit.edit("es.sequence.edit.preview_origin", source, () -> state.document.setPreviewSpot(at, yaw));
        } else {
            lay(new SequencePreviews.Placed(at, yaw));
        }
    }

    /**
     * Moves the origin as a drag of its handles does: no step of History of its own (the drag makes one of the whole
     * of it); the tab's place outside a preview scene.
     */
    void moveOrigin(Vec3 at, float yaw) {
        if (!mayMoveOrigin()) {
            return;
        }
        if (inScene()) {
            state.document.setPreviewSpot(at, yaw);
        } else {
            lay(new SequencePreviews.Placed(at, yaw));
        }
    }

    /** Typed, dragged or wheeled in Details: a field's changes one step of History in the preview scene. */
    public void setOriginNumbers(Vec3 at, float yaw, Object field) {
        laidOutAt(at, yaw, field);
    }

    /**
     * Where the preview is laid out as this tab asks it, before the server has shown it there: in the preview scene,
     * its origin, anchor or place (an anchor where the scene's file has it); elsewhere the tab's place, or what the
     * server laid out in front of the player. Null when nothing says yet.
     */
    @Nullable
    public SequenceOrigin layoutOrigin() {
        if (inScene()) {
            SequencePreviewScene scene = state.document.previewScene();
            if (scene.anchor() != null) {
                SequenceSceneObjects.Entry anchor = SequenceSceneObjects.find(scene.sceneId(), scene.anchor());
                return anchor == null ? origin() : SequenceOrigin.at(anchor.at(), anchor.yaw());
            }
            return SequenceOrigin.at(scene.at(), scene.yaw());
        }
        return place != null ? SequenceOrigin.at(place.at(), place.yaw()) : origin();
    }

    /** The level {@link #place} is a place of; weak, as {@link #shownIn} is. */
    private WeakReference<Level> placedIn = NOWHERE;

    private void lay(@Nullable SequencePreviews.Placed to) {
        placedIn = to == null ? NOWHERE : new WeakReference<>(Minecraft.getInstance().level);
        if (!Objects.equals(place, to)) {
            place = to;
            placeVersion++;
        }
    }

    public void beginPlacing() {
        casting = null;
        placing = true;
    }

    public void stopPlacing() {
        placing = false;
    }

    public boolean isPlacing() {
        return placing;
    }

    /** Any body but one the preview itself stands in the level: that is where the sequence is laid out already. */
    public boolean mayPlaceOn(Entity body) {
        return !SequencePreviews.isStandIn(body);
    }

    // Casting. Who fills a role is decided where the sequence is played; the preview uses a stand-in made from the
    // slot's prefab, unless the slot is cast with a body already in the level, picked in the picture
    // (SequenceScenePanel). A cast is the tab's, not the sequence's: nothing of it is saved — but in a preview scene
    // (doc 69 §31), whose objects keep their ids, a role is played by an object of the scene, saved with the sequence.

    /** The body by its id, and what it was called when picked. */
    private record Cast(UUID body, Component name) {}

    private final Map<UUID, Cast> cast = new LinkedHashMap<>();

    /** The tab's edit: one step of History, merged with the step before from the same source. */
    interface Edits {
        void edit(String nameKey, @Nullable Object source, Runnable change);
    }

    private Edits edit = (name, source, change) -> change.run();

    void editsWith(Edits edit) {
        this.edit = edit;
    }

    /** The sequence is previewed in a scene of its own: its roles are played by that scene's objects. */
    public boolean inScene() {
        return !state.document.previewScene().isNone();
    }

    /**
     * This client is where the sequence's scene's objects are: in that scene's preview, or editing it (doc 69 §33) —
     * an edit level has the scene at the scene's own numbers, as its preview does.
     */
    public boolean atScene() {
        ResourceLocation scene = state.document.previewScene().sceneId();
        if (scene == null || SimulationState.active()) {
            return false;
        }
        Optional<ResourceLocation> wanted = Optional.of(scene);
        return SimulationState.previewing().equals(wanted)
                || SceneEditState.editing() && SceneEditState.last().scene().equals(wanted);
    }

    /** Bumped on every change to {@link #cast}; compared with what was last sent, like the document version. */
    private int castVersion;

    private int sentCast = -1;

    @Nullable
    private SequenceDocument.Slot casting;

    public void toggleCasting(SequenceDocument.Slot slot) {
        placing = false;
        casting = isCasting(slot) ? null : slot;
    }

    /** Whether a body is being picked for {@code slot}: by id, as a slot is made anew by every undo. */
    public boolean isCasting(SequenceDocument.Slot slot) {
        SequenceDocument.Slot now = casting();
        return now != null && now.id.equals(slot.id);
    }

    public void beginCasting(SequenceDocument.Slot slot) {
        placing = false;
        casting = slot;
    }

    public void stopCasting() {
        casting = null;
    }

    /** The slot a body is being picked for; null when none is, or the slot no longer takes a body. */
    @Nullable
    public SequenceDocument.Slot casting() {
        SequenceDocument.Slot slot = casting;
        if (slot != null
                && (slot.kind != SequenceBinding.Kind.ROLE
                        || !state.document.slots().contains(slot))) {
            casting = null;
            return null;
        }
        return slot;
    }

    /**
     * A body is in one role at a time: cast here, it leaves any slot it was cast in before. In a preview scene, the
     * scene's object is saved with the sequence: only one the scene's file has, and not an anchor — what else stands in
     * the level (a drop, a projectile, what a script made) is nothing the scene's player can find again.
     */
    public void cast(SequenceDocument.Slot slot, Entity body) {
        casting = null;
        if (inScene()) {
            SequenceSceneObjects.Entry object =
                    SequenceSceneObjects.find(state.document.previewScene().sceneId(), body.getUUID());
            if (atScene() && object != null && !object.anchor()) {
                edit.edit(
                        "es.sequence.edit.scene_object",
                        null,
                        () -> state.document.setSceneObject(slot, body.getUUID()));
            }
            return;
        }
        cast.values().removeIf(other -> other.body().equals(body.getUUID()));
        cast.put(slot.id, new Cast(body.getUUID(), body.getDisplayName()));
        castVersion++;
    }

    /** Gives {@code slot} back to its stand-in. */
    public void uncast(SequenceDocument.Slot slot) {
        if (inScene()) {
            if (state.document.sceneObject(slot) != null) {
                edit.edit("es.sequence.edit.scene_object", null, () -> state.document.setSceneObject(slot, null));
            }
        } else if (cast.remove(slot.id) != null) {
            castVersion++;
        }
    }

    public boolean isCast(SequenceDocument.Slot slot) {
        return inScene() ? state.document.sceneObject(slot) != null : cast.containsKey(slot.id);
    }

    /** The cast body's name when it was picked, or the preview scene's object's; null for a slot with none. */
    @Nullable
    public Component castName(SequenceDocument.Slot slot) {
        if (inScene()) {
            UUID object = state.document.sceneObject(slot);
            if (object == null) {
                return null;
            }
            SequenceSceneObjects.Entry entry =
                    SequenceSceneObjects.find(state.document.previewScene().sceneId(), object);
            return entry == null
                    ? Component.translatable("es.sequence.scene_object.missing")
                    : Component.literal(entry.label());
        }
        Cast who = cast.get(slot.id);
        return who == null ? null : who.name();
    }

    /**
     * The server could not find the cast body (dead, or not loaded) and plays the slot as if nobody were cast. False
     * with the preview off, or until the server has answered for the current cast; and for a disabled slot, whose
     * body the preview is not to take at all.
     */
    public boolean isCastMissing(SequenceDocument.Slot slot) {
        return on
                && !slot.disabled
                && awaiting < 0
                && sentCast == castVersion
                && sentVersion == state.document.version()
                && castNow().containsKey(slot.id)
                && !SequencePreviews.castShown().contains(slot.id);
    }

    /**
     * Not what the preview itself put in the level: a stand-in (named by the server, still standing after the sequence
     * has played out), or what the sequence spawns while it plays.
     */
    public boolean mayCast(Entity body) {
        if (SequencePreviews.isStandIn(body)) {
            return false;
        }
        SequencePlayer playback = playback();
        if (playback == null) {
            return true;
        }
        Map<UUID, UUID> now = castNow();
        for (SequenceDocument.Slot slot : state.document.slots()) {
            if (slot.kind.isBuiltIn() || playback.entity(slot.name) != body) {
                continue;
            }
            return body.getUUID().equals(now.get(slot.id));
        }
        return true;
    }

    /** Null for a body that is none of the sequence's, and with nothing playing. */
    @Nullable
    public SequenceDocument.Slot slotOf(Entity body) {
        SequencePlayer playback = playback();
        if (playback == null) {
            return null;
        }
        for (SequenceDocument.Slot slot : state.document.slots()) {
            if (!slot.kind.isBuiltIn() && playback.entity(slot.name) == body) {
                return slot;
            }
        }
        return null;
    }

    /**
     * Comma-separated names of roles nobody plays: no prefab to stand in and no cast body the server could take. Empty
     * when every role has somebody. A disabled role is not one: nobody is meant to play it.
     */
    public String rolesWithNobody() {
        StringBuilder names = new StringBuilder();
        Map<UUID, UUID> now = castNow();
        for (SequenceDocument.Slot slot : state.document.slots()) {
            if (slot.kind == SequenceBinding.Kind.ROLE
                    && !slot.disabled
                    && slot.prefab.isEmpty()
                    && (!now.containsKey(slot.id) || isCastMissing(slot))) {
                names.append(names.isEmpty() ? "" : ", ").append(slot.name);
            }
        }
        return names.toString();
    }

    /** Only roles the sequence still has: in a preview scene, its objects that play them; else the tab's casts. */
    private Map<UUID, UUID> castNow() {
        Map<UUID, UUID> now = new HashMap<>();
        boolean scene = inScene();
        for (SequenceDocument.Slot slot : state.document.slots()) {
            if (slot.kind != SequenceBinding.Kind.ROLE) {
                continue;
            }
            Cast who = scene ? null : cast.get(slot.id);
            UUID body = scene ? state.document.sceneObject(slot) : who == null ? null : who.body();
            if (body != null) {
                now.put(slot.id, body);
            }
        }
        return now;
    }

    private boolean unsent() {
        return sentVersion != state.document.version() || sentCast != castVersion || sentPlace != placeVersion;
    }

    private void show(boolean playing) {
        if (shownIn.get() == null) {
            shownIn = new WeakReference<>(Minecraft.getInstance().level);
        }
        sentVersion = state.document.version();
        sentCast = castVersion;
        if (place != null && placedIn.get() != Minecraft.getInstance().level) {
            // asked for in another level (a tab outlives the one it was opened in): those numbers are no place here
            lay(null);
        }
        // in its preview scene, where the sequence says: on its anchor (where the server finds it), else at a place in
        // the scene's numbers, its origin unless moved; elsewhere where the tab asks, or in front of the player
        SequencePreviews.Placed laidOut = place;
        UUID anchor = null;
        if (inScene()) {
            SequencePreviewScene scene = state.document.previewScene();
            anchor = atScene() ? scene.anchor() : null;
            laidOut = atScene() && anchor == null ? new SequencePreviews.Placed(scene.at(), scene.yaw()) : null;
        }
        sentPlace = placeVersion;
        sentPlayhead = state.playhead();
        sinceSent = 0;
        awaiting = ++requests;
        send(new SequencePreviews.Show(
                awaiting, state.document.snapshot(), state.playhead(), playing, castNow(), laidOut, anchor));
    }

    /** @param jumped the author moved the playhead, rather than paused or played where the preview had got to */
    private void steer(boolean playing, boolean jumped) {
        sentPlayhead = state.playhead();
        send(new SequencePreviews.Steer(state.playhead(), playing, jumped));
    }

    /** Last seen origin; kept past the end of playback for as long as the preview is on. */
    @Nullable
    private SequenceOrigin origin;

    /**
     * What the preview's numbers are measured from in the level. Still known once the sequence has played out, since
     * its bodies stay where it left them and may be moved. Null with the preview off, or before the server has shown
     * anything.
     */
    @Nullable
    public SequenceOrigin origin() {
        SequencePlayer playback = playback();
        if (playback != null) {
            origin = playback.origin();
        }
        return on ? origin : null;
    }

    public SequenceEditorState state() {
        return state;
    }

    /** The document as a sequence, built again when the document has changed: asked for several times a frame. */
    @Nullable
    private Sequence built;

    private int builtVersion = -1;

    /**
     * The section of {@code slot}'s attach row that has it follow another at the playhead, by the rules it is played
     * by ({@link AttachTrack#followedAt}); null when it follows nothing there.
     */
    @Nullable
    AttachTrack.Section followedBy(SequenceDocument.Slot slot) {
        return followedAt(slot, state.playhead());
    }

    /** {@link #followedBy} at {@code time} (seconds) instead of the playhead. */
    @Nullable
    AttachTrack.Section followedAt(SequenceDocument.Slot slot, float time) {
        if (built == null || builtVersion != state.document.version()) {
            built = state.document.toSequence();
            builtVersion = state.document.version();
        }
        SequenceBinding binding = built.binding(slot.id);
        return binding == null ? null : AttachTrack.followedAt(built, binding, time);
    }

    /**
     * What {@code slot}'s keys are measured from at the playhead: where the preview is laid out, or inside a section
     * of its attach row the object it follows — as this client has that one this frame, or with nothing playing it, as
     * its own keys have it. Null with no preview laid out.
     */
    @Nullable
    public SequenceOrigin frameOf(SequenceDocument.Slot slot) {
        SequenceOrigin origin = originOf(slot);
        float playhead = state.playhead();
        AttachTrack.Section section = origin == null ? null : followedBy(slot);
        SequenceDocument.Slot followed = section == null ? null : state.document.slot(section.target());
        if (followed == null) {
            return origin;
        }
        SequenceTarget target = target(followed);
        SequenceOrigin frame = target == null ? null : target.frame(section.object(), FrameTime.partialTicks());
        if (frame == null) {
            SequencePoses.Track keyed = new SequencePoses(state.document).of(followed);
            SequenceOrigin from = originOf(followed);
            if (keyed == null || from == null) {
                return origin;
            }
            Vector3f at = keyed.position(playhead);
            frame = SequenceOrigin.at(from.toLevel(at.x, at.y, at.z), from.yaw() + keyed.yaw(playhead));
        }
        return section.followRotation() ? frame : new SequenceOrigin(frame.position(), origin.rotation());
    }

    /**
     * What {@code slot}'s keys are measured from outside an attach section (doc 69 §34): an origin of its own in what
     * the server shows (where its body stood as it began, its transform measured from there), else the preview's.
     * Null with no preview laid out.
     */
    @Nullable
    public SequenceOrigin originOf(SequenceDocument.Slot slot) {
        SequenceOrigin origin = origin();
        if (origin == null) {
            return null;
        }
        SequencePlayer playback = playback();
        if (playback != null) {
            SequenceOrigin own = playback.originOf(slot.id);
            if (own == playback.origin()) {
                ownOrigins.remove(slot.id);
            } else {
                ownOrigins.put(slot.id, own);
            }
            return own;
        }
        // between one playback and the next (shown again), as origin() keeps the last
        return ownOrigins.getOrDefault(slot.id, origin);
    }

    /** Last seen origins of slots measured from their own; kept with {@link #origin} past the end of a playback. */
    private final Map<UUID, SequenceOrigin> ownOrigins = new HashMap<>();

    /**
     * What plays {@code slot} on this client now (the body, or the camera or light this client made for it), for
     * drawing what is really there: where a look-at camera looks is not in its keys. Null with nothing playing, and
     * for a slot nobody fills.
     */
    @Nullable
    public SequenceTarget target(SequenceDocument.Slot slot) {
        SequencePlayer playback = playback();
        return playback == null ? null : playback.target(slot.id);
    }

    /** This client's copy of what the server is showing; null before it is told of it, and once it is finished. */
    @Nullable
    private SequencePlayer playback() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return null;
        }
        SequencePlayer player = Sequences.byId(minecraft.level, SequencePreviews.showing());
        return player == null || player.isFinished() ? null : player;
    }

    @Override
    public void play() {
        if (!on) {
            if (active != null && active != this) {
                active.dropped();
            }
            active = this;
            on = true;
            refused = false;
        }
        // from the top when sitting at the end
        boolean again = atEnd(state.playhead());
        if (again) {
            state.setPlayhead(0f);
        }
        state.setPlaying(true);
        // Held at its end, it is shown anew rather than steered: this client's copy stays held there until it hears
        // otherwise, which the next tick would take for having played out. The copy is asked as well as the
        // playhead: one just moved off the end (Home, then play) is ahead of what the copy has heard
        SequencePlayer copy = playback();
        boolean held = again || copy != null && copy.isPaused() && atEnd(copy.time());
        if (awaiting >= 0 || copy == null || unsent() || held) {
            show(true);
        } else {
            steer(true, false);
        }
    }

    private boolean atEnd(float time) {
        return time >= state.document.duration() - 1e-3f;
    }

    @Override
    public void pause() {
        if (!state.isPlaying()) {
            return;
        }
        state.setPlaying(false);
        if (!on) {
            return;
        }
        if (awaiting >= 0) {
            // the play request is unanswered: ask again, held
            show(false);
        } else if (playback() != null) {
            steer(false, false);
        }
    }

    @Override
    public void stop() {
        pause();
        state.setPlayhead(0f);
    }

    /** Nothing to do: {@link #tick} resends by comparing versions. */
    @Override
    public void refresh() {}

    @Override
    public boolean canLoop() {
        return true;
    }

    @Override
    public boolean isLooping() {
        return state.loopPlayback();
    }

    @Override
    public void setLooping(boolean looping) {
        state.setLoopPlayback(looping);
    }

    /** The tab's UI tick. */
    public void tick() {
        if (!on || leftItsLevel()) {
            return;
        }
        fly();
        sinceSent++;
        if (awaiting >= 0) {
            if (SequencePreviews.answered() != awaiting) {
                return;
            }
            awaiting = -1;
            if (SequencePreviews.showing() < 0) {
                refused = true;
                dropped();
                return;
            }
        }
        SequencePlayer playback = playback();
        boolean changed = unsent();
        if (changed && sinceSent < RESEND_TICKS) {
            // mid-drag or mid-typing: once it settles
            return;
        }
        if (state.isPlaying()) {
            if (changed) {
                show(true);
            } else if (playback == null || playback.isPaused() && atEnd(playback.time())) {
                // loops only from its end, shown anew from the top as Play from the end is: one gone at once (a track
                // that threw, stopped from outside) would be shown again for ever
                if (state.loopPlayback() && playback != null) {
                    state.setPlayhead(0f);
                    show(true);
                    return;
                }
                // played out: the server holds it on its last moment, and so does the playhead
                state.setPlaying(false);
                state.setPlayhead(state.document.duration());
                sentPlayhead = state.playhead();
            } else {
                state.setPlayhead(playback.time());
                sentPlayhead = state.playhead();
            }
            return;
        }
        boolean moved = Math.abs(state.playhead() - sentPlayhead) > 1e-4f;
        if (changed || playback == null && moved) {
            show(false);
        } else if (playback != null && moved) {
            steer(false, true);
        }
    }

    public void detach() {
        setOn(false);
    }
}
