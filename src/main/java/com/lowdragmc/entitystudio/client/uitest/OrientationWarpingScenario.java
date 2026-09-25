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
 * <p>The character's body is locked to the camera ({@code orientRotationToMovement} off), so holding A moves it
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
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the strafing sword character", ctx -> {
            var built = SwordCharacterExample.install(SOURCE, SwordSet.HF_MAN, NAME, false, true);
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
        // ⚠️ The same claim the foot placement scenario makes, on the prefab that scenario never
        // wears: this variant has a fourth control, and a warp that kept turning the hips onto the
        // travel underneath a full-body attack is doc 36 §9.14 happening again on a second prefab.
        s.check("every skeletal control on this variant hands the legs over too", ctx -> {
            var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
            return EsUiTest.everyControlHandsTheLegsOver(ctx, blueprint == null ? null : blueprint.instance(), 4);
        });

        s.group("holding A walks it left while it keeps facing the camera", g -> {
            g.step("hold A", ctx -> HeldKeys.left(ctx.mc().player));
            // the warp follows the body's travel, and the body takes a moment to get up to speed
            g.timeoutMs(15_000).waitUntil("it is travelling sideways and the node has followed", ctx -> {
                var bound = bound(ctx);
                return bound != null && bound.hasEvaluated()
                        && Math.abs(Math.abs(bound.appliedAngleDegrees()) - STRAFE_ANGLE) < 25f;
            });
            g.screenshot("20_strafing_left");
            // ⚠️ Against the body's OWN travel, read here rather than against STRAFE_ANGLE: the
            // wait above already knows the magnitude is 90, so comparing to 90 again would be its
            // echo. What is unproven until here is that the node turned the legs the way the body
            // is going and not the mirror of it — a sign the wait cannot see.
            g.check("the node applied the angle the body is actually travelling at", ctx -> {
                var bound = bound(ctx);
                if (bound == null) {
                    return false;
                }
                float travelling = travelDegrees(ctx);
                ctx.log("applied " + bound.appliedAngleDegrees() + "°, target " + bound.targetAngleDegrees()
                        + ", travelling at " + travelling + "°");
                return Math.abs(wrap(bound.appliedAngleDegrees() - travelling)) < 25f;
            });
            g.check("the lower body came round onto the travel, on the side it is travelling", ctx -> {
                float turned = turnedDegrees(ctx, SwordSet.HF_MAN.pelvisBone());
                return Math.abs(turned) > 45f && Math.signum(turned) == Math.signum(travelDegrees(ctx));
            });
            // ⚠️ The gate: a character that had simply spun round would pass everything above.
            g.check("and the chest did not, which is what makes it a warp", ctx ->
                    Math.abs(turnedDegrees(ctx, "Chest")) < 25f);
            g.step("let go", ctx -> HeldKeys.release(ctx.mc().player));
        });

        s.settleMs(800).screenshot("30_after");
        s.server("take it off", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es unmount @s body"));
        s.step("first person again", ctx ->
                ctx.mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
    }

    /**
     * How far a bone's forward has been turned off the body's facing — <b>signed</b>, positive to
     * the body's right, the same convention as {@code Calculate Direction} and the angle the node
     * reports.
     *
     * <p>⚠️⚠️ <b>{@link Float#NaN} when it cannot be read</b>, never 0. The gate this feeds is
     * "the chest did NOT turn", i.e. {@code < 25}, and a helper that answered 0 for a bone it could
     * not find would make that gate pass on a rig with no chest at all — the loudest assertion in
     * the scenario, satisfied by measuring nothing. NaN fails every comparison, so an unreadable
     * bone is red on both sides.
     */
    private static float turnedDegrees(TestContext ctx, String bone) {
        var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        var bound = bound(ctx);
        if (blueprint == null || bound == null) {
            return Float.NaN;
        }
        var pose = bound.model();
        int joint = blueprint.instance().binding().skeleton().indexOf(bone);
        if (joint < 0) {
            return Float.NaN;
        }
        var forward = pose.matrix(joint).transformDirection(new org.joml.Vector3f(0f, 0f, -1f));
        forward.y = 0f;
        if (forward.lengthSquared() < 1e-6f) {
            return Float.NaN;
        }
        forward.normalize();
        // atan2(x, −z): the rig faces −Z with its right at +X, so this is positive to the right —
        // the convention Calculate Direction, the node's angle and travelDegrees all use
        float degrees = (float) Math.toDegrees(Math.atan2(forward.x, -forward.z));
        ctx.log(bone + " is turned " + degrees + "° off the body's facing");
        return degrees;
    }

    /**
     * The direction the body is actually travelling, in degrees off its own facing — the scenario's
     * own answer to the question {@code Calculate Direction} answers inside the graph, computed from
     * the host's velocity so that the node's number has something independent to be checked against.
     * NaN while it is not moving.
     */
    private static float travelDegrees(TestContext ctx) {
        var player = ctx.mc().player;
        if (player == null) {
            return Float.NaN;
        }
        var velocity = player.getDeltaMovement();
        if (velocity.x * velocity.x + velocity.z * velocity.z < 1e-6) {
            return Float.NaN;
        }
        double travel = Math.toDegrees(Math.atan2(-velocity.x, velocity.z));
        return wrap((float) (travel - player.getYRot()));
    }

    /** Degrees folded into −180…180, so that a difference either side of the seam is small. */
    private static float wrap(float degrees) {
        return (float) (((degrees + 180.0) % 360.0 + 360.0) % 360.0 - 180.0);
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
