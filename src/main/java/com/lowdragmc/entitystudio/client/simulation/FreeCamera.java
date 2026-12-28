package com.lowdragmc.entitystudio.client.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.mixin.client.CameraAccessor;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import java.lang.ref.WeakReference;
import java.util.function.BooleanSupplier;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderBlockScreenEffectEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;

/**
 * Edit Mode's camera (doc 63 §11.19): off the player and flown as the Scene's is — Unreal's ejected viewport. A marker
 * this client alone has, never in its level, looked through; the player stays where they are, drawn. Their hand, aim and
 * crosshair are not drawn from it.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class FreeCamera {

    /** Blocks a second; Shift goes five times as fast, as the Scene's does. */
    private static final float DEFAULT_SPEED = 10;

    private static final float MIN_SPEED = 1;
    private static final float MAX_SPEED = 200;
    private static final float FAST = 5;
    /** A step of the wheel, as a factor. */
    private static final float SPEED_STEP = 1.1f;
    /** How far behind the eyes a first-person view starts, as vanilla's third person is. */
    private static final double BACK_OFF = 4;
    /** Short of a wall behind, so the first frame is not inside it. */
    private static final double WALL_GAP = 0.2;
    /** The Scene's: never straight up or down, where turning about up spins. */
    private static final float MAX_PITCH = 89.5f;
    /** A stalled frame is worth at most this much flight. */
    private static final float MAX_STEP_SECONDS = 0.1f;
    /** How far from a box framed it is, by its radius over the view's half height, and never nearer than this. */
    private static final double FRAME_RADII = 2;

    private static final double FRAME_NEAREST = 3;
    private static final long GLIDE_NANOS = 250_000_000L;
    /** How long a trip kept through ({@link #keepThroughTrip}) is waited for before it is given up. */
    private static final long TRIP_NANOS = 15_000_000_000L;

    @Nullable
    private static Marker eye;

    @Nullable
    private static BooleanSupplier wanted;

    @Nullable
    private static Entity before;

    @Nullable
    private static CameraType beforeType;

    private static final WeakReference<Entity> NO_ONE = new WeakReference<>(null);
    /**
     * Cut to, its eyes to be set once more at the camera's next setup. Weakly: a logout cuts back to the player and
     * leaves no setup to let go of it — held, it would keep the whole old level.
     */
    private static WeakReference<Entity> settling = NO_ONE;

    private static Vec3 at = Vec3.ZERO;
    private static float yaw;
    private static float pitch;
    private static float speed = DEFAULT_SPEED;
    private static long flownAt;
    /** Where a framing glides from and to, and since when; null when not gliding. */
    @Nullable
    private static Vec3 glideTo;

    private static Vec3 glideFrom = Vec3.ZERO;
    private static long glideStart;

    /** Vanilla's: a still player's position is sent again every this many ticks. */
    private static final int POSITION_REMINDER_TICKS = 20;
    /** Vanilla's: moved further than this (squared), the position is sent at once. */
    private static final double MOVED_SQR = 2.0E-4 * 2.0E-4;

    /** The player's position last sent while the camera is off them; null to send it at once. */
    @Nullable
    private static Vec3 playerSaidAt;

    private static int sinceSaid;

    /** When the trip kept through ({@link #keepThroughTrip}) is given up; 0 for none. */
    private static long tripUntil;
    /** That trip made: looking from the level arrived in until the editor that wants it is shown again. */
    private static boolean tripMade;

    private FreeCamera() {}

    public static boolean active() {
        return eye != null;
    }

    /**
     * Whether the flight is on and {@code by} was the last to {@link #enter} it. Several things fly the one camera (the
     * Game view's Edit Mode, a sequence's free view): check this before giving it up, so as not to end a flight someone
     * else has taken over.
     */
    public static boolean isWantedBy(BooleanSupplier by) {
        return eye != null && wanted == by;
    }

    public static float speed() {
        return speed;
    }

    /** Where it is: for tests. */
    public static Vec3 position() {
        return at;
    }

    public static float yaw() {
        return yaw;
    }

    public static float pitch() {
        return pitch;
    }

    /**
     * Off what the game looks through, where the camera is — a first person backed off behind the eyes — till {@code
     * stillWanted} says otherwise. Once on, only who wants it changes.
     */
    public static void enter(BooleanSupplier stillWanted) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        wanted = stillWanted;
        if (eye != null) {
            return;
        }
        Camera camera = minecraft.gameRenderer.getMainCamera();
        before = minecraft.getCameraEntity();
        beforeType = minecraft.options.getCameraType();
        glideTo = null;
        yaw = camera.getYRot();
        pitch = Mth.clamp(camera.getXRot(), -MAX_PITCH, MAX_PITCH);
        at = beforeType.isFirstPerson() ? backedOff(minecraft.level, camera.getPosition()) : camera.getPosition();
        eye = new Marker(EntityType.MARKER, minecraft.level);
        eye.moveTo(at.x, at.y, at.z, yaw, pitch);
        minecraft.options.setCameraType(CameraType.FIRST_PERSON);
        ESCameraDriver.viewThrough(eye);
        eyesAt(eye);
        playerSaidAt = null;
    }

    /**
     * A cut, not a glide: the camera eases its eye height towards the eyes of what it looks through, a tick at a
     * time — from the player's to a marker's nothing the view would sink a block and a half, and back it would rise
     * from the feet. Set again at the camera's next setup: till then it eases towards the one it last looked through,
     * and a tick in between undid half of it.
     */
    private static void eyesAt(Entity looked) {
        CameraAccessor camera =
                (CameraAccessor) Minecraft.getInstance().gameRenderer.getMainCamera();
        camera.entitystudio$setEyeHeight(looked.getEyeHeight());
        camera.entitystudio$setEyeHeightOld(looked.getEyeHeight());
        settling = new WeakReference<>(looked);
    }

    /**
     * Kept on through the trip now asked for, from a scene's edit level into its simulation or back (doc 65 §10.19):
     * Edit Mode still on, looking from the same place and the same way in the level arrived in, whatever the game shows
     * on the way. Given up if no trip is made in time.
     */
    public static void keepThroughTrip() {
        if (eye != null) {
            tripUntil = System.nanoTime() + TRIP_NANOS;
            tripMade = false;
        }
    }

    /** Ends the trip kept through, whether refused, overdue or done: {@code wanted} decides again. */
    public static void tripRefused() {
        tripUntil = 0;
        tripMade = false;
    }

    /** On a trip ({@link #keepThroughTrip}); one overdue is ended here. */
    public static boolean onTrip() {
        if (tripUntil != 0 && System.nanoTime() - tripUntil >= 0) {
            tripRefused();
        }
        return eye != null && tripUntil != 0;
    }

    /** The perspective given back on exit: the one found on entry, or set since. */
    @Nullable
    public static CameraType perspectiveAfter() {
        return beforeType;
    }

    /** For a simulation started or ended with Edit Mode kept on: the perspective to give back on exit. */
    public static void setPerspectiveAfter(CameraType type) {
        if (eye != null) {
            beforeType = type;
        }
    }

    /** Back to what was looked through, as it was looked through; the player if that is gone. */
    public static void exit() {
        Marker was = eye;
        if (was == null) {
            return;
        }
        eye = null;
        wanted = null;
        tripUntil = 0;
        tripMade = false;
        Minecraft minecraft = Minecraft.getInstance();
        // the game may have taken the camera itself: a respawn looks through the new player
        if (minecraft.getCameraEntity() == was) {
            ESCameraDriver.viewThrough(
                    before != null && before.isAlive() && before.level() == minecraft.level ? before : null);
        }
        if (minecraft.getCameraEntity() != null) {
            eyesAt(minecraft.getCameraEntity());
        }
        if (beforeType != null) {
            minecraft.options.setCameraType(beforeType);
        }
        before = null;
        beforeType = null;
    }

    /**
     * Places and turns the camera at once, cancelling any glide: for taking over exactly where another camera is
     * (flying on from a sequence's shot). Only while on.
     */
    public static void put(Vec3 position, float toYaw, float toPitch) {
        if (eye == null) {
            return;
        }
        glideTo = null;
        at = position;
        yaw = Mth.wrapDegrees(toYaw);
        pitch = Mth.clamp(toPitch, -MAX_PITCH, MAX_PITCH);
    }

    /** By the pointer's move, a degree a pixel as the Scene turns. */
    public static void turn(double dx, double dy) {
        yaw = Mth.wrapDegrees(yaw + (float) dx);
        pitch = Mth.clamp(pitch + (float) dy, -MAX_PITCH, MAX_PITCH);
    }

    /** The right button down: what the next {@link #fly} measures from, a framing's glide stopped where it is. */
    public static void startFlying() {
        flownAt = 0;
        glideTo = null;
    }

    /**
     * Unreal's F: {@code box} framed, looked at as the camera looks now, from far enough off for it to fill about half the
     * picture's height — glided to, as Unreal's is. Only while on.
     */
    public static void frame(AABB box) {
        if (eye == null) {
            return;
        }
        double radius = Math.sqrt(box.getXsize() * box.getXsize()
                        + box.getYsize() * box.getYsize()
                        + box.getZsize() * box.getZsize())
                / 2;
        double distance = Math.max(FRAME_NEAREST, FRAME_RADII * radius / GameSelection.viewHalfHeight(1f));
        glideFrom = at;
        glideTo =
                box.getCenter().subtract(Vec3.directionFromRotation(pitch, yaw).scale(distance));
        glideStart = Util.getNanos();
    }

    /** Whether a framing is still on its way: for tests. */
    public static boolean gliding() {
        return glideTo != null;
    }

    /** Once a frame while the right button is held: the Scene's keys, along where it looks and the picture's up. */
    public static void fly(
            boolean forward, boolean back, boolean left, boolean right, boolean up, boolean down, boolean fast) {
        glideTo = null;
        long now = Util.getNanos(); // the game's clock, which a video recording steps per frame
        float seconds = flownAt == 0 ? 0 : Math.min((now - flownAt) / 1e9f, MAX_STEP_SECONDS);
        flownAt = now;
        Vec3 look = Vec3.directionFromRotation(pitch, yaw);
        Vec3 side = look.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 lift = side.cross(look).normalize();
        Vec3 move = Vec3.ZERO;
        if (forward != back) {
            move = move.add(forward ? look : look.reverse());
        }
        if (left != right) {
            move = move.add(right ? side : side.reverse());
        }
        if (up != down) {
            move = move.add(up ? lift : lift.reverse());
        }
        at = at.add(move.scale(speed * (fast ? FAST : 1) * seconds));
    }

    public static void changeSpeed(double steps) {
        if (steps != 0) {
            speed = Mth.clamp(steps > 0 ? speed * SPEED_STEP : speed / SPEED_STEP, MIN_SPEED, MAX_SPEED);
        }
    }

    private static Vec3 backedOff(Level level, Vec3 eyes) {
        Vec3 look = Vec3.directionFromRotation(pitch, yaw);
        Vec3 to = eyes.subtract(look.scale(BACK_OFF));
        HitResult wall = level.clip(
                new ClipContext(eyes, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, CollisionContext.empty()));
        return wall.getType() == HitResult.Type.MISS
                ? to
                : Ships.inWorld(level, wall.getLocation()).add(look.scale(WALL_GAP));
    }

    private static boolean lookingThrough() {
        return eye != null && Minecraft.getInstance().getCameraEntity() == eye;
    }

    /** Put where it is for each frame, and turned: a marker's eyes are at its feet. */
    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Camera camera = event.getCamera();
        if (camera != Minecraft.getInstance().gameRenderer.getMainCamera()) {
            return;
        }
        Entity cut = settling.get();
        if (cut != null) {
            if (camera.getEntity() == cut) {
                eyesAt(cut);
            }
            settling = NO_ONE;
        }
        if (eye == null || camera.getEntity() != eye) {
            return;
        }
        Vec3 to = glideTo;
        if (to != null) {
            double t = (Util.getNanos() - glideStart) / (double) GLIDE_NANOS;
            if (t >= 1) {
                at = to;
                glideTo = null;
            } else {
                at = glideFrom.lerp(to, t * t * (3 - 2 * t));
            }
        }
        eye.setPos(at.x, at.y, at.z);
        eye.xo = eye.getX();
        eye.yo = eye.getY();
        eye.zo = eye.getZ();
        event.setYaw(yaw);
        event.setPitch(pitch);
        event.setRoll(0);
    }

    /**
     * Given up when not wanted, or when the game has looked elsewhere or left the level it was made in. A simulation's end
     * and a logout give it up first themselves ({@code ClientSimulation}), before putting the player's perspective back.
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (onTrip()) {
            if (minecraft.level != null && minecraft.player != null && minecraft.level != eye.level()) {
                arrive(minecraft);
            }
            // the trip ends once the editor put away for it is shown again and still wants the camera
            if (tripMade && minecraft.getCameraEntity() == eye && wanted != null && wanted.getAsBoolean()) {
                tripRefused();
            }
        } else if (eye != null
                && (wanted == null
                        || !wanted.getAsBoolean()
                        || minecraft.level != eye.level()
                        || minecraft.getCameraEntity() != eye)) {
            exit();
        }
        if (lookingThrough() && minecraft.player != null && minecraft.player.level() == eye.level()) {
            sayWhereThePlayerIs(minecraft.player);
        }
    }

    /**
     * Sends the player's position while the camera is off them, as vanilla does only for the player it looks through
     * ({@code LocalPlayer.sendPosition}). Only on hearing it does the server pair a still player with the entities of
     * chunks sent after they arrived: entering a level with the camera already off them, none would ever be sent. It
     * also keeps a falling player where the server has them.
     */
    private static void sayWhereThePlayerIs(LocalPlayer player) {
        if (player.isPassenger()) {
            return;
        }
        Vec3 at = player.position();
        if (playerSaidAt == null
                || at.distanceToSqr(playerSaidAt) > MOVED_SQR
                || ++sinceSaid >= POSITION_REMINDER_TICKS) {
            player.connection.send(new ServerboundMovePlayerPacket.Pos(at.x, at.y, at.z, player.onGround()));
            playerSaidAt = at;
            sinceSaid = 0;
        }
    }

    /** The trip made: a new eye in the level arrived in where the last one was; exit returns to the arrived player. */
    private static void arrive(Minecraft minecraft) {
        Marker next = new Marker(EntityType.MARKER, minecraft.level);
        next.moveTo(at.x, at.y, at.z, yaw, pitch);
        eye = next;
        before = minecraft.player;
        minecraft.options.setCameraType(CameraType.FIRST_PERSON);
        ESCameraDriver.viewThrough(next);
        eyesAt(next);
        tripMade = true;
        // a player new to the level: position sent at once
        playerSaidAt = null;
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (lookingThrough()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderHighlight(RenderHighlightEvent.Block event) {
        if (lookingThrough()) {
            event.setCanceled(true);
        }
    }

    /** Nor the overlays on the player's eyes (fire, water, the block their head is in): the view is not from there. */
    @SubscribeEvent
    public static void onRenderScreenEffect(RenderBlockScreenEffectEvent event) {
        if (lookingThrough()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (lookingThrough() && event.getName().equals(VanillaGuiLayers.CROSSHAIR)) {
            event.setCanceled(true);
        }
    }
}
