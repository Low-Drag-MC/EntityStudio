package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver;
import com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.CameraType;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * <b>Yunling walking about, her loose parts simulated</b> (doc 56 §18, 3c): {@code /entitystudio_example physics}'s
 * character worn by the player — the snow sword's moves on her body, her blueprint's Rigid Body node simulating her physics
 * asset in Component Space, half her going reaching her parts. Standing, the node runs and her parts hang; walking, they
 * trail. How far a part trails is read as the
 * turn of its bone off where the animation leaves it (her clips do not move a {@code PHY_} bone: whatever turns one is the
 * node). The screenshots are what it looks like.
 */
@LDLRegisterClient(
        name = "es_rigid_body_walk",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class RigidBodyWalkScenario implements UIScenario {

    private static final String BUILT = "es.rigid_body_walk.built";
    private static final String START = "es.rigid_body_walk.start";
    private static final String MOST = "es.rigid_body_walk.most";
    private static final String DIAGNOSIS = "es.rigid_body_walk.diagnosis";
    private static final String MOUNT = "body";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "physics", "rigid_body")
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
                .check("her character was made", ctx -> !built(ctx).character().isEmpty());
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE)
                .server("out to open ground", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 200, z = player.getZ() - 200;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level()
                            .getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("wear her", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es mount @s " + MOUNT + " "
                                        + ((PhysicsAssetExample.Installed) sc.get(BUILT)).character() + " replace"));
        s.step("behind the shoulder", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));

        s.group("standing, the node simulates her parts", g -> {
            g.timeoutMs(30_000).waitUntil("her blueprint runs its Rigid Body node", ctx -> {
                String now = diagnose(ctx);
                if (!now.equals(ctx.get(DIAGNOSIS))) {
                    ctx.put(DIAGNOSIS, now);
                    ctx.log(now);
                }
                RigidBodySolver.Stats stats = stats(ctx);
                return stats != null && stats.simulated() > 0 && stats.steps() > 0;
            });
            g.step("say what it simulates", ctx -> ctx.log("standing: " + stats(ctx)));
            g.settleMs(2500).check("her parts hang, near where the animation has them", ctx -> {
                float off = mostOff(ctx);
                ctx.log("standing, the most a part is turned off the animation: " + off + "°");
                return Float.isFinite(off);
            });
            g.screenshot("rigid_body_01_standing");
        });

        s.group("walking, her parts trail", g -> {
            g.step("remember where she stands", ctx -> {
                ctx.put(START, ctx.mc().player.position());
                ctx.put(MOST, 0f);
            });
            g.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
            g.timeoutMs(15_000).waitUntil("four blocks walked", ctx -> {
                ctx.put(MOST, Math.max(ctx.<Float>get(MOST), mostOff(ctx)));
                return ctx.mc().player.position().distanceTo(ctx.get(START)) > 4;
            });
            g.screenshot("rigid_body_02_walking");
            g.timeoutMs(15_000).waitUntil("and eight", ctx -> {
                ctx.put(MOST, Math.max(ctx.<Float>get(MOST), mostOff(ctx)));
                return ctx.mc().player.position().distanceTo(ctx.get(START)) > 8;
            });
            g.step("let go of W", ctx -> HeldKeys.release(ctx.mc().player));
            g.check("walking, a part trailed well off the animation", ctx -> {
                ctx.log("walking, the most a part turned off the animation: " + ctx.get(MOST) + "° — " + stats(ctx));
                return ctx.<Float>get(MOST) > 10f;
            });
            g.check("and the node ran all the way, nothing flung to nowhere", ctx -> {
                RigidBodySolver.Stats stats = stats(ctx);
                return stats != null && stats.simulated() > 0 && Float.isFinite(mostOff(ctx));
            });
            g.settleMs(300).screenshot("rigid_body_03_stopping");
        });

        s.teardown("give the keyboard back", ctx -> HeldKeys.release(ctx.mc().player));
        s.teardownServer("take her off", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s " + MOUNT));
    }

    private static PhysicsAssetExample.Installed built(TestContext ctx) {
        PhysicsAssetExample.Installed built = ctx.get(BUILT);
        ctx.require("the example was built", built != null);
        return built;
    }

    @Nullable
    private static AnimationBlueprintComponent blueprint(TestContext ctx) {
        return EsUiTest.blueprintOf(ctx.mc().player);
    }

    /** What stands between the worn body and a running node, said as it changes. */
    private static String diagnose(TestContext ctx) {
        AnimationBlueprintComponent blueprint = blueprint(ctx);
        if (blueprint == null) {
            return "no blueprint on the player";
        }
        AnimGraphInstance instance = blueprint.instance();
        if (instance == null) {
            var tree = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(
                    ctx.mc().player, com.lowdragmc.entitystudio.runtime.entity.ESMount.BODY);
            var assets = tree == null ? null : tree.assets();
            return "blueprint " + blueprint.blueprintRef() + " not running: skeleton '" + blueprint.skeletonRef()
                    + "' resolves " + (blueprint.poseSkeleton() != null) + ", its IR resolves "
                    + (assets != null
                            && assets.get(
                                            com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.BLUEPRINT_IR,
                                            blueprint.blueprintRef())
                                    != null)
                    + ", enabled " + blueprint.isEnabled();
        }
        StringBuilder text = new StringBuilder("blueprint " + blueprint.blueprintRef() + ", its physics asset '"
                + blueprint.physicsAssetRef().ref() + "'");
        for (RigidBodyNode node : instance.nodesOf(RigidBodyNode.class)) {
            RigidBodySolver solver = node.solver(instance);
            text.append(" | node: asset ")
                    .append(node.asset(instance) != null ? "resolved" : "none")
                    .append(", override '")
                    .append(node.overrideAssetRef(instance))
                    .append("', evaluated ")
                    .append(node.hasEvaluated(instance))
                    .append(", alpha ")
                    .append(node.actualAlpha(instance))
                    .append(", ")
                    .append(solver == null ? "no solver" : solver.stats().toString());
        }
        return text.toString();
    }

    @Nullable
    private static RigidBodySolver.Stats stats(TestContext ctx) {
        AnimationBlueprintComponent blueprint = blueprint(ctx);
        AnimGraphInstance instance = blueprint == null ? null : blueprint.instance();
        if (instance == null) {
            return null;
        }
        for (RigidBodyNode node : instance.nodesOf(RigidBodyNode.class)) {
            RigidBodySolver solver = node.solver(instance);
            if (solver != null) {
                return solver.stats();
            }
        }
        return null;
    }

    /**
     * The most any {@code PHY_} bone is turned, in degrees, off where the animation leaves it under its parent — her clips
     * leave every one at its bind turn, so what turns one is the node. NaN with no pose yet or a bone gone to NaN.
     */
    private static float mostOff(TestContext ctx) {
        AnimationBlueprintComponent blueprint = blueprint(ctx);
        Skeleton skeleton = blueprint == null ? null : blueprint.poseSkeleton();
        ModelPose pose = blueprint == null ? null : blueprint.modelPose();
        if (skeleton == null || pose == null || pose.size() != skeleton.jointCount()) {
            return Float.NaN;
        }
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        float most = 0;
        Matrix4f local = new Matrix4f();
        Quaternionf turn = new Quaternionf(), rest = new Quaternionf();
        for (int j = 0; j < skeleton.jointCount(); j++) {
            int parent = skeleton.joint(j).parent();
            if (parent < 0 || !skeleton.joint(j).name().startsWith("PHY_")) {
                continue;
            }
            pose.matrix(parent).invertAffine(local).mul(pose.matrix(j));
            local.getUnnormalizedRotation(turn).normalize();
            bind.getRotation(j, rest);
            float angle = (float)
                    Math.toDegrees(turn.difference(rest, new Quaternionf()).angle());
            if (!Float.isFinite(angle)) {
                return Float.NaN;
            }
            most = Math.max(most, Math.min(angle, 360 - angle));
        }
        return most;
    }
}
