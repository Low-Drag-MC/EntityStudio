package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OrientationWarpingNode;
import com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordSet;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * <b>One forward walk, walked sideways</b> — the strafing sword character, and the thing Orientation
 * Warping is for (doc 36 §9.16).
 *
 * <p>The character's body is locked to the camera ({@code bodyLookLeash} 0), so holding A moves it
 * left while it goes on facing forward. Without the node the animation's legs point at the camera
 * and the whole body slides; with it the lower body turns onto the travel and the spine turns back,
 * so the chest still faces the camera and the legs face the way it is going.
 *
 * <p><b>What is asserted is the difference between those two sentences</b>, on the live rig:
 * <ul>
 *   <li>the node ran, and the angle it applied matches the angle the body is actually travelling
 *       at — not a number it invented;</li>
 *   <li>the IK foot root came round onto the travel;</li>
 *   <li>the chest did <b>not</b>, which is the half that makes it a warp rather than a turn.</li>
 * </ul>
 *
 * <p>⚠️ The last one is the gate. Turning the whole character is trivial and the mover already does
 * it; the claim here is that the upper body stayed put while the lower body moved, and a test that
 * only checked the legs would pass on a character that had simply spun round.
 */
@LDLRegisterClient(name = "es_orientation_warping", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class OrientationWarpingScenario implements UIScenario {

    private static final String SOURCE = "hf_man";
    private static final String NAME = "HfManStrafe";
    private static final String BUILT = "es.strafe.built";
    /** Degrees of travel-versus-facing a held strafe key should produce. */
    private static final float STRAFE_ANGLE = 90f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "animation", "ik")
                .guiScale(2).scenarioTimeoutMs(420_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the strafing sword character", ctx -> {
            var built = SwordCharacterExample.install(SOURCE, SwordSet.HF_MAN, NAME, 0f, true);
            ctx.put(BUILT, built);
            ctx.log("prefab " + built.prefabRef() + ", missing " + built.missingClips());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.server("stand the player on open ground", sc -> {
            var player = sc.player();
            int bx = (int) Math.floor(player.getX()), bz = (int) Math.floor(player.getZ());
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(bx + 0.5, y, bz + 0.5, 180f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE)
                .server("wear it", sc -> sc.server().getCommands().performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es mount @s body " + built(sc).prefabRef() + " replace"));
        s.step("watch from behind", ctx ->
                ctx.mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(30_000).waitUntil("the graph resolves and the warp is in it", ctx -> node(ctx) != null);
        s.settleMs(600).screenshot("10_standing");

        s.group("holding A walks it left while it keeps facing the camera", g -> {
            g.step("hold A", ctx -> HeldKeys.left(ctx.mc().player));
            // the warp follows the body's travel, and the body takes a moment to get up to speed
            g.timeoutMs(15_000).waitUntil("it is travelling sideways and the node has followed", ctx -> {
                var bound = bound(ctx);
                return bound != null && bound.hasEvaluated()
                        && Math.abs(Math.abs(bound.appliedAngleDegrees()) - STRAFE_ANGLE) < 25f;
            });
            g.screenshot("20_strafing_left");
            g.check("the node applied the angle the body is actually travelling at", ctx -> {
                var bound = bound(ctx);
                if (bound == null) {
                    return false;
                }
                ctx.log("applied " + bound.appliedAngleDegrees() + "°, target " + bound.targetAngleDegrees());
                return Math.abs(Math.abs(bound.appliedAngleDegrees()) - STRAFE_ANGLE) < 25f;
            });
            g.check("the lower body came round onto the travel", ctx ->
                    turnedDegrees(ctx, SwordSet.HF_MAN.pelvisBone()) > 45f);
            // ⚠️ The gate: a character that had simply spun round would pass everything above.
            g.check("and the chest did not, which is what makes it a warp", ctx ->
                    turnedDegrees(ctx, "Chest") < 25f);
            g.step("let go", ctx -> HeldKeys.release(ctx.mc().player));
        });

        s.settleMs(800).screenshot("30_after");
        s.server("take it off", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es unmount @s body"));
        s.step("first person again", ctx ->
                ctx.mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
    }

    /** How far a bone's forward has been turned off the body's facing, degrees. */
    private static float turnedDegrees(TestContext ctx, String bone) {
        var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        var bound = bound(ctx);
        if (blueprint == null || bound == null) {
            return 0f;
        }
        var pose = bound.model();
        int joint = blueprint.instance().binding().skeleton().indexOf(bone);
        if (joint < 0) {
            return 0f;
        }
        var forward = pose.matrix(joint).transformDirection(new org.joml.Vector3f(0f, 0f, -1f));
        forward.y = 0f;
        if (forward.lengthSquared() < 1e-6f) {
            return 0f;
        }
        forward.normalize();
        float degrees = (float) Math.toDegrees(Math.atan2(-forward.x, -forward.z));
        ctx.log(bone + " is turned " + degrees + "° off the body's facing");
        return Math.abs(degrees);
    }

    private static OrientationWarpingNode node(TestContext ctx) {
        AnimationBlueprintComponent blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        AnimGraphInstance instance = blueprint == null ? null : blueprint.instance();
        if (instance == null) {
            return null;
        }
        var nodes = instance.nodesOf(OrientationWarpingNode.class);
        return nodes.isEmpty() ? null : nodes.getFirst();
    }

    private static OrientationWarpingNode.Bound bound(TestContext ctx) {
        OrientationWarpingNode node = node(ctx);
        AnimationBlueprintComponent blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        return node == null || blueprint == null || blueprint.instance() == null
                ? null : node.bound(blueprint.instance());
    }

    private static SwordCharacterExample.Installed built(com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        return sc.get(BUILT);
    }
}
