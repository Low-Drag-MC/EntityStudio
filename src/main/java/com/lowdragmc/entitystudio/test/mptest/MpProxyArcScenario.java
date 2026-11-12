package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.GraphLayeredMove;
import com.lowdragmc.entitystudio.gui.editor.example.KnockUpExample;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMovers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;

/**
 * <b>A thrown body, watched from another machine</b> — and the one thing about a knock-up that no
 * amount of single-process testing can reach.
 *
 * <p>The arc is simulated by the <b>server</b>. A <i>watching</i> client draws it from the server's
 * frames, a few frames behind ({@code ProxyTimeline}, {@code MovementComponent.presentReplicated}) —
 * Unreal's interpolated simulated proxy.
 *
 * <p>⚠️⚠️ <b>The subject is the WATCHER's copy of a pig.</b> The pig is nobody's avatar, so on that
 * client it is {@link MovementRole#SIMULATED}. A knock-up is the worst case for a watched body,
 * because its speed changes fastest at the two moments a person is looking at: the throw and the
 * landing. Before the timeline this copy carried the pig on by its last velocity and refused the
 * server's positions while the move ran; it drew the climb a block and a half off, and a body being
 * dragged back to a packet goes backwards on the way up.
 *
 * <h2>What it measures, and what it is for</h2>
 *
 * <p>Per <b>rendered frame</b> on the watcher: the largest single-frame jump in the pig's drawn
 * height, how many frames it did not move at all, and how far it ever went backwards on the way up.
 * A body drawn between frames the server said has no reason to do the last at all.
 *
 * <p>⚠️ <b>It is also meant to be watched.</b> Run it with windows
 * ({@code gradlew runMpTest -PldMpTest=es_mp_proxy_arc}) and the second client is looking straight
 * at the arc: three throws with a pause between them, which is a demonstration as much as a test.
 */
