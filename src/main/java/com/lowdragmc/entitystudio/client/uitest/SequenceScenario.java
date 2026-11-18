package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.sequence.SequenceEye;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceDemo;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A sequence's client half (doc 69, batch 1): the server plays the demo finisher, and this client — its viewer —
 * is told of it, makes the sequence's camera for itself, looks through it where the keys have it, and gets its own
 * view back when the sequence ends.</b>
 *
 * <p>Through the real {@code /es sequence} commands. What a server plays (bodies moved, the kill said) is
 * {@code SequenceGameTest}'s; here it is only checked that it reached this side too.
 */
@LDLRegisterClient(
        name = "es_sequence",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SequenceScenario implements UIScenario {

    private static final String TYPE_BEFORE = "es.sequence_type_before";
    private static final String CAMERA_TREE = "es.sequence_camera_tree";
    private static final String VICTIM = "es.sequence_victim";

    /** Held here for the picture and the measurements: just before the blow, the camera pushed in. */
    private static final float HELD_AT = 1.4f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "camera", "sequence")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("close whatever is open", ctx -> ctx.mc().setScreen(null));
        s.setGameMode(GameType.CREATIVE)
                .step(
                        "remember how the player was looking",
                        ctx -> ctx.put(TYPE_BEFORE, ctx.mc().options.getCameraType()));
        // however it ends: a playback left running would hold the next scenario's view
        s.teardown("stop whatever sequence is still playing", ctx -> {
            var server = ctx.mc().getSingleplayerServer();
            if (server != null) {
                server.execute(() -> server.getAllLevels().forEach(Sequences::stopAll));
            }
        });
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.esCommand(s, "sequence demo");
        s.timeoutMs(20_000)
                .waitUntil("this client is told of the playback", ctx -> playing(ctx) != null)
                .waitUntil(
                        "and looks through the sequence's camera", ctx -> SequenceEye.isHeld() && throughMarker(ctx));
        // held first, then moved: a playback moved first plays on for the ticks before it is held
        EsUiTest.esCommand(s, "sequence pause");
        EsUiTest.esCommand(s, "sequence seek " + HELD_AT);
        s.timeoutMs(20_000)
                .waitUntil("the client follows the server there and holds", ctx -> {
                    SequencePlayer playing = playing(ctx);
                    return playing != null
                            && playing.status() == SequencePlayer.Status.PAUSED
                            && Math.abs(playing.time() - HELD_AT) < 1e-3f;
                })
                .settleMs(400);

        s.group("the viewer looks through the sequence's own camera", g -> g.check(
                        "the view is where the camera's tree stands", ctx -> {
                            PrefabInstance tree = cameraTree(ctx);
                            Vec3 at = ctx.mc().gameRenderer.getMainCamera().getPosition();
                            ctx.log("camera at " + at + ", its tree at " + tree.placedPosition());
                            return at.distanceTo(tree.placedPosition()) < 0.01;
                        })
                .check("which is where the keys have it from the origin: beside the pair, at head height", ctx -> {
                    // the demo's keys either side of this moment: (2.6, 1.6, 1) at 1.2 s, (1.6, 1.5, 1.4) at 1.5 s
                    SequencePlayer playing = playing(ctx);
                    Vec3 middle = playing.origin().toLevel(2.1f, 1.55f, 1.2f);
                    Vec3 at = cameraTree(ctx).placedPosition();
                    ctx.log("tree at " + at + ", the keys around " + middle);
                    return at.distanceTo(middle) < 1.0;
                })
                .check("⭐ looking the way the keys turn it, not the other way", ctx -> {
                    PrefabInstance tree = cameraTree(ctx);
                    Vector3f keyed = Orientation.yawPitchRollOf(tree.placedRotation(), new Vector3f());
                    Camera camera = ctx.mc().gameRenderer.getMainCamera();
                    ctx.log("camera yaw " + camera.getYRot() + " pitch " + camera.getXRot() + ", keyed " + keyed);
                    return Math.abs(Mth.wrapDegrees(camera.getYRot() - keyed.x)) < 0.5f
                            && Math.abs(camera.getXRot() - keyed.y) < 0.5f;
                })
                .check("⭐ and at the victim: the villager is in front of the lens", ctx -> {
                    Villager victim = villager(ctx);
                    Camera camera = ctx.mc().gameRenderer.getMainCamera();
                    if (victim == null) {
                        return false;
                    }
                    Vec3 to = victim.getEyePosition()
                            .subtract(camera.getPosition())
                            .normalize();
                    double facing = to.dot(new Vec3(camera.getLookVector()));
                    ctx.log("the victim is " + facing + " along the lens");
                    return facing > 0.8;
                })
                .check("with the lens the property track keys: pushed in", ctx -> {
                    CameraComponent lens = cameraTree(ctx).root().getComponentInChildren(CameraComponent.class);
                    ctx.log("fov " + lens.fov);
                    return lens.fov > 38f && lens.fov < 60f;
                })
                .check(
                        "from somewhere the player is not",
                        ctx -> ctx.mc().player != null
                                && ctx.mc()
                                                .gameRenderer
                                                .getMainCamera()
                                                .getPosition()
                                                .distanceTo(ctx.mc().player.position())
                                        > 1.0));
        s.screenshot("10_sequence_camera_before_the_blow");
        s.step("remember the camera and the victim, to see what becomes of them", ctx -> {
            ctx.put(CAMERA_TREE, cameraTree(ctx));
            Villager victim = villager(ctx);
            if (victim == null) {
                throw new IllegalStateException("the victim never reached this client");
            }
            ctx.put(VICTIM, victim);
        });

        EsUiTest.esCommand(s, "sequence resume");
        s.timeoutMs(30_000)
                .waitUntil("the sequence plays out and this client lets go of it", ctx -> playing(ctx) == null)
                .settleMs(300);
        s.group("and the view is the player's again", g -> g.check("nothing holds it", ctx -> !SequenceEye.isHeld())
                .check("looked through the player", ctx -> ctx.mc().getCameraEntity() == ctx.mc().player)
                .check(
                        "the way they were looking before",
                        ctx -> ctx.mc().options.getCameraType() == ctx.get(TYPE_BEFORE))
                .check(
                        "the sequence's camera is gone from the level",
                        ctx -> ctx.get(CAMERA_TREE) instanceof PrefabInstance tree && tree.isDestroyed())
                .check(
                        "⭐ and the kill it said was heard: the victim is dead",
                        ctx -> ctx.get(VICTIM) instanceof Villager victim && !victim.isAlive()));
        s.screenshot("20_view_given_back");
    }

    @Nullable
    private static SequencePlayer playing(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        List<SequencePlayer> playing = Sequences.playing(ctx.mc().level);
        return playing.isEmpty() ? null : playing.get(0);
    }

    private static boolean throughMarker(TestContext ctx) {
        return ctx.mc().getCameraEntity() instanceof Marker;
    }

    @Nullable
    private static PrefabInstance cameraTreeOrNull(TestContext ctx) {
        SequencePlayer playing = playing(ctx);
        SequenceTarget target = playing == null ? null : playing.target(SequenceDemo.CAMERA);
        return target == null ? null : target.local();
    }

    private static PrefabInstance cameraTree(TestContext ctx) {
        PrefabInstance tree = cameraTreeOrNull(ctx);
        if (tree == null) {
            throw new IllegalStateException("the sequence has no camera on this client");
        }
        return tree;
    }

    @Nullable
    private static Villager villager(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        for (var entity : ctx.mc().level.entitiesForRendering()) {
            if (entity instanceof Villager villager) {
                return villager;
            }
        }
        return null;
    }
}
