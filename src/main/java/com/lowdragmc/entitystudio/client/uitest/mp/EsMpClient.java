package com.lowdragmc.entitystudio.client.uitest.mp;

import com.lowdragmc.entitystudio.client.camera.ViewScreen;
import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.client.prefab.HUDs;
import com.lowdragmc.entitystudio.client.prefab.UIProviders;
import com.lowdragmc.entitystudio.client.runtime.ClientLocalPrefabs;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.client.sequence.SequenceEye;
import com.lowdragmc.entitystudio.client.uitest.DrawnBody;
import com.lowdragmc.entitystudio.client.uitest.EsUiTest;
import com.lowdragmc.entitystudio.client.uitest.HUDScenario;
import com.lowdragmc.entitystudio.client.uitest.HeldKeys;
import com.lowdragmc.entitystudio.client.uitest.WorldUIPixels;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.target.PlayerViewPoints;
import com.lowdragmc.entitystudio.runtime.ability.target.TraceTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.WorldReticleComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.PhysicsBodyTarget;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>Everything a multi-process scenario needs from a client, behind one class name.</b>
 *
 * <p>The dist rule: {@code define()} runs in the <b>dedicated-server</b> process too, so a scenario
 * class must stay loadable there, and a method or field descriptor naming a client-only type is
 * resolved when the class links. {@code TestContext} itself is fine — LDLib2's own harness passes it
 * through erased {@code Consumer}s that every dist loads — but {@code LocalPlayer},
 * {@code ClientLevel} and {@code Input} are not, and a scenario that mentions any of them in a
 * helper signature crashes a live {@code runMpTest} rather than failing a check.
 *
 * <p>So they are all in here, in a package the dedicated server never has a reason to load, named
 * only from inside step bodies. This is the same structural split the rest of the project uses in
 * place of {@code @OnlyIn}: a class is client-side or it is not, and which one is a fact about where
 * it lives.
 */
public final class EsMpClient {
    private EsMpClient() {}

    // ---- who is who ----

    /**
     * A player this client holds, by username.
     *
     * <p>By name and not by "the one that is not me": a run with three clients in it makes that
     * ambiguous, and a test that is right by luck stops being right the moment a role is added.
     */
    @Nullable
    public static Player playerNamed(TestContext ctx, String username) {
        var level = ctx.mc().level;
        if (level == null) {
            return null;
        }
        for (var player : level.players()) {
            if (username.equals(player.getGameProfile().getName())) {
                return player;
            }
        }
        return null;
    }

    // ---- the three copies of a script ----

    /** The script component on this client's copy of a player's tree, or null. */
    @Nullable
    public static ScriptComponent scriptOf(TestContext ctx, String username) {
        Player player = playerNamed(ctx, username);
        return player == null ? null : ESEntityRuntime.find(player, ScriptComponent.class);
    }

    /** A variable of that script, or null before its runner resolved or its entries ran. */
    @Nullable
    public static Object scriptVariable(TestContext ctx, String username, String name) {
        var script = scriptOf(ctx, username);
        var runner = script == null ? null : script.runner();
        return runner == null ? null : runner.variable(name);
    }

    // ---- the three copies of a mover ----

    /** This client's own player's mover — the driving client asking about itself. */
    @Nullable
    public static MovementComponent ownMover(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? null : ESEntityRuntime.drivingMover(player);
    }

    /** Where this client has its own player. */
    public static Vector3d ownPosition(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? new Vector3d(Double.NaN) : new Vector3d(player.getX(), player.getY(), player.getZ());
    }

    /** Where this client has its replica of the synced body named {@code name}, or {@code null} for none. */
    @Nullable
    public static Vector3d replicaPosition(TestContext ctx, String name) {
        var replica = replicaNamed(ctx, name);
        return replica == null ? null : replica.position(new Vector3d());
    }

    /** How often this client's physics has run again from the server's word (doc 61 §3.9); -1 with no physics. */
    public static int physicsRunsAgain(TestContext ctx) {
        var physics = ctx.mc().level == null ? null : LevelPhysics.existing(ctx.mc().level);
        return physics == null ? -1 : physics.rewind().resimulations();
    }

    /** This client's replica of the synced body named {@code name}, or {@code null} for none. */
    @Nullable
    public static Body replicaNamed(TestContext ctx, String name) {
        var physics = ctx.mc().level == null ? null : LevelPhysics.existing(ctx.mc().level);
        return physics == null
                ? null
                : physics.sync().replicas().stream()
                        .filter(body -> body.isValid() && name.equals(body.name()))
                        .findFirst()
                        .orElse(null);
    }

