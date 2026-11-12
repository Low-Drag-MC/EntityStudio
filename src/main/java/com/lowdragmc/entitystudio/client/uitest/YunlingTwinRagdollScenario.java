package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.gui.editor.example.YunlingKeys;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.movement.PhysicsMovementTarget;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.minebox3d.physics.Filter;
import com.lowdragmc.minebox3d.physics.Shape;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * <b>Her physics twin down as a ragdoll lies still</b> (doc 61 §3.14): worn with the physics backend, G lays her down,
 * and her entity — the physics backend's body under it — stays where it is rather than riding her own ragdoll, which it
 * never meets. Sampled a tick at a time once her bodies have settled.
 */
@LDLRegisterClient(
        name = "es_yunling_twin_ragdoll",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class YunlingTwinRagdollScenario implements UIScenario {

    private static final String BUILT = "es.yunling_twin_ragdoll.built";
    private static final String FRAMES = "es.yunling_twin_ragdoll.frames";
    private static final String HEIGHTS = "es.yunling_twin_ragdoll.heights";
    private static final String MOUNT = "body";
    private static final KeySpec FALL = KeySpec.raw(YunlingKeys.FALL_KEY);
    private static final KeySpec BLOW = KeySpec.raw(YunlingKeys.BLOW_KEY);
    private static final int TICKS = 40;

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "physics", "ragdoll", "input")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(600)
                .timeoutMs(240_000)
                .step(
                        "/entitystudio_example physics",
                        ctx -> ctx.log("built " + ctx.put(BUILT, PhysicsAssetExample.install("Example"))))
                .check("her physics twin was made", ctx -> !ctx.<PhysicsAssetExample.Installed>get(BUILT)
                        .physicsCharacter()
                        .isEmpty());
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE)
                .server("out to open ground", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 200, z = player.getZ() - 200;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 35f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("wear her physics twin", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es mount @s " + MOUNT + " "
                                        + ((PhysicsAssetExample.Installed) sc.get(BUILT)).physicsCharacter()
                                        + " replace"));
        s.step("behind the shoulder", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(30_000).waitUntil("she is posed on her own client", ctx -> {
            AnimationBlueprintComponent blueprint = blueprint(ctx);
            return blueprint != null && blueprint.instance() != null && blueprint.modelPose() != null;
        });
        s.timeoutMs(10_000)
                .settleMs(1000)
                .waitUntil("on the ground", ctx -> ctx.mc().player.onGround());

        // H: her arm flung, simulating by her side for three seconds
        s.step("H down", ctx -> {
            ClientKeys.hold(BLOW, 1f);
            ctx.put(FRAMES, 0);
        });
        s.waitUntil("H held a few frames", ctx -> {
            int frames = ctx.<Integer>get(FRAMES) + 1;
            ctx.put(FRAMES, frames);
            return frames >= 3;
        });
        s.step("H up", ctx -> ClientKeys.hold(BLOW, 0f));
        s.settleMs(300).step("sample the blow from here", ctx -> ctx.put(HEIGHTS, new ArrayList<double[]>()));
        sample(s, "with her arm flung");
        s.check("her entity stands still while her arm hangs", YunlingTwinRagdollScenario::still);
        s.settleMs(3500).step("the arm hers again", ctx -> {});

        s.step("G down", ctx -> {
            ClientKeys.hold(FALL, 1f);
            ctx.put(FRAMES, 0);
        });
        s.waitUntil("G held a few frames", ctx -> {
            int frames = ctx.<Integer>get(FRAMES) + 1;
            ctx.put(FRAMES, frames);
            return frames >= 3;
        });
        s.step("G up", ctx -> ClientKeys.hold(FALL, 0f));
        // ⚠️ settleMs is the wait after its step: her bodies come to rest
        s.timeoutMs(10_000)
                .settleMs(2000)
                .waitUntil(
                        "down: her top under 1.3 blocks",
                        ctx -> blueprint(ctx).isSimulatingPhysics("")
                                && WorldRagdollScenario.boneHeights(blueprint(ctx), ctx.mc().player)[1]
                                        < WorldRagdollScenario.DOWN);
        s.check("her capsule meets nothing while she lies", ctx -> capsuleMask(ctx.mc().player) == 0);
        s.timeoutMs(5_000)
                .waitUntilServer("on the server too, by her script's server RPC", sc -> capsuleMask(sc.player()) == 0);
        s.step("sample the fall from here", ctx -> ctx.put(HEIGHTS, new ArrayList<double[]>()));
        sample(s, "down");
        s.check("her entity lies still while she is down", YunlingTwinRagdollScenario::still);
        s.teardown("let the keys go", ctx -> {
            ClientKeys.hold(FALL, 0f);
            ClientKeys.hold(BLOW, 0f);
        });
        // she is left lying, her box let through: what comes next must not find her so
        s.teardown("her bodies gone", ctx -> {
            AnimationBlueprintComponent blueprint = blueprint(ctx);
            if (blueprint != null) {
                blueprint.physics().term();
            }
        });
        s.teardownServer("take her off", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s " + MOUNT));
    }

    /** Her entity's height a tick at a time, {@link #TICKS} of them. */
    private static void sample(ScenarioBuilder s, String what) {
        s.timeoutMs(20_000).waitUntil(TICKS + " ticks sampled " + what, ctx -> {
            List<double[]> heights = ctx.get(HEIGHTS);
            long tick = ctx.mc().level.getGameTime();
            if (heights.isEmpty() || heights.getLast()[0] != tick) {
                heights.add(new double[] {tick, ctx.mc().player.getY()});
            }
            return heights.size() > TICKS;
        });
    }

    private static boolean still(TestContext ctx) {
        List<double[]> heights = ctx.get(HEIGHTS);
        double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY, steps = 0;
        for (int i = 0; i < heights.size(); i++) {
            low = Math.min(low, heights.get(i)[1]);
            high = Math.max(high, heights.get(i)[1]);
            if (i > 0) {
                steps += Math.abs(heights.get(i)[1] - heights.get(i - 1)[1]);
            }
        }
        ctx.log("over " + heights.size() + " ticks, her entity between " + low + " and " + high + " (" + (high - low)
                + "), moved " + steps + " up and down in all");
        return high - low < 0.02 && steps < 0.05;
    }

    private static AnimationBlueprintComponent blueprint(TestContext ctx) {
        return EsUiTest.blueprintOf(ctx.mc().player);
    }

    /** What the physics backend's capsule under {@code entity} meets, or -1 for no capsule. */
    private static long capsuleMask(Entity entity) {
        var mover = ESEntityRuntime.mover(entity);
        if (mover != null && mover.target() instanceof PhysicsMovementTarget physical && physical.isFor(entity)) {
            for (Shape shape : physical.body().shapes()) {
                return shape.filter(new Filter()).maskBits;
            }
        }
        return -1;
    }
}
