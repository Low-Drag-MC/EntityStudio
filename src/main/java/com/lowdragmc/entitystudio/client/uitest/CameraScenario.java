package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;

/**
 * <b>A prefab deciding how the camera behaves.</b>
 *
 * <p>The camera layer is entirely client-side and entirely a <i>reader</i> — no request, no wire, no
 * server. So nothing but a real client in a real world can say whether it works, and what it has to
 * say is narrow: did the two vanilla events we hook actually change what got drawn.
 *
 * <p>⚠️ <b>Roll is the load-bearing assertion.</b> Minecraft never rolls its own camera — it builds
 * the {@code ComputeCameraAngles} event with a hard-coded zero — so a non-zero {@code getRoll()} can
 * only have come from us. Distance is checked by comparison rather than by value, because
 * {@code Camera.getMaxZoom} shortens the arm against geometry and the absolute number is a property
 * of wherever the player happens to be standing.
 */
@LDLRegisterClient(name = "es_camera", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CameraScenario implements UIScenario {

    private static final String MOUNT = "camera";
    private static final String NEAR_PREFAB = "es.camera_near_prefab";
    private static final String FAR_PREFAB = "es.camera_far_prefab";
    private static final String LAG_PREFAB = "es.camera_lag_prefab";
    private static final String SHOULDER_PREFAB = "es.camera_shoulder_prefab";
    private static final String CENTRED_PREFAB = "es.camera_centred_prefab";
    private static final String CENTRED_POS = "es.camera_centred_pos";
    private static final String CUTSCENE_ENTITY = "es.camera_cutscene_entity";
    private static final String NEAR_DISTANCE = "es.camera_near_distance";
    private static final String FAR_DISTANCE = "es.camera_far_distance";

    /** Tilted enough to be unmistakable, and not so far that a screenshot looks broken. */
    private static final float ROLL = 25f;

    /** Far enough right that the collision trace's jitter cannot account for it. */
    private static final float SHOULDER = 2f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "camera")
                .guiScale(2).scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600).step("author two camera prefabs, near and far", ctx -> {
            ctx.put(NEAR_PREFAB, EsFixtures.createCameraPrefab(2f, ROLL));
            ctx.put(FAR_PREFAB, EsFixtures.createCameraPrefab(8f, 0f));
            // speed 1: covers 1 - e^-t of the gap in t seconds, so ~26% in 300 ms and ~95% in 3 s
            ctx.put(LAG_PREFAB, EsFixtures.createCameraPrefab(4f, 0f, 1f));
            ctx.put(SHOULDER_PREFAB, EsFixtures.createCameraPrefab(4f, 0f, 0f, SHOULDER));
            // ⚠️ identical to SHOULDER_PREFAB except for the offset — a control group
            // that also changed the arm length would leave the measurement below with
            // two variables in it, and its front-to-back half would mean nothing.
            ctx.put(CENTRED_PREFAB, EsFixtures.createCameraPrefab(4f, 0f, 0f, 0f));
        }).step("close the editor", ctx -> ctx.mc().setScreen(null));

        // Third person, or the arm length has nothing to act on: Camera.setup only pulls back when
        // it is detached, and the distance event is not even fired in first person.
        s.step("stand back so the camera is detached", ctx ->
                ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK)).settleMs(600);

        s.group("vanilla draws its own camera until a prefab says otherwise", g -> g
                .check("nothing is rolled", ctx -> Math.abs(roll(ctx)) < 1e-4f));

        s.group("a prefab can roll the view", g -> {
            mount(g, NEAR_PREFAB);
            g.settleMs(600).step("record how far back it sits", ctx ->
                    ctx.put(NEAR_DISTANCE, cameraDistance(ctx)));
            // ⚠️ THE assertion. Vanilla passes 0 for roll into the event it then applies, so this
            // number cannot be non-zero unless ESCameraDriver wrote it — no other code in the game
            // rolls a camera.
            g.check("the view is rolled by what the prefab authored", ctx -> {
                ctx.log("roll " + roll(ctx) + " degrees");
                return Math.abs(roll(ctx) - ROLL) < 0.5f;
            });
            g.screenshot("95_camera_rolled");
        });

        s.group("and how far back third person sits", g -> {
            unmount(g);
            mount(g, FAR_PREFAB);
            g.settleMs(600).step("record it again", ctx -> ctx.put(FAR_DISTANCE, cameraDistance(ctx)));
            // Compared, not absolute: getMaxZoom shortens the arm against whatever is behind the
            // player, so the number depends on where they are standing. What cannot depend on that
            // is which of the two is bigger.
            g.check("8 blocks sits further back than 2", ctx -> {
                ctx.log("near " + ctx.<Double>get(NEAR_DISTANCE)
                        + " against far " + ctx.<Double>get(FAR_DISTANCE));
                return ctx.<Double>get(FAR_DISTANCE) > ctx.<Double>get(NEAR_DISTANCE) + 0.5;
            });
            // ⚠️ …and this prefab authored no roll, so the previous group's tilt must be gone.
            // Without it, "the roll came from us" would also pass for a driver that set it once and
            // never let go.
            g.check("and this one authored no roll, so the tilt is gone",
                    ctx -> Math.abs(roll(ctx)) < 1e-4f);
            g.screenshot("96_camera_far");
        });

        // ⚠️ The one thing the unit tests cannot say: that the lag runs on the FRAME the game
        // actually draws, with the delta that frame took. CameraLagTest proves the arithmetic is
        // per-second and frame-rate independent; it cannot prove anything is calling it, or that it
        // is called once rather than twice.
        s.group("a lagging camera trails the body and then catches up", g -> {
            unmount(g);
            mount(g, LAG_PREFAB);
            g.server("point the player north", sc -> {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            });
            g.settleMs(800).step("let the camera settle onto it", ctx ->
                    ctx.log("camera at " + cameraYaw(ctx)));
            g.check("it is looking where the body is", ctx -> Math.abs(cameraYaw(ctx)) < 2f);

            // 90 degrees instantly. At speed 1 the camera covers 1 - e^-0.3 = 26% of that in the
            // settle below, so it must be a long way short of arriving.
            g.server("swing the body 90 degrees", sc -> {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ(), 90f, 0f);
            });
            // ⚠️⚠️ The settle is attached to the STEP that causes the thing, not to the check that
            // measures it — a scenario's settle runs AFTER its body. Written the other way round
            // (`settleMs(3000).check(...)`) the check fires immediately and the three seconds are
            // spent afterwards, so "a few seconds later" measured a third of a second. It read as
            // the camera catching up eight times too slowly, and cost a round of chasing the
            // interpolation for a bug that was in this file.
            g.settleMs(300).server("swing the body 90 degrees", sc -> {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ(), 90f, 0f);
            });
            g.check("the camera is still behind the body", ctx -> {
                ctx.log("body " + bodyYaw(ctx) + ", camera " + cameraYaw(ctx));
                return cameraYaw(ctx) > 2f && cameraYaw(ctx) < 60f;
            });
            g.settleMs(3000).step("give it a few seconds", ctx -> { });
            g.check("and it has arrived", ctx -> {
                ctx.log("body " + bodyYaw(ctx) + ", camera caught up to " + cameraYaw(ctx));
                return Math.abs(cameraYaw(ctx) - 90f) < 5f;
            });
            g.screenshot("97_camera_lag");
        });

        // ⚠️ The one thing here that needs a mixin, so also the one that fails as "nothing
        // happened" if the injection stops matching. Measured against the same camera with no
        // offset, so what is asserted is the difference rather than an absolute position — the arm
        // is shortened by whatever is behind the player and that is not this test's business.
        s.group("the camera can sit over a shoulder", g -> {
            unmount(g);
            mount(g, CENTRED_PREFAB);
            g.settleMs(600).step("record the centred camera", ctx ->
                    ctx.put(CENTRED_POS, ctx.mc().gameRenderer.getMainCamera().getPosition()));
            unmount(g);
            mount(g, SHOULDER_PREFAB);
            g.settleMs(600).check("it moved sideways by what the prefab authored", ctx -> {
                var centred = ctx.<net.minecraft.world.phys.Vec3>get(CENTRED_POS);
                var now = ctx.mc().gameRenderer.getMainCamera().getPosition();
                var moved = now.subtract(centred);
                // the offset is applied in camera space, so it lands along the camera's own right
                var camera = ctx.mc().gameRenderer.getMainCamera();
                var left = camera.getLeftVector();
                double right = -(moved.x * left.x() + moved.y * left.y() + moved.z * left.z());
                var look = camera.getLookVector();
                double forward = moved.x * look.x() + moved.y * look.y() + moved.z * look.z();
                ctx.log("moved " + moved + " = " + right + " right, " + forward + " forward");
                // ⚠️ Both halves. The offset is sideways ONLY — a version that also pushed the
                // camera along its own view would pass a right-only check while quietly changing
                // how far back the shot sits, which is what the distance setting is for.
                return Math.abs(right - SHOULDER) < 0.4 && Math.abs(forward) < 0.4;
            });
            g.screenshot("98_camera_shoulder");
        });

        // ⚠️ The claim CameraComponent and ESCameraDriver both make in their javadoc and that
        // nothing was checking: distance and the offsets are third-person only. Camera.setup does
        // not move the camera at all when it is attached, and the distance event is not even fired
        // — so a prefab authored for third person must not quietly shove a first-person view around.
        s.group("the third-person settings do nothing in first person", g -> {
            unmount(g);
            mount(g, SHOULDER_PREFAB);   // distance 4, shoulder 2
            g.step("go back inside the head", ctx ->
                    ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
            g.settleMs(600).check("the camera is at the eyes, not pulled back or slid sideways",
                    ctx -> {
                        var camera = ctx.mc().gameRenderer.getMainCamera().getPosition();
                        var eyes = ctx.mc().player.getEyePosition(1f);
                        double apart = camera.distanceTo(eyes);
                        ctx.log("camera is " + apart + " from the eyes");
                        return apart < 0.05;
                    });
            // ⚠️ …but roll is NOT third-person only, and must still work here. Without this the
            // check above would also pass for a driver that switched itself off in first person.
            g.check("while roll still applies", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var camera = player == null ? null
                        : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.find(player,
                                com.lowdragmc.entitystudio.runtime.camera.CameraComponent.class);
                if (camera == null) {
                    return false;
                }
                camera.roll = ROLL;
                return true;
            });
            g.settleMs(300).check("and the view really is rolled in first person", ctx -> {
                ctx.log("first-person roll " + roll(ctx));
                return Math.abs(roll(ctx) - ROLL) < 0.5f;
            });
            g.step("third person again", ctx ->
                    ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        });

        // ⚠️⚠️ THE assertion for the cutscene / finisher path, and the reason that path is
        // "switch which entity is the viewport" rather than "rotate the camera off the body":
        // GameRenderer.pick raycasts from getCameraEntity() as well, so the crosshair and what a
        // click would hit move together. Detaching a camera's rotation cannot do that — and the
        // half of it that could be patched (block picking) would still leave arrows flying along
        // the player's own yRot, because the server reads that.
        s.group("looking through something else", g -> {
            unmount(g);
            g.server("put a camera entity 10 blocks away, looking down", sc -> {
                var player = sc.player();
                var entity = com.lowdragmc.entitystudio.runtime.entity.ESEntities.STUDIO_ENTITY.get()
                        .create(sc.player().level());
                if (entity == null) {
                    return;
                }
                // ⚠️ Straight down from two blocks up, and weightless. The crosshair has to be
                // pointing AT something for the pick assertion below to assert anything, and a
                // block interaction range is only about 4.5 — a shallow angle from higher up
                // reaches nothing and the check reports "nothing under the crosshair" rather than
                // a failure of what it is about.
                entity.setNoGravity(true);
                entity.moveTo(player.getX() + 10, player.getY() + 2, player.getZ(), 0f, 90f);
                sc.player().level().addFreshEntity(entity);
                sc.put(CUTSCENE_ENTITY, entity.getId());
            });
            g.timeoutMs(10_000).waitUntil("it reaches the client", ctx ->
                    cutsceneEntity(ctx) != null);

            g.step("record where the player's own view picks", ctx -> {
                ctx.put(CENTRED_POS, ctx.mc().gameRenderer.getMainCamera().getPosition());
            });

            g.settleMs(600).step("look through it", ctx ->
                    com.lowdragmc.entitystudio.client.camera.ESCameraDriver
                            .viewThrough(cutsceneEntity(ctx)));

            g.check("the view moved to it", ctx -> {
                var entity = cutsceneEntity(ctx);
                var camera = ctx.mc().gameRenderer.getMainCamera().getPosition();
                double toEntity = camera.distanceTo(entity.position());
                double toPlayer = camera.distanceTo(ctx.mc().player.position());
                ctx.log("camera is " + toEntity + " from the cutscene entity, "
                        + toPlayer + " from the player");
                return toEntity < toPlayer;
            });

            // ⭐ the half that makes this the right shape
            g.check("and so did what a click would hit", ctx -> {
                var hit = ctx.mc().hitResult;
                if (hit == null || hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS) {
                    ctx.log("nothing under the crosshair, so this asserts nothing");
                    return false;
                }
                var entity = cutsceneEntity(ctx);
                double toEntity = hit.getLocation().distanceTo(entity.position());
                double toPlayer = hit.getLocation().distanceTo(ctx.mc().player.position());
                ctx.log("hit " + hit.getLocation() + " — " + toEntity + " from the camera entity, "
                        + toPlayer + " from the player");
                return toEntity < toPlayer;
            });
            g.screenshot("99_camera_cutscene");

            g.settleMs(600).step("cut back to the player", ctx ->
                    com.lowdragmc.entitystudio.client.camera.ESCameraDriver.restoreView());
            g.check("the view is the player's again", ctx -> {
                var camera = ctx.mc().gameRenderer.getMainCamera().getPosition();
                return camera.distanceTo(ctx.mc().player.position())
                        < camera.distanceTo(cutsceneEntity(ctx).position());
            });
        });

        s.group("taking the prefab off gives the camera back", g -> {
            unmount(g);
            g.settleMs(600).check("no roll", ctx -> Math.abs(roll(ctx)) < 1e-4f);
            g.check("and vanilla's own arm length", ctx -> {
                ctx.log("back to " + cameraDistance(ctx));
                // vanilla's 4, between the 2 and the 8 the prefabs asked for
                return cameraDistance(ctx) > ctx.<Double>get(NEAR_DISTANCE) + 0.5
                        && cameraDistance(ctx) < ctx.<Double>get(FAR_DISTANCE) - 0.5;
            });
        });

        s.teardown("first person again", ctx ->
                ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        // ⚠️ The facing goes back too. This scenario swings the player 90 degrees to give the lag
        // something to chase, and scenarios share one world — leaving them turned hands whatever
        // runs next a player pointing somewhere it did not choose, and the failure surfaces there
        // with this file's name nowhere in it.
        s.teardownServer("take the mount off and put the player back", sc -> {
            var source = sc.player().createCommandSourceStack()
                    .withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
    }

    private static void mount(ScenarioBuilder g, String prefabKey) {
        g.server("mount " + prefabKey, sc -> {
            ResourceLocation prefab = sc.get(prefabKey);
            sc.server().getCommands().performPrefixedCommand(
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "es mount @s " + MOUNT + " " + prefab);
        });
        g.timeoutMs(15_000).waitUntil("the mount reaches the client", ctx -> {
            LocalPlayer player = ctx.mc().player;
            return player != null && com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime
                    .find(player, com.lowdragmc.entitystudio.runtime.camera.CameraComponent.class)
                    != null;
        });
    }

    private static void unmount(ScenarioBuilder g) {
        g.server("unmount", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es unmount @s " + MOUNT));
        g.timeoutMs(15_000).waitUntil("the client drops it", ctx -> {
            LocalPlayer player = ctx.mc().player;
            return player != null && com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime
                    .find(player, com.lowdragmc.entitystudio.runtime.camera.CameraComponent.class)
                    == null;
        });
    }

    /** Where the drawn camera is pointing, wrapped so 350 reads as -10. */
    private static float cameraYaw(TestContext ctx) {
        return net.minecraft.util.Mth.wrapDegrees(
                ctx.mc().gameRenderer.getMainCamera().getYRot());
    }

    /** Where the body is actually looking — the target the camera is chasing. */
    private static float bodyYaw(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? Float.NaN : net.minecraft.util.Mth.wrapDegrees(player.getYRot());
    }

    /** The spawned camera entity as this client sees it, or null before it has arrived. */
    @org.jetbrains.annotations.Nullable
    private static net.minecraft.world.entity.Entity cutsceneEntity(TestContext ctx) {
        Integer id = ctx.get(CUTSCENE_ENTITY);
        return id == null || ctx.mc().level == null ? null : ctx.mc().level.getEntity(id);
    }

    private static float roll(TestContext ctx) {
        return ctx.mc().gameRenderer.getMainCamera().getRoll();
    }

    /** How far the camera ended up from the player's eyes — the arm length after collision. */
    private static double cameraDistance(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player == null) {
            return 0;
        }
        return ctx.mc().gameRenderer.getMainCamera().getPosition()
                .distanceTo(player.getEyePosition(1f));
    }
}
