package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimDynamicsNode;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsChain;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSim;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.example.FoxExample;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.gui.editor.prefab.AnimDynamicsGizmo;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>A physics bone on the player</b> — the fox worn as a skin, walked and turned with the real
 * keys, which is how the feature was reported broken: "standing still it hangs fine, the moment I
 * move it flies about".
 *
 * <p>{@code es_anim_dynamics} proves the node is wired up on a test entity that walks in a straight
 * line. What it cannot see is what the game-thread half tells the solver about a body that is
 * <i>driven by the game</i> — a player, moved per tick and drawn between ticks by interpolation —
 * and that is exactly where the flying came from: the rig's motion was differentiated per frame off
 * a signal that only changes per tick, so a steady walk reported an acceleration of several g
 * twenty times a second. The two checks that matter here are therefore about <b>what the solver
 * was told</b>, measured against what the body actually did over each tick.
 *
 * <p>And the editor half of the same report: the chain's gizmo drawn on the fox's chest rather than
 * its tail. Held here rather than in {@code es_gizmo_options} because it needs the fox — a rig whose
 * root bone carries the import's facing flip, which is the very matrix that was being applied
 * twice.
 */
@LDLRegisterClient(name = "es_anim_dynamics_ride", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AnimDynamicsRideScenario implements UIScenario {

    private static final String PREFAB = "es.physride.prefab";
    /** The tick a measured stretch started on — reset per flick, so each waits its own ten ticks. */
    private static final String STRETCH_AT = "es.physride.stretch_at";
    /** The tick the measurement as a whole started on — what the checks count from. */
    private static final String MEASURE_AT = "es.physride.measure_at";
    private static final String SAMPLES_AT = "es.physride.samples_at";
    private static final String PREVIOUS_TICK = "es.physride.previous_tick";
    private static final String PREVIOUS_POSITION = "es.physride.previous_position";
    private static final String PREVIOUS_VELOCITY = "es.physride.previous_velocity";
    private static final String VELOCITY_KNOWN = "es.physride.velocity_known";
    private static final String PREVIOUS_ROTATION = "es.physride.previous_rotation";
    private static final String TURN_RESPONSE_WAS = "es.physride.turn_response_was";
    private static final String TRUE_PEAK_ACCELERATION = "es.physride.true_peak_acceleration";
    private static final String TRUE_PEAK_TURN = "es.physride.true_peak_turn";
    private static final String GIZMO_WAS_ON = "es.physride.gizmo_was_on";
    private static final String PREVIEW_STATE = "es.physride.preview_state";

    private static final float TICK_SECONDS = 0.05f;
    /** How many ticks each measured stretch lasts. */
    private static final int TICKS = 40;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "animation").guiScale(2).scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200).step("author the fox", ctx ->
                ctx.log("prefab " + ctx.put(PREFAB, EsFixtures.createAnimDynamicsFoxPrefab())));

        // ---- the editor half: the gizmo, drawn where the tail is ----
        s.group("the chain's gizmo is drawn on the tail", g -> {
            g.settleMs(600).step("open the fox's blueprint", ctx -> EsUiTest.openByRef(ctx,
                    AnimationBlueprintResource.INSTANCE, "TailSubjectLocomotion"));
            g.timeoutMs(30_000).waitUntil("its preview built the chain", ctx -> {
                AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
                AnimDynamicsChain chain = chain(driver);
                // logged on change only — a wait polls every frame
                String state = "view=" + (EsUiTest.blueprintView(ctx) != null)
                        + " driver=" + (driver != null)
                        + " instance=" + (driver != null && driver.instance() != null)
                        + " nodes=" + (driver == null || driver.instance() == null ? -1
                                : driver.instance().animDynamicsNodes().size())
                        + " skeleton=" + (driver == null || driver.poseSkeleton() == null ? null
                                : driver.poseSkeleton().jointCount())
                        + " chain=" + (chain == null ? null : chain.isBuilt() + "/" + chain.bodyCount())
                        + " root=" + (node(driver) == null ? null : "'" + node(driver).rootBone() + "'@"
                                + (driver.poseSkeleton() == null ? -2
                                        : driver.poseSkeleton().indexOf(node(driver).rootBone())))
                        + " evaluated=" + (sim(driver) != null && sim(driver).posesApplied() > 0);
                if (!state.equals(ctx.get(PREVIEW_STATE))) {
                    ctx.put(PREVIEW_STATE, state);
                    ctx.log(state);
                }
                return chain != null && chain.isBuilt() && chain.bodyCount() == 3;
            });
            g.step("switch the Anim Dynamics gizmo on", ctx -> {
                ctx.put(GIZMO_WAS_ON, ComponentGizmos.shown(AnimDynamicsGizmo.KIND));
                ComponentGizmos.setShown(AnimDynamicsGizmo.KIND, true);
            });
            g.settleMs(600).screenshot("10_gizmo_in_preview");
            // ⚠️ The picture is held to the pose through the very transform the gizmo draws under,
            // not re-derived from the solver: what went wrong was that transform. The rig's root
            // bone carries the import's facing flip, and stepping down into it drew the whole chain
            // turned round on the far side of the animal.
            g.check("and it puts the chain's last body where the pose has the tip bone", ctx -> {
                AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
                AnimDynamicsChain chain = chain(driver);
                ModelPose pose = driver == null ? null : driver.modelPose();
                Skeleton skeleton = driver == null ? null : driver.poseSkeleton();
                if (driver == null || chain == null || pose == null || skeleton == null
                        || driver.owner() == null || !chain.isBuilt()) {
                    return false;
                }
                int tip = skeleton.indexOf(FoxExample.TAIL_TIP);
                if (tip < 0) {
                    return false;
                }
                var owner = driver.owner();
                Vector3f drawn = AnimDynamicsGizmo.chainFrame(driver, owner)
                        .transformPosition(new Vector3f(chain.body(chain.bodyCount() - 1).position));
                owner.transform().localToWorld().transformPosition(drawn);
                Vector3f bone = owner.transform().localToWorld().transformPosition(
                        pose.matrix(tip).getTranslation(new Vector3f()));
                float apart = drawn.distance(bone);
                ctx.log("gizmo draws the last body at " + drawn + ", the tip bone is at " + bone
                        + " = " + apart + " apart");
                // the body sits half a bone below its joint by construction; a bone is 0.44
                return apart < 0.4f;
            });
            g.step("put the gizmo back", ctx ->
                    ComponentGizmos.setShown(AnimDynamicsGizmo.KIND, ctx.<Boolean>get(GIZMO_WAS_ON)));
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        // ---- the world half: worn, walked, turned ----
        EsUiTest.clearSubjects(s);
        s.server("wear the fox", sc -> {
            ResourceLocation prefab = sc.get(PREFAB);
            var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es mount @s body " + prefab + " skin");
        });
        // third person, and not for the screenshot: in first person Minecraft draws no player
        // model, and a body nothing draws has a tree whose frame pass never runs
        s.step("look at it", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(20_000).waitUntil("the client wears it and the chain is built", ctx -> {
            AnimDynamicsChain chain = chain(worn(ctx));
            return chain != null && chain.isBuilt() && chain.bodyCount() == 3;
        }).settleMs(1000);

        s.group("walking in a straight line", g -> {
            g.step("hold W", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.forward(player);
                }
            });
            // up to speed first: the start IS an acceleration, and a real one
            // a walk is a tenth of a block a tick
            g.timeoutMs(20_000).waitUntil("and get up to speed", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player != null && player.getDeltaMovement().horizontalDistance() > 0.06;
            });
            g.settleMs(600).step("start measuring", AnimDynamicsRideScenario::startMeasuring);
            g.timeoutMs(30_000).waitUntil("forty ticks of steady walking", ctx -> measured(ctx, TICKS));
            g.screenshot("20_ride_walking");
            checkWhatTheSolverWasTold(g);
        });

        s.group("turning while walking", g -> {
            // ⚠️ Turn response is OFF by default, as in Unreal — so switched on here, on the live
            // node, or the turn half of the sampling would be measured against nothing
            g.step("switch the turn response on and start measuring", ctx -> {
                AnimDynamicsNode node = node(worn(ctx));
                if (node != null) {
                    ctx.put(TURN_RESPONSE_WAS, node.settings().turnResponse);
                    node.settings().turnResponse = 1f;
                }
                startMeasuring(ctx);
            });
            for (int i = 0; i < 4; i++) {
                // a mouse flick: the look turns at once, the body follows it over the next ticks
                g.step("flick the view a quarter turn", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    if (player != null) {
                        player.setYRot(player.getYRot() + 90f);
                    }
                });
                g.timeoutMs(20_000).waitUntil("and walk on for ten ticks", ctx -> measured(ctx, TICKS / 4));
                g.step("next stretch", ctx -> ctx.put(STRETCH_AT, tick(ctx)));
            }
            g.screenshot("21_ride_turning");
            g.step("let go of the keys", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            checkWhatTheSolverWasTold(g);
            g.step("put the turn response back", ctx -> {
                AnimDynamicsNode node = node(worn(ctx));
                Float was = ctx.get(TURN_RESPONSE_WAS);
                if (node != null && was != null) {
                    node.settings().turnResponse = was;
                }
            });
        });
    }

    /**
     * The two assertions this scenario exists for. ⚠️ Both against what the BODY did, measured here
     * once a tick from the player's own position and body yaw — not against a number, because the
     * number depends on how hard the player was driven.
     */
    private static void checkWhatTheSolverWasTold(ScenarioBuilder g) {
        // ⚠️ "Once a tick" cannot be told from "once a frame" by counting here: a headless client
        // runs below twenty frames a second, so both give one sample per frame. What CAN be told is
        // the clock the sample is on — a tick sample covers a whole number of ticks, a frame sample
        // covers whatever the frame took — and that a frame never samples more often than the
        // ticks it spans.
        g.check("the rig's motion was sampled on the tick clock, not the frame clock", ctx -> {
            AnimDynamicsSim sim = sim(ctx);
            Integer samplesAt = ctx.get(SAMPLES_AT);
            Integer measureAt = ctx.get(MEASURE_AT);
            if (sim == null || samplesAt == null || measureAt == null) {
                return false;
            }
            int samples = sim.motionSamples() - samplesAt;
            int ticks = tick(ctx) - measureAt;
            float interval = sim.lastSampleSeconds();
            float ticksCovered = interval / TICK_SECONDS;
            ctx.log(samples + " motion samples over " + ticks + " ticks; the last covered "
                    + interval + " s = " + ticksCovered + " ticks");
            return ticks > 0 && samples > 0 && samples <= ticks + 1
                    && Math.abs(ticksCovered - Math.round(ticksCovered)) < 1.0E-3f;
        });
        g.check("and the solver was told no more acceleration than the body had", ctx -> {
            AnimDynamicsSim sim = sim(ctx);
            Float truePeak = ctx.get(TRUE_PEAK_ACCELERATION);
            AnimationBlueprintComponent worn = worn(ctx);
            AnimDynamicsNode node = node(worn);
            if (sim == null || truePeak == null || node == null) {
                return false;
            }
            float told = sim.peakExternalAcceleration();
            float allowed = truePeak * node.settings().travelResponse;
            ctx.log("solver was told a peak of " + told + " blocks/s2; the body's own per-tick peak was "
                    + truePeak + " (x travel response = " + allowed + ")");
            // a tenth of g of slack for the two clocks not quite agreeing on where a tick ends
            return told <= allowed + 3.2f;
        });
        g.check("and no faster a turn than the body made", ctx -> {
            AnimDynamicsSim sim = sim(ctx);
            Float truePeak = ctx.get(TRUE_PEAK_TURN);
            AnimDynamicsNode node = node(worn(ctx));
            if (sim == null || truePeak == null || node == null) {
                return false;
            }
            float told = sim.peakAngularVelocity();
            float allowed = truePeak * node.settings().turnResponse;
            ctx.log("solver was told a peak turn of " + told + " rad/s; the body's own per-tick peak was "
                    + truePeak + " (x turn response = " + allowed + ")");
            return told <= allowed + 0.5f;
        });
    }

    private static void startMeasuring(TestContext ctx) {
        AnimDynamicsSim sim = sim(ctx);
        LocalPlayer player = ctx.mc().player;
        if (sim == null || player == null) {
            return;
        }
        sim.resetPeaks();
        ctx.put(SAMPLES_AT, sim.motionSamples());
        ctx.put(MEASURE_AT, tick(ctx));
        ctx.put(STRETCH_AT, tick(ctx));
        ctx.put(PREVIOUS_TICK, tick(ctx));
        ctx.put(PREVIOUS_POSITION, new Vector3f((float) player.getX(), (float) player.getY(), (float) player.getZ()));
        ctx.put(PREVIOUS_VELOCITY, new Vector3f());
        ctx.put(VELOCITY_KNOWN, false);
        Quaternionf rotation = rigRotation(ctx);
        ctx.put(PREVIOUS_ROTATION, rotation == null ? new Quaternionf() : rotation);
        ctx.put(TRUE_PEAK_ACCELERATION, 0f);
        ctx.put(TRUE_PEAK_TURN, 0f);
    }

    /**
     * Polled every frame: accumulates the body's own per-tick acceleration and turn rate, and says
     * when {@code ticks} have gone by since {@link #startMeasuring}.
     */
    private static boolean measured(TestContext ctx, int ticks) {
        LocalPlayer player = ctx.mc().player;
        Integer previousTick = ctx.get(PREVIOUS_TICK);
        Integer stretchAt = ctx.get(STRETCH_AT);
        if (player == null || previousTick == null || stretchAt == null) {
            return false;
        }
        int now = tick(ctx);
        if (now != previousTick) {
            float seconds = (now - previousTick) * TICK_SECONDS;
            Vector3f position = new Vector3f((float) player.getX(), (float) player.getY(), (float) player.getZ());
            Vector3f velocity = new Vector3f(position).sub(ctx.<Vector3f>get(PREVIOUS_POSITION)).div(seconds);
            if (ctx.<Boolean>get(VELOCITY_KNOWN)) {
                float acceleration = new Vector3f(velocity).sub(ctx.<Vector3f>get(PREVIOUS_VELOCITY))
                        .div(seconds).length();
                ctx.put(TRUE_PEAK_ACCELERATION,
                        Math.max(ctx.<Float>get(TRUE_PEAK_ACCELERATION), acceleration));
            }
            // ⚠️ The RIG's yaw, not the player's yBodyRot: what carries the fox is the mount, and a
            // mover on the prefab turns it towards the look on its own rule, faster than vanilla
            // turns the body. The solver is told about the rig, so the rig is the truth here.
            Quaternionf rotation = rigRotation(ctx);
            Quaternionf previousRotation = ctx.get(PREVIOUS_ROTATION);
            if (rotation != null && previousRotation != null) {
                float turn = new Quaternionf(previousRotation).conjugate().mul(rotation).angle() / seconds;
                ctx.put(TRUE_PEAK_TURN, Math.max(ctx.<Float>get(TRUE_PEAK_TURN), turn));
                ctx.put(PREVIOUS_ROTATION, rotation);
            }
            ctx.put(PREVIOUS_POSITION, position);
            ctx.put(PREVIOUS_VELOCITY, velocity);
            ctx.put(VELOCITY_KNOWN, true);
            ctx.put(PREVIOUS_TICK, now);
        }
        return now - stretchAt >= ticks;
    }

    /** The rig's orientation in the world at the current tick — the frame the solver is told about. */
    @Nullable
    private static Quaternionf rigRotation(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        var tree = player == null ? null : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime
                .instance(player, com.lowdragmc.entitystudio.runtime.entity.ESMount.BODY);
        if (tree == null) {
            return null;
        }
        Quaternionf rotation = tree.hostToWorld(new Matrix4f(), 1f).getUnnormalizedRotation(new Quaternionf());
        float length = rotation.lengthSquared();
        return length > 1.0E-12f && Float.isFinite(length) ? rotation.normalize() : rotation.identity();
    }

    private static int tick(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? 0 : player.tickCount;
    }

    // ---- reaching the chain ----

    /** The blueprint animating what the player is wearing. */
    @Nullable
    private static AnimationBlueprintComponent worn(TestContext ctx) {
        return EsUiTest.blueprintOf(ctx.mc().player);
    }

    @Nullable
    private static AnimDynamicsNode node(@Nullable AnimationBlueprintComponent graph) {
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        return instance == null || instance.animDynamicsNodes().isEmpty()
                ? null : instance.animDynamicsNodes().get(0);
    }

    @Nullable
    private static AnimDynamicsSim sim(TestContext ctx) {
        return sim(worn(ctx));
    }

    @Nullable
    private static AnimDynamicsSim sim(@Nullable AnimationBlueprintComponent graph) {
        AnimDynamicsNode node = node(graph);
        return node == null ? null : node.sim(graph.instance());
    }

    @Nullable
    private static AnimDynamicsChain chain(@Nullable AnimationBlueprintComponent graph) {
        AnimDynamicsNode node = node(graph);
        return node == null ? null : node.sim(graph.instance()).chain();
    }
}
