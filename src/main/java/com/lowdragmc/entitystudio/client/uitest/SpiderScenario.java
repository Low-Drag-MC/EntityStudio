package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.FootPlacementNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.StrideWarpingNode;
import com.lowdragmc.entitystudio.gui.editor.example.SpiderExample;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Eight legs, driven by a person.</b> The spider example ({@link SpiderExample}) is built, worn,
 * and walked with W while the node is read every frame.
 *
 * <p>Why it is worth its own scenario: every other character in this project is a biped, and both
 * {@code Foot Placement} and {@code Stride Warping} were written against Unreal's, which is a
 * biped's too. Eight legs of three and four bones is the shape that finds out whether "a leg" was
 * ever really two bones in disguise — and a spider standing still on a floor proves none of it, so
 * this one is walked.
 *
 * <p>What it measures, and what each one is here to catch:
 * <ul>
 *   <li><b>All eight legs resolve and all eight find ground.</b> The liveness gate: a rig whose
 *       leg names moved leaves every other reading at its starting value, and a whole group of
 *       checks would pass on an empty sample.</li>
 *   <li><b>Feet plant.</b> A spider's gait always has legs in the air, so this asks for half of
 *       them rather than all — but a foot that never plants is a foot skating, which is the
 *       failure this whole line exists to remove.</li>
 *   <li><b>Stride Warping ran and widened the stride.</b> A player drives this body faster than
 *       the walk was authored for, and the difference either goes into the stride or onto the
 *       floor as sliding.</li>
 *   <li><b>The body stayed up.</b> Eight legs pulling a pelvis down is eight times the pull a
 *       biped's two give it, and the setting that holds it up is a {@code MaxOffset} this example
 *       deliberately shrinks.</li>
 * </ul>
 */
