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
    private static final String NEAR_DISTANCE = "es.camera_near_distance";
    private static final String FAR_DISTANCE = "es.camera_far_distance";

    /** Tilted enough to be unmistakable, and not so far that a screenshot looks broken. */
    private static final float ROLL = 25f;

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
        s.teardownServer("and take the mount off", sc ->
                sc.server().getCommands().performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4)
                                .withSuppressedOutput(), "es unmount @s " + MOUNT));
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
