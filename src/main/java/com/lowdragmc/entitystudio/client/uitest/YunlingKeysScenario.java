package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.gui.editor.example.YunlingKeys;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.physics.PhysicalAnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import net.minecraft.client.CameraType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>Yunling's physics, by her keys</b> (doc 56 §20.10): the physics example's character worn by the player, and each of
 * {@link YunlingKeys}' keys pressed as a person presses it — through the input layer and her script's physics nodes, on
 * the client that draws her: G lays her down on the ground, V shoves her along it, G stands her up again, H flings her
 * left arm and three seconds on the arm is the animation's again. The screenshots are what it looks like.
 */
@LDLRegisterClient(
        name = "es_yunling_keys",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class YunlingKeysScenario implements UIScenario {

    private static final String BUILT = "es.yunling_keys.built";
    private static final String MOUNT = "body";
    private static final String CENTRE = "es.yunling_keys.centre";
    private static final String HAND_REST = "es.yunling_keys.hand_rest";
    private static final String FRAMES = "es.yunling_keys.frames";
    private static final String FLUNG = "es.yunling_keys.flung";
    private static final String RISE_FIRST = "es.yunling_keys.rise_first";
    private static final String RISE_LAST = "es.yunling_keys.rise_last";
    private static final String RISE_STEP = "es.yunling_keys.rise_step";
    private static final String RISE_FRAMES = "es.yunling_keys.rise_frames";
    private static final String PELVIS = "es.yunling_keys.pelvis";
    private static final KeySpec FALL = KeySpec.raw(YunlingKeys.FALL_KEY);
    private static final KeySpec SHOVE = KeySpec.raw(YunlingKeys.SHOVE_KEY);
    private static final KeySpec BLOW = KeySpec.raw(YunlingKeys.BLOW_KEY);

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
                .check("her character was made", ctx -> !built(ctx).character().isEmpty());
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE)
                .server("out to open ground", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 200, z = player.getZ() - 200;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    // looking down enough to keep her in view as she falls back toward the camera
                    player.connection.teleport(x, y, z, 0f, 35f);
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
        s.timeoutMs(30_000).waitUntil("she is posed on her own client", ctx -> {
            AnimationBlueprintComponent blueprint = blueprint(ctx);
            return blueprint != null && blueprint.instance() != null && blueprint.modelPose() != null;
        });
        s.timeoutMs(10_000)
                .settleMs(1000)
                .waitUntil("on the ground", ctx -> ctx.mc().player.onGround());
        s.check(
                "her bodies meet entities, as the example sets",
                ctx -> blueprint(ctx).physics().meetsEntities());
        s.screenshot("yunling_keys_00_worn");

        s.group("G: she goes down", g -> {
            press(g, "G", FALL);
            g.timeoutMs(10_000)
                    .waitUntil(
                            "down: her top under 1.3 blocks",
                            ctx -> blueprint(ctx).isSimulatingPhysics("")
                                    && WorldRagdollScenario.boneHeights(blueprint(ctx), ctx.mc().player)[1]
                                            < WorldRagdollScenario.DOWN);
            g.check(
                    "her Rigid Body node let go, her walking held",
                    ctx -> !blueprint(ctx).allowsRigidBodyAnimNode()
                            && controller(ctx).isMoveInputIgnored());
            g.check(
                    "her box lets the level's bodies through",
                    ctx -> !EntityShapes.hasPhysicsCollision(ctx.mc().player));
            g.timeoutMs(5_000)
                    .waitUntilServer(
                            "and on the server, by her script's server RPC",
                            sc -> !EntityShapes.hasPhysicsCollision(sc.player()));
            g.settleMs(1500).step("say where her bones are", ctx -> {
                double[] span = WorldRagdollScenario.boneHeights(blueprint(ctx), ctx.mc().player);
                ctx.log("down, bones from " + span[0] + " to " + span[1] + " over her feet's ground");
            });
            g.check(
                    "nothing of her in the ground",
                    ctx -> WorldRagdollScenario.boneHeights(blueprint(ctx), ctx.mc().player)[0] > -0.3);
            g.screenshot("yunling_keys_01_down");
        });

        s.group("V: a shove slides her along where she faces", g -> {
            g.step("where she lies", ctx -> ctx.put(CENTRE, centre(ctx)));
            press(g, "V", SHOVE);
            g.timeoutMs(5_000).waitUntil("slid half a block", ctx -> slid(ctx) > 0.5);
            g.settleMs(1500).check("along where she faces", ctx -> {
                Vector3d moved = centre(ctx).sub(ctx.<Vector3d>get(CENTRE));
                double yaw = Math.toRadians(ctx.mc().player.getYRot());
                double along = -Math.sin(yaw) * moved.x + Math.cos(yaw) * moved.z;
                ctx.log("moved " + moved + ", " + along + " of it along where she faces");
                return along > 0.3;
            });
            // her box with her body: the ground under her pelvis, told the server, teleported to on both ends
            g.step(
                    "where her pelvis lies",
                    ctx -> ctx.put(PELVIS, blueprint(ctx).getCenterOfMass("")));
            g.timeoutMs(5_000).waitUntil("her box went with her, on this client", ctx -> {
                double off = across(ctx.mc().player.position(), ctx.get(PELVIS));
                ctx.log("her entity " + off + " across from her pelvis");
                return off < 0.3;
            });
            g.timeoutMs(5_000)
                    .waitUntilServer(
                            "and on the server", sc -> across(sc.player().position(), sc.get(PELVIS)) < 0.3);
            g.screenshot("yunling_keys_02_shoved");
        });

        s.group("G: she gets up again", g -> {
            g.step("G down", ctx -> {
                ClientKeys.hold(FALL, 1f);
                ctx.put(FRAMES, 0);
                ctx.put(RISE_FRAMES, 0);
            });
            // out of where she lay, over her blueprint's 0.3 s: from the frame she lets go her top bone rises over
            // frames,
            // not in one — followed from the press on (held a few frames, as a person presses), or the rise is half
            // over
            g.timeoutMs(10_000).waitUntil("up, followed for 40 frames", ctx -> {
                int frames = ctx.<Integer>get(FRAMES) + 1;
                ctx.put(FRAMES, frames);
                if (frames == 3) {
                    ClientKeys.hold(FALL, 0f);
                }
                if (blueprint(ctx).isSimulatingPhysics("")) {
                    return false;
                }
                double top = WorldRagdollScenario.boneHeights(blueprint(ctx), ctx.mc().player)[1];
                if (ctx.get(RISE_FIRST) == null) {
                    ctx.put(RISE_FIRST, top);
                    ctx.put(RISE_STEP, 0.0);
                } else {
                    ctx.put(RISE_STEP, Math.max(ctx.<Double>get(RISE_STEP), top - ctx.<Double>get(RISE_LAST)));
                }
                ctx.put(RISE_LAST, top);
                int rising = ctx.<Integer>get(RISE_FRAMES) + 1;
                ctx.put(RISE_FRAMES, rising);
                return rising >= 40 && frames >= 3;
            });
            g.check("she rose from where she lay over several frames", ctx -> {
                double first = ctx.get(RISE_FIRST), last = ctx.get(RISE_LAST), step = ctx.get(RISE_STEP);
                ctx.log("her top bone " + first + " as she let go, " + last + " up; at most " + step + " in a frame");
                return first < WorldRagdollScenario.DOWN && last - first > 0.4 && step < 0.5 * (last - first);
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "drawn as her animation has her",
                            ctx -> !blueprint(ctx).isSimulatingPhysics("")
                                    && WorldRagdollScenario.poseOffAnimation(blueprint(ctx)) < 1e-3);
            g.check("her walking back", ctx -> !controller(ctx).isMoveInputIgnored());
            g.check("up where she lay, not where she fell", ctx -> {
                double off = across(ctx.mc().player.position(), ctx.get(PELVIS));
                ctx.log("standing " + off + " across from where her pelvis lay");
                return off < 0.3;
            });
            g.check("her box meets the level's bodies again", ctx -> EntityShapes.hasPhysicsCollision(ctx.mc().player));
            g.timeoutMs(5_000)
                    .waitUntilServer("and on the server", sc -> EntityShapes.hasPhysicsCollision(sc.player()));
            g.check(
                    "her bodies let go, what swings her Rigid Body node's again",
                    ctx -> blueprint(ctx).allowsRigidBodyAnimNode()
                            && blueprint(ctx).physics().instance() == null);
            // the node starts from the animation, her sleeves out level as modelled: they fall in a third of a second
            // (⚠️ a settle waits after its own step: this one, not the screenshot's)
            g.settleMs(1500).step("a moment for her sleeves to fall", ctx -> {});
            g.screenshot("yunling_keys_03_up");
        });

        s.group("H: a blow flings her left arm, and it comes back", g -> {
            g.step("where her hand hangs", ctx -> ctx.put(HAND_REST, WorldRagdollScenario.hand(blueprint(ctx))));
            press(g, "H", BLOW);
            // ⚠️ about 0.26 at most: her shoulder and elbow are the generator's 45° joints (Unreal's default — it knows
            // no
            // humanoid by her bones' names), and the arm swings to the limit
            g.timeoutMs(3_000).waitUntil("the arm simulates, pulled, and is flung", ctx -> {
                double off = WorldRagdollScenario.hand(blueprint(ctx)).distance(ctx.<Vector3f>get(HAND_REST));
                ctx.put(FLUNG, Math.max(off, ctx.get(FLUNG, 0.0)));
                return blueprint(ctx).isSimulatingPhysics(YunlingKeys.FOREARM)
                        && blueprint(ctx).physics().physicalAnimation(pull(ctx), YunlingKeys.FOREARM) != null
                        && off > 0.2;
            });
            g.step(
                    "how far it was flung",
                    ctx -> ctx.log("her hand flung " + ctx.<Double>get(FLUNG) + " blocks off where it hung, so far"));
            g.check("only the arm: she still stands", ctx -> !blueprint(ctx).isSimulatingPhysics(""));
            g.screenshot("yunling_keys_04_struck");
            g.timeoutMs(6_000)
                    .waitUntil(
                            "three seconds on, handed back as from G",
                            ctx -> blueprint(ctx).allowsRigidBodyAnimNode()
                                    && blueprint(ctx).physics().instance() == null);
            g.check(
                    "its pulls let go",
                    ctx -> pull(ctx).physicalAnimation(YunlingKeys.ARM) == null
                            && pull(ctx).physicalAnimation(YunlingKeys.FOREARM) == null);
            g.settleMs(1500).step("a moment for her sleeves to fall", ctx -> {});
            g.screenshot("yunling_keys_05_arm_back");
        });

        s.teardown("let go of the keys", ctx -> {
            for (KeySpec key : new KeySpec[] {FALL, SHOVE, BLOW}) {
                ClientKeys.hold(key, 0f);
            }
        });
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

    /** A press as a person makes one: held for a few frames, then let go. */
    private static void press(ScenarioBuilder g, String label, KeySpec key) {
        g.step(label + " down", ctx -> {
            ClientKeys.hold(key, 1f);
            ctx.put(FRAMES, 0);
        });
        g.waitUntil(label + " held a few frames", ctx -> {
            int frames = ctx.<Integer>get(FRAMES) + 1;
            ctx.put(FRAMES, frames);
            return frames >= 3;
        });
        g.step(label + " up", ctx -> ClientKeys.hold(key, 0f));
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

    private static PhysicalAnimationComponent pull(TestContext ctx) {
        return blueprint(ctx).owner().root().getComponentInChildren(PhysicalAnimationComponent.class);
    }

    private static ControllerComponent controller(TestContext ctx) {
        return blueprint(ctx).owner().root().getComponentInChildren(ControllerComponent.class);
    }

    /** How far apart two places are across the ground. */
    private static double across(Vec3 entity, Vector3d place) {
        return Math.hypot(entity.x - place.x, entity.z - place.z);
    }

    /** Her bodies' centre of mass, in the world. */
    private static Vector3d centre(TestContext ctx) {
        return blueprint(ctx).getSkeletalCenterOfMass();
    }

    private static double slid(TestContext ctx) {
        Vector3d now = centre(ctx), then = ctx.get(CENTRE);
        return Math.hypot(now.x - then.x, now.z - then.z);
    }
}
