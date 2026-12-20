package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.combat.LockOnView;
import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.client.input.ClientMouse;
import com.lowdragmc.entitystudio.client.input.ESInputRuntime;
import com.lowdragmc.entitystudio.runtime.ability.target.PlayerViewPoints;
import com.lowdragmc.entitystudio.runtime.combat.LockOnComponent;
import com.lowdragmc.entitystudio.runtime.combat.LockOnMarkers;
import com.lowdragmc.entitystudio.runtime.combat.LockOnRules;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * A target lock (doc 87 §17), on the player's own machine. Standing looking north at three pigs six blocks off — one
 * ahead, one either side — with {@code es:lock_on} worn: the Pick Block key locks the one ahead, the server is told,
 * the view turns onto it and the marker sits on it in the middle of the screen; a flick of the mouse to the right moves
 * the lock to the pig on the right; that pig killed, the lock hands over to the next; the next carried off past Lose
 * Distance, the lock lets go; locked again, under F1 no marker; with Steer View off and the view turned away, the edge
 * marker points to it from the left edge, from the bottom once it is behind, and from the top when it is ahead but
 * above the screen. In first person, as the server sets it: the edge marker only draws nothing on the screen and the
 * arrow off it; the marker only draws nothing off the screen and the marker on it; neither draws nothing; third person
 * keeps drawing the marker — the settings the server changes reach the player's machine. Walled off, the lock lets go
 * once out of sight long enough. A server script letting go, locking on and switching the lock off is followed here,
 * and switched off the lock key locks nothing until it is on again. Wearing a body whose controls turn the view from
 * the mouse, the lock holds that view
 * while it steers, so a mouse move short of a flick turns nothing, and gives it back when it lets go; the lock taken
 * off, nothing locked and the view given back.
 */