    /** The mover on this client's copy of somebody else — a watching client asking about them. */
    @Nullable
    public static MovementComponent moverOf(TestContext ctx, String username) {
        Player player = playerNamed(ctx, username);
        return player == null ? null : ESEntityRuntime.drivingMover(player);
    }

    /** This client's copy of the entity numbered {@code id}, or null. */
    @Nullable
    public static Entity entityHere(TestContext ctx, int id) {
        return ctx.mc().level == null ? null : ctx.mc().level.getEntity(id);
    }

    /** This client's copy of the entity given this custom name, or null. */
    @Nullable
    public static Entity entityNamed(TestContext ctx, String name) {
        if (ctx.mc().level != null) {
            for (Entity entity : ctx.mc().level.entitiesForRendering()) {
                if (entity.hasCustomName() && name.equals(entity.getCustomName().getString())) {
                    return entity;
                }
            }
        }
        return null;
    }

    /** Whether this client's player is in {@code dimension}. */
    public static boolean isIn(TestContext ctx, ResourceKey<Level> dimension) {
        return ctx.mc().player != null
                && ctx.mc().level != null
                && ctx.mc().level.dimension() == dimension;
    }

    /** This client's level's physics, or null before it has any. */
    @Nullable
    public static LevelPhysics physicsHere(TestContext ctx) {
        return ctx.mc().level == null ? null : LevelPhysics.existing(ctx.mc().level);
    }

    /** This client's own player's controller — the one whose locks gate what this machine sends. */
    @Nullable
    public static ControllerComponent ownController(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? null : ESEntityRuntime.drivingController(player);
    }

    /** The controller on this client's copy of somebody else. */
    @Nullable
    public static ControllerComponent controllerOf(TestContext ctx, String username) {
        Player player = playerNamed(ctx, username);
        return player == null ? null : ESEntityRuntime.drivingController(player);
    }

    /**
     * The angle this client would <b>draw</b> {@code username} at, or NaN if it does not have them.
     *
     * <p>{@code yBodyRot} rather than the mover's own number on purpose: this is what
     * {@code LivingEntityRenderer} turns the model by, and the whole point of the orientation
     * milestone is that the two cannot drift apart. Asking the mover twice would prove nothing.
     */
    public static float drawnBodyYaw(TestContext ctx, String username) {
        Player player = playerNamed(ctx, username);
        return player == null ? Float.NaN : player.yBodyRot;
    }

    // ---- the keyboard ----

    /**
     * This client's own player, as a {@code Player}: a scenario class is loaded by the dedicated server too, and one
     * that hands a {@code LocalPlayer} to anything taking a {@code Player} has the verifier load the client class there.
     */
    @Nullable
    public static Player self(TestContext ctx) {
        return ctx.mc().player;
    }

