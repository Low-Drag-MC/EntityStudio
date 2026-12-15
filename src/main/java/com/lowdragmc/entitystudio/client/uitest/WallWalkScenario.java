package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.instant.SetGravityEffect;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A player walking on a wall</b> (doc 43, R9.4) — pulled at a wall of stone, lands on it, and
 * walks along it with the keyboard, the view turned over with the body.
 *
 * <p>What only a real client can say: that the keyboard's forward is the body's forward on the wall,
 * that nothing client-side shoves a turned player off it ({@code LocalPlayerMixin} — vanilla's
 * upright push out of blocks did, every tick), and what it looks like. That the client's prediction
 * and the server agree is {@code es_mp_wall_walk}'s, across a real connection.
 */
@LDLRegisterClient(
        name = "es_wall_walk",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WallWalkScenario implements UIScenario {

    private static final String MOUNT = "wallwalk";
    private static final String WALL_X = "es.wallwalk.wall_x";
    private static final String START_Z = "es.wallwalk.start_z";
    private static final String SAVED = "es.wallwalk.saved";
    private static final String WITH_SHADOW = "es.wallwalk.with_shadow";
    private static final String WITHOUT_SHADOW = "es.wallwalk.without_shadow";
    private static final String CAMERA = "es.wallwalk.camera";
    private static final String CAMERA_AFTER = "es.wallwalk.camera_after";
    private static final String STILL_FRAMES = "es.wallwalk.still_frames";
    private static final String VIEW_EFFECTS = "es.wallwalk.view_effects";

    private record ViewEffects(double fovEffectScale, boolean bobView) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "movement")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step(
                        "author the prefab that drives a player",
                        ctx -> ctx.log("prefab " + ctx.put(EsFixtures.PLAYER_PREFAB, EsFixtures.createPlayerPrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.setGameMode(GameType.SURVIVAL)
                .server("stand the player on the ground facing +z, a wall of stone two blocks east", sc -> {
                    ServerPlayer player = sc.player();
                    // ⚠️ On the ground first. Whatever ran before may have left the player flying, and in
                    // survival a player in the air falls — measured in a full sweep: it fell below the
                    // wall built round where it had been, was pulled at it, passed under it and fell
                    // along +x for good ("timed out waiting for: standing on the wall")
                    player.getAbilities().flying = false;
                    player.onUpdateAbilities();
                    var ground = sc.level()
                            .getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, player.blockPosition());
                    player.connection.teleport(player.getX(), ground.getY(), player.getZ(), 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                    BlockPos feet = BlockPos.containing(player.getX(), ground.getY(), player.getZ());
                    Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
                    for (int y = 0; y <= 6; y++) {
                        for (int z = -3; z <= 6; z++) {
                            BlockPos at = feet.offset(2, y, z);
                            saved.put(at, sc.level().getBlockState(at));
                            sc.level().setBlock(at, Blocks.STONE.defaultBlockState(), 3);
                        }
                    }
                    sc.put(SAVED, saved);
                    sc.put(WALL_X, (double) feet.getX() + 2);
                })
                .settleMs(600);

        s.server("mount the prefab on the player", sc -> {
            ResourceLocation prefab = sc.get(EsFixtures.PLAYER_PREFAB);
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es mount @s " + MOUNT + " " + prefab + " control");
        });
        s.group("the client takes the controls", g -> g.timeoutMs(15_000)
                .waitUntil(
                        "and predicts the body",
                        ctx -> clientMover(ctx) != null && clientMover(ctx).role() == MovementRole.AUTONOMOUS)
                .settleMs(600));

        s.group("pulled at the wall, the player lands on it", g -> {
            // the server's to decide, and scheduled as the authority so the client runs it on the
            // same frame — a client cannot turn its own gravity for the server
            g.server(
                    "gravity toward +x",
                    sc -> sc.check(
                            "scheduled",
                            serverMover(sc)
                                    .scheduleInstantEffectAsAuthority(
                                            SetGravityEffect.of(MoveEnv.VANILLA_GRAVITY, 0f, 0f))));
            g.timeoutMs(10_000).waitUntil("standing on the wall", ctx -> {
                MovementComponent mover = clientMover(ctx);
                ctx.log("mode " + mover.state().modeId + " at x "
                        + ctx.mc().player.getX());
                return MovementModes.WALKING.equals(mover.state().modeId)
                        && mover.upDirection(new Vector3f()).x < -0.999f;
            });
            g.check("feet on the wall's face", ctx -> {
                double wall = ctx.get(WALL_X);
                ctx.log("feet at x " + ctx.mc().player.getX() + ", the wall's face at " + wall);
                return Math.abs(ctx.mc().player.getX() - wall) < 1e-3;
            });
        });

        s.group("and walks along it with the keyboard", g -> {
            g.step("third person, to see it", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
            g.step("hold W", ctx -> {
                ctx.put(START_Z, ctx.mc().player.getZ());
                HeldKeys.forward(ctx.mc().player);
            });
            g.settleMs(1000).screenshot("wall_walk_walking");
            g.check("its vanilla legs swing as it walks, stepped by the client's own mover", ctx -> {
                float speed = ctx.mc().player.walkAnimation.speed();
                ctx.log("limb swing " + speed);
                return speed > 0.3f;
            });
            g.step("let go", ctx -> HeldKeys.release(ctx.mc().player));
            g.settleMs(600).check("it went along the wall, forward being +z on it as on the floor", ctx -> {
                double went = ctx.mc().player.getZ() - ctx.<Double>get(START_Z);
                ctx.log("went " + went + " along +z");
                return went > 1.0;
            });
            g.check("and is still standing on it", ctx -> {
                MovementComponent mover = clientMover(ctx);
                double wall = ctx.get(WALL_X);
                ctx.log("mode " + mover.state().modeId + ", feet at x "
                        + ctx.mc().player.getX());
                return MovementModes.WALKING.equals(mover.state().modeId)
                        && Math.abs(ctx.mc().player.getX() - wall) < 1e-3;
            });
            // ⭐ Its shadow is cast on the wall under its feet (TurnedShadow) — found by drawing the
            // frame with shadows on and off, looking straight down the body's down from behind its
            // head, so the wall is seen square on and the feet are in the middle of the screen.
            // ⚠️⚠️ Only once the camera has stopped, and from the very same place both times: a body
            // that has just stopped is still settling by a few ten-thousandths of a block, which
            // moves every texel edge on the screen — measured, four million pixels changed between
            // two frames 200 ms apart with nothing touched, round a shadow of twenty thousand. And in
            // the middle only, on stone only, where the shadow is.
            // ⚠️ And with the view's own effects off: the field of view still easing back from the walk zooms the
            // whole picture between the two frames from an unchanged camera (measured, 140 740 pixels darker and
            // 160 699 lighter, under load), and bobbing moves it the same way.
            g.step("look down at the wall under the feet", ctx -> {
                ctx.mc().player.setXRot(90f);
                ctx.mc().options.entityShadows().set(true);
                ctx.put(
                        VIEW_EFFECTS,
                        new ViewEffects(
                                ctx.mc().options.fovEffectScale().get(),
                                ctx.mc().options.bobView().get()));
                ctx.mc().options.fovEffectScale().set(0.0);
                ctx.mc().options.bobView().set(false);
            });
            g.timeoutMs(15_000).waitUntil("the camera has come to rest", ctx -> cameraAtRest(ctx, 30));
            g.step("remember the frame with the shadow", ctx -> {
                ctx.put(WITH_SHADOW, EsUiTest.screenSnapshot());
                ctx.put(CAMERA, cameraPose(ctx));
            });
            g.screenshot("wall_walk_shadow");
            g.step("shadows off", ctx -> ctx.mc().options.entityShadows().set(false));
            g.settleMs(200).step("and remember the frame without it", ctx -> {
                ctx.put(WITHOUT_SHADOW, EsUiTest.screenSnapshot());
                ctx.put(CAMERA_AFTER, cameraPose(ctx));
                ctx.mc().options.entityShadows().set(true);
                ctx.mc().player.setXRot(0f);
                restoreViewEffects(ctx);
            });
            g.check("from the same place", ctx -> {
                ctx.log("camera " + ctx.get(CAMERA) + " then " + ctx.get(CAMERA_AFTER));
                return ctx.<String>get(CAMERA).equals(ctx.get(CAMERA_AFTER));
            });
            g.check("it casts its shadow on the wall it stands on", ctx -> {
                int[] with = ctx.get(WITH_SHADOW);
                int[] without = ctx.get(WITHOUT_SHADOW);
                int width = ctx.mc().getMainRenderTarget().width;
                int height = Math.min(with.length, without.length) / width;
                int reach = height / 4;
                int darker = 0;
                int lighter = 0;
                for (int y = height / 2 - reach; y < height / 2 + reach; y++) {
                    for (int x = width / 2 - reach; x < width / 2 + reach; x++) {
                        int i = y * width + x;
                        if (!isStone(without[i])) {
                            continue;
                        }
                        int difference = brightness(without[i]) - brightness(with[i]);
                        if (difference > 15) {
                            darker++;
                        } else if (difference < -15) {
                            lighter++;
                        }
                    }
                }
                // net of the pixels that got lighter: the arms sway on their own between two frames
                // (measured, some five thousand either way), the shadow only ever darkens
                ctx.log(darker + " stone pixels round the feet darker with the shadow, " + lighter + " lighter");
                return darker - lighter > 8000;
            });
            // ⚠️ NOT "and the server never corrected it". One process is two clocks here, and the
            // client's catches up in bursts: seven requests once arrived in one server tick when the
            // server kept only four and dropped the rest — three ticks of walk it never ran. It keeps
            // Unreal's thirty-two now (ServerPrediction.MAX_PENDING), but a burst is still run later than
            // the client ran it. That the two sweeps agree is what es_mp_wall_walk measures, across a
            // real connection with a client ticking on its own.
        });

        s.teardown("the keyboard and the camera back", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.release(player);
            }
            ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
            restoreViewEffects(ctx);
        });
        s.teardownServer("the mount off, the wall gone", sc -> {
            MovementComponent mover = ESEntityRuntime.drivingMover(sc.player());
            if (mover != null) {
                mover.setGravityOverride(false, new Vector3f());
            }
            var source =
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            Map<BlockPos, BlockState> saved = sc.get(SAVED);
            if (saved != null) {
                saved.forEach((at, was) -> sc.level().setBlock(at, was, 3));
            }
            sc.player().setGameMode(GameType.CREATIVE);
        });
    }

    @Nullable
    private static MovementComponent clientMover(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? null : ESEntityRuntime.drivingMover(player);
    }

    @Nullable
    private static MovementComponent serverMover(ServerContext sc) {
        return ESEntityRuntime.drivingMover(sc.player());
    }

    /** Where the camera is and which way it faces, exactly — the same string only if nothing moved. */
    private static String cameraPose(TestContext ctx) {
        var camera = ctx.mc().gameRenderer.getMainCamera();
        var rotation = camera.rotation();
        return camera.getPosition().x + "," + camera.getPosition().y + "," + camera.getPosition().z + " " + rotation.x
                + "," + rotation.y + "," + rotation.z + "," + rotation.w;
    }

    /**
     * Whether the camera has not moved for {@code frames} polls in a row — a poll is a frame. A body
     * that has just stopped settles for a while by ten-thousandths of a block, which is nothing to
     * look at and everything to a comparison of two frames.
     */
    private static void restoreViewEffects(TestContext ctx) {
        ViewEffects was = ctx.get(VIEW_EFFECTS);
        if (was != null) {
            ctx.mc().options.fovEffectScale().set(was.fovEffectScale());
            ctx.mc().options.bobView().set(was.bobView());
            ctx.state().remove(VIEW_EFFECTS);
        }
    }

    private static boolean cameraAtRest(TestContext ctx, int frames) {
        String now = cameraPose(ctx);
        String before = ctx.get(CAMERA);
        int still = now.equals(before) ? ctx.<Integer>get(STILL_FRAMES) + 1 : 0;
        ctx.put(CAMERA, now);
        ctx.put(STILL_FRAMES, still);
        return still >= frames;
    }

    /** A captured pixel's brightness, 0..765 — the order its channels come in does not matter here. */
    private static int brightness(int pixel) {
        return (pixel & 0xFF) + ((pixel >> 8) & 0xFF) + ((pixel >> 16) & 0xFF);
    }

    /** Stone: grey, and darker than a cloud. */
    private static boolean isStone(int pixel) {
        int a = pixel & 0xFF;
        int b = (pixel >> 8) & 0xFF;
        int c = (pixel >> 16) & 0xFF;
        return Math.abs(a - b) < 12 && Math.abs(b - c) < 12 && a + b + c < 450;
    }
}