@LDLRegisterClient(
        name = "es_lock_on",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class LockOnScenario implements UIScenario {

    private static final KeySpec PICK_BLOCK = KeySpec.vanilla("key.pickItem");

    private static final String AHEAD = "es.lock_on.ahead";
    private static final String RIGHT = "es.lock_on.right";
    private static final String LEFT = "es.lock_on.left";
    private static final String MOBS = "es.lock_on.mobs";
    private static final String WALL = "es.lock_on.wall";

    private static final String BODY = "lock_on_body";

    private static final String YAW_BEFORE = "es.lock_on.yaw_before";

    /** The lock held on to across its switching off, both sides': a lookup finds only a running one. */
    private static final String HELD = "es.lock_on.held";

    private static final String SERVER_HELD = "es.lock_on.server_held";

    /** Vanilla's mouse units for fifteen degrees, past the default flick of ten. */
    private static final float FLICK = 15f / 0.15f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step(
                        "author a prefab that drives a player",
                        ctx -> ctx.log("prefab " + ctx.put(EsFixtures.PLAYER_PREFAB, EsFixtures.createPlayerPrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));
        s.setGameMode(GameType.SURVIVAL);
        s.step("GUI on", ctx -> ctx.mc().options.hideGui = false);
        s.server("look north, level, at noon", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 180f, 0f);
            command(sc, "time set noon");
        });
        EsUiTest.untilEntitiesTick(s, 8);
        s.server("three pigs six blocks ahead: in the middle, on the right (east) and on the left", sc -> {
            var player = sc.player();
            List<Entity> made = new ArrayList<>();
            sc.put(AHEAD, pig(sc, player.position().add(0, 0, -6), made).getId());
            sc.put(RIGHT, pig(sc, player.position().add(3, 0, -6), made).getId());
            sc.put(LEFT, pig(sc, player.position().add(-3, 0, -6), made).getId());
            sc.put(MOBS, made);
        });
        s.server("wear the lock", sc -> command(sc, "es mount @s lock_on es:lock_on additive"));
        s.timeoutMs(10_000).waitUntil("the lock is built here", ctx -> lock(ctx) != null);
        s.timeoutMs(10_000).waitUntil("and the pigs are here", ctx -> body(ctx, RIGHT) != null);
        s.step("look a little off to the left", ctx -> ctx.mc().player.setYRot(170f));
        s.server("the server lets a lost sight go quickly", sc -> serverLock(sc).setLostSightSeconds(0.5f));
        s.timeoutMs(5_000)
                .waitUntil("the player's machine is told", ctx -> lock(ctx).lostSightSeconds() == 0.5f);

        s.timeoutMs(5_000).waitUntil("the lock controls are pushed", ctx -> ESInputRuntime.get()
                .isPushed(BuiltinInputs.LOCK_ON_CONTROLS));
        s.step("press Pick Block", ctx -> ClientKeys.hold(PICK_BLOCK, 1f));
        s.frames(3);
        s.step("let go", ctx -> ClientKeys.hold(PICK_BLOCK, 0f));
        s.timeoutMs(5_000).waitUntil("the pig ahead is locked", ctx -> lockedIs(ctx, AHEAD));
        s.timeoutMs(5_000).waitForSync("the server is told", LockOnScenario::serverTarget, LockOnScenario::target);
        s.timeoutMs(5_000).waitUntil("the view turns onto it", ctx -> aimedAt(ctx, 1f));
        s.timeoutMs(5_000).waitUntil("the marker is on it, in the middle of the screen", ctx -> {
            int width = ctx.mc().getWindow().getGuiScaledWidth();
            int height = ctx.mc().getWindow().getGuiScaledHeight();
            ctx.log("marker at " + LockOnView.markerX() + ", " + LockOnView.markerY() + " of " + width + "x" + height);
            return LockOnView.markerDrawn()
                    && Math.abs(LockOnView.markerX() - width / 2f) < 3f
                    && Math.abs(LockOnView.markerY() - height / 2f) < 3f;
        });
        s.step("move the mouse a little the other way", ctx -> ClientMouse.offer(-FLICK / 5f, 0));
        s.frames(10);
        s.check("a slow turn does not switch", ctx -> lockedIs(ctx, AHEAD));
        s.timeoutMs(5_000).waitUntil("and the lock holds the view on it", ctx -> aimedAt(ctx, 1f));

        s.timeoutMs(5_000).waitUntil("a flick of the mouse right moves the lock to the pig on the right", ctx -> {
            if (!lockedIs(ctx, RIGHT)) {
                ClientMouse.offer(FLICK, 0);
                return false;
            }
            return true;
        });
        s.timeoutMs(5_000).waitForSync("the server is told", LockOnScenario::serverTarget, LockOnScenario::target);
        s.timeoutMs(5_000).waitUntil("and the view follows", ctx -> aimedAt(ctx, 1f));

        s.server("the pig on the right is killed", sc -> {
            Entity right = sc.level().getEntity(sc.<Integer>get(RIGHT));
            if (right != null) {
                right.kill();
            }
        });
        s.timeoutMs(5_000).waitUntil("the lock hands over to the pig ahead", ctx -> lockedIs(ctx, AHEAD));
        s.timeoutMs(5_000).waitForSync("the server is told", LockOnScenario::serverTarget, LockOnScenario::target);

        s.server("the pig ahead is carried thirty blocks off", sc -> {
            Entity ahead = sc.level().getEntity(sc.<Integer>get(AHEAD));
            if (ahead != null) {
                ahead.teleportTo(ahead.getX(), ahead.getY(), ahead.getZ() - 30);
            }
        });
        s.timeoutMs(5_000).waitUntil("past Lose Distance the lock lets go", ctx -> target(ctx) == -1);
        s.timeoutMs(5_000).waitForSync("the server is told", LockOnScenario::serverTarget, LockOnScenario::target);
        s.frames(3);
        s.check("and no marker is drawn", ctx -> !LockOnView.markerDrawn());

        s.step("press Pick Block again", ctx -> ClientKeys.hold(PICK_BLOCK, 1f));
        s.frames(3);
        s.step("let go", ctx -> ClientKeys.hold(PICK_BLOCK, 0f));
        s.timeoutMs(5_000).waitUntil("the pig left in view is locked", ctx -> lockedIs(ctx, LEFT));

        s.step("F1", ctx -> ctx.mc().options.hideGui = true);
        s.frames(3);
        s.check("hides the marker", ctx -> !LockOnView.markerDrawn());
        s.step("F1 again", ctx -> ctx.mc().options.hideGui = false);
        s.timeoutMs(2_000).waitUntil("and it is back", ctx -> LockOnView.markerDrawn());

        s.server("the server turns Steer View off", sc -> serverLock(sc).setSteerView(false));
        s.timeoutMs(5_000)
                .waitUntil("the player's machine is told", ctx -> !lock(ctx).steerView());
        s.step(
                "the view turned 120 degrees right of the pig",
                ctx -> ctx.mc().player.setYRot(ctx.mc().player.getYRot() + 120f));
        s.timeoutMs(2_000).waitUntil("the edge marker points left from the left edge, and the marker is gone", ctx -> {
            int width = ctx.mc().getWindow().getGuiScaledWidth();
            return LockOnView.edgeDrawn()
                    && !LockOnView.markerDrawn()
                    && LockOnView.edgeX() < width / 4f
                    && LockOnView.edgeAngle() < -45f
                    && LockOnView.edgeAngle() > -180f;
        });
        s.step(
                "turned all the way round",
                ctx -> ctx.mc().player.setYRot(ctx.mc().player.getYRot() + 60f));
        s.timeoutMs(2_000).waitUntil("behind, it is pointed at from the bottom", ctx -> {
            int height = ctx.mc().getWindow().getGuiScaledHeight();
            return LockOnView.edgeDrawn() && LockOnView.edgeY() > height * 0.6f;
        });
        s.step("faced back to it, looking down at the floor", ctx -> {
            ctx.mc().player.setYRot(ctx.mc().player.getYRot() - 180f);
            ctx.mc().player.setXRot(80f);
        });
        s.timeoutMs(2_000).waitUntil("in front but above the screen, it is pointed at from the top, upward", ctx -> {
            int height = ctx.mc().getWindow().getGuiScaledHeight();
            return LockOnView.edgeDrawn()
                    && !LockOnView.markerDrawn()
                    && LockOnView.edgeY() < height / 4f
                    && Math.abs(LockOnView.edgeAngle()) <= 22.5f;
        });
        s.check("still locked", ctx -> lockedIs(ctx, LEFT));
        s.step("F1", ctx -> ctx.mc().options.hideGui = true);
        s.frames(3);
        s.check("hides the edge marker too", ctx -> !LockOnView.edgeDrawn() && !LockOnView.markerDrawn());
        s.step("F1 again", ctx -> ctx.mc().options.hideGui = false);
        s.server("Steer View back on", sc -> serverLock(sc).setSteerView(true));
        s.timeoutMs(5_000).waitUntil("the view turns back onto it", ctx -> aimedAt(ctx, 1f));
        s.timeoutMs(2_000)
                .waitUntil(
                        "the marker is back and the edge marker gone",
                        ctx -> LockOnView.markerDrawn() && !LockOnView.edgeDrawn());

        s.step("first person", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.server("the server draws only the edge marker in first person", sc -> serverLock(sc)
                .setFirstPersonMarkers(LockOnMarkers.EDGE_MARKER));
        s.timeoutMs(5_000)
                .waitUntil(
                        "the player's machine is told",
                        ctx -> lock(ctx).getFirstPersonMarkers() == LockOnMarkers.EDGE_MARKER);
        s.frames(3);
        s.check(
                "on the screen in first person, neither is drawn, and the lock holds",
                ctx -> lockedIs(ctx, LEFT) && !LockOnView.markerDrawn() && !LockOnView.edgeDrawn());
        s.server("Steer View off again", sc -> serverLock(sc).setSteerView(false));
        s.timeoutMs(5_000)
                .waitUntil("the player's machine is told", ctx -> !lock(ctx).steerView());
        s.step(
                "the view turned 120 degrees right of the pig",
                ctx -> ctx.mc().player.setYRot(ctx.mc().player.getYRot() + 120f));
        s.timeoutMs(2_000)
                .waitUntil(
                        "off the screen, the edge marker is drawn",
                        ctx -> LockOnView.edgeDrawn() && !LockOnView.markerDrawn());
        s.server("the server draws only the marker in first person", sc -> serverLock(sc)
                .setFirstPersonMarkers(LockOnMarkers.MARKER));
        s.timeoutMs(5_000)
                .waitUntil(
                        "the player's machine is told",
                        ctx -> lock(ctx).getFirstPersonMarkers() == LockOnMarkers.MARKER);
        s.frames(3);
        s.check(
                "off the screen, nothing is drawn, and the lock holds",
                ctx -> lockedIs(ctx, LEFT) && !LockOnView.markerDrawn() && !LockOnView.edgeDrawn());
        s.step(
                "faced back to it",
                ctx -> ctx.mc().player.setYRot(ctx.mc().player.getYRot() - 120f));
        s.timeoutMs(2_000)
                .waitUntil(
                        "on the screen, the marker is drawn",
                        ctx -> LockOnView.markerDrawn() && !LockOnView.edgeDrawn());
        s.server("the server draws neither in first person", sc -> serverLock(sc)
                .setFirstPersonMarkers(LockOnMarkers.NONE));
        s.timeoutMs(5_000)
                .waitUntil(
                        "the player's machine is told", ctx -> lock(ctx).getFirstPersonMarkers() == LockOnMarkers.NONE);
        s.frames(3);
        s.check(
                "nothing is drawn, and the lock holds",
                ctx -> lockedIs(ctx, LEFT) && !LockOnView.markerDrawn() && !LockOnView.edgeDrawn());
        s.step("third person", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(2_000).waitUntil("third person still draws the marker", ctx -> LockOnView.markerDrawn());
        s.step("first person again", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.server("both drawn in first person again, and Steer View back on", sc -> {
            serverLock(sc).setFirstPersonMarkers(LockOnMarkers.BOTH);
            serverLock(sc).setSteerView(true);
        });
        s.timeoutMs(5_000)
                .waitUntil("and the marker is back", ctx -> lock(ctx).steerView() && LockOnView.markerDrawn());

        s.server("a wall between the player and the pig", sc -> {
            Entity left = sc.level().getEntity(sc.<Integer>get(LEFT));
            Vec3 eye = sc.player().getEyePosition();
            Vec3 middle = left.position().add(eye).scale(0.5);
            List<BlockPos> wall = new ArrayList<>();
            List<BlockState> was = new ArrayList<>();
            BlockPos centre = BlockPos.containing(middle);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos at = centre.offset(dx, dy, 0);
                    wall.add(at);
                    was.add(sc.level().getBlockState(at));
                    sc.level().setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
                }
            }
            sc.put(WALL, new Object[] {wall, was});
        });
        s.timeoutMs(5_000).waitUntil("out of sight long enough, the lock lets go", ctx -> target(ctx) == -1);
        s.timeoutMs(5_000).waitForSync("the server is told", LockOnScenario::serverTarget, LockOnScenario::target);

        s.server("the wall down", LockOnScenario::wallDown);
        s.step("press Pick Block again", ctx -> ClientKeys.hold(PICK_BLOCK, 1f));
        s.frames(3);
        s.step("let go", ctx -> ClientKeys.hold(PICK_BLOCK, 0f));
        s.timeoutMs(5_000).waitUntil("locked once more", ctx -> lockedIs(ctx, LEFT));

        s.server("a server script lets go", sc -> serverLock(sc).unlock());
        s.timeoutMs(5_000).waitUntil("the player's machine lets go too", ctx -> target(ctx) == -1);
        s.server("a server script locks on to the pig on the left", sc -> serverLock(sc)
                .lockOn(sc.level().getEntity(sc.<Integer>get(LEFT))));
        s.timeoutMs(5_000).waitUntil("the player's machine locks on to it too", ctx -> lockedIs(ctx, LEFT));
        s.step("hold on to the lock here", ctx -> ctx.put(HELD, lock(ctx)));
        s.server("the server switches the lock off", sc -> {
            LockOnComponent lock = serverLock(sc);
            sc.put(SERVER_HELD, lock);
            lock.setEnabled(false);
        });
        s.timeoutMs(5_000).waitUntil("here it is off and has let go", ctx -> {
            LockOnComponent held = ctx.get(HELD);
            return !held.isActive() && held.getTarget() == null && !LockOnView.markerDrawn();
        });
        s.step("press Pick Block", ctx -> ClientKeys.hold(PICK_BLOCK, 1f));
        s.frames(3);
        s.step("let go", ctx -> ClientKeys.hold(PICK_BLOCK, 0f));
        s.frames(10);
        s.check(
                "switched off, it locks nothing",
                ctx -> ctx.<LockOnComponent>get(HELD).getTarget() == null);
        s.server("nor does the server's", sc -> {
            if (sc.<LockOnComponent>get(SERVER_HELD).getTarget() != null) {
                throw new IllegalStateException("the server's switched-off lock locked on");
            }
        });
        s.server("the server switches it on again", sc -> sc.<LockOnComponent>get(SERVER_HELD)
                .setEnabled(true));
        s.timeoutMs(5_000)
                .waitUntil(
                        "here it is on",
                        ctx -> ctx.<LockOnComponent>get(HELD).isActive() && lock(ctx) == ctx.get(HELD));
        s.step("press Pick Block", ctx -> ClientKeys.hold(PICK_BLOCK, 1f));
        s.frames(3);
        s.step("let go", ctx -> ClientKeys.hold(PICK_BLOCK, 0f));
        s.timeoutMs(5_000).waitUntil("locked again", ctx -> lockedIs(ctx, LEFT));
        s.timeoutMs(5_000).waitForSync("the server is told", LockOnScenario::serverTarget, LockOnScenario::target);

        // a body whose controls turn the view from the mouse, spent after the lock's steer: held, the mouse turns
        // nothing under the lock
        s.server(
                "wear a body that drives the player and turns its view from the mouse",
                sc -> command(
                        sc,
                        "es mount @s " + BODY + " " + sc.<ResourceLocation>get(EsFixtures.PLAYER_PREFAB) + " control"));
        s.timeoutMs(15_000).waitUntil("its controller is here", ctx -> controller(ctx) != null);
        s.timeoutMs(5_000).waitUntil("steering, the lock holds its view once", ctx -> lookHolds(ctx) == 1);
        s.timeoutMs(5_000).waitUntil("on the pig", ctx -> aimedAcross(ctx, 1f));
        // every drawn frame, not one read after: the turn the body's controls spend lands after the lock's steer and
        // is overruled by the next one, so it shows only in the frame it was made in
        s.step("watch every drawn frame", ctx -> {
            worstAcross = 0f;
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderFrameEvent.Post.class, WATCH_VIEW);
        });
        s.step("the mouse moves six degrees, short of a flick", ctx -> ClientMouse.offer(FLICK * 0.4f, 0));
        s.frames(4);
        s.step("stop watching", ctx -> NeoForge.EVENT_BUS.unregister(WATCH_VIEW));
        s.check("no frame drawn turned off the pig", ctx -> {
            ctx.log("the most any frame was off: " + worstAcross + " degrees across");
            return lockedIs(ctx, LEFT) && worstAcross < 1f;
        });
        s.step("press Pick Block to let go", ctx -> ClientKeys.hold(PICK_BLOCK, 1f));
        s.frames(3);
        s.step("let go", ctx -> ClientKeys.hold(PICK_BLOCK, 0f));
        s.timeoutMs(5_000).waitUntil("nothing locked", ctx -> target(ctx) == -1);
        s.check("and the view is given back", ctx -> lookHolds(ctx) == 0);
        s.step("the same mouse move, nothing locked", ctx -> {
            ctx.put(YAW_BEFORE, ctx.mc().player.getYRot());
            ClientMouse.offer(FLICK * 0.4f, 0);
        });
        s.frames(4);
        s.check("turns the view now: the move above was a real one", ctx -> {
            float turned = Mth.wrapDegrees(ctx.mc().player.getYRot() - ctx.<Float>get(YAW_BEFORE));
            ctx.log("turned " + turned + " degrees");
            return Math.abs(turned) > 2f;
        });
        s.step("press Pick Block again", ctx -> ClientKeys.hold(PICK_BLOCK, 1f));
        s.frames(3);
        s.step("let go", ctx -> ClientKeys.hold(PICK_BLOCK, 0f));
        s.timeoutMs(5_000).waitUntil("locked and holding the view", ctx -> target(ctx) != -1 && lookHolds(ctx) == 1);

        s.server("take the lock off", sc -> command(sc, "es unmount @s lock_on"));
        s.timeoutMs(5_000).waitUntil("the lock is gone here", ctx -> lock(ctx) == null);
        s.frames(3);
        s.check("and no marker is drawn", ctx -> !LockOnView.markerDrawn());
        s.check("and the view is given back", ctx -> lookHolds(ctx) == 0);

        s.teardown("hand the keys back, stop watching the frames", ctx -> {
            ClientKeys.clearOverrides();
            NeoForge.EVENT_BUS.unregister(WATCH_VIEW);
        });
        s.teardownServer("the pigs gone, the wall down, the lock and the body off", sc -> {
            List<Entity> made = sc.get(MOBS);
            if (made != null) {
                made.forEach(Entity::discard);
            }
            wallDown(sc);
            command(sc, "es unmount @s lock_on");
            command(sc, "es unmount @s " + BODY);
        });
    }

    @Nullable
    private static ControllerComponent controller(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? null : ESEntityRuntime.drivingController(player);
    }

    /** Holds on the player's view; -1 with no controller. */
    private static int lookHolds(TestContext ctx) {
        ControllerComponent controller = controller(ctx);
        return controller == null ? -1 : controller.ignoreLookInputCount();
    }

    /** {@link #aimedAt} across only, from where the view is looked through: a body's camera may frame it lower. */
    private static boolean aimedAcross(TestContext ctx, float degrees) {
        float yaw = offAcross(ctx.mc().player);
        ctx.log("off the aim point by " + yaw + " across");
        return Math.abs(yaw) < degrees;
    }

    /** Degrees the view is off the lock's aim point, across; NaN with nothing locked. */
    private static float offAcross(@Nullable LocalPlayer player) {
        LockOnComponent lock = LockOnView.of(player);
        if (player == null || lock == null || lock.getTarget() == null) {
            return Float.NaN;
        }
        Vec3 from = PlayerViewPoints.of(player).origin();
        return Mth.wrapDegrees(LockOnRules.yawTo(from, lock.targetPoint(1f)) - player.getYRot());
    }

    /** The most a drawn frame was off the aim point while {@link #WATCH_VIEW} listened; NaN counts as everything. */
    private static float worstAcross;

    private static final Consumer<RenderFrameEvent.Post> WATCH_VIEW = event -> {
        float off = offAcross(Minecraft.getInstance().player);
        worstAcross = Float.isNaN(off) ? Float.MAX_VALUE : Math.max(worstAcross, Math.abs(off));
    };

    @Nullable
    private static LockOnComponent lock(TestContext ctx) {
        return LockOnView.of(ctx.mc().player);
    }

    @Nullable
    private static Entity body(TestContext ctx, String key) {
        Integer id = ctx.get(key);
        return id == null || ctx.mc().level == null ? null : ctx.mc().level.getEntity(id);
    }

    /** The id of the body locked on here, or -1. */
    private static int target(TestContext ctx) {
        LockOnComponent lock = lock(ctx);
        Entity target = lock == null ? null : lock.getTarget();
        return target == null ? -1 : target.getId();
    }

    private static int serverTarget(ServerContext sc) {
        LockOnComponent lock = ESEntityRuntime.find(sc.player(), LockOnComponent.class);
        Entity target = lock == null ? null : lock.getTarget();
        return target == null ? -1 : target.getId();
    }

    /** The server's copy of the lock: what it changes is the player's machine's to follow. */
    private static LockOnComponent serverLock(ServerContext sc) {
        LockOnComponent lock = ESEntityRuntime.find(sc.player(), LockOnComponent.class);
        if (lock == null) {
            throw new IllegalStateException("the server has no lock on the player");
        }
        return lock;
    }

    private static boolean lockedIs(TestContext ctx, String key) {
        Integer id = ctx.get(key);
        return id != null && target(ctx) == id;
    }

    /** Whether the view looks at the lock's aim point, within {@code degrees}, as first person aims it. */
    private static boolean aimedAt(TestContext ctx, float degrees) {
        LocalPlayer player = ctx.mc().player;
        LockOnComponent lock = lock(ctx);
        if (player == null || lock == null || lock.getTarget() == null) {
            return false;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 point = lock.targetPoint(1f);
        float yaw = Mth.wrapDegrees(LockOnRules.yawTo(eye, point) - player.getYRot());
        float pitch = LockOnRules.pitchTo(eye, point) - player.getXRot();
        ctx.log("off the aim point by " + yaw + " across, " + pitch + " up and down");
        return Math.abs(yaw) < degrees && Math.abs(pitch) < degrees;
    }

    private static Pig pig(ServerContext sc, Vec3 at, List<Entity> made) {
        Pig pig = EntityType.PIG.create(sc.level());
        pig.moveTo(at.x, at.y, at.z, 0f, 0f);
        pig.setNoAi(true);
        pig.setSilent(true);
        sc.level().addFreshEntity(pig);
        made.add(pig);
        return pig;
    }

    @SuppressWarnings("unchecked")
    private static void wallDown(ServerContext sc) {
        Object[] wall = sc.get(WALL);
        if (wall == null) {
            return;
        }
        List<BlockPos> at = (List<BlockPos>) wall[0];
        List<BlockState> was = (List<BlockState>) wall[1];
        for (int i = 0; i < at.size(); i++) {
            sc.level().setBlockAndUpdate(at.get(i), was.get(i));
        }
        sc.state().remove(WALL);
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