    /** Holds shift — what gets a rider off what it rides. */
    public static void holdSneak(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            HeldKeys.descend(player);
        }
    }

    /** Holds A — the key that makes the body angle and the look angle two different numbers. */
    public static void holdLeft(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            HeldKeys.left(player);
        }
    }

    /** Holds D. */
    public static void holdRight(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            HeldKeys.right(player);
        }
    }

    /** {@code press} as the next frame starts, all its keys going down in that frame — see {@link HeldKeys#atNextFrame}. */
    public static void atNextFrame(Runnable press) {
        HeldKeys.atNextFrame(press);
    }

    /** Holds W. */
    public static void holdForward(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            HeldKeys.forward(player);
        }
    }

    /** Whether W is held as the actions read it — so a body standing still was asked to walk. */
    public static boolean forwardHeld(TestContext ctx) {
        return ClientKeys.sample(KeySpec.vanilla("key.forward")).value().magnitude() > 0.5f;
    }

    /** Holds W and a raw key together — the example's roll is V tapped while walking. */
    public static void holdForwardAnd(TestContext ctx, String inputConstantsName) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            HeldKeys.forwardAnd(player, inputConstantsName);
        }
    }

    /** Holds W and space, and a raw key with them. */
    public static void holdForwardJumpAnd(TestContext ctx, String inputConstantsName) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            HeldKeys.forwardJumpAnd(player, inputConstantsName);
        }
    }

    /** Holds space — the jump, through the keyboard, which is the one path that reaches both ends. */
    public static void holdJump(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            HeldKeys.jump(player);
        }
    }

    /** Holds a raw key by its {@code InputConstants} name — {@code key.mouse.left} for the attack. */
    public static void hold(TestContext ctx, String inputConstantsName) {
        HeldKeys.raw(inputConstantsName);
    }

    /** Gives the keyboard back. Safe to call when nothing was held. */
    public static void release(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            HeldKeys.release(player);
        }
    }

    // ---- the camera ----

    /**
     * Turns this client's player to look at another one, so a screenshot is of the subject rather
     * than of the sky.
     *
     * <p>Set on the client only, and not sent: this is a camera for a picture. Teleporting the
     * viewer through the server to get the same effect would put a position correction in the middle
     * of a scenario measuring positions.
     */
    public static void lookAt(TestContext ctx, String username) {
        LocalPlayer viewer = ctx.mc().player;
        Player target = playerNamed(ctx, username);
        if (viewer == null || target == null) {
            return;
        }
        double dx = target.getX() - viewer.getX();
        double dy = (target.getY() + target.getEyeHeight()) - (viewer.getY() + viewer.getEyeHeight());
        double dz = target.getZ() - viewer.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        viewer.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
        viewer.setXRot((float) -Math.toDegrees(Math.atan2(dy, flat)));
        viewer.setYHeadRot(viewer.getYRot());
        viewer.yBodyRot = viewer.getYRot();
    }

    /**
     * Turns this client's eyes to look at a point in the world — the crosshair too in first person; behind a shoulder
     * camera the crosshair is off the eyes' line, and {@link #aimCrosshairAt} is what puts it on the point.
     *
     * <p>⚠️ <b>Here rather than in the scenario</b>, and that is not tidiness. A dedicated server
     * scans every {@code MPScenario} class to register it, and a scenario whose bytecode names
     * {@code LocalPlayer} cannot be loaded there at all — {@code "Attempted to load class
     * net/minecraft/client/player/LocalPlayer for invalid dist DEDICATED_SERVER"}, after which the
     * server silently runs one scenario fewer and its half of the run never happens. Client-only
     * verbs live in this class, which no server ever scans.
     */
    public static void lookAtPoint(TestContext ctx, double x, double y, double z) {
        LocalPlayer viewer = ctx.mc().player;
        if (viewer == null) {
            return;
        }
        var eye = viewer.getEyePosition();
        double dx = x - eye.x;
        double dy = y - eye.y;
        double dz = z - eye.z;
        double flat = Math.sqrt(dx * dx + dz * dz);
        viewer.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
        viewer.setXRot((float) -Math.toDegrees(Math.atan2(dy, flat)));
        viewer.setYHeadRot(viewer.getYRot());
        viewer.yBodyRot = viewer.getYRot();
        // so the pick uses the new angles on this very frame rather than interpolating from the old
        viewer.setOldPosAndRot();
    }

    /**
     * Turns this client's view so the crosshair — the middle of the picture, along the camera's centre ray as this
     * client last drew it ({@code PlayerViewPoints}) — passes through a point, as a player puts it on a spot. Behind a
     * shoulder camera that is not the look {@link #lookAtPoint} gives, and the camera swings round with the view, so the
     * look is solved a few times over. With no camera of ours, or in first person, the crosshair is the eyes' line.
     *
     * @return how far the crosshair's line passed from the point before this turn, blocks: the camera follows a frame
     *         later, so a wait asks again until this is small
     */
    public static double aimCrosshairAt(TestContext ctx, double x, double y, double z) {
        LocalPlayer viewer = ctx.mc().player;
        if (viewer == null) {
            return Double.POSITIVE_INFINITY;
        }
        Vec3 point = new Vec3(x, y, z);
        Vec3 eyes = viewer.getEyePosition();
        PlayerViewPoints.LocalCamera camera = PlayerViewPoints.localCamera();
        float yaw = viewer.getYRot();
        float pitch = viewer.getXRot();
        double missed = miss(PlayerViewPoints.at(eyes, yaw, pitch, camera), point);
        for (int i = 0; i < 8; i++) {
            PlayerViewPoints.ViewPoint view = PlayerViewPoints.at(eyes, yaw, pitch, camera);
            Vec3 wanted = point.subtract(view.origin());
            yaw += Mth.wrapDegrees(yawOf(wanted) - yawOf(view.direction()));
            pitch = Mth.clamp(pitch + pitchOf(wanted) - pitchOf(view.direction()), -90f, 90f);
        }
        viewer.setYRot(yaw);
        viewer.setXRot(pitch);
        viewer.setYHeadRot(yaw);
        viewer.yBodyRot = yaw;
        viewer.setOldPosAndRot();
        return missed;
    }

    /** How far {@code view}'s line passes from {@code point}, blocks — from its origin when the point is behind it. */
    public static double miss(PlayerViewPoints.ViewPoint view, Vec3 point) {
        Vec3 to = point.subtract(view.origin());
        double along = to.dot(view.direction());
        return along <= 0
                ? to.length()
                : to.subtract(view.direction().scale(along)).length();
    }

    /** Minecraft's degrees for a direction, as {@link #lookAtPoint} works them out. */
    private static float yawOf(Vec3 direction) {
        return (float) (Math.toDegrees(Math.atan2(direction.z, direction.x)) - 90.0);
    }

    private static float pitchOf(Vec3 direction) {
        return (float) -Math.toDegrees(
                Math.atan2(direction.y, Math.sqrt(direction.x * direction.x + direction.z * direction.z)));
    }

    /**
     * Cancels whatever this client's own player is running — an aim left up, a hold not let go — so a scenario that
     * stopped half-way does not hand the next one a player still targeting. A predicted run's cancel is told to the
     * server, as any is.
     */
    public static void cancelOwnAbilities(TestContext ctx) {
        var system = AbilitySystems.of(ctx.mc().player);
        if (system != null) {
            system.cancelAllAbilities(null);
        }
    }

    /**
     * Sweeps this client's view by {@code degrees}, the way a hand on a mouse would.
     *
     * <p>⚠️ The <b>look</b> only. The body angle is the mover's to decide — it writes it every tick
     * in {@code applyOrientation} — so setting that here would be overwritten within a tick and
     * would prove nothing. What a player actually controls is this, and the mover reads it as the
     * control rotation that the movement intent is measured against.
     *
     * @return the yaw it now holds, so a caller can log where the sweep got to
     */
    public static float turnViewBy(TestContext ctx, float degrees) {
        LocalPlayer viewer = ctx.mc().player;
        if (viewer == null) {
            return Float.NaN;
        }
        viewer.setYRot(viewer.getYRot() + degrees);
        viewer.setYHeadRot(viewer.getYRot());
        return viewer.getYRot();
    }

    /** What this client's crosshair is on, or null — the real {@code GameRenderer.pick} answer. */
    @Nullable
    public static Entity crosshairEntity(TestContext ctx) {
        var hit = ctx.mc().hitResult;
        return hit instanceof EntityHitResult entityHit ? entityHit.getEntity() : null;
    }

    /**
     * Swings at whatever the crosshair is on; answers what that was.
     *
     * <p>The real path a click takes: the target came from this client's own pick, and what leaves
     * the machine is an interact packet naming it — which the server then re-checks for reach.
     */
    @Nullable
    public static Entity attackCrosshairTarget(TestContext ctx) {
        Entity target = crosshairEntity(ctx);
        if (target != null) {
            ctx.mc().gameMode.attack(ctx.mc().player, target);
            ctx.mc().player.swing(InteractionHand.MAIN_HAND);
        }
        return target;
    }

    /**
     * Uses what is in the main hand — a right-click, through the real path.
     *
     * <p>{@code MultiPlayerGameMode.useItem} is what a held click reaches, and it does both halves:
     * the {@code ServerboundUseItemPacket} goes out and the item's own client-side use runs. A
     * scenario that only spawned a projectile on the server would be testing the server twice.
     */
    public static String useHeldItem(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player == null) {
            return "no player";
        }
        var hand = InteractionHand.MAIN_HAND;
        var held = player.getItemInHand(hand);
        var result = ctx.mc().gameMode.useItem(player, hand);
        return "held=" + held + " slot=" + player.getInventory().selected + " result=" + result + " mode="
                + ctx.mc().gameMode.getPlayerMode();
    }

    /**
     * Where <b>this client's own copy</b> of another player's first collider is, or null.
     *
     * <p>⚠️ The client's copy, which is the point: a collider is placed independently on each
     * machine, from that machine's own idea of where the body is and what pose it is in. Comparing
     * this against the server's answer is the only way to find out whether the two ever disagree —
     * and if they do, a player aims at a volume the server does not have there.
     */
    @Nullable
    public static Vec3 colliderPosition(TestContext ctx, String username) {
        Player who = playerNamed(ctx, username);
        if (who == null) {
            return null;
        }
        var runtime = ESEntityRuntime.of(who);
        if (runtime == null) {
            return null;
        }
        List<ColliderComponent> found = new ArrayList<>();
        for (var tree : runtime.all()) {
            tree.root().getComponentsInChildren(ColliderComponent.class, found);
        }
        return found.isEmpty() ? null : found.get(0).worldPositionAbsolute();
    }

    /**
     * Puts this client behind its own body.
     *
     * <p>Not a nicety. Minecraft does not draw the local player at all in first person, and neither
     * does {@code ESMountRenderer} — {@code ESFrameDriver} only runs where there are frames, which is
     * {@code drawMounts}, so a first-person driver's own tree does not even advance. A screenshot
     * taken from a driving client in first person is a picture of the ground with a hand in it, and
     * it goes into the report looking like evidence.
     */
    public static void thirdPerson(TestContext ctx) {
        ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK);
    }

    public static void firstPerson(TestContext ctx) {
        ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
    }

    // ---- the mount, separately from the tree built out of it ----

    /**
     * How many prefabs {@code username} <b>declares</b>, as this client was told.
     *
     * <p>Deliberately separate from {@link #hasInstance}: a mount is entity data and replicates
     * whether or not this side can resolve the prefab it names, so "the attachment arrived" and "a
     * tree was built" are two different questions with two different fixes. Asked together they are
     * indistinguishable — both present as the watcher seeing nothing.
     */
    public static int mountCount(TestContext ctx, String username) {
        Player player = playerNamed(ctx, username);
        return player == null ? -1 : IESEntity.of(player).esMounts().size();
    }

    /**
     * The World UI in the tree this client built for one of {@code username}'s mounts, or null.
     *
     * <p>The component type is common, so it is safe in a signature; what is client-only is
     * {@code ESEntityRuntime}'s client half, which is only reached from here.
     */
    @Nullable
    public static WorldUIComponent worldUiOf(TestContext ctx, String username, String mountId) {
        Player player = playerNamed(ctx, username);
        var tree = player == null ? null : ESEntityRuntime.instance(player, mountId);
        return tree == null ? null : tree.root().getComponentInChildren(WorldUIComponent.class);
    }

    /** The world-UI scenarios' own bar-red counter, on this client's last frame. */
    public static int barRedOnScreen(TestContext ctx) {
        return WorldUIPixels.countBarRed(ctx);
    }

    /** The HUD on one of {@code username}'s mounts, on this client's copy of it — null until the mount arrives. */
    @Nullable
    public static HUDComponent hudOf(TestContext ctx, String username, String mountId) {
        Player player = playerNamed(ctx, username);
        var tree = player == null ? null : ESEntityRuntime.instance(player, mountId);
        return tree == null ? null : tree.root().getComponentInChildren(HUDComponent.class);
    }

    /** How many HUD interfaces this client has built. */
    public static int hudInterfaces() {
        return HUDs.liveCount();
    }

    /** The HUD panel {@code es_mp_hud} shows under {@code id}: flat magenta at the screen's top left. */
    public static void registerHudPanel(ResourceLocation id) {
        UIProviders.register(id, component -> HUDScenario.panel(10, 10, 60, 40, 0xFFFF00FF));
    }

    /**
     * Pixels of that panel on this client's last frame. Exact magenta, give or take rounding: a missing texture's is
     * 0xF800F8 and must not count.
     */
    public static int hudPanelOnScreen(TestContext ctx) {
        return EsUiTest.countPixelsOnScreen(0xFF00FF, 2);
    }

    /** Shows or hides the GUI: the harness runs with it hidden, and a HUD is part of it. */
    public static void showGui(TestContext ctx, boolean shown) {
        ctx.mc().options.hideGui = !shown;
    }

    /** Whether this client actually built a tree for one of {@code username}'s mounts. */
    public static boolean hasInstance(TestContext ctx, String username, String mountId) {
        Player player = playerNamed(ctx, username);
        return player != null && ESEntityRuntime.instance(player, mountId) != null;
    }

    /**
     * How fast this client sees {@code username} moving, taken from the entity rather than from a
     * mover.
     *
     * <p>The only speed available when there is no tree — and the point of asking it that way is
     * that it stays available: an entity whose prefab this client does not have is still tracked,
     * still interpolated and still drawn, which is the half of the degradation contract that is easy
     * to assume and worth checking.
     */
    public static double observedSpeed(TestContext ctx, String username) {
        Player player = playerNamed(ctx, username);
        if (player == null) {
            return -1;
        }
        var delta = player.getDeltaMovement();
        return Math.hypot(delta.x, delta.z) * 20.0; // blocks per tick -> blocks per second
    }

    /**
     * Adds {@code read} to {@code into} at the end of every client tick, until the handle returned is run. A step's
     * check runs once a frame, and a slow frame runs several ticks: what one tick did is seen only from here.
     */
    public static <T> Runnable everyTick(TestContext ctx, Function<TestContext, T> read, List<T> into) {
        Consumer<ClientTickEvent.Post> listener = event -> into.add(read.apply(ctx));
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ClientTickEvent.Post.class, listener);
        return () -> NeoForge.EVENT_BUS.unregister(listener);
    }

    /**
     * As {@link #everyTick}, last of the tick's end: after the level's physics has stepped (MineBox3D steps a client's
     * at the tick's end too), where what follows the steps has been put.
     */
    public static <T> Runnable afterThePhysicsEveryTick(TestContext ctx, Function<TestContext, T> read, List<T> into) {
        Consumer<ClientTickEvent.Post> listener = event -> into.add(read.apply(ctx));
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, ClientTickEvent.Post.class, listener);
        return () -> NeoForge.EVENT_BUS.unregister(listener);
    }

    /** As {@link #everyTick}, as a tick starts: what the frames since the last one drew from and to. */
    public static <T> Runnable beforeEveryTick(TestContext ctx, Function<TestContext, T> read, List<T> into) {
        Consumer<ClientTickEvent.Pre> listener = event -> into.add(read.apply(ctx));
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, ClientTickEvent.Pre.class, listener);
        return () -> NeoForge.EVENT_BUS.unregister(listener);
    }

    /**
     * Where the frames since {@code entity}'s last tick drew it from and to: its old position and position as the
     * renderer lerps them, each with the visual offset the renderer adds then; then how often this client's physics
     * has run again. Null with no entity.
     */
    @Nullable
    public static double[] drawnBetween(TestContext ctx, @Nullable Entity entity) {
        if (entity == null) {
            return null;
        }
        Vec3 from = MoverVisualOffset.of(entity, 0);
        Vec3 to = MoverVisualOffset.of(entity, 1);
        return new double[] {
            entity.xOld + from.x,
            entity.yOld + from.y,
            entity.zOld + from.z,
            entity.getX() + to.x,
            entity.getY() + to.y,
            entity.getZ() + to.z,
            physicsRunsAgain(ctx)
        };
    }

    /** {@link #drawnBetween} this client's own player. */
    @Nullable
    public static double[] ownDrawnBetween(TestContext ctx) {
        return drawnBetween(ctx, ctx.mc().player);
    }

    /**
     * Over ticks read by {@link #drawnBetween} in turn, how far one started from where the one before had ended, at
     * most, across a run again as well (the visual offset carries its jump), and how many were compared, and of those
     * across a run again: {@code [most, compared, acrossARunAgain]}.
     */
    public static double[] drawnJumps(List<double[]> drawn) {
        double most = 0;
        int compared = 0, acrossARun = 0;
        for (int i = 1; i < drawn.size(); i++) {
            double[] before = drawn.get(i - 1);
            double[] now = drawn.get(i);
            if (before == null || now == null) {
                continue;
            }
            compared++;
            if (before[6] != now[6]) {
                acrossARun++;
            }
            most = Math.max(
                    most,
                    Math.sqrt(Mth.square(now[0] - before[3])
                            + Mth.square(now[1] - before[4])
                            + Mth.square(now[2] - before[5])));
        }
        return new double[] {most, compared, acrossARun};
    }

    /**
     * How far across this client has its own player from the body its mover moves it by in the physics; NaN while it
     * moves by none.
     */
    public static double ownBodyGap(TestContext ctx) {
        Vector3d at = ownBody(ctx);
        LocalPlayer player = ctx.mc().player;
        return at == null ? Double.NaN : Math.hypot(at.x - player.getX(), at.z - player.getZ());
    }

    /**
     * Every tick, what this client's own player read of its move once its mover ran ({@code x - xo}) against how far
     * the steps before had moved its body: {@code [readX, readZ, stepX, stepZ, runs again in the tick, runs again in the
     * tick before]}.
     */
    public static Runnable ownReadEveryTick(TestContext ctx, List<double[]> into) {
        // the body after the last two ticks' steps: [x, z, runs again so far], then the tick before's
        double[] steps = {Double.NaN, Double.NaN, 0, Double.NaN, Double.NaN, 0};
        Consumer<ClientTickEvent.Post> afterTheSteps = event -> {
            System.arraycopy(steps, 0, steps, 3, 3);
            Vector3d at = ownBody(ctx);
            steps[0] = at == null ? Double.NaN : at.x;
            steps[1] = at == null ? Double.NaN : at.z;
            steps[2] = physicsRunsAgain(ctx);
        };
        Consumer<EntityTickEvent.Post> afterItsTick = event -> {
            Entity player = event.getEntity();
            if (player != ctx.mc().player || Double.isNaN(steps[0]) || Double.isNaN(steps[3])) {
                return;
            }
            into.add(new double[] {
                player.getX() - player.xo,
                player.getZ() - player.zo,
                steps[0] - steps[3],
                steps[1] - steps[4],
                physicsRunsAgain(ctx) - steps[2],
                steps[2] - steps[5]
            });
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, ClientTickEvent.Post.class, afterTheSteps);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, EntityTickEvent.Post.class, afterItsTick);
        return () -> {
            NeoForge.EVENT_BUS.unregister(afterTheSteps);
            NeoForge.EVENT_BUS.unregister(afterItsTick);
        };
    }

    /** Where this client has the body its own player's mover moves it by in the physics; null while there is none. */
    @Nullable
    private static Vector3d ownBody(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        MovementComponent mover = ownMover(ctx);
        if (player == null
                || mover == null
                || !(mover.target() instanceof PhysicsBodyTarget physical)
                || !physical.isFor(player)) {
            return null;
        }
        return physical.body().position(new Vector3d());
    }

    /**
     * Whether this client has actually <b>drawn</b> {@code username}'s tree in the last
     * {@code withinMs}.
     *
     * <p>The one thing only the renderer can answer, and the only honest precondition for a
     * screenshot. Everything else a scenario can ask — the position, the mover's angle, the pose the
     * graph computed — is equally true of an entity nobody is looking at, so a check built on any of
     * it passes over a picture of an empty field.
     */
    public static boolean drawnRecently(TestContext ctx, String username, long withinMs) {
        Player player = playerNamed(ctx, username);
        var handle = player == null ? null : ESEntityRuntime.of(player);
        if (handle == null || handle.lastDrawnNanos() == 0) {
            return false;
        }
        return (Util.getNanos() - handle.lastDrawnNanos()) / 1_000_000L <= withinMs;
    }

    /**
     * How far this client's own player is from {@code username}, or NaN if it does not have them.
     *
     * <p>Worth logging next to any screenshot of somebody else: "the check passed and the picture is
     * empty" is otherwise a puzzle, and the answer is nearly always that the subject walked out of
     * frame while the checks were running.
     */
    public static double distanceTo(TestContext ctx, String username) {
        LocalPlayer viewer = ctx.mc().player;
        Player target = playerNamed(ctx, username);
        return viewer == null || target == null ? Double.NaN : viewer.distanceTo(target);
    }

    // ---- the animation graph, on somebody else's copy ----

    /**
     * A variable of {@code username}'s Animation Blueprint, <b>as this client evaluated it</b>, or
     * -1 when there is no graph.
     *
     * <p>"There is a model on the other screen" and "the graph is running on the other screen" are
     * different claims, and the first is easy to mistake for the second: a rig with no graph draws
     * perfectly happily in its bind pose. This is the first half of telling them apart — the Event
     * Graph writes {@code Speed} from the mover, so a non-zero value here means this client resolved
     * the blueprint, compiled it, ran it, and read its <i>own</i> {@code SIMULATED} mover to do so.
     */
    /**
     * The circle a named player's target actor has up on <b>this</b> client, or null — read off that body's
     * ability system, where its actor is listed. Only the aiming player's own client ever has one.
     */
    @Nullable
    public static WorldReticleComponent reticleOf(TestContext ctx, String username) {
        Player player = playerNamed(ctx, username);
        var system = player == null ? null : AbilitySystems.of(player);
        if (system == null) {
            return null;
        }
        for (var actor : system.spawnedTargetActors()) {
            if (actor instanceof TraceTargetActor trace
                    && trace.reticle() != null
                    && !trace.reticle().isDestroyed()) {
                return trace.reticle();
            }
        }
        return null;
    }

    /** How many prefabs stand in this client's world with no entity under them — a reticle is one. */
    public static int localPrefabs() {
        return ClientLocalPrefabs.live();
    }

    /** The blueprint component on a named player's tree, for anything that wants more than one value. */
    @Nullable
    public static AnimationBlueprintComponent blueprintOf(TestContext ctx, String username) {
        var player = playerNamed(ctx, username);
        return player == null ? null : EsUiTest.blueprintOf(player);
    }

    /** What plays here on the body {@code entity} wears, by asset, and none for one that is not here. */
    public static List<String> montagesOn(@Nullable Entity entity) {
        var blueprint = EsUiTest.blueprintOf(entity);
        return blueprint == null
                ? List.of()
                : blueprint.montages().instances().stream()
                        .filter(MontageInstance::isActive)
                        .map(instance -> instance.montage().name())
                        .toList();
    }

    /**
     * Where the upper half of what Minecraft draws of {@code entity} is, from over its feet, and in {@code y} how high
     * its top is ({@link DrawnBody}); null for one that is not here.
     */
    @Nullable
    public static Vector3f drawnTop(TestContext ctx, @Nullable Entity entity) {
        if (!(entity instanceof LivingEntity body)) {
            return null;
        }
        DrawnBody drawn = DrawnBody.of(ctx, body);
        return drawn.top().setComponent(1, drawn.highest());
    }

    public static float graphFloat(TestContext ctx, String username, String variable) {
        Player player = playerNamed(ctx, username);
        var blueprint = player == null ? null : EsUiTest.blueprintOf(player);
        var instance = blueprint == null ? null : blueprint.instance();
        if (instance == null) {
            return -1f;
        }
        int slot = instance.paramIndex(variable);
        return slot < 0 ? -1f : instance.getParam(slot);
    }

    /**
     * A fingerprint of the pose {@code username} is currently drawn in, or NaN when there is none.
     *
     * <p>The second half, and the one that cannot be faked by a variable being written: these are
     * the skinning matrices the shader is about to be handed. Two samples a moment apart that are
     * <b>equal</b> mean a body standing in one pose — which is exactly what "there is a model but no
     * animation" looks like, and what every other check in a scenario like this will happily pass
     * over.
     */
    public static double poseFingerprint(TestContext ctx, String username) {
        Player player = playerNamed(ctx, username);
        var renderer = player == null ? null : ESEntityRuntime.find(player, SkinnedMeshRendererComponent.class);
        var matrices = renderer == null ? null : renderer.boneMatrices();
        if (matrices == null || matrices.length == 0) {
            return Double.NaN;
        }
        double sum = 0;
        for (var matrix : matrices) {
            // the translation column is enough and is what actually moves; summing the whole matrix
            // would drown a swinging arm in a hundred unchanged rotation terms
            sum += matrix.m30() * 1.0 + matrix.m31() * 3.0 + matrix.m32() * 7.0;
        }
        return sum;
    }

    /**
     * Everything between "the server says it is moving" and "the graph says it is moving", in one
     * line, for when those two disagree.
     *
     * <p>The chain is: the server's mover state carries its velocity under a frame ->
     * {@code MovementComponent.presentReplicated} draws that frame into {@code MoveState.velocity} and
     * {@code Entity.getDeltaMovement} -> the Event Graph reads the mover -> the blend space reads the
     * variable. Four hand-offs, each of which reads as "standing still" when it fails, so a scenario
     * that only prints the last one has to guess.
     */
    public static String velocityChain(TestContext ctx, String username, String variable) {
        Player player = playerNamed(ctx, username);
        if (player == null) {
            return "no such player";
        }
        var delta = player.getDeltaMovement();
        MovementComponent mover = ESEntityRuntime.drivingMover(player);
        return "deltaMovement=" + delta + " (" + (Math.hypot(delta.x, delta.z) * 20) + " b/s)"
                + ", mover=" + (mover == null ? "none" : mover.horizontalSpeed() + " role=" + mover.role())
                + ", graph " + variable + "=" + graphFloat(ctx, username, variable);
    }

    /** Whether this client's copy of {@code username} carries something that draws geometry. */
    public static boolean hasSkinnedMesh(TestContext ctx, String username) {
        Player player = playerNamed(ctx, username);
        return player != null && ESEntityRuntime.find(player, SkinnedMeshRendererComponent.class) != null;
    }

    // ---- sequences ----

    /** The first playback in this client's level, or null. */
    @Nullable
    public static SequencePlayer sequence(TestContext ctx) {
        var level = ctx.mc().level;
        List<SequencePlayer> playing = level == null ? List.of() : Sequences.playing(level);
        return playing.isEmpty() ? null : playing.get(0);
    }

    public static boolean sequenceHasView(TestContext ctx) {
        return SequenceEye.isHeld();
    }

    /** Whether this client looks through its own player, and no sequence has taken its HUD. */
    public static boolean looksThroughItself(TestContext ctx) {
        return ctx.mc().getCameraEntity() == ctx.mc().player && !ViewScreen.isHudHidden();
    }
}
