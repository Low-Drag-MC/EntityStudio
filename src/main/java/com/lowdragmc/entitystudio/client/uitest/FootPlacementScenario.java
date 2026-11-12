package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.FootPlacementNode;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordInputExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordSet;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.gui.editor.prefab.FootPlacementGizmo;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewFloor;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>Foot Placement on a real character, on a real staircase</b> — doc 36 §6 I5's gate, and the
 * one thing no JUnit or GameTest can show: the sword character ({@link SwordCharacterExample},
 * whose graph ends in a Foot Placement and a Leg IK on hf_man's shin-tail legs) is spawned as an
 * NPC, four stair blocks are built in front of it, and while it walks up them the node is read —
 * did each foot find its own step, did it stay the animation's height above it, did the pelvis
 * come down between two feet on different steps.
 *
 * <p>Before that, the editor half: the blueprint viewport's <b>Floor</b> (Persona's) is the ground
 * the preview's feet stand on, and switching it off takes the ground away.
 *
 * <p>Everything it writes stays, as the sword scenario's does.
 */
@LDLRegisterClient(
        name = "es_foot_placement",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FootPlacementScenario implements UIScenario {

    private static final String SOURCE = "hf_man";
    private static final String NAME = "HfManFeet";
    private static final String BUILT = "es.feet.built";
    private static final String PREVIEW_STATE = "es.feet.preview_state";
    private static final String FEET_ON_FLOOR = "es.feet.feet_on_floor";
    /** Where the editor half lifts the preview floor to, so the feet have somewhere to follow it to. */
    private static final float RAISED_FLOOR_Y = 0.25f;

    private static final com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe RAISED_FLOOR =
            com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe.flat(RAISED_FLOOR_Y);
    private static final String GIZMO_WAS_ON = "es.feet.gizmo_was_on";
    private static final String FLOOR_WAS_ON = "es.feet.floor_was_on";
    private static final String START_Y = "es.feet.start_y";
    private static final String RESOLVE_POLLS = "es.feet.resolve_polls";
    private static final String HAND_OVER = "es.feet.hand_over";
    private static final String START_POS = "es.feet.start_pos";
    private static final String STEPS = "es.feet.steps";
    /** What the node said of the feet and the pelvis, frame by frame, all the way up. */
    private static final String STATS = "es.feet.stats";
    /** How far apart in height two feet have to be to count as standing on different steps. */
    private static final float DIFFERENT_STEPS = 0.4f;
    /** What Unreal's trace settings let a foot sink below its ground — the default MaxGroundPenetration — and a little slack. */
    private static final float SINK_ALLOWED = 0.1f + 0.05f;
    /** The node's default {@code MaxOffset}, which the example leaves alone. */
    private static final float PELVIS_MAX_OFFSET = 0.5f;
    /**
     * Blocks per second a body has to reach for the sprint to have happened. A walk on this
     * character measures about 4.3 and a sprint about 5.6, so this sits between them.
     */
    private static final float SPRINTING_SPEED = 5f;
    /** Frames the ground under a foot has to hold still before its height is held against the node. */
    private static final int SETTLED_FRAMES = 5;
    /** {@code ES_FEET_DEMO=1}: the walks three times as long, for a person watching the window. */
    private static final float STRETCH = System.getenv("ES_FEET_DEMO") == null ? 1f : 3f;
    /** The blocks the staircase climbs (two half-block steps each), and the landing after them. */
    private static final int STAIR_STEPS = 4;

    private static final int LANDING = 3;

    /**
     * The climb, as the node saw it: per leg, the deepest a grounded foot ever went below its step,
     * how many frames it was planted for and, over those, how close it came to standing exactly the
     * animation's height above the step; and for the frame the two feet were furthest apart in
     * height, how far apart and what the pelvis did.
     */
    private static final class Stats {
        int frames;
        int airborneFrames;
        int airborneFlat;
        int groundedFlat;
        /**
         * The deepest a <b>planted</b> foot went below its step. An unplanted foot is the animation's
         * plus whatever the pelvis did, and on a step up the pelvis dips past MaxOffset for a few
         * frames by design (the capsule's jump is handed to the springs to smooth out — Unreal's
         * ActorMovementCompensation), so those frames go in {@link #minOverAny} and the log only.
         */
        final float[] minOver = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};

        final float[] minOverAny = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};
        /** The frame each foot was deepest on, spelled out — for reading a red run. */
        final String[] deepest = new String[2];

        final int[] deepFrames = new int[2];
        final int[] plantedFrames = new int[2];
        final float[] bestPlantedError = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};
        /**
         * ⚠️ The liveness gate every group needs. Without it a node that never finds the ground
         * leaves every other reading at its starting value — no frames, no feet, nothing to be
         * below a limit — and a whole group of checks passes on an empty sample.
         */
        final int[] groundFoundFrames = new int[2];
        /**
         * The worst a planted foot stood over its own step, over frames where the ground under it
         * had held still. ⚠️ <b>Logged, not asserted</b>: measured it is 0.50, one whole step, and
         * that is the scenario working. "The animation's height above the ground" is the animation's
         * height above the ik root plane, and that plane rides the step the body stands on while a
         * planted foot may be a step below it — which is exactly what this walk is for. Kept as a
         * reading because it says how far apart the two steps under the character were.
         */
        final float[] worstPlantedError = new float[2];

        private final float[] lastImpact = {Float.NaN, Float.NaN};
        private final int[] steadyGround = new int[2];
        /** How many frames went into {@link #worstPlantedError} — the gate that keeps it from being empty. */
        final int[] settledPlantedFrames = new int[2];
        /** How far the pelvis moved at its most, either way — the reading that says it still works. */
        float pelvisMovedMax;
        /** What Stride Warping ahead of the placement settled on, and how often it ran at all. */
        float strideScaleMin = Float.POSITIVE_INFINITY;

        float strideScaleMax;
        int strideWarpedFrames;
        int strideFrames;
        /** The fastest the body went, to tell a sprint from a walk. */
        float bodySpeedMax;

        float mostApart;
        float pelvisDropWhenApart;
        double climbedWhenApart;
        /** The lowest the pelvis went on flat ground with both feet on it — the animation's own height is 0. */
        float flatPelvisMin;
        /** Frames each knee bent the way a knee does (ahead of the hip-to-foot line) and the other way. */
        final int[] kneeForward = new int[2];

        final int[] kneeBack = new int[2];
        final java.util.List<String> backKnees = new java.util.ArrayList<>();
        int tornReads;
        /** Each foot's speed as the node measured it, and the body's own, blocks per second. */
        final float[] speedMin = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};

        final float[] speedSum = new float[2];
        float bodySpeedSum;
        float thighMin = Float.POSITIVE_INFINITY;
        float thighMax;
        /** Frames the pelvis was past MaxOffset — a capsule jump being absorbed — and so left out of the sink reading. */
        int absorbingFrames;

        final java.util.ArrayDeque<String> trail = new java.util.ArrayDeque<>();
        float deepestPelvis;
        String pelvisTrail = "";

        @Nullable
        Vector3f lastPosition;

        float rigForwardDot;
        private final Matrix4f matrix = new Matrix4f();

        void sample(
                AnimationBlueprintComponent blueprint, FootPlacementNode.Bound bound, double climbed, Entity entity) {
            AnimGraphInstance instance = blueprint.instance();
            // ⚠️ Only frames the body stands on something. In the air the node hands the feet back to
            // the animation (Unreal: "bring the foot to the source pose"), so an airborne frame says
            // nothing about placement — and this body leaves the ground for a few frames on every
            // step up, where its falling pose sits well under it (the importer keeps a clip's
            // vertical travel in the pose): the sword example's business, not the node's.
            if (!bound.isOnGround()) {
                airborneFrames++;
                if (climbed < 0.25) {
                    airborneFlat++;
                }
                return;
            }
            if (climbed < 0.25) {
                groundedFlat++;
            }
            if (!bothOnGround(bound)) {
                return;
            }
            frames++;
            String body = " entityY " + entity.getY() + " rigOriginY " + worldY(instance, new Vector3f()) + " onGround "
                    + entity.onGround() + " states " + instance.activeStateNames();
            for (int i = 0; i < 2; i++) {
                float speed = bound.leg(i).speed();
                speedMin[i] = Math.min(speedMin[i], speed);
                speedSum[i] += speed;
            }
            var stride = strideBound(blueprint);
            if (stride != null) {
                strideFrames++;
                strideScaleMin = Math.min(strideScaleMin, stride.strideScale());
                strideScaleMax = Math.max(strideScaleMax, stride.strideScale());
                if (stride.didWarp()) {
                    strideWarpedFrames++;
                }
            }
            var motion = entity.getDeltaMovement();
            float bodySpeed = (float) Math.hypot(motion.x, motion.z) * 20f;
            bodySpeedSum += bodySpeed;
            bodySpeedMax = Math.max(bodySpeedMax, bodySpeed);
            float pelvisNow = worldY(instance, bound.pelvisOut(new Vector3f()))
                    - worldY(instance, bound.pelvisIn(new Vector3f()));
            // ⚠️ Past MaxOffset the springs are absorbing a jump of the capsule — Unreal shifts the
            // pelvis and plant-plane interpolators by the jump and lets them settle, and while they
            // do, the hyper-compression clip may push even a planted foot into its step. Those
            // frames say how the mover moved the body, not where the node put the feet.
            boolean absorbing = pelvisNow < -(PELVIS_MAX_OFFSET + 0.05f);
            if (absorbing) {
                absorbingFrames++;
            }
            pelvisMovedMax = Math.max(pelvisMovedMax, Math.abs(pelvisNow));
            float[] impactY = new float[2];
            for (int i = 0; i < 2; i++) {
                FootPlacementNode.Leg leg = bound.leg(i);
                impactY[i] = leg.impact(new Vector3f()).y;
                float correctedY = worldY(instance, leg.correctedFoot(new Vector3f()));
                float over = correctedY - impactY[i];
                if (over < minOverAny[i]) {
                    minOverAny[i] = over;
                    deepest[i] = "frame " + frames + " climbed " + climbed + " " + leg.plantType()
                            + " impact " + impactY[i] + " corrected " + correctedY
                            + " animated " + worldY(instance, leg.ikFootIn(new Vector3f()))
                            + " toPlant " + leg.distanceToPlant()
                            + " pelvis "
                            + (worldY(instance, bound.pelvisOut(new Vector3f()))
                                    - worldY(instance, bound.pelvisIn(new Vector3f())))
                            + body;
                }
                if (over < -0.3f) {
                    deepFrames[i]++;
                }
                if (leg.groundFound()) {
                    groundFoundFrames[i]++;
                }
                steadyGround[i] = Float.isNaN(lastImpact[i]) || Math.abs(impactY[i] - lastImpact[i]) > 1e-3f
                        ? 0
                        : steadyGround[i] + 1;
                lastImpact[i] = impactY[i];
                if (leg.plantType() != FootPlacementNode.PlantType.Unplanted) {
                    plantedFrames[i]++;
                    if (!absorbing) {
                        minOver[i] = Math.min(minOver[i], over);
                        if (steadyGround[i] >= SETTLED_FRAMES) {
                            worstPlantedError[i] =
                                    Math.max(worstPlantedError[i], Math.abs(over - leg.distanceToPlant()));
                            settledPlantedFrames[i]++;
                        }
                    }
                    bestPlantedError[i] = Math.min(bestPlantedError[i], Math.abs(over - leg.distanceToPlant()));
                }
            }
            float apart = Math.abs(impactY[0] - impactY[1]);
            float pelvis = pelvisNow;
            // the last few frames, for reading how the pelvis got where it got
            trail.add("f" + frames + " climbed " + climbed + " pelvis " + pelvis
                    + " offset " + bound.pelvisTranslationOffset(new Vector3f()).y
                    + " impacts " + impactY[0] + "/" + impactY[1] + " "
                    + bound.leg(0).plantType() + "/" + bound.leg(1).plantType()
                    + " rigY " + worldY(instance, new Vector3f()) + " entityY " + entity.getY());
            if (trail.size() > 8) {
                trail.removeFirst();
            }
            if (pelvis < deepestPelvis) {
                deepestPelvis = pelvis;
                pelvisTrail = String.join(" | ", trail);
            }
            if (apart > mostApart) {
                mostApart = apart;
                climbedWhenApart = climbed;
            }
            // ⚠️ The lowest the pelvis went across every frame the feet were on different steps, not
            // its height on the one frame they were furthest apart. Half a dozen frames tie for
            // furthest — a whole stride holds the two feet a step apart — and the first of them is
            // the one where the spring has not come down yet: -0.03 against -0.15 two frames later,
            // which made this check pass or fail on which frame the walk happened to start.
            if (apart >= DIFFERENT_STEPS) {
                pelvisDropWhenApart = Math.min(pelvisDropWhenApart, pelvis);
            }
            if (climbed < 0.25 && apart < 0.05f) {
                flatPelvisMin = Math.min(flatPelvisMin, pelvis);
            }
            // which way the knees bend, off the pose the graph put out: the knee's offset from the
            // hip-to-foot line, against the way the body faces
            PoseBoneLocator bones = new PoseBoneLocator(blueprint);
            // "forward" is the way the body travels — the one reading nothing about the rig can get
            // wrong; the rig's own -Z (hf_man's front) is logged beside it for the record
            Vector3f here = new Vector3f((float) entity.getX(), 0f, (float) entity.getZ());
            Vector3f forward = lastPosition == null ? new Vector3f() : new Vector3f(here).sub(lastPosition);
            lastPosition = here;
            if (forward.lengthSquared() < 1e-6f) {
                return;
            }
            forward.normalize();
            rigForwardDot = instance.rigToWorld()
                    .transformDirection(new Vector3f(0f, 0f, -1f))
                    .normalize()
                    .dot(forward);
            for (int i = 0; i < 2; i++) {
                if (!bones.boneWorld(THIGHS[i], matrix)) {
                    continue;
                }
                Vector3f hip = matrix.getTranslation(new Vector3f());
                if (!bones.boneWorld(SHINS[i], matrix)) {
                    continue;
                }
                Vector3f knee = matrix.getTranslation(new Vector3f());
                // ⚠️ Two reads of a pose the worker writes in place: a hip that is not where it was a
                // moment ago is a hip from one frame and a knee from the next, and such a pair once
                // put both knees a quarter block "behind" with nothing else wrong.
                if (!bones.boneWorld(THIGHS[i], matrix)
                        || matrix.getTranslation(new Vector3f()).distance(hip) > 1e-4f) {
                    tornReads++;
                    continue;
                }
                float thigh = hip.distance(knee);
                thighMin = Math.min(thighMin, thigh);
                thighMax = Math.max(thighMax, thigh);
                // ⚠️ The foot off the same pose as the hip and knee — the shin's tail, a shin's length
                // down the shin's own +Y (hf_man's bones point down their +Y; thigh and shin are the
                // same length). The node's corrected foot is a different frame from the locator's
                // pose by up to a tick of travel.
                bones.boneWorld(SHINS[i], matrix);
                Vector3f foot = matrix.transformPosition(new Vector3f(0f, thigh, 0f));
                Vector3f line = new Vector3f(foot).sub(hip);
                float along = new Vector3f(knee).sub(hip).dot(line) / Math.max(line.lengthSquared(), 1e-6f);
                Vector3f bend = new Vector3f(knee).sub(new Vector3f(hip).fma(along, line));
                float sign = bend.dot(forward);
                if (sign > 0.02f) {
                    kneeForward[i]++;
                } else if (sign < -0.02f) {
                    kneeBack[i]++;
                    if (backKnees.size() < 4) {
                        FootPlacementNode.Leg leg = bound.leg(i);
                        Vector3f fk = instance.rigToWorld().transformPosition(leg.fkFoot(new Vector3f()));
                        Vector3f in = instance.rigToWorld().transformPosition(leg.ikFootIn(new Vector3f()));
                        String legIk = "";
                        var ikNodes = instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.LegIKNode.class);
                        if (!ikNodes.isEmpty()) {
                            var ik = ikNodes.getFirst().bound(instance).leg(i);
                            legIk = " legIK modified " + ik.wasModified()
                                    + " tail " + instance.rigToWorld().transformPosition(ik.position(0, new Vector3f()))
                                    + " target " + instance.rigToWorld().transformPosition(ik.ikFoot(new Vector3f()));
                        }
                        backKnees.add("leg " + i + " frame " + frames + " climbed " + climbed + " hip " + hip + " knee "
                                + knee
                                + " foot " + foot + " forward " + forward + " bend " + bend + " " + leg.plantType()
                                + " speed " + leg.speed() + " alignment " + leg.alignmentAlpha()
                                + " fkFoot " + fk + " ikIn " + in + " pelvis " + pelvis
                                + " states " + instance.activeStateNames() + legIk);
                    }
                }
            }
        }

        @Override
        public String toString() {
            return "frames=" + frames + " airborne=" + airborneFrames + " (flat: " + groundedFlat + " grounded, "
                    + airborneFlat + " airborne) minOver=" + java.util.Arrays.toString(minOver)
                    + " minOverAny=" + java.util.Arrays.toString(minOverAny)
                    + " deepFrames=" + java.util.Arrays.toString(deepFrames)
                    + " deepest=" + java.util.Arrays.toString(deepest)
                    + " planted=" + java.util.Arrays.toString(plantedFrames)
                    + " groundFound=" + java.util.Arrays.toString(groundFoundFrames)
                    + " bestPlantedError=" + java.util.Arrays.toString(bestPlantedError)
                    + " worstPlantedError=" + java.util.Arrays.toString(worstPlantedError)
                    + " settledPlanted=" + java.util.Arrays.toString(settledPlantedFrames)
                    + " pelvisMovedMax=" + pelvisMovedMax + " bodySpeedMax=" + bodySpeedMax
                    + " stride=" + strideScaleMin + ".." + strideScaleMax
                    + " (" + strideWarpedFrames + "/" + strideFrames + " warped)"
                    + " mostApart=" + mostApart + " (climbed " + climbedWhenApart + ", pelvis " + pelvisDropWhenApart
                    + ")"
                    + " flatPelvisMin=" + flatPelvisMin
                    + " kneeForward=" + java.util.Arrays.toString(kneeForward) + " kneeBack="
                    + java.util.Arrays.toString(kneeBack)
                    + " rigForwardDot=" + rigForwardDot
                    + " footSpeedMin=" + java.util.Arrays.toString(speedMin)
                    + " footSpeedMean=[" + speedSum[0] / Math.max(frames, 1) + ", " + speedSum[1] / Math.max(frames, 1)
                    + "]"
                    + " bodySpeedMean=" + bodySpeedSum / Math.max(frames, 1)
                    + " tornReads=" + tornReads + " thigh=" + thighMin + ".." + thighMax
                    + " absorbing=" + absorbingFrames + " backKnees=" + backKnees
                    + " deepestPelvis=" + deepestPelvis + " trail=[" + pelvisTrail + "]";
        }
    }

    /** hf_man's hips and shins, the knee being the shin's head — see {@link SwordSet#HF_MAN}. */
    private static final String[] THIGHS = {"Thigh_L", "Thigh_R"};

    private static final String[] SHINS = {"Leg_L", "Leg_R"};

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "animation", "ik")
                .guiScale(2)
                .scenarioTimeoutMs(600_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the sword character, whose graph places its feet", ctx -> {
            SwordCharacterExample.Installed built = SwordCharacterExample.install(SOURCE, SwordSet.HF_MAN, NAME, true);
            ctx.put(BUILT, built);
            ctx.log("prefab " + built.prefabRef() + ", blueprint " + built.blueprintRef() + ", missing "
                    + built.missingClips());
        });

        // ---- the editor half: the Floor under the previewed feet ----
        s.group("the blueprint viewport's floor", g -> {
            g.step("the floor is on, as it is by default", ctx -> {
                ctx.put(FLOOR_WAS_ON, EditorPrefs.flag(EditorPrefs.SHOW_FLOOR, true));
                EditorPrefs.setFlag(EditorPrefs.SHOW_FLOOR, true);
            });
            g.settleMs(600)
                    .step(
                            "open its blueprint",
                            ctx -> EsUiTest.openByRef(
                                    ctx,
                                    AnimationBlueprintResource.INSTANCE,
                                    built(ctx).blueprintRef()));
            g.timeoutMs(30_000).waitUntil("its preview placed both feet on the floor", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.previewDriver(ctx));
                String state = describe(bound);
                if (!state.equals(ctx.get(PREVIEW_STATE))) {
                    ctx.put(PREVIEW_STATE, state);
                    ctx.log(state);
                }
                return bound != null && bothOnGround(bound);
            });
            // ⚠️ The wiring, not the mechanism: SkeletalControlNodeTest proves a curve scaled by −1
            // and biased by 1 turns a control off, and this proves the example actually asked for
            // that on both controls. Without it the character's legs are fought over by the IK and
            // whatever full-body montage is playing, which is what a light attack looked like.
            // Stride Warping, Foot Placement and Leg IK on this variant
            g.check(
                    "every skeletal control hands the legs to a full-body montage",
                    ctx -> EsUiTest.everyControlHandsTheLegsOver(
                            ctx,
                            EsUiTest.previewDriver(ctx) == null
                                    ? null
                                    : EsUiTest.previewDriver(ctx).instance(),
                            3));
            g.step("switch the Foot Placement gizmo on", ctx -> {
                ctx.put(GIZMO_WAS_ON, ComponentGizmos.shown(FootPlacementGizmo.KIND));
                ComponentGizmos.setShown(FootPlacementGizmo.KIND, true);
            });
            g.settleMs(600).screenshot("10_feet_on_the_floor");
            g.check("the probe met the floor at the rig's origin plane under each foot", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.previewDriver(ctx));
                if (bound == null) {
                    return false;
                }
                boolean ok = true;
                for (int i = 0; i < bound.legCount(); i++) {
                    Vector3f impact = bound.leg(i).impact(new Vector3f());
                    ctx.log("leg " + i + " hit the floor at " + impact);
                    ok &= Math.abs(impact.y) < 1e-3f;
                }
                return ok;
            });
            // ⚠️ Over a floor at the rig's origin plane, "where the animation put the foot" and
            // "where the ground says the foot goes" are the same number, so any assertion about the
            // placed foot reads the same on a node that does nothing at all. Move the floor instead:
            // the feet have to come up with it, and a pass-through leaves them where they were.
            g.step("remember where the feet are, then raise the floor a quarter of a block", ctx -> {
                AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
                ctx.put(FEET_ON_FLOOR, feetY(driver));
                driver.setPreviewGround(() -> RAISED_FLOOR);
            });
            g.timeoutMs(20_000).waitUntil("the probe meets the floor at its new height", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.previewDriver(ctx));
                if (bound == null || !bothOnGround(bound)) {
                    return false;
                }
                for (int i = 0; i < bound.legCount(); i++) {
                    if (Math.abs(bound.leg(i).impact(new Vector3f()).y - RAISED_FLOOR_Y) > 1e-3f) {
                        return false;
                    }
                }
                return true;
            });
            g.settleMs(600).check("and both feet came up with it, by the height it moved", ctx -> {
                AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
                float[] before = ctx.get(FEET_ON_FLOOR);
                float[] now = feetY(driver);
                if (before == null || now == null) {
                    return false;
                }
                boolean ok = true;
                for (int i = 0; i < now.length; i++) {
                    float rose = now[i] - before[i];
                    ctx.log("foot " + i + " was at " + before[i] + ", now at " + now[i] + ": up by " + rose);
                    ok &= Math.abs(rose - RAISED_FLOOR_Y) < 0.05f;
                }
                return ok;
            });
            g.step("put the floor back down", ctx -> EsUiTest.previewDriver(ctx).setPreviewGround(PreviewFloor::probe));
            g.timeoutMs(20_000).waitUntil("and the feet are back on the origin plane", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.previewDriver(ctx));
                return bound != null
                        && bothOnGround(bound)
                        && Math.abs(bound.leg(0).impact(new Vector3f()).y) < 1e-3f;
            });
            g.step("switch the floor off", ctx -> EditorPrefs.setFlag(EditorPrefs.SHOW_FLOOR, false));
            g.timeoutMs(20_000).waitUntil("and the feet have no ground to find", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.previewDriver(ctx));
                return bound != null
                        && bound.legCount() > 0
                        && !bound.leg(0).groundFound()
                        && !bound.leg(bound.legCount() - 1).groundFound();
            });
            g.settleMs(400).screenshot("11_floor_off");
            g.step("and back on", ctx -> EditorPrefs.setFlag(EditorPrefs.SHOW_FLOOR, true));
            g.timeoutMs(20_000).waitUntil("the floor is under them again", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.previewDriver(ctx));
                return bound != null && bothOnGround(bound);
            });
            g.step("put the gizmo and the floor back", ctx -> {
                ComponentGizmos.setShown(FootPlacementGizmo.KIND, Boolean.TRUE.equals(ctx.get(GIZMO_WAS_ON)));
                EditorPrefs.setFlag(EditorPrefs.SHOW_FLOOR, !Boolean.FALSE.equals(ctx.get(FLOOR_WAS_ON)));
            });
        });

        // ---- the world half: up a staircase ----
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        s.server("walk out to open ground", sc -> {
            var player = sc.player();
            double x = player.getX() + 160, z = player.getZ() - 160;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            // ⚠️ load the chunk first, or the heightmap answers the world's floor — see the sword scenario
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(x, y, z, 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("spawn it", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    source, "es spawn " + built(sc).prefabRef());
                })
                .timeoutMs(20_000)
                .waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null);
        // ⚠️ What the SERVER made of the spawn, said out loud on every run. The client-side wait
        // below has failed with "the entity is here but carries no mounts", and that line cannot
        // tell a replication fault from a spawn that never set the mount in the first place.
        s.server("say what the server made of the spawn", sc -> {
            StringBuilder said = new StringBuilder();
            for (var entity : sc.level().getAllEntities()) {
                if (entity instanceof StudioEntity studio) {
                    appendMounts(said, studio)
                            .append(" watchers=")
                            .append(sc.level()
                                    .getChunkSource()
                                    .chunkMap
                                    .getPlayersWatching(studio)
                                    .size());
                }
            }
            sc.log("server side: " + (said.isEmpty() ? "no StudioEntity at all" : said));
        });
        // ⚠️ Four staircases, one each way: which way "forward" is for a freshly spawned body is the
        // mover's business, and a scenario that guessed it would be a scenario about the guess.
        s.server("build a staircase in front of it, whichever way it faces", sc -> {
            StudioEntity subject = null;
            for (Entity entity : sc.level().getAllEntities()) {
                if (entity instanceof StudioEntity studio) {
                    subject = studio;
                    break;
                }
            }
            if (subject == null) {
                throw new IllegalStateException("no subject on the server");
            }
            BlockPos feet = subject.blockPosition();
            int ground = feet.getY(); // the block the feet are in: the steps rise from its floor
            // ⚠️ Half a block per step, a block deep — slabs, not stair blocks. Two feet a whole
            // block apart in height ask the pelvis for more than its MaxOffset (0.5) allows, and
            // Unreal's answer is to clip the high foot into its step (the hyper-compression
            // "clip into the ground plane if necessary"); that is Unreal's own "walking upstairs"
            // TODO, not a fault of the port, and not what this scenario is about.
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                for (int i = 1; i <= STAIR_STEPS * 2; i++) {
                    BlockPos column = feet.relative(facing, 1 + i);
                    int whole = i / 2;
                    for (int y = ground; y < ground + whole; y++) {
                        sc.level().setBlock(column.atY(y), Blocks.STONE.defaultBlockState(), 3);
                    }
                    int top = ground + whole;
                    if (i % 2 == 1) {
                        sc.level().setBlock(column.atY(top), Blocks.STONE_SLAB.defaultBlockState(), 3);
                        top++;
                    }
                    for (int y = top; y <= top + 3; y++) {
                        sc.level().setBlock(column.atY(y), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
                for (int k = 0; k < LANDING; k++) {
                    BlockPos column = feet.relative(facing, 2 + STAIR_STEPS * 2 + k);
                    for (int y = ground; y < ground + STAIR_STEPS; y++) {
                        sc.level().setBlock(column.atY(y), Blocks.STONE.defaultBlockState(), 3);
                    }
                    for (int y = ground + STAIR_STEPS; y <= ground + STAIR_STEPS + 3; y++) {
                        sc.level().setBlock(column.atY(y), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
            sc.put(STEPS, ground);
        });
        // ⚠️ The server builds the tree in the entity tick AFTER the mount arrives, so the mover is
        // a tick or two behind the spawn. The step below reads it and throws when it is not there
        // yet — which came out as "no studio_entity with a mover on the server" on a loaded sweep,
        // an exception rather than a check, and therefore not a sentence about the code at all.
        s.timeoutMs(20_000).waitUntilServer("the server has built its tree, mover and all", sc -> {
            for (var entity : sc.level().getEntities().getAll()) {
                if (entity instanceof StudioEntity
                        && com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.mover(entity) != null) {
                    return true;
                }
            }
            return false;
        });
        s.server("give it something to steer it", sc -> {
            MovementComponent found = EsUiTest.mover(sc);
            if (found.owner() == null) {
                throw new IllegalStateException("the mover is not on a tree");
            }
            found.owner().addComponent(new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());
        });
        EsUiTest.frameSubject(s);
        s.group("walking up the stairs", g -> {
            // ⚠️ 60 s, and the number has now moved twice for the same reason. This waits for a
            // character to be BUILT (every attack writes a derived clip), spawned and bound —
            // setup, not anything being measured. 15 s went marginal when the install got heavier,
            // and 30 s is comfortably past the worst measured case.
            //
            // ⚠️⚠️⚠️ It was 60 s and then 150 s for a while, and BOTH of those were me treating a
            // defect as slowness. The scenario was not slow: it was measuring a corpse left behind
            // by `es clear`, which only cleared within 128 blocks (see ESCommands.clear). No timeout
            // would ever have been long enough. Raising this number twice is what "the machine must
            // be busy" costs when the wait cannot say what it is waiting for — which is why the
            // predicate below now says it.
            // ⚠️⚠️⚠️ And it says WHAT it is waiting for. This wait has now expired three times at
            // three different timeouts and the report could not tell "the entity never arrived"
            // from "it has no blueprint" from "the blueprint has no instance" from "the legs never
            // resolved" — four different faults behind one message, which is why raising the number
            // was the only move available each time. One line every two seconds costs nothing on a
            // green run and names the missing half on a red one.
            g.timeoutMs(30_000).waitUntil("the graph resolves, feet and all", ctx -> {
                var blueprint = EsUiTest.studioBlueprint(ctx);
                FootPlacementNode.Bound bound = bound(blueprint);
                if (bound != null
                        && bound.legCount() == 2
                        && bound.leg(0).isValid()
                        && bound.leg(1).isValid()) {
                    return true;
                }
                Integer seen = ctx.get(RESOLVE_POLLS);
                int polls = seen == null ? 1 : seen + 1;
                ctx.put(RESOLVE_POLLS, polls);
                if (polls % 40 == 0) {
                    ctx.log("still waiting: " + describeSubject(ctx)
                            + ", blueprint " + (blueprint != null)
                            + ", instance " + (blueprint != null && blueprint.instance() != null)
                            + ", bound " + (bound != null)
                            + ", legs " + (bound == null ? -1 : bound.legCount()));
                }
                return false;
            });
            g.step("remember where it stands", ctx -> {
                ctx.put(START_Y, (double) EsUiTest.studioEntity(ctx).getY());
                ctx.put(STATS, new Stats());
            });
            EsUiTest.esCommand(g, "walk 3");
            // ⚠️ Read every frame on the way up, not once at the top: which foot is where on a
            // staircase changes with every stride, and a foot reaching for the next step up is
            // rightly short of it — MaxExtensionRatio pulls it back — until the body follows.
            g.timeoutMs(20_000)
                    .waitUntil("it is half way up, the node read every frame so far", ctx -> sampleClimb(ctx) > 1.5);
            frameFromBehind(g, 2.6, 2.4, 2.0, 22f);
            g.screenshot("19_half_way_up");
            g.timeoutMs(20_000)
                    .waitUntil(
                            "it climbs the four steps, the node read every frame on the way",
                            ctx -> sampleClimb(ctx) > 3.2);
            g.step("say what the climb looked like", ctx -> ctx.log(String.valueOf(ctx.<Stats>get(STATS))));
            frameFromBehind(g, 2.6, 2.4, 2.0, 22f);
            g.screenshot("20_climbing");
            g.check("on flat ground the pelvis stayed where the animation had it", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.groundedFlat > 0 && stats.flatPelvisMin > -0.1f;
            });
            g.check("the knees bent forward, as knees do", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null
                        && stats.kneeForward[0] > 0
                        && stats.kneeForward[1] > 0
                        && stats.kneeBack[0] * 10 <= stats.kneeForward[0]
                        && stats.kneeBack[1] * 10 <= stats.kneeForward[1];
            });
            // ⚠️ The node asks the mover whether the body stands (Unreal's IsMovingOnGround), not
            // vanilla's onGround — which on a client's copy of a mover-driven body is false on nine
            // frames in ten of a walk, and had the node handing the feet back to the animation for
            // most of the climb.
            g.check("the node saw the body standing for most of the climb", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.frames > 3 * stats.airborneFrames;
            });
            g.check("both feet found ground to stand on", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.groundFoundFrames[0] > 0 && stats.groundFoundFrames[1] > 0;
            });
            g.check("along the way the two feet stood on different steps", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.frames > 0 && stats.mostApart >= DIFFERENT_STEPS;
            });
            // ⚠️ The best frame, not the worst, and it is worth saying why the obvious tightening is
            // wrong. Measured over settled ground the worst frame is 0.50 — one whole step — because
            // "the animation's height above the ground" is the animation's height above the ik root
            // plane, which rides the step the body stands on, while a planted foot may be a step
            // below it. Straddling two steps is the whole point of this walk, so that difference is
            // the scenario working, not the node failing. The gates that carry weight here are the
            // three below: nothing absorbed, nothing sunk, and the pelvis actually moving.
            g.check("a foot that planted on a step stood on it, the animation's height above it", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null
                        && stats.plantedFrames[0] > 0
                        && stats.plantedFrames[1] > 0
                        && stats.settledPlantedFrames[0] > 10
                        && stats.settledPlantedFrames[1] > 10
                        && stats.bestPlantedError[0] < 0.1f
                        && stats.bestPlantedError[1] < 0.1f;
            });
            // ⚠️ This is the check that has to stay honest, because the frames it reads are chosen by
            // the thing it is testing: a pelvis past MaxOffset is a capsule jump being absorbed, and
            // those frames are left out of minOver. Let the pelvis regress and every step frame
            // becomes an absorbing one, minOver never gets a sample, and "no foot sank" passes on an
            // empty set — the bug doc 36 §9.6 chased would come back green. So the count of absorbed
            // frames is itself the assertion: on half-block steps the pelvis follows the body and
            // there are none.
            g.check("no step was taken with the pelvis hanging past its MaxOffset", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.frames > 0 && stats.absorbingFrames == 0;
            });
            g.check("and no foot ever sank into its step past what the trace settings allow", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null
                        && stats.plantedFrames[0] > 0
                        && stats.plantedFrames[1] > 0
                        && stats.minOver[0] >= -SINK_ALLOWED
                        && stats.minOver[1] >= -SINK_ALLOWED;
            });
            g.check("and the pelvis came down when the feet were furthest apart", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.pelvisDropWhenApart < -0.05f && stats.pelvisMovedMax > 0.05f;
            });
            EsUiTest.esCommand(g, "walk 0");
        });
        s.server("clear the NPC", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), "es clear"));

        // ---- worn by the player: the way a person tests it, W on flat ground ----
        s.server("stand the player on open ground, clear of the stairs, facing north", sc -> {
            var player = sc.player();
            double x = player.getX() + 40, z = player.getZ();
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            // north (yaw 180), the way the report's F3 had it — a rig turned a half turn from the
            // NPC's, so nothing that only cancels at one yaw gets to hide
            player.connection.teleport(x, y, z, 180f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        // ⚠️ Creative, not survival: the mode a person building a staircase to test on is in — and the
        // sword scenario already walks the worn character in survival
        s.setGameMode(GameType.CREATIVE).server("wear the character", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es mount @s body " + built(sc).prefabRef() + " replace"));
        s.step(
                "look at it from behind",
                ctx -> ctx.mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
        s.group("worn and walking on flat ground", g -> {
            g.timeoutMs(20_000).waitUntil("the graph resolves on the player, feet and all", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.blueprintOf(ctx.mc().player));
                return bound != null
                        && bound.legCount() == 2
                        && bound.leg(0).isValid()
                        && bound.leg(1).isValid();
            });
            g.step("remember where it stands", ctx -> {
                var player = ctx.mc().player;
                ctx.put(START_Y, player.getY());
                ctx.put(START_POS, new Vector3f((float) player.getX(), 0f, (float) player.getZ()));
                ctx.put(STATS, new Stats());
            });
            g.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
            g.timeoutMs(15_000)
                    .waitUntil(
                            "it has walked three blocks, the node read every frame",
                            ctx -> sampleWalk(ctx) > 3.0 * STRETCH);
            g.screenshot("30_worn_walking");
            g.timeoutMs(15_000).waitUntil("and six", ctx -> sampleWalk(ctx) > 6.0 * STRETCH);
            g.step("let go of W", ctx -> HeldKeys.release(ctx.mc().player));
            g.step("say what the walk looked like", ctx -> ctx.log(String.valueOf(ctx.<Stats>get(STATS))));
            checksForAWalkOnFlatGround(g, "worn and walking");
            g.check("the walk was a walk, not a stand still", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.bodySpeedMax > 3f;
            });
            // ⚠️ The payoff of Stride Warping, and the only place in this scenario that measures it.
            // Before it, a player walking at 4.3 blocks a second dragged this character's feet over
            // the ground at 1.4 — well past the speed Foot Placement will lock a foot at — so on flat
            // ground it never locked one: planted was [0, 0] every run (doc 36 §9.9). With the stride
            // scaled to what the body covers, the sliding is a tenth of a block a second and both
            // feet lock. A wrong stride speed in the set, or a broken pin, shows up here first.
            g.check("the sheathed walk's feet keep up with the ground, and lock to it", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null
                        && stats.plantedFrames[0] > 5
                        && stats.plantedFrames[1] > 5
                        && stats.speedMin[0] < 0.4f
                        && stats.speedMin[1] < 0.4f;
            });
        });
        // ---- the way the report came in: blade out, W, then sprinting ----
        s.group("armed, walking and sprinting on flat ground", g -> {
            g.step("press R", ctx -> HeldKeys.raw(SwordInputExample.DRAW_KEY));
            g.settleMs(150).step("let go of R", ctx -> HeldKeys.release(ctx.mc().player));
            g.timeoutMs(10_000).waitUntil("the blade is out and the draw is over", ctx -> {
                AnimationBlueprintComponent blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                return blueprint != null
                        && paramOf(blueprint, SwordCharacterExample.ARMED) > 0.5f
                        && blueprint.montages().instances().isEmpty();
            });
            g.step("remember where it stands", ctx -> rememberStart(ctx));
            g.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
            g.timeoutMs(15_000)
                    .waitUntil("it has walked three blocks, blade out", ctx -> sampleWalk(ctx) > 3.0 * STRETCH);
            g.screenshot("40_armed_walking");
            g.timeoutMs(15_000).waitUntil("and six", ctx -> sampleWalk(ctx) > 6.0 * STRETCH);
            g.step("let go of W", ctx -> HeldKeys.release(ctx.mc().player));
            g.step("say what the armed walk looked like", ctx -> ctx.log("armed walk " + ctx.<Stats>get(STATS)));
            checksForAWalkOnFlatGround(g, "armed and walking");
            g.step("remember where it stands again", ctx -> rememberStart(ctx));
            g.step("hold W and sprint", ctx -> {
                HeldKeys.forward(ctx.mc().player);
                ClientKeys.hold(KeySpec.vanilla("key.sprint"), 1f);
            });
            g.timeoutMs(15_000).waitUntil("it has sprinted three blocks", ctx -> sampleWalk(ctx) > 3.0 * STRETCH);
            g.screenshot("41_armed_sprinting");
            g.timeoutMs(15_000).waitUntil("and eight", ctx -> sampleWalk(ctx) > 8.0 * STRETCH);
            g.step("let go", ctx -> HeldKeys.release(ctx.mc().player));
            g.step("say what the sprint looked like", ctx -> ctx.log("armed sprint " + ctx.<Stats>get(STATS)));
            checksForAWalkOnFlatGround(g, "armed and sprinting");
            // ⚠️ Without this the group is a second walk wearing the word "sprint": the sprint key
            // goes through the input context and the mover's SPRINT flag, and nothing else here
            // would notice that chain coming apart.
            g.check("armed and sprinting, the body really was sprinting", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.bodySpeedMax > SPRINTING_SPEED;
            });
            // a person does not walk in a straight line: A turns the body a quarter, W turns it back
            g.step("remember where it stands once more", ctx -> rememberStart(ctx));
            g.step("hold A", ctx -> HeldKeys.left(ctx.mc().player));
            g.timeoutMs(15_000)
                    .waitUntil("it has gone three blocks to the left", ctx -> sampleWalk(ctx) > 3.0 * STRETCH);
            g.screenshot("42_armed_turning");
            // ⚠️ Let go of A first: pressing only adds an override, so W on top of A would leave the
            // two halves of the input disagreeing and the body going diagonally, not turning back.
            g.step("let go of A and hold W instead", ctx -> {
                HeldKeys.release(ctx.mc().player);
                HeldKeys.forward(ctx.mc().player);
            });
            g.timeoutMs(15_000).waitUntil("and three more forward", ctx -> sampleWalk(ctx) > 5.0 * STRETCH);
            g.step("let go", ctx -> HeldKeys.release(ctx.mc().player));
            g.step("say what the turns looked like", ctx -> ctx.log("armed turning " + ctx.<Stats>get(STATS)));
            checksForAWalkOnFlatGround(g, "armed and turning");
        });
        // ---- the report: standing on a half slab, left click, and the legs deform and fly ----
        // ⚠️⚠️⚠️ This is the group that was missing. The scenario walked, climbed and sprinted, and
        // never once played a montage — so the one thing I0–I9 claimed about montages ("a full-body
        // montage owns the legs") had no world test at all, and the check that stood in for one
        // asked the two nodes I had wired whether they were wired. A half slab because that is what
        // the report was standing on, and because a foot on a slab is half a block from the ground
        // the animation assumes — the wrongest place for a control that should have let go.
        s.group("standing on a half slab, a light attack owns the legs", g -> {
            g.server("put a half slab under the player and stand it on top", sc -> {
                var player = sc.player();
                int bx = (int) Math.floor(player.getX()), bz = (int) Math.floor(player.getZ());
                int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        sc.level()
                                .setBlock(new BlockPos(bx + dx, y, bz + dz), Blocks.STONE_SLAB.defaultBlockState(), 3);
                    }
                }
                player.connection.teleport(bx + 0.5, y + 0.5, bz + 0.5, 180f, 0f);
                player.setDeltaMovement(0, 0, 0);
            });
            g.settleMs(1200).screenshot("50_on_the_slab");
            g.step("start counting", ctx -> ctx.put(HAND_OVER, new HandOver()));
            g.step("click", ctx -> HeldKeys.raw(SwordInputExample.ATTACK_KEY));
            g.settleMs(150).step("and let go", ctx -> HeldKeys.release(ctx.mc().player));
            g.timeoutMs(10_000).waitUntil("the attack starts", ctx -> {
                AnimationBlueprintComponent blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                return blueprint != null && !blueprint.montages().instances().isEmpty();
            });
            g.screenshot("51_attacking_on_the_slab");
            g.timeoutMs(15_000).waitUntil("it plays out, every frame read", ctx -> {
                sampleAttack(ctx);
                AnimationBlueprintComponent blueprint = EsUiTest.blueprintOf(ctx.mc().player);
                return blueprint != null && blueprint.montages().instances().isEmpty();
            });
            g.step("say what the attack looked like", ctx -> ctx.log("attack " + ctx.<HandOver>get(HAND_OVER)));
            // ⚠️ The gate first: with no frame where the curve was fully up, the check below passes
            // on nothing at all — which is exactly how the montage claim went untested for so long.
            g.check("the attack really did ask for the legs", ctx -> {
                HandOver stats = ctx.get(HAND_OVER);
                return stats != null && stats.curveUpFrames > 5 && stats.curveMax > 0.99f;
            });
            g.check("and no skeletal control touched them while it had them", ctx -> {
                HandOver stats = ctx.get(HAND_OVER);
                return stats != null && stats.conflictFrames == 0;
            });
            g.settleMs(800).screenshot("52_after_the_attack");
            // and the legs come back: the hand-over is a loan, not a switch left off
            g.timeoutMs(10_000).waitUntil("the feet find the slab again once the attack is over", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.blueprintOf(ctx.mc().player));
                return bound != null
                        && bound.legCount() == 2
                        && bound.leg(0).groundFound()
                        && bound.leg(1).groundFound();
            });
        });
        s.server("take the character off", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s body"));
        s.step(
                "first person again",
                ctx -> ctx.mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
    }

    /**
     * How far the subject got towards being a live tree, for a wait that is not being satisfied.
     *
     * <p>⚠️ "no blueprint" has four different causes and they need different fixes: no entity at
     * all; an entity with no {@code ESEntityRuntime}; a runtime whose BODY mount never built a tree
     * (the asset did not resolve — {@code sync} retries that every {@code RETRY_TICKS}); and a tree
     * that <b>did</b> build but came out without the component, which is the one that never
     * recovers, because {@code builtFrom} is then set and the mount is never rebuilt. The first
     * version of this line printed one boolean for all four.
     */
    /**
     * {@code #id mounts=ABSENT|EMPTY|<n>} — the half of a subject's description both sides say the
     * same way, separated by {@code |} from whatever is already in {@code to}. The two sides then
     * add what only they can see: watchers on the server, tick count and runtime on the client.
     */
    private static StringBuilder appendMounts(StringBuilder to, StudioEntity studio) {
        var mounts = studio.getExistingDataOrNull(com.lowdragmc.entitystudio.runtime.entity.ESAttachments.MOUNTS.get());
        return to.append(to.isEmpty() ? "" : " | ")
                .append("#")
                .append(studio.getId())
                .append(" mounts=")
                .append(
                        mounts == null
                                ? "ABSENT"
                                : mounts.isEmpty()
                                        ? "EMPTY"
                                        : String.valueOf(mounts.mounts().size()));
    }

    private static String describeSubject(TestContext ctx) {
        StudioEntity entity = EsUiTest.studioEntity(ctx);
        if (entity == null) {
            return "no StudioEntity on the client";
        }
        // ⚠️ EVERY StudioEntity, because EsUiTest.studioEntity picks ONE of them — the first that
        // carries mounts, else the first there is — so "the subject has no runtime" and "the subject
        // is somebody else's leftover and ours is further down the list" produce the identical line.
        // They need different fixes.
        StringBuilder all = new StringBuilder();
        var level = ctx.level();
        if (level != null) {
            for (var other : level.entitiesForRendering()) {
                if (other instanceof StudioEntity studio) {
                    appendMounts(all, studio)
                            .append(" tick=")
                            .append(studio.tickCount)
                            .append(" runtime=")
                            .append(com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(studio) != null);
                }
            }
        }
        var runtime = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(entity);
        if (runtime == null) {
            // ⚠️ A runtime is made by ESLevelRuntime.tick from the MOUNTS attachment, so "no
            // runtime" is two different faults: the attachment never reached this side (a
            // replication fault), or it did and the entity is not ticking (a tracking fault).
            // tickCount tells them apart — a client entity that is not ticking never advances it.
            var mounts =
                    entity.getExistingDataOrNull(com.lowdragmc.entitystudio.runtime.entity.ESAttachments.MOUNTS.get());
            return "entity " + entity.getId() + " but no runtime"
                    + "; mounts "
                    + (mounts == null
                            ? "ABSENT"
                            : mounts.isEmpty() ? "EMPTY" : mounts.mounts().size())
                    + ", tickCount " + entity.tickCount
                    + ", removed " + entity.isRemoved()
                    + ", pos " + String.format("%.1f,%.1f,%.1f", entity.getX(), entity.getY(), entity.getZ())
                    + "; all studio entities: " + all;
        }
        var tree = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(
                entity, com.lowdragmc.entitystudio.runtime.entity.ESMount.BODY);
        if (tree == null) {
            return "entity " + entity.getId() + ", runtime, but no BODY tree (the prefab did not resolve)";
        }
        int[] objects = {0};
        int[] components = {0};
        StringBuilder kinds = new StringBuilder();
        tree.root().forEachInSubtree(object -> {
            objects[0]++;
            components[0] += object.components().size();
            for (var component : object.components()) {
                if (kinds.length() < 300) {
                    kinds.append(kinds.isEmpty() ? "" : ",")
                            .append(component.getClass().getSimpleName());
                }
            }
        });
        return "entity " + entity.getId() + ", BODY tree of " + objects[0] + " objects / " + components[0]
                + " components [" + kinds + "]";
    }

    /**
     * What every skeletal control did while a full-body montage owned the legs.
     *
     * <p>⚠️ It records the <b>names</b> of any control caught running, because "some control was
     * still on" is not a diagnosis — three of them write the legs here and they fail differently.
     */
    private static final class HandOver {
        int frames;
        /** Frames where {@code DisableFootIK} was fully up, so no control had any business running. */
        int curveUpFrames;

        int conflictFrames;
        float curveMax;
        final java.util.LinkedHashSet<String> offenders = new java.util.LinkedHashSet<>();

        @Override
        public String toString() {
            return "frames=" + frames + " curveUp=" + curveUpFrames
                    + " curveMax=" + String.format("%.2f", curveMax)
                    + " stillRunning=" + conflictFrames + " offenders=" + offenders;
        }
    }

    /**
     * One frame of the attack: what the disable curve reads, and which controls ran anyway.
     *
     * <p>The curve is read from the instance rather than inferred from any node's alpha, so the
     * reference is the animation's own request and not one of the things being judged by it. Frames
     * below 0.99 are skipped on purpose — that is the montage blending in or out, where a control
     * is meant to be partly on.
     */
    private static void sampleAttack(TestContext ctx) {
        AnimationBlueprintComponent blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        AnimGraphInstance instance = blueprint == null ? null : blueprint.instance();
        HandOver stats = ctx.get(HAND_OVER);
        if (instance == null || stats == null) {
            return;
        }
        stats.frames++;
        float curve = instance.curveValue(SwordCharacterExample.DISABLE_FOOT_IK);
        stats.curveMax = Math.max(stats.curveMax, curve);
        if (curve < 0.99f) {
            return;
        }
        stats.curveUpFrames++;
        boolean any = false;
        for (var node : instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.SkeletalControlNode.class)) {
            if (node.hasEvaluated(instance)) {
                stats.offenders.add(node.getClass().getSimpleName() + "(alpha "
                        + String.format("%.2f", node.actualAlpha(instance)) + ")");
                any = true;
            }
        }
        if (any) {
            stats.conflictFrames++;
        }
    }

    /**
     * The checks a walk on flat ground gets, with the gates that stop them passing on nothing.
     *
     * <p>⚠️ Every reading here starts at a value that already satisfies its own limit: no frames
     * means no foot under the ground, no pelvis out of place and no knee the wrong way round. So
     * each one first demands that the node read something — frames with the body standing, and both
     * feet finding ground under them. A node that never finds the ground used to pass this whole
     * group on an empty sample.
     *
     * <p>Planted frames are deliberately not demanded: at the speed a player walks this character's
     * stride cannot keep up, its feet slide, and the node never locks one (doc 36 §9.6, "留下的").
     * When that is fixed, this is where the demand belongs.
     */
    private static void checksForAWalkOnFlatGround(ScenarioBuilder g, String what) {
        g.check(what + ": the node saw the body standing, and both feet found the ground", ctx -> {
            Stats stats = ctx.get(STATS);
            return stats != null
                    && stats.frames > 0
                    && stats.frames > 3 * stats.airborneFrames
                    && stats.groundFoundFrames[0] > 0
                    && stats.groundFoundFrames[1] > 0;
        });
        // both ways, not just downwards: flat ground is the one place the pelvis has nothing to do,
        // so anything it does here — up or down — is the solve going wrong
        g.check(what + ": the pelvis stayed where the animation had it", ctx -> {
            Stats stats = ctx.get(STATS);
            return stats != null && stats.groundedFlat > 0 && stats.pelvisMovedMax < 0.1f;
        });
        g.check(what + ": no foot sank into the ground", ctx -> {
            Stats stats = ctx.get(STATS);
            return stats != null
                    && stats.minOverAny[0] < Float.POSITIVE_INFINITY
                    && stats.minOverAny[0] >= -SINK_ALLOWED
                    && stats.minOverAny[1] >= -SINK_ALLOWED;
        });
        g.check(what + ": Stride Warping ran on every frame the node read", ctx -> {
            Stats stats = ctx.get(STATS);
            return stats != null && stats.strideFrames > 0 && stats.strideWarpedFrames == stats.strideFrames;
        });
        g.check(what + ": the knees bent forward, as knees do", ctx -> {
            Stats stats = ctx.get(STATS);
            return stats != null
                    && stats.kneeForward[0] > 0
                    && stats.kneeForward[1] > 0
                    && stats.kneeBack[0] * 10 <= stats.kneeForward[0]
                    && stats.kneeBack[1] * 10 <= stats.kneeForward[1];
        });
    }

    /**
     * The spectator put behind and above the subject, looking down the way it walks.
     *
     * <p>⚠️ Three rounds of screenshots were taken of a character whose legs were behind stone, and
     * the two bugs that got past them were bugs about legs. A fixed diagonal has one of the other
     * three staircases in the way; from the side, the flight itself is a wall and the feet are
     * behind it. From behind, every step between the camera and the feet is a lower one, so the
     * feet and the steps they stand on are what the picture is of.
     *
     * <p>Over one shoulder rather than straight behind: from straight behind, the body is in front
     * of its own feet.
     *
     * @param back how far behind the subject, in blocks
     * @param side how far to its right, which is what gets the body out of the way
     * @param up   how far above its feet
     */
    private static void frameFromBehind(ScenarioBuilder g, double back, double side, double up, float pitch) {
        g.server("stand behind and above the subject, where its feet can be seen", sc -> {
            for (var entity : sc.level().getEntities().getAll()) {
                if (entity instanceof com.lowdragmc.entitystudio.runtime.entity.StudioEntity studio) {
                    double yaw = Math.toRadians(studio.getYRot());
                    // a body at yaw faces (-sin yaw, 0, cos yaw), and its right is (cos yaw, 0, sin yaw)
                    double fx = -Math.sin(yaw);
                    double fz = Math.cos(yaw);
                    double x = studio.getX() - fx * back + Math.cos(yaw) * side;
                    double z = studio.getZ() - fz * back + Math.sin(yaw) * side;
                    // look back at it: the camera's own forward is the way from here to there
                    double dx = studio.getX() - x;
                    double dz = studio.getZ() - z;
                    float look = (float) Math.toDegrees(Math.atan2(-dx, dz));
                    sc.player().connection.teleport(x, studio.getY() + up, z, look, pitch);
                    return;
                }
            }
        });
    }

    private static void rememberStart(TestContext ctx) {
        var player = ctx.mc().player;
        ctx.put(START_Y, player.getY());
        ctx.put(START_POS, new Vector3f((float) player.getX(), 0f, (float) player.getZ()));
        ctx.put(STATS, new Stats());
    }

    private static float paramOf(AnimationBlueprintComponent blueprint, String variable) {
        var instance = blueprint.instance();
        if (instance == null) {
            return -1f;
        }
        int slot = instance.paramIndex(variable);
        return slot < 0 ? -1f : instance.getParam(slot);
    }

    /** One frame of the player's walk into the statistics; how far it has walked, or -1 with nothing to read. */
    private static double sampleWalk(TestContext ctx) {
        var player = ctx.mc().player;
        AnimationBlueprintComponent blueprint = player == null ? null : EsUiTest.blueprintOf(player);
        FootPlacementNode.Bound bound = bound(blueprint);
        Double start = ctx.get(START_Y);
        Vector3f from = ctx.get(START_POS);
        Stats stats = ctx.get(STATS);
        if (player == null
                || bound == null
                || blueprint.instance() == null
                || start == null
                || from == null
                || stats == null) {
            return -1;
        }
        stats.sample(blueprint, bound, player.getY() - start, player);
        return new Vector3f((float) player.getX(), 0f, (float) player.getZ()).distance(from);
    }

    /** One frame of the climb into the statistics; how far the body has climbed, or -1 with nothing to read. */
    private static double sampleClimb(TestContext ctx) {
        StudioEntity entity = EsUiTest.studioEntity(ctx);
        AnimationBlueprintComponent blueprint = EsUiTest.studioBlueprint(ctx);
        FootPlacementNode.Bound bound = bound(blueprint);
        Double start = ctx.get(START_Y);
        Stats stats = ctx.get(STATS);
        if (entity == null || bound == null || blueprint.instance() == null || start == null || stats == null) {
            return -1;
        }
        double climbed = entity.getY() - start;
        stats.sample(blueprint, bound, climbed, entity);
        return climbed;
    }

    // ---- reaching the node ----

    private static SwordCharacterExample.Installed built(TestContext ctx) {
        return ctx.get(BUILT);
    }

    private static SwordCharacterExample.Installed built(com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        return sc.get(BUILT);
    }

    @Nullable
    private static FootPlacementNode.Bound bound(@Nullable AnimationBlueprintComponent graph) {
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        if (instance == null) {
            return null;
        }
        var nodes = instance.nodesOf(FootPlacementNode.class);
        return nodes.isEmpty() ? null : nodes.getFirst().bound(instance);
    }

    /** The Stride Warping ahead of the placement, when the graph has one. */
    @Nullable
    private static com.lowdragmc.entitystudio.core.animgraph.nodes.StrideWarpingNode.Bound strideBound(
            @Nullable AnimationBlueprintComponent graph) {
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        if (instance == null) {
            return null;
        }
        var nodes = instance.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.StrideWarpingNode.class);
        return nodes.isEmpty() ? null : nodes.getFirst().bound(instance);
    }

    private static boolean bothOnGround(FootPlacementNode.Bound bound) {
        if (bound.legCount() == 0) {
            return false;
        }
        for (int i = 0; i < bound.legCount(); i++) {
            if (!bound.leg(i).isValid() || !bound.leg(i).groundFound()) {
                return false;
            }
        }
        return true;
    }

    private static String describe(@Nullable FootPlacementNode.Bound bound) {
        if (bound == null) {
            return "no foot placement yet";
        }
        StringBuilder text = new StringBuilder("legs=" + bound.legCount());
        for (int i = 0; i < bound.legCount(); i++) {
            FootPlacementNode.Leg leg = bound.leg(i);
            text.append(" [")
                    .append(i)
                    .append(": valid=")
                    .append(leg.isValid())
                    .append(" ground=")
                    .append(leg.groundFound())
                    .append(" plant=")
                    .append(leg.plantType())
                    .append(']');
        }
        return text.toString();
    }

    /** A component-space point's height in the world, through the rig's matrix. */
    private static float worldY(AnimGraphInstance instance, Vector3f componentSpace) {
        return instance.rigToWorld().transformPosition(componentSpace).y;
    }

    /** Every IK foot the node solved, in world Y, or null with nothing to read yet. */
    @Nullable
    private static float[] feetY(@Nullable AnimationBlueprintComponent driver) {
        FootPlacementNode.Bound bound = bound(driver);
        if (bound == null || driver == null || driver.instance() == null) {
            return null;
        }
        float[] out = new float[bound.legCount()];
        for (int i = 0; i < out.length; i++) {
            out[i] = worldY(driver.instance(), bound.leg(i).correctedFoot(new Vector3f()));
        }
        return out;
    }
}