@LDLRegister(
        name = "es_mp_proxy_arc",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpProxyArcScenario implements MPScenario {

    /** How many times to throw it, so there is something to watch rather than one blink. */
    private static final int THROWS = 3;
    /** Blocks. High enough to be unmistakable from where the watcher stands. */
    private static final float HEIGHT = 3f;
    /** Seconds of arc — the sword example's beat, which is the one that was reported as rough. */
    private static final float DURATION = 0.9f;

    private static final String PIG = "es.mp.arc.pig";
    private static final String GRAPH_REF = "es.mp.arc.graph_ref";
    private static final String DRAWN = "es.mp.arc.drawn";
    private static final String BIGGEST_STEP = "es.mp.arc.biggest_step";
    private static final String STALLED = "es.mp.arc.stalled";
    private static final String SAW_MOVER = "es.mp.arc.saw_mover";
    private static final String TRACE = "es.mp.arc.trace";
    private static final String LAST_FRAME = "es.mp.arc.last_frame";
    private static final String WATCH_UNTIL = "es.mp.arc.watch_until";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "layered", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        // ⚠️ Side-on and a little back, not behind: an arc seen end-on is a dot that changes size,
        // and nothing about its smoothness is visible from there.
        // ⚠️ A file, in every process, exactly as EsMpFixtures writes its clips and montages: an
        // authored move is an asset, and the server resolves it by reading one.
        s.server("write the knock-up graph where the server can read it", sc -> sc.put(GRAPH_REF, writeGraph()));
        s.allClients("and where this client can too", b -> b.step("write", ctx -> writeGraph()));

        s.server("stand the watcher where the arc is side-on", sc -> EsMpStage.stand(sc, 5, -4, -50f));
        s.serverSettle(10);

        s.server("put a pig between them", sc -> {
            ServerLevel level = sc.server().overworld();
            Pig pig = EntityType.PIG.create(level);
            if (pig == null) {
                return;
            }
            pig.moveTo(EsMpStage.X, EsMpStage.Y + 1, EsMpStage.Z);
            pig.goalSelector.removeAllGoals(goal -> true); // so nothing walks it out of frame
            level.addFreshEntity(pig);
            sc.put(PIG, pig.getId());
        });
        s.serverSettle(20);

        s.client(EsMpStage.WATCHER, "the watcher looks at it", b -> b
                // ⚠️ First person: the subject is the pig, and this client's own player model in
                // third person stands between the camera and it.
                .step("out of its own way, facing the pig", ctx -> {
                    EsMpClient.firstPerson(ctx);
                    EsMpClient.lookAtPoint(ctx, EsMpStage.X, EsMpStage.Y + 1.5, EsMpStage.Z);
                })
                .settleMs(500)
                .timeoutMs(20_000)
                .waitUntil("and the pig has arrived on this client", ctx -> clientPig(ctx) != null)
                .check("this client only watches it — nothing here drives a pig", ctx -> {
                    MovementComponent mover = proxyMover(ctx);
                    // There is no mover until the throw lends one. What matters is that when there
                    // is one it is a proxy, because that is the copy this whole scenario is about.
                    ctx.log("mover before the throw: " + (mover == null ? "none" : mover.role()));
                    return mover == null || mover.role() == MovementRole.SIMULATED;
                })
                .screenshot("60_before_the_throw"));

        for (int throwIndex = 0; throwIndex < THROWS; throwIndex++) {
            throwOnce(s, throwIndex);
        }

        // ⚠️ The pig goes. Left where it landed, it stands in the next scenario's space:
        // es_mp_wall_walk's driver walked into it, was pushed by it on the server and not on its own
        // client, and was corrected for it; and es_mp_warp, which looks for "the pig near the
        // driver", found this one at the stage centre instead of its own, a step from where it stands.
        s.teardownServer("take the pig away", sc -> {
            Integer id = sc.get(PIG);
            Entity pig = id == null ? null : sc.server().overworld().getEntity(id);
            if (pig != null) {
                pig.discard();
            }
        });
    }

    /**
     * One flight.
     *
     * <p>⚠️ The server throws and then gets out of the way: a {@code server} step is a barrier, so
     * sampling the arc from both sides would serialise them and there would be no flight to watch.
     * The dedicated server keeps ticking throughout the client block below, which is where the
     * reading is taken — and the reading belongs there anyway, because what is in question is what
     * the client <b>draws</b>.
     */
    private void throwOnce(MPScenarioBuilder s, int index) {
        s.server("throw it, " + (index + 1) + " of " + THROWS, sc -> {
            Entity pig = sc.server().overworld().getEntity(sc.<Integer>get(PIG));
            if (pig == null) {
                return;
            }
            // ⚠️⚠️ Resolved through the server's library, by the reference the FILE has — not
            // compiled here and handed over. A GraphLayeredMove looks its graph up by name every
            // tick, so one compiled on the spot and never put in a library resolves to nothing on the
            // very next tick: the move contributes nothing, the lent mover hands itself back, and the
            // body simply does not go anywhere. Measured, before this line: "started=true", and half
            // a flight later "lent=false" with the pig still on the ground.
            CompiledMoveGraph graph = ESAssets.server().get(ESAssetKinds.COMPILED_MOVE_GRAPH, sc.get(GRAPH_REF));
            if (graph == null) {
                sc.log("the server cannot resolve " + sc.<String>get(GRAPH_REF));
                return;
            }
            GraphLayeredMove move = GraphLayeredMove.of(graph);
            move.setParameter(KnockUpExample.HEIGHT, HEIGHT);
            sc.log("threw it: started=" + TemporaryMovers.start(pig, move));
        });

        s.client(EsMpStage.WATCHER, "what the watcher draws, flight " + (index + 1), b -> {
            b.step("open a window on the flight", ctx -> {
                ctx.put(DRAWN, new ArrayList<Double>());
                ctx.put(BIGGEST_STEP, 0.0);
                ctx.put(STALLED, 0);
                ctx.put(TRACE, new ArrayList<String>());
                ctx.put(LAST_FRAME, -1);
                ctx.put(WATCH_UNTIL, System.currentTimeMillis() + WATCH_MS);
                ctx.put(SAW_MOVER, "none the whole way");
            });
            // ⚠️ Every FRAME, not every N milliseconds. What a person sees is frames, and a window
            // measured in milliseconds means something different on every machine — the lesson
            // MpCharacterScenario records about sampling a walk.
            b.timeoutMs(20_000).waitUntil("the whole flight, landing included", ctx -> {
                Entity pig = clientPig(ctx);
                List<Double> drawn = ctx.get(DRAWN);
                // ⚠️⚠️⚠️ ONE SAMPLE PER RENDERED FRAME. A poll is not a frame: the runner polls far
                // faster than the client draws, so without this the same frame is recorded several
                // times over and every repeat counts as "it did not move". Every smoothness number
                // this scenario produced before this line was measuring the polling rate.
                int frame = ESFrameDriver.frame();
                if (frame == ctx.<Integer>get(LAST_FRAME)) {
                    return System.currentTimeMillis() >= ctx.<Long>get(WATCH_UNTIL);
                }
                ctx.put(LAST_FRAME, frame);
                if (pig != null) {
                    // ⚠️⚠️ The DRAWN height, not the tick height. `getY()` changes twenty times a
                    // second whatever the frame rate, so counting frames in which it did not change
                    // measures the ratio of frames to ticks and nothing else — which is what the
                    // first version of this did, and it read 48 of 60 on a body that was in fact
                    // being predicted perfectly. What a person sees is the interpolated position.
                    double height = drawnHeight(ctx, pig);
                    if (!drawn.isEmpty()) {
                        double step = height - drawn.getLast();
                        ctx.put(BIGGEST_STEP, Math.max(ctx.<Double>get(BIGGEST_STEP), Math.abs(step)));
                        if (Math.abs(step) < 1e-6) {
                            ctx.put(STALLED, ctx.<Integer>get(STALLED) + 1);
                        }
                    }
                    drawn.add(height);
                    // ⚠️ The DRAWN height per frame, which is what a person sees — the same number
                    // the checks use, so the trace and the verdict cannot disagree — with whether a
                    // layered move is running in the frame drawn, and its velocity.
                    MovementComponent mover = proxyMover(ctx);
                    ctx.<List<String>>get(TRACE)
                            .add(String.format(
                                    "%.3f%s%.2f",
                                    height,
                                    mover != null && mover.hasLayeredMoves() ? "L" : "_",
                                    pig.getDeltaMovement().y));
                    if (mover != null) {
                        ctx.put(SAW_MOVER, mover.role() + (mover.isInterpolating() ? "/interpolating" : ""));
                    }
                }
                return System.currentTimeMillis() >= ctx.<Long>get(WATCH_UNTIL);
            });
            b.screenshot("6" + (index + 1) + "_mid_flight");
            b.check("the pig was thrown, seen from here", ctx -> {
                double rise = rise(ctx.get(DRAWN));
                ctx.log("flight " + (index + 1) + ": the watcher drew a rise of " + rise
                        + " blocks, biggest single-frame jump " + ctx.<Double>get(BIGGEST_STEP)
                        + ", frames it did not move at all " + ctx.<Integer>get(STALLED)
                        + " of " + ctx.<List<Double>>get(DRAWN).size() + ", mover on this side: "
                        + ctx.<String>get(SAW_MOVER));
                // ⚠️ The WHOLE flight. The first version printed the first fourteen frames, which
                // is the climb — and the climb was never what was wrong. A body reported as
                // "teleporting to the ground" was being measured only while it went up.
                ctx.log("trace: " + String.join(" ", ctx.<List<String>>get(TRACE)));
                double worstStep = 0;
                List<Double> path = ctx.get(DRAWN);
                for (int i = 1; i < path.size(); i++) {
                    worstStep = Math.max(worstStep, Math.abs(path.get(i) - path.get(i - 1)));
                }
                ctx.log("worst single-frame step over the WHOLE flight = " + worstStep);
                // Loose on purpose: the window is frames and the flight is seconds, so how much of
                // the arc it covers depends on the frame rate. What must be true is that this client
                // saw it leave the ground.
                return rise > 0.5;
            });
            // ⚠️⚠️ The smoothness reading is LOGGED, not asserted, and that is deliberate.
            //
            // Headless and windowed disagree about it by roughly ten times — the lesson the skirt
            // work records — because the number counts rendered frames and a headless client does
            // not render on a schedule. Measured here: 11, 7 and 24 stalled frames of 60 across
            // three identical flights in one headless run. A threshold that survives that is not a
            // threshold that means anything, and a threshold that does not is a scenario that goes
            // red for the wrong reason.
            //
            // What it is for is the run with windows, where a person can read the number beside
            // what they are looking at.
            // ⭐⭐ The reading that "it jitters" turned out to be. A body on the way up that is
            // drawn going DOWN is not smoothing and not lag: it is a copy that guessed forward being
            // dragged back to where a packet says it was — measured at 1.66 blocks of backwards
            // travel on a rise when the guess was a straight line. Drawn from the server's own
            // frames there is nothing to be dragged back from: every height drawn is between two
            // the server had, and the server's climb only climbs.
            b.check("the drawn body does not travel backwards while it rises", ctx -> {
                /*
                 * ⚠️⚠️⚠️ Bounded by the APEX, not by a fraction of the rise.
                 *
                 * This used to ignore a dip once the running peak had passed 60% of the total rise,
                 * as a stand-in for "it is coming down now". It is not one: the window covers the
                 * whole flight on purpose, the total rise is measured over that same window, and
                 * the descent — three blocks of it — got through often enough to fail this check on
                 * a flight a person watching called smooth. The apex is where the climb ends, by
                 * definition and without a constant.
                 */
                List<Double> path = ctx.get(DRAWN);
                // ⚠️⚠️⚠️ BOTH ends of the climb are found, and both had to be: starting at the
                // first sample counts the tail of the PREVIOUS flight's descent as backwards travel
                // (see bottomOfTheClimb), and running past the apex counts this flight's own fall.
                // Each of those was a separate red on this check, fixed at different times, and a
                // merge that kept only one of the two fixes would quietly bring the other back.
                int bottom = bottomOfTheClimb(path);
                int apex = apexAfter(path);
                double worstBackwards = 0;
                // ⚠️ Against the RUNNING PEAK, so only a reversal counts. Comparing consecutive
                // samples instead counts the ordinary slowing near the apex as backwards travel.
                double peak = path.isEmpty() ? 0 : path.get(bottom);
                for (int i = bottom; i <= apex && i < path.size(); i++) {
                    double y = path.get(i);
                    if (y > peak) {
                        peak = y;
                    } else {
                        worstBackwards = Math.max(worstBackwards, peak - y);
                    }
                }
                ctx.log("worst backwards travel on the way up = " + worstBackwards);
                return worstBackwards < 0.05;
            });
            b.check("and this client drew it from the server's frames", ctx -> ("" + ctx.<String>get(SAW_MOVER))
                    .contains("interpolating"));
        });

        s.serverSettle(30); // let it land and the lent mover go back before the next throw
    }

    /**
     * How long to watch one flight, in milliseconds — <b>the whole of it, and the landing.</b>
     *
     * <p>⚠️⚠️⚠️ A FRAME COUNT was wrong here and hid the only part anybody complained about. The
     * sampling has to be per frame (a poll is not a frame), but the <i>window</i> must not be: a
     * headless client draws ten frames a tick and a windowed one about three, so sixty frames was
     * three tenths of a second in one and a second in the other. Measured, it covered the climb and
     * the hang and stopped before the descent — while the report was "it teleports to the ground".
     *
     * <p>So: window in time, samples per frame. {@code DURATION} plus enough to land and settle.
     */
    private static final int WATCH_MS = 2200;

    /**
     * Writes {@link KnockUpExample}'s graph as an asset file in this process, and hands back the
     * reference that names it.
     *
     * <p>⚠️ {@code move_graph} is the file type {@code ESAssetKinds.MOVE_GRAPH} reads them under;
     * getting it wrong is a file nothing looks at rather than an error.
     */
    private static String writeGraph() {
        File file = new File(LDLib2.getAssetsDir(), "MpKnockUp.move_graph.nbt");
        if (!AssetFile.write(
                file,
                "move_graph",
                MoveGraphResource.INSTANCE.serializeGraphResource(
                        KnockUpExample.graph().duration(DURATION).graph()))) {
            throw new IllegalStateException("could not write the knock-up graph into " + file);
        }
        return AssetFile.refFor(file);
    }

    /**
     * Where the climb this flight actually starts, as an index.
     *
     * <p>⚠️⚠️⚠️ The lowest sample, <b>not the first</b>, and the difference is a bug this check
     * carried: the watch window opens before the throw, so its first samples can still be the tail
     * of the previous flight coming down. Measuring "backwards travel" from the first sample then
     * treats that whole descent as backwards travel — it reported exactly {@code rise(path)}, the
     * giveaway that it was measuring the flight itself — and the guard meant to stop that
     * ({@code peak < rise*0.6 + first}) is vacuously true when the peak IS the first sample. It
     * went red on whichever arm happened to open its window mid-descent, which made the whole
     * comparison look like noise.
     */
    private static int bottomOfTheClimb(List<Double> path) {
        int bottom = 0;
        for (int i = 1; i < path.size(); i++) {
            if (path.get(i) < path.get(bottom)) {
                bottom = i;
            }
        }
        return bottom;
    }

    /** The top of the climb that starts at {@link #bottomOfTheClimb} — where "on the way up" ends. */
    private static int apexAfter(List<Double> path) {
        int bottom = bottomOfTheClimb(path);
        int apex = bottom;
        for (int i = bottom + 1; i < path.size(); i++) {
            if (path.get(i) > path.get(apex)) {
                apex = i;
            }
        }
        return apex;
    }

    /** How far the highest sample is above the lowest. */
    private static double rise(List<Double> path) {
        if (path == null || path.isEmpty()) {
            return 0;
        }
        double low = path.getFirst();
        double high = path.getFirst();
        for (double y : path) {
            low = Math.min(low, y);
            high = Math.max(high, y);
        }
        return high - low;
    }

    /**
     * Where this frame actually draws the body — {@code yOld} lerped toward {@code y} by how far
     * through the tick the frame falls, which is what every entity renderer uses.
     */
    private static double drawnHeight(TestContext ctx, Entity entity) {
        float partial = ctx.mc().getTimer().getGameTimeDeltaPartialTick(true);
        return Mth.lerp(partial, entity.yOld, entity.getY());
    }

    private static Entity clientPig(TestContext ctx) {
        var level = ctx.mc().level;
        if (level == null) {
            return null;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof Pig) {
                return entity;
            }
        }
        return null;
    }

    private static MovementComponent proxyMover(TestContext ctx) {
        Entity pig = clientPig(ctx);
        return pig == null ? null : DrivenEntities.drivingMover(pig);
    }
}