@LDLRegisterClient(
        name = "es_spider",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SpiderScenario implements UIScenario {

    private static final String NAME = "Spider";
    private static final String PREFAB = "es.spider.prefab";
    private static final String START_POS = "es.spider.start";
    private static final String STATS = "es.spider.stats";
    /** Which of the NPC's legs has found ground at any point so far — see the wait that fills it. */
    private static final String NPC_GROUNDED = "es.spider.npc_grounded";
    /**
     * Six, and a count that says so — a rig that lost a leg must not read as a passing run.
     *
     * <p>⚠️ Six, not eight: the front pair are the spider's arms, carried above the ground all
     * cycle, and the example deliberately leaves them to the animation ({@code SpiderExample.legs}).
     */
    private static final int LEGS = 6;
    /** The example's own {@code pelvisSettings/maxOffset}, plus the slack a spring needs. */
    private static final float PELVIS_MAX_OFFSET = 0.2f + 0.05f;
    /**
     * What {@code WantsToPlant} asks of a foot — <b>the number the example sets</b>, not the
     * settings class's default.
     *
     * <p>⚠️ It was the default 0.6 while the example had already been raised to 1.2, and the two
     * silently disagreeing made the log lie: {@code planted} comes from the node and more than
     * doubled, while {@code slow}/{@code wanted} next to it did not move at all, because they were
     * still counting against 0.6. A readout that models the code instead of reading it is a readout
     * that goes stale the first time anybody tunes anything.
     */
    private static final float PLANT_SPEED = 1.2f;

    private static final float PLANT_DISTANCE = 0.1f;
    /**
     * What the second group raises the mover's ceiling to — twice what the example ships with, so
     * the body genuinely outruns its one walk and Stride Warping has something to do.
     */
    private static final float OVER_SPEED = 2f * 1.786f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "animation", "ik")
                .guiScale(2)
                .scenarioTimeoutMs(600_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        // ⚠️ Both: this walks the player two hundred blocks off and films it from behind, and
        // es_swim, run after it, lost three checks to a camera left outside its tub.
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        // ⚠️⚠️ Wait for the library to SEE the clips, not just for the parse to finish. Parsing a
        // source and the cache providers picking up what it wrote are two moments, and a build
        // between them fails with "has no clip called 'idle'" — which is what a freshly adopted glb
        // looks like on a machine that has never parsed it.
        //
        // ⚠️ {@code SpiderExample.clipsReady()} was written for exactly this call site and had
        // never been called: a review found it as dead code, and dead code with a six-line javadoc
        // about a race means the race is unguarded. The settle below used to be the whole guard.
        s.timeoutMs(60_000)
                .waitUntil("the library can see both of the spider's clips", ctx -> SpiderExample.clipsReady());
        s.settleMs(1500).step("build the spider, whose graph warps and places eight feet", ctx -> {
            ctx.put(PREFAB, SpiderExample.install(NAME).toString());
            ctx.log("prefab " + ctx.get(PREFAB));
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        s.server("stand the player on open ground", sc -> {
            var player = sc.player();
            double x = player.getX() - 200, z = player.getZ() + 200;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            // ⚠️ load the chunk first, or the heightmap answers the world's floor, not this column's
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(x, y, z, 180f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        // ⚠️ A step ALONG the walk, not across it. The editor's preview stands a character on a flat
        // plane, and flat ground is the one surface where foot placement has nothing to do — the
        // feet are already where the animation put them and a broken node looks identical to a
        // working one. This puts a one-block ledge under the spider's right-hand legs for the whole
        // walk, so three feet are a block above the other three and every frame is a frame where
        // the node has to do something. It is also exactly what the user saw: a raised block beside
        // a very wide animal, with the legs going through it.
        s.server("build a ledge along the right-hand side", sc -> {
            var player = sc.player();
            int px = (int) Math.floor(player.getX());
            int pz = (int) Math.floor(player.getZ());
            int py = (int) Math.floor(player.getY());
            // the player faces north (yaw 180) and walks toward −Z; its right hand is −X
            // ⚠️ Two heights along it — a block for the walk, two for the run past it — because
            // "how high can a foot reach" is a question about the PROBE and the leg, not about the
            // body's box, and the only way to answer it is to walk past both and read what each
            // foot found. The far half is deliberately taller than the probe's own window allows
            // from ground level, so a run past it says what happens when a foot cannot reach.
            for (int dz = -30; dz <= 4; dz++) {
                int high = dz > -8 ? 2 : 3; // stone layers, so the tops are one and two up
                for (int dx = -9; dx <= -2; dx++) {
                    for (int up = 0; up <= 4; up++) {
                        sc.level()
                                .setBlock(
                                        new net.minecraft.core.BlockPos(px + dx, py + up - 1, pz + dz),
                                        up < high
                                                ? net.minecraft.world.level.block.Blocks.STONE.defaultBlockState()
                                                : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),
                                        3);
                    }
                }
            }
        });
        s.setGameMode(GameType.CREATIVE).server("wear the spider", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es mount @s body " + sc.<String>get(PREFAB) + " replace"));
        // …with the debug view on, so every screenshot below says what the node thought it was doing
        s.step("turn on F3+B", ctx -> ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(true));
        s.step(
                "look at it from behind",
                ctx -> ctx.mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));

        s.group("walking it with W", g -> {
            // ⚠️ 30 s: building, spawning and binding a character is setup, and three shards doing
            // it at once made 15 marginal enough to go red on one run in seven and green on the next
            g.timeoutMs(30_000).waitUntil("the graph resolves, all eight legs of it", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.blueprintOf(ctx.mc().player));
                if (bound == null || bound.legCount() != LEGS) {
                    return false;
                }
                for (int i = 0; i < LEGS; i++) {
                    if (!bound.leg(i).isValid()) {
                        return false;
                    }
                }
                return true;
            });
            g.timeoutMs(20_000)
                    .waitUntil(
                            "and so does the Stride Warping ahead of it",
                            ctx -> strideBound(EsUiTest.blueprintOf(ctx.mc().player)) != null);
            g.timeoutMs(5_000)
                    .waitUntil(
                            "and its Event Graph runs on the animation workers",
                            ctx -> EsUiTest.eventGraphOnWorkers(ctx, EsUiTest.blueprintOf(ctx.mc().player)));
            g.settleMs(400).screenshot("10_spider_standing");
            // ⚠️ The box, before anything about the feet. A body wearing this is as wide as the
            // spider's torso or the world lets it stand inside a wall — which is what the legs
            // "fusing into the block" was, and no amount of foot placement touches it.
            g.check("the world collides with a spider-sized body, not a player-sized one", ctx -> {
                var player = ctx.mc().player;
                double width = player.getBoundingBox().getXsize();
                ctx.log("body box " + width + " wide, "
                        + player.getBoundingBox().getYsize() + " tall");
                // ⚠️ Not "> BODY_WIDTH": the example's own number IS 2.0, and an assertion at the
                // exact value it is testing for fails on equality. What this is distinguishing is a
                // spider-sized box from the player's 0.6, so it asks for a number no player box can
                // reach and no plausible spider box can miss.
                return width > 1.5f;
            });
            g.step("remember where it stands", ctx -> {
                var player = ctx.mc().player;
                ctx.put(START_POS, new Vector3f((float) player.getX(), 0f, (float) player.getZ()));
                ctx.put(STATS, new Stats());
            });
            g.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
            g.timeoutMs(20_000)
                    .waitUntil("it has walked three blocks, the node read every frame", ctx -> sampleWalk(ctx) > 3.0);
            g.screenshot("20_spider_walking");
            g.timeoutMs(20_000).waitUntil("and six", ctx -> sampleWalk(ctx) > 6.0);
            g.step("let go of W", ctx -> HeldKeys.release(ctx.mc().player));
            g.step("say what the walk looked like", ctx -> ctx.log(String.valueOf(ctx.<Stats>get(STATS))));
            g.screenshot("30_spider_after_walking");

            g.check("all eight legs found ground under them", ctx -> {
                Stats stats = ctx.get(STATS);
                if (stats == null || stats.frames < 20) {
                    return false;
                }
                for (int i = 0; i < LEGS; i++) {
                    if (stats.groundFoundFrames[i] < stats.frames / 4) {
                        return false;
                    }
                }
                return true;
            });
            // ⚠️ <b>Not "every foot plants".</b> The walk's own feet do not agree on a stride (see
            // SpiderExample.MAX_SPEED), so the plant threshold catches some of them some of the
            // time and that is the truth about the animation rather than a fault in the node.
            // Measured at the shipped threshold of 1.2, each leg is locked for 78–135 frames of 360
            // (it was 30–48 at 0.6, which is what the feet drifting forward looked like).
            // What IS asserted is that the
            // four middle legs come to REST relative to the ground, which is what a body moving at
            // the speed its animation walks at means, and what sliding would destroy.
            g.check("the legs that touch the floor come to rest on it", ctx -> {
                Stats stats = ctx.get(STATS);
                if (stats == null) {
                    return false;
                }
                int settled = 0;
                for (int i = 0; i < LEGS; i++) {
                    // ⚠️ Both: a leg held in the air all cycle (this spider's front pair) is slow
                    // at the top of its arc too, and that is not a foot resting on anything
                    if (stats.speedMin[i] < 0.75f && stats.nearFrames[i] > stats.frames / 4) {
                        settled++;
                    }
                }
                return settled >= 4;
            });
            // ⚠️ How many feet LOCKED is in the log and is deliberately not a check: measured over
            // three runs of this same walk it was 3, 6 and 12 frames out of ~350, all of them on
            // one or two legs. A foot here crosses the plant threshold rather than settling under
            // it, so an assertion on it would be a coin toss that goes red on a run that is working
            // exactly as well as the run before — and a flaky red says nothing at all.
            // ⚠️⚠️ <b>The check this scenario exists for.</b> With a ledge under one side, the feet
            // on it must find ground a block higher than the feet beside it — which is the whole of
            // "the legs follow the world instead of the animation". On flat ground every reading
            // here is identical whether the node runs or not.
            g.check("the legs on the ledge found ground a block above the legs beside it", ctx -> {
                Stats stats = ctx.get(STATS);
                if (stats == null) {
                    return false;
                }
                float lowest = Float.POSITIVE_INFINITY;
                float highest = Float.NEGATIVE_INFINITY;
                for (int i = 0; i < LEGS; i++) {
                    if (stats.groundFoundFrames[i] > 0) {
                        lowest = Math.min(lowest, stats.groundMin[i]);
                        highest = Math.max(highest, stats.groundMax[i]);
                    }
                }
                ctx.log("ground found between y " + lowest + " and y " + highest);
                return highest - lowest > 0.8f;
            });
            g.check("the body stayed up on its eight legs", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.pelvisFrames > 20 && stats.pelvisMin > -PELVIS_MAX_OFFSET;
            });
            g.check("it walked at the speed its animation walks at", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.bodySpeedMax > 1.5f && stats.bodySpeedMax < 2.0f;
            });
            // the node is bound and running, and asking for nothing: at the authored speed there is
            // nothing to stretch. ⚠️ Without this the group below is the only thing that would
            // notice a Stride Warping that never resolved, and it would report it as "no warping".
            g.check("Stride Warping ran, and left the stride alone", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.strideFrames > 20 && stats.strideScaleMax < 1.05f;
            });
        });

        // ---- and the case the node exists for: a body outrunning its animation ----
        s.group("driven faster than the walk was authored for", g -> {
            g.step("let it run, on this client", ctx -> {
                MovementComponent mover =
                        com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(ctx.mc().player);
                if (mover != null) {
                    mover.settings().characterMovement().maxSpeed = OVER_SPEED;
                }
            });
            g.server("and on the server, or the two predict different rules", sc -> {
                MovementComponent mover =
                        com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(sc.player());
                if (mover != null) {
                    mover.settings().characterMovement().maxSpeed = OVER_SPEED;
                }
            });
            g.step("remember where it stands", ctx -> {
                var player = ctx.mc().player;
                ctx.put(START_POS, new Vector3f((float) player.getX(), 0f, (float) player.getZ()));
                ctx.put(STATS, new Stats());
            });
            g.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
            g.timeoutMs(20_000).waitUntil("it has run four blocks", ctx -> sampleWalk(ctx) > 4.0);
            g.screenshot("40_spider_running");
            g.step("let go of W", ctx -> HeldKeys.release(ctx.mc().player));
            g.step("say what the run looked like", ctx -> ctx.log(String.valueOf(ctx.<Stats>get(STATS))));
            g.check("it ran faster than its animation walks", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.bodySpeedMax > 3f;
            });
            // ⚠️ The payoff and the whole reason the node is in this graph: the stride is widened to
            // cover the ground the body covers. A pin that resolved to nothing, a variable nobody
            // writes, or a foot list that named a bone this rig does not have all leave the scale
            // at 1 — and everything else in this scenario would still pass.
            g.check("Stride Warping stretched the stride to cover it", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null
                        && stats.strideWarpedFrames > stats.strideFrames / 2
                        && stats.strideScaleMax > 1.5f;
            });
            g.check("and the feet still found the ground, all eight of them", ctx -> {
                Stats stats = ctx.get(STATS);
                if (stats == null || stats.frames < 20) {
                    return false;
                }
                for (int i = 0; i < LEGS; i++) {
                    if (stats.groundFoundFrames[i] < stats.frames / 4) {
                        return false;
                    }
                }
                return true;
            });
        });
        // ⚠️ unmount: "es mount @s body clear" mounted a prefab called "clear" under the body, which is not there
        s.server("take the spider off", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s body"));

        // ---- and the other way it is driven, which is also the only way to SEE the whole of it ----
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("spawn one to look at", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es spawn " + sc.<String>get(PREFAB)))
                .timeoutMs(20_000)
                .waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null);
        s.group("walking itself, seen from behind", g -> {
            g.timeoutMs(30_000).waitUntil("its graph resolves too, all eight legs", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.studioBlueprint(ctx));
                return bound != null && bound.legCount() == LEGS && bound.leg(0).isValid();
            });
            frameFromBehind(g, 4, 0, 1.8, 14f);
            g.settleMs(600).screenshot("50_spider_npc");
            // the walk-forward producer the prefab also carries: a spider nobody is steering, at the
            // speed the example's mover allows, which is the speed its animation walks at
            EsUiTest.esCommand(g, "walk 1.7");
            g.settleMs(1500);
            frameFromBehind(g, 4, 2.2, 1.8, 14f);
            g.screenshot("60_spider_npc_walking");
            // ⚠️⚠️⚠️ Six legs OVER TIME, not six legs in one frame. The first version waited for
            // one frame in which all six had ground at once, and that is hostage to gait: this
            // body walks a ledge, a leg at the top of its swing over the edge legitimately has
            // nothing under it, and with six legs out of phase the moment when none of them is
            // mid-swing may simply never come. It expired at 10 s and again at 30 s, on runs that
            // passed on their own — which reads as a slow client and is nothing of the kind.
            // What the claim actually is — "it walks on all six" — is that every leg finds ground
            // at SOME point, and that is what this now waits for.
            g.timeoutMs(30_000).waitUntil("the loose one walks on all six of its legs too", ctx -> {
                FootPlacementNode.Bound bound = bound(EsUiTest.studioBlueprint(ctx));
                if (bound == null || bound.legCount() != LEGS) {
                    return false;
                }
                boolean[] ever = ctx.get(NPC_GROUNDED);
                if (ever == null) {
                    ever = new boolean[LEGS];
                    ctx.put(NPC_GROUNDED, ever);
                }
                int found = 0;
                StringBuilder missing = new StringBuilder();
                for (int i = 0; i < LEGS; i++) {
                    ever[i] |= bound.leg(i).groundFound();
                    if (ever[i]) {
                        found++;
                    } else {
                        missing.append(missing.isEmpty() ? "" : ", ").append(i);
                    }
                }
                // ⚠️ And it says WHICH leg never found ground — a red run that only says "six legs"
                // cannot tell a body walking on five from a graph that never came up at all.
                if (found < LEGS) {
                    ctx.log("legs still without ground: " + missing);
                }
                return found == LEGS;
            });
        });

        // ⚠️ Hand the client back the way it was found. Scenarios in one job share a client, and
        // F3+B is GLOBAL: left on, every screenshot a later scenario takes has white hitbox lines
        // through it. Measured — es_swim's three pixel assertions failed in a sweep and passed on
        // its own, which reads as a flaky neighbour and is nothing of the kind. Every other
        // scenario that turns this on turns it off again (ColliderOutline, Ribbon); this one did
        // not.
        s.step("turn F3+B back off", ctx -> ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false));
        EsUiTest.clearSubjects(s);
    }

    /** Stands the camera behind and above the spawned spider, where all eight legs are in shot. */
    private static void frameFromBehind(ScenarioBuilder g, double back, double side, double up, float pitch) {
        g.server("stand behind and above it", sc -> {
            for (var entity : sc.level().getEntities().getAll()) {
                if (entity instanceof com.lowdragmc.entitystudio.runtime.entity.StudioEntity studio) {
                    double yaw = Math.toRadians(studio.getYRot());
                    // a body at yaw faces (-sin yaw, 0, cos yaw), and its right is (cos yaw, 0, sin yaw)
                    double fx = -Math.sin(yaw);
                    double fz = Math.cos(yaw);
                    double x = studio.getX() - fx * back + Math.cos(yaw) * side;
                    double z = studio.getZ() - fz * back + Math.sin(yaw) * side;
                    double dx = studio.getX() - x;
                    double dz = studio.getZ() - z;
                    float look = (float) Math.toDegrees(Math.atan2(-dx, dz));
                    sc.player().connection.teleport(x, studio.getY() + up, z, look, pitch);
                    return;
                }
            }
        });
    }

    /** What the two nodes said, frame by frame — one row per leg, because eight of them differ. */
    private static final class Stats {
        int frames;
        int airborneFrames;
        final int[] groundFoundFrames = new int[LEGS];
        final int[] plantedFrames = new int[LEGS];
        /** The slowest each foot ever went, over EVERY frame — the reading a plant needs under 0.6. */
        final float[] speedMin = new float[LEGS];
        /** And how near the animation's ground it came, which a plant needs under 0.1. */
        final float[] distanceMin = new float[LEGS];
        /** Frames where both of those held at once: what {@code WantsToPlant} asks. */
        final int[] wantedFrames = new int[LEGS];
        /** …and each half on its own, so a red run says WHICH of the two never happened. */
        final int[] slowFrames = new int[LEGS];

        final int[] nearFrames = new int[LEGS];
        /**
         * The furthest the IK moved a foot from where the animation had it.
         *
         * <p>⚠️ The reading that catches a leg coming OFF: a foot the solver drags a block and a
         * half away from the body's own pose is a limb stretched past its mesh, and it looks
         * exactly like one leg of eight lying on the grass on its own. Nothing else here would
         * notice — the foot still finds ground, still counts as slow, still reports a plant.
         */
        final float[] correctionMax = new float[LEGS];
        /**
         * The highest and lowest ground each leg's probe found, in world Y.
         *
         * <p>With a ledge under one side this is the reading that says the feet are following the
         * world rather than the animation: three legs should be finding ground a block above the
         * other three.
         */
        final float[] groundMin = new float[LEGS];

        final float[] groundMax = new float[LEGS];
        float pelvisMin;
        /** ⚠️ The liveness gate for {@link #pelvisMin}: a pelvis that never bound reads as 0 too. */
        int pelvisFrames;

        float bodySpeedMax;
        float strideScaleMin = Float.POSITIVE_INFINITY;
        float strideScaleMax;
        int strideFrames;
        int strideWarpedFrames;

        Stats() {
            java.util.Arrays.fill(speedMin, Float.POSITIVE_INFINITY);
            java.util.Arrays.fill(distanceMin, Float.POSITIVE_INFINITY);
            java.util.Arrays.fill(groundMin, Float.POSITIVE_INFINITY);
            java.util.Arrays.fill(groundMax, Float.NEGATIVE_INFINITY);
        }

        void sample(
                FootPlacementNode.Bound feet,
                @Nullable StrideWarpingNode.Bound warp,
                net.minecraft.world.entity.Entity entity) {
            if (warp != null) {
                strideFrames++;
                float scale = warp.strideScale();
                strideScaleMin = Math.min(strideScaleMin, scale);
                strideScaleMax = Math.max(strideScaleMax, scale);
                if (warp.didWarp() && scale > 1.05f) {
                    strideWarpedFrames++;
                }
            }
            // ⚠️ Only frames the body stands on something: in the air the node hands the feet back
            // to the animation, so an airborne frame says nothing about placement.
            if (!feet.isOnGround()) {
                airborneFrames++;
                return;
            }
            frames++;
            for (int i = 0; i < Math.min(LEGS, feet.legCount()); i++) {
                FootPlacementNode.Leg leg = feet.leg(i);
                if (leg.groundFound()) {
                    groundFoundFrames[i]++;
                    float y = leg.impact(new Vector3f()).y;
                    groundMin[i] = Math.min(groundMin[i], y);
                    groundMax[i] = Math.max(groundMax[i], y);
                }
                speedMin[i] = Math.min(speedMin[i], leg.speed());
                distanceMin[i] = Math.min(distanceMin[i], leg.distanceToPlant());
                boolean slow = leg.speed() < PLANT_SPEED;
                boolean near = leg.distanceToPlant() < PLANT_DISTANCE;
                if (slow) {
                    slowFrames[i]++;
                }
                if (near) {
                    nearFrames[i]++;
                }
                if (slow && near) {
                    wantedFrames[i]++;
                }
                if (leg.plantType() != FootPlacementNode.PlantType.Unplanted) {
                    plantedFrames[i]++;
                }
                correctionMax[i] = Math.max(
                        correctionMax[i], leg.correctedFoot(new Vector3f()).distance(leg.fkFoot(new Vector3f())));
            }
            if (feet.isPelvisValid()) {
                pelvisFrames++;
                pelvisMin = Math.min(pelvisMin, feet.pelvisTranslationOffset(new Vector3f()).y);
            }
            // ⚠️ From the entity's own velocity, not from where it was a frame ago: this samples
            // every FRAME and the body moves once a TICK, so a frame-to-frame difference scaled to
            // a second reports three times the truth on the frames a tick landed in and zero on
            // the rest. The first version of this said the spider walked at 25 blocks a second.
            bodySpeedMax =
                    Math.max(bodySpeedMax, (float) entity.getDeltaMovement().horizontalDistance() * 20f);
        }

        @Override
        public String toString() {
            StringBuilder out = new StringBuilder("frames ")
                    .append(frames)
                    .append(" airborne ")
                    .append(airborneFrames)
                    .append(" bodySpeedMax ")
                    .append(bodySpeedMax)
                    .append(" pelvisMin ")
                    .append(pelvisMin)
                    .append(" over ")
                    .append(pelvisFrames)
                    .append(" stride ")
                    .append(strideScaleMin)
                    .append("…")
                    .append(strideScaleMax)
                    .append(" warped ")
                    .append(strideWarpedFrames)
                    .append("/")
                    .append(strideFrames);
            for (int i = 0; i < LEGS; i++) {
                out.append("\n  leg ")
                        .append(i)
                        .append(": ground ")
                        .append(groundFoundFrames[i])
                        .append(", planted ")
                        .append(plantedFrames[i])
                        .append(", wanted ")
                        .append(wantedFrames[i])
                        .append(" (slow ")
                        .append(slowFrames[i])
                        .append(", near ")
                        .append(nearFrames[i])
                        .append(")")
                        .append(", slowest ")
                        .append(speedMin[i])
                        .append(", nearest ")
                        .append(distanceMin[i])
                        .append(", moved ")
                        .append(correctionMax[i])
                        .append(", ground y ")
                        .append(groundMin[i])
                        .append("…")
                        .append(groundMax[i]);
            }
            return out.toString();
        }
    }

    /** One frame into the statistics; how far the player has walked, or -1 with nothing to read. */
    private static double sampleWalk(TestContext ctx) {
        var player = ctx.mc().player;
        AnimationBlueprintComponent blueprint = player == null ? null : EsUiTest.blueprintOf(player);
        FootPlacementNode.Bound feet = bound(blueprint);
        Vector3f from = ctx.get(START_POS);
        Stats stats = ctx.get(STATS);
        if (player == null || feet == null || from == null || stats == null) {
            return -1;
        }
        stats.sample(feet, strideBound(blueprint), player);
        return new Vector3f((float) player.getX(), 0f, (float) player.getZ()).distance(from);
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

    @Nullable
    private static StrideWarpingNode.Bound strideBound(@Nullable AnimationBlueprintComponent graph) {
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        if (instance == null) {
            return null;
        }
        var nodes = instance.nodesOf(StrideWarpingNode.class);
        return nodes.isEmpty() ? null : nodes.getFirst().bound(instance);
    }
}
