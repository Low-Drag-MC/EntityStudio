package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.instant.SetGravityEffect;
import com.lowdragmc.entitystudio.core.movement.instant.SetUpDirectionEffect;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>A player whose up turns, as the player sees it</b> (doc 43, R9.6) — the view going over with
 * the body, the eyes up the body's up, and the crosshair still pointing where a click lands.
 *
 * <p>Everything here is a client's: the camera, the control rotation and the frame they are drawn
 * in exist nowhere else, so nothing short of a real client in a real world can say whether they
 * came out right. The arithmetic under them is pinned lower down ({@code DrawnFrameTest},
 * {@code GravityFrameTest}, {@code GravityBodyGameTest}); what only this can check is that the
 * pieces meet — that the camera the game draws from, the eyes vanilla asks the entity for and the
 * ray a click is cast along all agree about where the body is looking.
 *
 * <p><b>Weightless on purpose.</b> With no gravity and only its up overridden the body stays put and
 * turns over, which is the whole of what this is about; one left under a turned gravity would go
 * and stand on whatever it fell against, which is {@code es_wall_walk}'s.
 */
@LDLRegisterClient(
        name = "es_gravity",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class GravityScenario implements UIScenario {

    private static final String MOUNT = "gravity";
    private static final String YAW_BEFORE = "es.gravity_yaw_before";
    private static final String LOOK_BEFORE = "es.gravity_look_before";
    private static final String WITH_BODY = "es.gravity_with_body";
    private static final String WITHOUT_BODY = "es.gravity_without_body";

    private static final Vector3f WALL = new Vector3f(1f, 0f, 0f);
    private static final Vector3f NEXT_WALL = new Vector3f(0f, 0f, 1f);

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "movement", "camera")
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
                .server("stand the player level, facing +z", sc -> {
                    ServerPlayer player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .step("look through the eyes", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON))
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
                .check("upright, the camera's up is the world's", ctx -> {
                    Vector3f up = camera(ctx).getUpVector();
                    ctx.log("camera up " + up);
                    return up.y > 0.999f;
                }));

        s.group("onto the +x wall: the view goes over with the body", g -> {
            // the server's to decide, and scheduled as the authority so the client runs it on the
            // same frame — a client cannot turn its own gravity for the server
            g.server("weightless, and up is +x", sc -> {
                MovementComponent mover = serverMover(sc);
                sc.check("gravity scheduled", mover.scheduleInstantEffectAsAuthority(SetGravityEffect.of(0f, 0f, 0f)));
                sc.check(
                        "up scheduled",
                        mover.scheduleInstantEffectAsAuthority(SetUpDirectionEffect.of(WALL.x, WALL.y, WALL.z)));
            });
            g.timeoutMs(10_000).waitUntil("the camera has turned over", ctx -> {
                Vector3f up = camera(ctx).getUpVector();
                ctx.log("camera up " + up);
                return up.dot(WALL) > 0.999f;
            });
            g.checkServer("and the server has the body on the wall too", sc -> {
                MovementComponent mover = serverMover(sc);
                return mover != null && mover.upDirection(new Vector3f()).dot(WALL) > 0.999f;
            });
            // ⚠️ Off the ground, or there is nothing to see: the eyes are up +x now, so they sit at
            // exactly the height of the grass and the whole world is seen edge-on. Weightless, it
            // stays where it is put.
            g.server("lift the body two blocks", sc -> {
                ServerPlayer player = sc.player();
                player.connection.teleport(
                        player.getX(), player.getY() + 2, player.getZ(), player.getYRot(), player.getXRot());
            });
            // ⚠️ Looking up out of the wall, as the body's own up sees it: level and straight ahead,
            // its look is +z in the world as well as in its frame, and the check below would pass
            // with no view vector turned at all.
            // ⚠️ the settle belongs to the step that causes what is measured — it runs after it
            g.settleMs(600).step("look 45 degrees up, in the body's frame", ctx -> {
                LocalPlayer player = ctx.mc().player;
                player.setXRot(-45f);
                player.xRotO = -45f;
            });
            // ⭐ Where the camera is, against where vanilla thinks the eyes are: the camera is placed
            // by CameraMixin from the drawn frame, the eyes by EntityMixin from the simulation's up.
            // Two routes to one point.
            g.check("the camera is at the body's eyes, up its up", ctx -> {
                Camera camera = camera(ctx);
                Vec3 eyes = ctx.mc().player.getEyePosition(camera.getPartialTickTime());
                double apart = camera.getPosition().distanceTo(eyes);
                Vec3 feet = ctx.mc().player.getPosition(camera.getPartialTickTime());
                ctx.log("camera " + camera.getPosition() + ", eyes " + eyes + " (" + apart + " apart), feet " + feet);
                return apart < 0.05 && eyes.x - feet.x > 1.0;
            });
            // ⭐⭐ The crosshair is the middle of what the camera draws; a click is cast along the
            // entity's view vector. If the two turned by different frames, a player on a wall would
            // aim at one block and break another.
            g.check("the crosshair and the ray a click is cast along agree", ctx -> {
                Camera camera = camera(ctx);
                Vector3f look = camera.getLookVector();
                Vec3 view = ctx.mc().player.getViewVector(camera.getPartialTickTime());
                double dot = look.x * view.x + look.y * view.y + look.z * view.z;
                ctx.log("camera looks " + look + ", the entity " + view + ", dot " + dot);
                // and up out of the wall is +x, not the world's +y
                return dot > 0.999 && view.x > 0.6 && Math.abs(view.y) < 0.05;
            });
            g.screenshot("gravity_wall_first_person");
            g.settleMs(600).step("stand back", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
            g.screenshot("gravity_wall_third_person");

            // ⭐ The body is drawn in its frame (EntityRenderDispatcherMixin) — which nothing above can
            // see: every number checked so far is the camera's or the entity's. What was drawn is
            // found by drawing it and not drawing it, and it has to stand up the screen, as the view
            // has turned with it; drawn the world's way up it would lie across the screen instead.
            g.step("remember the frame with the body in it", ctx -> ctx.put(WITH_BODY, EsUiTest.screenSnapshot()));
            // ⚠️ a short settle: the clouds drift between the two frames, and the further apart they
            // are the more of the sky has changed too
            g.settleMs(100).step("hide the body", ctx -> ctx.mc().player.setInvisible(true));
            g.screenshot("gravity_wall_body_hidden");
            g.step("and remember the frame without it", ctx -> {
                ctx.put(WITHOUT_BODY, EsUiTest.screenSnapshot());
                ctx.mc().player.setInvisible(false);
            });
            g.check("the body is drawn standing up the screen, turned with its up", ctx -> {
                int[] with = ctx.get(WITH_BODY);
                int[] without = ctx.get(WITHOUT_BODY);
                int width = ctx.mc().getMainRenderTarget().width;
                int height = Math.min(with.length, without.length) / width;
                // ⚠️ Not "the pixels that changed". The grass is seen at a grazing angle and shimmers
                // from one frame to the next — the first two versions of this counted 400 000 changed
                // pixels for a body of 280 000 and measured the shimmer. What is counted is a pixel
                // that was neither sky nor grass with the body drawn and is one of them without it.
                // And the extent is taken between the 10th and 90th percentiles, not the extremes,
                // which one stray pixel would stretch.
                int[] columns = new int[width];
                int[] rows = new int[height];
                int count = 0;
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        if (!isBackground(with[y * width + x]) && isBackground(without[y * width + x])) {
                            columns[x]++;
                            rows[y]++;
                            count++;
                        }
                    }
                }
                int wide = percentile(columns, count, 0.9f) - percentile(columns, count, 0.1f);
                int tall = percentile(rows, count, 0.9f) - percentile(rows, count, 0.1f);
                ctx.log(count + " pixels changed; the middle 80% of them " + wide + " wide and " + tall + " tall");
                return count > 1000 && tall > 1.5f * wide;
            });
            g.step("and back in", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        });

        // ⚠️ From one turned up to another the frames differ by a twist about the new up
        // (MovementUtils.twistDegrees) — zero from the world's up, so the group above cannot see it.
        s.group("from one wall to the next, the look is carried the short way round", g -> {
            g.settleMs(300).step("remember where it looks", ctx -> {
                ctx.put(YAW_BEFORE, ctx.mc().player.getYRot());
                ctx.put(LOOK_BEFORE, new Vector3f(camera(ctx).getLookVector()));
            });
            g.server(
                    "up is +z",
                    sc -> sc.check(
                            "scheduled",
                            serverMover(sc)
                                    .scheduleInstantEffectAsAuthority(
                                            SetUpDirectionEffect.of(NEXT_WALL.x, NEXT_WALL.y, NEXT_WALL.z))));
            g.timeoutMs(10_000).waitUntil("the camera has turned over again", ctx -> {
                Vector3f up = camera(ctx).getUpVector();
                MovementComponent mover = clientMover(ctx);
                ctx.log("camera up " + up + ", the body's "
                        + (mover == null ? "none" : mover.upDirection(new Vector3f()) + " " + mover.role()));
                return mover != null
                        && mover.upDirection(new Vector3f()).dot(NEXT_WALL) > 0.999f
                        && com.lowdragmc.entitystudio.client.camera.GravityView.isSettled();
            });
            g.check("the look took the twist between the two frames", ctx -> {
                float before = ctx.get(YAW_BEFORE);
                float expected = MovementUtils.twistDegrees(WALL, NEXT_WALL, before);
                float turned = Mth.wrapDegrees(ctx.mc().player.getYRot() - before);
                ctx.log("yaw " + before + " -> " + ctx.mc().player.getYRot() + ", turned " + turned
                        + " against a twist of " + expected);
                return Math.abs(expected) > 1f && Math.abs(Mth.wrapDegrees(turned - expected)) < 0.01f;
            });
            g.check("so the view turned by the arc from one wall to the other, no further", ctx -> {
                Vector3f carried = MovementUtils.shortestArc(WALL, NEXT_WALL, new Vector3f(), new Quaternionf())
                        .transform(new Vector3f(ctx.<Vector3f>get(LOOK_BEFORE)));
                Vector3f look = camera(ctx).getLookVector();
                ctx.log("looked " + ctx.get(LOOK_BEFORE) + ", carried " + carried + ", looks " + look);
                return carried.dot(look) > 0.999f;
            });
        });

        s.group("back upright, the entity is the world's again", g -> {
            g.server("gravity and up back to the world's", sc -> {
                MovementComponent mover = serverMover(sc);
                sc.check("up scheduled", mover.scheduleInstantEffectAsAuthority(SetUpDirectionEffect.cleared()));
                sc.check("gravity scheduled", mover.scheduleInstantEffectAsAuthority(SetGravityEffect.cleared()));
            });
            g.timeoutMs(10_000).waitUntil("the view has come back upright", ctx -> {
                MovementComponent mover = clientMover(ctx);
                return mover != null
                        && mover.upDirection(new Vector3f()).y > 0.999f
                        && com.lowdragmc.entitystudio.client.camera.GravityView.isSettled();
            });
            g.check("and the camera with it: its up is the world's, pitched as the look is", ctx -> {
                Vector3f up = camera(ctx).getUpVector();
                float pitch = ctx.mc().player.getXRot();
                ctx.log("camera up " + up + " at a pitch of " + pitch);
                return Math.abs(up.y - (float) Math.cos(Math.toRadians(pitch))) < 1e-3f;
            });
            g.timeoutMs(5_000)
                    .waitUntil(
                            "and the body has let go of its frame",
                            ctx -> IESEntity.of(ctx.mc().player).esBodyFrame() == null);
            g.check("the eyes are straight above the feet", ctx -> {
                LocalPlayer player = ctx.mc().player;
                Vec3 eyes = player.getEyePosition();
                return Math.abs(eyes.x - player.getX()) < 1e-6 && Math.abs(eyes.z - player.getZ()) < 1e-6;
            });
        });

        s.teardown("the camera back as it was", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.teardownServer("and the mount off whatever happened above", sc -> {
            var source =
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            sc.player().setGameMode(GameType.CREATIVE);
        });
    }

    private static Camera camera(TestContext ctx) {
        return ctx.mc().gameRenderer.getMainCamera();
    }

    /** Sky, cloud or grass: blue or green ahead of the other two channels. {@code abgr}, as captured. */
    private static boolean isBackground(int abgr) {
        int r = abgr & 0xFF;
        int g = (abgr >> 8) & 0xFF;
        int b = (abgr >> 16) & 0xFF;
        return b - Math.max(r, g) > 10 || g - Math.max(r, b) > 10;
    }

    /** The index below which {@code fraction} of the {@code total} counted in {@code histogram} lie. */
    private static int percentile(int[] histogram, int total, float fraction) {
        long wanted = (long) (total * fraction);
        long seen = 0;
        for (int i = 0; i < histogram.length; i++) {
            seen += histogram[i];
            if (seen > wanted) {
                return i;
            }
        }
        return histogram.length - 1;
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
}
