package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.builtin.PoseSourceDebugger;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.render.OutlineView;
import com.lowdragmc.entitystudio.client.render.PhysicsBodyOutlines;
import com.lowdragmc.entitystudio.core.physics.PhysicalAnimationSettings;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent;
import com.lowdragmc.entitystudio.runtime.physics.PhysicalAnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>Yunling falls down in the world</b> (doc 56 §20, 5a): {@code /es example physics}'s character spawned in front
 * of the player, her pose source's bodies put in the client level's physics and simulated — she falls onto the ground and
 * lies there, a push slides her along it and she is still drawn though she has left her entity's box, and let go she stands
 * in her animation again. Her Rigid Body node is switched off while she falls, as a game does in UE (the node's parts
 * would be simulated twice). Her Physical Animation component makes no bodies for her blueprint switched off, and named a
 * source that is then removed, it pulls hers again. The screenshots are what it looks like.
 */
@LDLRegisterClient(
        name = "es_world_ragdoll",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WorldRagdollScenario implements UIScenario {

    private static final String BUILT = "es.world_ragdoll.built";
    private static final String ROOT_BEFORE = "es.world_ragdoll.root_before";
    private static final String PULL = "es.world_ragdoll.pull";
    private static final String HAND_REST = "es.world_ragdoll.hand_rest";
    private static final String FURTHEST = "es.world_ragdoll.furthest";
    private static final String BACK_SINCE = "es.world_ragdoll.back_since";
    private static final String HEAD_LIES = "es.world_ragdoll.head_lies";
    private static final String SOURCE = "es.world_ragdoll.source";
    private static final String PROBE = "es.world_ragdoll.probe";
    private static final String BODIES_OFF = "es.world_ragdoll.bodies_off";
    /** Her left upper arm */
    private static final String ARM = "Dabi_L";
    /** Her top bone under this over her feet is not standing */
    static final double DOWN = 1.3;

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "physics", "ragdoll")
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
                        "/es example physics",
                        ctx -> ctx.log("built " + ctx.put(BUILT, PhysicsAssetExample.install("Example"))))
                .check("her character was made", ctx -> !built(ctx).character().isEmpty());
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE)
                .server("out to open ground, looking a little down", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 200, z = player.getZ() + 200;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 25f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("her, three blocks ahead", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es spawn " + ((PhysicsAssetExample.Installed) sc.get(BUILT)).character()));
        s.timeoutMs(30_000).waitUntil("she is posed on the client", ctx -> {
            AnimationBlueprintComponent blueprint = blueprint(ctx);
            return blueprint != null && blueprint.modelPose() != null && blueprint.poseSkeleton() != null;
        });
        // ⚠️ landed and standing, not in the air: spawned, she may still be falling in her jump pose, a block shorter
        // than she stands (a run measured her standing at 1.03 and her fallen top was then too tall for it)
        s.timeoutMs(10_000).settleMs(1000).waitUntil("she stands on the ground", ctx -> EsUiTest.nearestStudioEntity(
                        ctx)
                .onGround());
        s.screenshot("world_ragdoll_00_standing");

        s.group("let fall, she comes down onto the ground", g -> {
            g.step("how tall she stands", ctx -> {
                double[] span = boneHeights(ctx);
                ctx.log("standing, bones from " + span[0] + " to " + span[1] + " over her feet's ground");
            });
            g.step("simulate her (her Rigid Body node off)", ctx -> {
                AnimationBlueprintComponent blueprint = blueprint(ctx);
                blueprint.setAllowRigidBodyAnimNode(false);
                PoseSourcePhysics physics = blueprint.physicsInLevel();
                ctx.require("her level has physics", physics != null);
                physics.setSimulatePhysics(true);
            });
            g.check("her bodies are made in the level and simulate", ctx -> {
                PoseSourcePhysics physics = blueprint(ctx).physics();
                return physics.instance() != null && physics.isBlending();
            });
            // ⚠️ where she is, not at the level's zero: a tree's transforms are its entity's frame, and her bodies were
            // once
            // made from them as they were — drawn right (the same mistake both ways), falling onto the ground at the
            // origin
            g.check("her bodies are made where she stands", ctx -> {
                var running = blueprint(ctx).physics().instance();
                Vector3d at = running.body(0).position(new Vector3d());
                StudioEntity entity = EsUiTest.nearestStudioEntity(ctx);
                ctx.log("her first body at " + at + ", she at " + entity.position());
                return at.distance(entity.getX(), entity.getY(), entity.getZ()) < 3;
            });
            // fallen, not lying flat: a body let go standing may come down sitting, as a ragdoll does (a run had her
            // top at
            // 1.19). ⚠️ Not against how tall she stood: her stances stand her from 1.5 to 1.7
            g.timeoutMs(10_000).waitUntil("she came down: her top under 1.3 blocks", ctx -> boneHeights(ctx)[1] < DOWN);
            g.settleMs(1500).step("say where her bones are", ctx -> {
                double[] span = boneHeights(ctx);
                ctx.log("fallen, bones from " + span[0] + " to " + span[1] + " over her feet's ground");
            });
            g.check("nothing of her in the ground, still down", ctx -> {
                double[] span = boneHeights(ctx);
                return span[0] > -0.3 && span[1] < DOWN;
            });
            g.screenshot("world_ragdoll_01_fallen");
            // what getting up would blend out of (UE's SavePoseSnapshot + Pose Snapshot node)
            // ⚠️ How she is drawn read in the frame it is kept, not the next: still settling, her head had moved past
            // the millimetre by then (12-16)
            g.step("keep how she lies", ctx -> {
                AnimationBlueprintComponent blueprint = blueprint(ctx);
                Skeleton skeleton = blueprint.poseSkeleton();
                int head = skeleton.indexOf("Head");
                ModelPose drawn = blueprint.modelPose();
                ctx.put(
                        HEAD_LIES,
                        new Matrix4f(drawn.matrix(skeleton.joint(head).parent()))
                                .invertAffine()
                                .mul(drawn.matrix(head))
                                .getTranslation(new Vector3f()));
                blueprint.savePoseSnapshot("Ragdoll");
            });
            g.check("kept as she is drawn lying", ctx -> {
                AnimationBlueprintComponent blueprint = blueprint(ctx);
                var kept = blueprint.instance() == null
                        ? null
                        : blueprint.instance().poseSnapshot("Ragdoll");
                if (kept == null || !kept.isValid()) {
                    return false;
                }
                Skeleton skeleton = blueprint.poseSkeleton();
                int head = skeleton.indexOf("Head");
                ModelPose drawn = blueprint.modelPose();
                Vector3f liesNow = new Matrix4f(
                                drawn.matrix(skeleton.joint(head).parent()))
                        .invertAffine()
                        .mul(drawn.matrix(head))
                        .getTranslation(new Vector3f());
                Vector3f lies = ctx.get(HEAD_LIES);
                float off = lies.distance(kept.localTransforms().getTranslation(head, new Vector3f()));
                ctx.log("kept " + off + " off how she was drawn, " + lies.distance(liesNow) + " moved since");
                return kept.boneCount() == skeleton.jointCount() && off < 1e-3;
            });
        });

        s.group("a push slides her, and she is drawn where her bodies are", g -> {
            // the script's node, as a blast would call it: low at her side, every body within three blocks shoved away
            // and
            // up off the ground (straight along it, friction stopped her within a block)
            g.step("a radial impulse beside her", ctx -> {
                Vector3d root = rootInWorld(ctx);
                ctx.put(ROOT_BEFORE, root);
                blueprint(ctx)
                        .addRadialImpulse(
                                new Vector3d(root.x - 1, root.y - 0.8, root.z),
                                3,
                                8,
                                RadialForceComponent.Falloff.CONSTANT,
                                true);
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "she slid more than a block",
                            ctx -> rootInWorld(ctx).distance(ctx.<Vector3d>get(ROOT_BEFORE)) > 1);
            g.settleMs(1500)
                    .step(
                            "say where she slid to",
                            ctx -> ctx.log("her root from " + ctx.get(ROOT_BEFORE) + " to " + rootInWorld(ctx)));
            // culled by where her skinned mesh draws, its bounds her bodies where they lie (doc 62)
            g.check("her entity's box for culling holds where she lies now, off its own box", ctx -> {
                StudioEntity entity = EsUiTest.nearestStudioEntity(ctx);
                Vector3d root = rootInWorld(ctx);
                Vec3 at = new Vec3(root.x, root.y, root.z);
                var culled = RenderBounds.cullingBox(entity);
                ctx.log("own box " + entity.getBoundingBox() + ", for culling " + culled);
                return !entity.getBoundingBox().inflate(0.5).contains(at) && culled.contains(at);
            });
            g.screenshot("world_ragdoll_02_pushed");
        });

        // ⚠️ a baseline first, as es_collider_outline's: "there are magenta pixels" measures nothing on a screen with
        // her
        // textures on it, only "more than with nothing drawn" does
        s.group("F3+B draws her bodies, F3+V picks what it draws", g -> {
            g.step("hitboxes hidden, the view everything", ctx -> {
                ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false);
                OutlineView.set(OutlineView.ALL);
            });
            g.settleMs(400).step("count her bodies' colours with nothing drawn", ctx -> {
                ctx.put(BODIES_OFF, bodyPixels());
                ctx.log("baseline: " + ctx.get(BODIES_OFF));
            });
            g.step("F3+V with hitboxes hidden", ctx -> OutlineView.cycle());
            g.check(
                    "it showed them, in the view it was on",
                    ctx -> ctx.mc().getEntityRenderDispatcher().shouldRenderHitBoxes()
                            && OutlineView.current() == OutlineView.ALL);
            g.timeoutMs(5_000)
                    .waitUntil("her bodies are drawn", ctx -> bodyPixels() > ctx.<Integer>get(BODIES_OFF) + 40);
            g.screenshot("world_ragdoll_02b_bodies");
            g.step("F3+V", ctx -> OutlineView.cycle());
            g.check("colliders only", ctx -> OutlineView.current() == OutlineView.COLLIDERS);
            g.timeoutMs(5_000)
                    .waitUntil("her bodies are not drawn", ctx -> bodyPixels() <= ctx.<Integer>get(BODIES_OFF) + 10);
            g.step("F3+V", ctx -> OutlineView.cycle());
            g.check("physics only", ctx -> OutlineView.current() == OutlineView.PHYSICS);
            g.timeoutMs(5_000)
                    .waitUntil("her bodies are drawn again", ctx -> bodyPixels() > ctx.<Integer>get(BODIES_OFF) + 40);
            g.screenshot("world_ragdoll_02c_physics_only");
            g.check("the debugger says what her bodies are doing", ctx -> {
                List<DebugLine> lines = new ArrayList<>();
                PoseSourceDebugger.INSTANCE.describe(DebugContext.<PoseSourceComponent>of(blueprint(ctx)), lines);
                StringBuilder text = new StringBuilder();
                lines.forEach(line -> text.append(line.text()).append('\n'));
                ctx.log(text.toString());
                return text.indexOf("Physics") >= 0
                        && text.indexOf(" simulating") >= 0
                        && text.indexOf("a ragdoll") >= 0;
            });
            g.step("hitboxes hidden, the view back", ctx -> {
                ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false);
                OutlineView.set(OutlineView.ALL);
            });
        });

        s.group("let go, she stands in her animation again", g -> {
            g.step("stop simulating", ctx -> blueprint(ctx).physics().setSimulatePhysics(false));
            g.timeoutMs(10_000)
                    .waitUntil("she is drawn as her animation has her again", ctx -> poseOffAnimation(ctx) < 1e-3);
            // her Rigid Body node starts again with her bodies where the animation has them: her wide sleeves as
            // modelled,
            // about square to the forearm, so out level with her arms down — gravity has them hanging within a third of
            // a
            // second (measured), and the picture waits past that
            g.settleMs(1500).step("her bodies gone, her node back", ctx -> {
                AnimationBlueprintComponent blueprint = blueprint(ctx);
                blueprint.physics().term();
                blueprint.setAllowRigidBodyAnimNode(true);
            });
            g.screenshot("world_ragdoll_03_standing_again");
        });

        // a hit reaction as UE makes one: her left arm simulating, a Physical Animation component pulling it to the
        // animation, a blow on the forearm — flung, then back where the animation has it
        s.group("a blow flings her arm and the pull brings it back", g -> {
            g.step("her arm simulates, pulled to the animation", ctx -> {
                AnimationBlueprintComponent blueprint = blueprint(ctx);
                // ⚠️ hers, the one her keys pull with: a second is refused (one to an object), and one not added pulls
                // nothing — the arm still came back, by gravity, so this went unseen
                PhysicalAnimationComponent pull = blueprint.owner().getComponent(PhysicalAnimationComponent.class);
                ctx.require("her character has a physical animation component", pull != null && pull.isActive());
                pull.applyPhysicalAnimationSettingsBelow(ARM, softPull(), true);
                blueprint.setAllBodiesBelowSimulatePhysics(ARM, true, true);
                ctx.put(PULL, pull);
            });
            g.check(
                    "the component's pull on her forearm",
                    ctx -> blueprint(ctx).physics().physicalAnimation(ctx.get(PULL), "Xiaobi_L") != null);
            // ⚠️ a settle waits after its own step: the arm comes to rest after this one
            g.settleMs(1500).step("her bodies made again", ctx -> {
                blueprint(ctx).physics().term();
                blueprint(ctx).setAllBodiesBelowSimulatePhysics(ARM, true, true);
            });
            g.check(
                    "the component put its pull on the new ones",
                    ctx -> blueprint(ctx).physics().physicalAnimation(ctx.get(PULL), "Xiaobi_L") != null);
            g.step("where it rests under the pull", ctx -> {
                Vector3f rest = hand(ctx);
                ctx.log("her hand rests " + handOffAnimation(ctx) + " off the animation, at " + rest);
                ctx.put(HAND_REST, rest);
            });
            g.check(
                    "the arm simulates, the rest of her does not",
                    ctx -> blueprint(ctx).isSimulatingPhysics("Xiaobi_L")
                            && !blueprint(ctx).isSimulatingPhysics("Head"));
            g.step("a blow on the forearm", ctx -> blueprint(ctx).addImpulse(new Vector3f(0, 4, 10), "Xiaobi_L", true));
            g.timeoutMs(3_000).waitUntil("flung", ctx -> {
                double off = hand(ctx).distance(ctx.<Vector3f>get(HAND_REST));
                ctx.put(FURTHEST, off);
                return off > 0.2;
            });
            g.screenshot("world_ragdoll_04_arm_flung");
            // ⚠️ Not back to the very place: under the soft pull her hand comes to rest against her body, and where
            // differs by up to ~8 cm (0.05 and 0.13 off the animation in two runs); a blow has left it 7–8 cm and over
            // 10 cm from where it was. Back is within half the way it was flung, and never 15 cm, and staying there:
            // with no pull it stays 20 cm off.
            g.timeoutMs(6_000).waitUntil("pulled back, and staying back", ctx -> {
                double off = hand(ctx).distance(ctx.<Vector3f>get(HAND_REST));
                double furthest = Math.max(ctx.<Double>get(FURTHEST), off);
                ctx.put(FURTHEST, furthest);
                if (off >= Math.min(furthest / 2, 0.15)) {
                    ctx.state().remove(BACK_SINCE);
                    return false;
                }
                long now = System.currentTimeMillis();
                Long since = ctx.get(BACK_SINCE);
                if (since == null) {
                    since = ctx.put(BACK_SINCE, now);
                }
                if (now - since < 500) {
                    return false;
                }
                ctx.log("flung " + furthest + " from where it rested, back to " + off);
                return true;
            });
            g.screenshot("world_ragdoll_05_arm_back");
            g.step("the component stopped, the arm the animation's", ctx -> {
                ctx.<PhysicalAnimationComponent>get(PULL).setEnabled(false);
                blueprint(ctx).setAllBodiesBelowSimulatePhysics(ARM, false, true);
            });
            g.check(
                    "its pulls let go",
                    ctx -> blueprint(ctx).physics().physicalAnimation(ctx.get(PULL), "Xiaobi_L") == null);
            g.step("started again", ctx -> ctx.<PhysicalAnimationComponent>get(PULL)
                    .setEnabled(true));
            g.check(
                    "its pulls back on",
                    ctx -> blueprint(ctx).physics().physicalAnimation(ctx.get(PULL), "Xiaobi_L") != null);
            g.step("its pulls taken off", ctx -> ctx.<PhysicalAnimationComponent>get(PULL)
                    .applyPhysicalAnimationSettingsBelow(ARM, null, true));
            g.check(
                    "none kept, none on her",
                    ctx -> ctx.<PhysicalAnimationComponent>get(PULL).physicalAnimation("Xiaobi_L") == null
                            && blueprint(ctx).physics().physicalAnimation(ctx.get(PULL), "Xiaobi_L") == null);
        });

        s.group("her blueprint switched off, the pull makes no bodies for it", g -> {
            g.step("a pull on her arm, then her blueprint switched off", ctx -> {
                AnimationBlueprintComponent blueprint = blueprint(ctx);
                ctx.put(SOURCE, blueprint);
                PhysicalAnimationComponent pull = ctx.get(PULL);
                pull.applyPhysicalAnimationSettingsBelow(ARM, softPull(), true);
                ctx.require("the pull is on her arm", blueprint.physics().physicalAnimation(pull, "Xiaobi_L") != null);
                blueprint.setEnabled(false);
            });
            g.check("her bodies went with it", ctx -> source(ctx).physics().instance() == null);
            g.step("the pull applied, strengthened and asked where it pulls, while she is off", ctx -> {
                PhysicalAnimationComponent pull = ctx.get(PULL);
                pull.applyPhysicalAnimationSettingsBelow(ARM, stiffPull(), true);
                pull.applyPhysicalAnimationSettings("Xiaobi_L", stiffPull());
                pull.setStrengthMultiplyer(1);
                pull.getBodyTargetTransform("Xiaobi_L");
            });
            // ⚠️ what it kept is from before: UE keeps an Apply made while the mesh has no bodies, this one does not
            // (doc 56)
            g.check(
                    "no bodies made for her, what it kept unchanged",
                    ctx -> source(ctx).physics().instance() == null
                            && softPull()
                                    .equals(ctx.<PhysicalAnimationComponent>get(PULL)
                                            .physicalAnimation("Xiaobi_L")));
            g.settleMs(500).step("her blueprint on again", ctx -> source(ctx).setEnabled(true));
            g.step("her arm simulating: her bodies made again", ctx -> source(ctx)
                    .setAllBodiesBelowSimulatePhysics(ARM, true, true));
            g.check(
                    "the pull she had is on the new ones",
                    ctx -> source(ctx).physics().instance() != null
                            && softPull().equals(source(ctx).physics().physicalAnimation(ctx.get(PULL), "Xiaobi_L")));
        });

        s.group("the source it was named removed, it pulls hers again", g -> {
            g.step("named a pose source on an object under her", ctx -> {
                ESObject probe = new ESObject("Other Pose Source");
                AnimationComponent other = probe.addComponent(new AnimationComponent());
                source(ctx).owner().addChild(probe);
                ctx.put(PROBE, probe);
                PhysicalAnimationComponent pull = ctx.get(PULL);
                pull.setSkeletalMeshComponent(other);
                ctx.require("it pulls that one now", pull.poseSource() == other);
            });
            g.check(
                    "its pulls on her let go",
                    ctx -> source(ctx).physics().physicalAnimation(ctx.get(PULL), "Xiaobi_L") == null);
            g.step("that source removed", ctx -> {
                ESObject probe = ctx.get(PROBE);
                probe.removeComponent(probe.getComponent(AnimationComponent.class));
            });
            g.step("a pull on her arm", ctx -> ctx.<PhysicalAnimationComponent>get(PULL)
                    .applyPhysicalAnimationSettingsBelow(ARM, softPull(), true));
            g.check(
                    "it went back to hers: the pull is on her arm",
                    ctx -> ctx.<PhysicalAnimationComponent>get(PULL).poseSource() == source(ctx)
                            && source(ctx).physics().physicalAnimation(ctx.get(PULL), "Xiaobi_L") != null);
            g.step("her bodies made again", ctx -> {
                source(ctx).physics().term();
                source(ctx).setAllBodiesBelowSimulatePhysics(ARM, true, true);
            });
            g.check(
                    "it put the pull on the new ones: it hears hers now",
                    ctx -> source(ctx).physics().physicalAnimation(ctx.get(PULL), "Xiaobi_L") != null);
        });

        s.teardown("her bodies gone, her pulls with them", ctx -> {
            ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false);
            OutlineView.set(OutlineView.ALL);
            AnimationBlueprintComponent source = ctx.get(SOURCE);
            if (source != null) {
                source.setEnabled(true);
            }
            ESObject probe = ctx.get(PROBE);
            if (probe != null) {
                probe.setParent(null, false);
            }
            AnimationBlueprintComponent blueprint = blueprint(ctx);
            PhysicalAnimationComponent pull = ctx.get(PULL);
            if (pull != null) {
                pull.setEnabled(true);
                pull.setSkeletalMeshComponent(null);
                pull.applyPhysicalAnimationSettingsBelow(ARM, null, true);
            }
            if (blueprint != null) {
                blueprint.physics().term();
            }
        });
        EsUiTest.esCommand(s, "clear");
    }

    /** Her bodies' outline on screen: the colour they are drawn in moving, and asleep. */
    private static int bodyPixels() {
        return EsUiTest.countPixelsOnScreen(PhysicsBodyOutlines.SIMULATING, 12)
                + EsUiTest.countPixelsOnScreen(PhysicsBodyOutlines.ASLEEP, 12);
    }

    /** A soft pull (2 Hz): it holds the arm a little under the animation against gravity, so a blow shows. */
    private static PhysicalAnimationSettings softPull() {
        return PhysicalAnimationSettings.makePhysicalAnimationSettings(
                false, new SpringSetting(2, 1), new SpringSetting(2, 1), 0, 0);
    }

    private static PhysicalAnimationSettings stiffPull() {
        return PhysicalAnimationSettings.makePhysicalAnimationSettings(
                false, new SpringSetting(20, 2), new SpringSetting(20, 2), 0, 0);
    }

    /** Her blueprint as the switched-off group kept it: one switched off is not looked up again. */
    private static AnimationBlueprintComponent source(TestContext ctx) {
        AnimationBlueprintComponent source = ctx.get(SOURCE);
        ctx.require("her blueprint was kept", source != null);
        return source;
    }

    private static PhysicsAssetExample.Installed built(TestContext ctx) {
        PhysicsAssetExample.Installed built = ctx.get(BUILT);
        ctx.require("the example was built", built != null);
        return built;
    }

    @Nullable
    private static AnimationBlueprintComponent blueprint(TestContext ctx) {
        return EsUiTest.blueprintOf(EsUiTest.nearestStudioEntity(ctx));
    }

    private static double[] boneHeights(TestContext ctx) {
        return boneHeights(blueprint(ctx), EsUiTest.nearestStudioEntity(ctx));
    }

    /** The lowest and highest of a body's bones drawn, over the ground its entity stands on. */
    static double[] boneHeights(AnimationBlueprintComponent blueprint, Entity entity) {
        Skeleton skeleton = blueprint.poseSkeleton();
        ModelPose pose = blueprint.modelPose();
        Matrix4d place = new Matrix4d();
        blueprint.modelToWorld(place, FrameTime.partialTicks());
        double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
        Vector3f at = new Vector3f();
        for (int i = 0; i < skeleton.jointCount(); i++) {
            pose.matrix(i).getTranslation(at);
            double y = place.transformPosition(new Vector3d(at.x, at.y, at.z)).y - entity.getY();
            if (!Double.isFinite(y)) {
                return new double[] {Double.NaN, Double.NaN};
            }
            low = Math.min(low, y);
            high = Math.max(high, y);
        }
        return new double[] {low, high};
    }

    /**
     * How far the bone of her body furthest from where her animation has it is drawn from there, in her model's space.
     * ⚠️ Her body's bones only: her charms' and ribbons' bodies are the asset's Simulated ones, which simulate whatever
     * Set Simulate Physics says (UE's), so the world's physics still swings them.
     */
    private static double poseOffAnimation(TestContext ctx) {
        return poseOffAnimation(blueprint(ctx));
    }

    static double poseOffAnimation(AnimationBlueprintComponent blueprint) {
        Skeleton skeleton = blueprint.poseSkeleton();
        LocalPose local = blueprint.animationPose();
        ModelPose drawn = blueprint.modelPose();
        if (skeleton == null || local == null || drawn == null) {
            return Double.NaN;
        }
        ModelPose animated = new ModelPose(skeleton.jointCount());
        animated.computeFrom(skeleton, local);
        double worst = 0;
        Vector3f a = new Vector3f(), b = new Vector3f();
        for (String bone : BODY_BONES) {
            int i = skeleton.indexOf(bone);
            worst = Math.max(
                    worst,
                    drawn.matrix(i)
                            .getTranslation(a)
                            .distance(animated.matrix(i).getTranslation(b)));
        }
        return worst;
    }

    /** Her body's bones: what her Set Simulate Physics turns over */
    private static final String[] BODY_BONES = {
        "Spine_a",
        "Spine_b",
        "Spine_c",
        "Spine_d",
        "Neck",
        "Head",
        "Dabi_L",
        "Dabi_R",
        "Xiaobi_L",
        "Xiaobi_R",
        "Hand_L",
        "Hand_R",
        "Datui_L",
        "Datui_R",
        "Xiaotui_L",
        "Xiaotui_R",
        "Foot_L",
        "Foot_R"
    };

    private static Vector3f hand(TestContext ctx) {
        return hand(blueprint(ctx));
    }

    /** Her left hand as drawn, in her model's space. */
    static Vector3f hand(AnimationBlueprintComponent blueprint) {
        return blueprint
                .modelPose()
                .matrix(blueprint.poseSkeleton().indexOf("Hand_L"))
                .getTranslation(new Vector3f());
    }

    /** How far her left hand is drawn from where the animation has it, in her model's space. */
    private static double handOffAnimation(TestContext ctx) {
        AnimationBlueprintComponent blueprint = blueprint(ctx);
        Skeleton skeleton = blueprint.poseSkeleton();
        LocalPose local = blueprint.animationPose();
        if (skeleton == null || local == null) {
            return Double.NaN;
        }
        ModelPose animated = new ModelPose(skeleton.jointCount());
        animated.computeFrom(skeleton, local);
        return hand(ctx).distance(animated.matrix(skeleton.indexOf("Hand_L")).getTranslation(new Vector3f()));
    }

    /**
     * Where her root body is — UE's: the first in the rig's order that has a body. ⚠️ Not joint 0: her skeleton's own root
     * has no body and stays at her feet whatever the bodies do.
     */
    private static Vector3d rootInWorld(TestContext ctx) {
        var running = blueprint(ctx).physics().instance();
        int root = 0;
        for (int i = 1; i < running.bodyCount(); i++) {
            if (running.boneOf(i) < running.boneOf(root)) {
                root = i;
            }
        }
        return running.body(root).position(new Vector3d());
    }
}
