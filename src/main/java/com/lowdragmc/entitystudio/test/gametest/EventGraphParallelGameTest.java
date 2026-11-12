package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>A crowd running one Event Graph on several threads gets the same answers as one thread.</b>
 *
 * <p>This is the test the Event Graph was not allowed onto a worker without. The thing that makes it
 * possible is not that KilaGraph's interpreter is reentrant — the executors were always per entity —
 * but that the {@code PreparedGraph} <b>under</b> them is shared and used to be able to grow during a
 * run. Sealing stops it growing; this checks that sealing is actually in force and that nothing
 * diverges when a few hundred cold executors hit one sealed structure at once.
 *
 * <p><b>A GameTest and not a unit test</b>, because building a real Event Graph means real LDLib2
 * node models, real serialization and the registered native functions — the same reason
 * {@code EventGraphShapes} lives here. A hand-rolled stand-in would exercise none of the
 * structure the seal is about.
 *
 * <p>⚠️ <b>Exact equality.</b> This is the same arithmetic in a different scheduling order, not a
 * different order of operations, so anything but identical output means two entities reached each
 * other through the shared structure. A tolerance would hide the only bug being looked for.
 */
@GameTestHolder(EntityStudio.MODID)
public final class EventGraphParallelGameTest {

    /** Enough executors that the pool really slices them, and enough to make a race likely. */
    private static final int CROWD = 400;

    private static final int FRAMES = 8;

    private EventGraphParallelGameTest() {}

    /**
     * ⚠️ <b>Refuses to seal, and says so, rather than diverging.</b> The whole protocol rests on
     * "warm up, prove nothing was admitted, then seal"; if a graph's node set is incomplete this has
     * to answer no. Asserted first because every other test here is meaningless if readiness is
     * simply always true.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void nothingIsHandedToAWorkerBeforeItHasWarmedUpAndSealed(GameTestHelper helper) {
        com.lowdragmc.entitystudio.core.animgraph.expr.NativeMath.registerAll();
        EventGraphExecution.setWorkerExecutionAllowed(true);
        List<AnimGraphInstance> crowd = crowd(shape(), 4);

        // has never run: there is no prepared structure to seal, so the answer is no
        assertTrue(helper, "not ready before its first run", !crowd.get(0).eventGraphsReadyForWorker());

        for (AnimGraphInstance instance : crowd) {
            instance.update(1f / 60f);
        }
        assertTrue(helper, "ready once it has run once and sealed", crowd.get(0).eventGraphsReadyForWorker());

        // and the host switch really gates it — a dedicated server or a serial frame must not seal
        EventGraphExecution.setWorkerExecutionAllowed(false);
        List<AnimGraphInstance> unswitched = crowd(shape(), 2);
        unswitched.get(0).update(1f / 60f);
        assertTrue(
                helper,
                "the host said no worker, so nothing was sealed",
                !unswitched.get(0).eventGraphsReadyForWorker());
        EventGraphExecution.setWorkerExecutionAllowed(true);
        helper.succeed();
    }

    /** The property: many threads over one sealed structure, same answers as one thread. */
    @GameTest(template = "empty", timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void aCrowdOnManyThreadsMatchesTheSameCrowdOnOne(GameTestHelper helper) {
        com.lowdragmc.entitystudio.core.animgraph.expr.NativeMath.registerAll();
        EventGraphExecution.setWorkerExecutionAllowed(true);
        EventGraphShapes.Shape shape = shape();
        List<AnimGraphInstance> serial = crowd(shape, CROWD);
        List<AnimGraphInstance> parallel = crowd(shape, CROWD);

        // the warm-up frame, on this thread for both — which is also what seals them
        step(serial, 0);
        step(parallel, 0);
        assertTrue(helper, "the crowd sealed and is ready", parallel.get(0).eventGraphsReadyForWorker());

        ForkJoinPool pool = new ForkJoinPool(4);
        try {
            for (int frame = 1; frame <= FRAMES; frame++) {
                step(serial, frame);
                stepInParallel(pool, parallel, frame);
                for (int i = 0; i < CROWD; i++) {
                    assertEq(
                            helper,
                            "subject " + i + " on frame " + frame,
                            derived(serial.get(i)),
                            derived(parallel.get(i)));
                }
            }
        } finally {
            pool.shutdownNow();
        }

        assertTrue(
                helper,
                "and no lookup ever missed the sealed node set",
                parallel.get(0).eventGraphsReadyForWorker());
        helper.succeed();
    }

    /**
     * Sealing has to survive re-sealing and releasing — an asset is re-saved while entities are
     * playing it, and the runner has to let go of the seal it took or every other executor over that
     * graph keeps getting nulls for whatever the edit added.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aReSavedGraphReleasesItsSealAndWarmsUpAgain(GameTestHelper helper) {
        com.lowdragmc.entitystudio.core.animgraph.expr.NativeMath.registerAll();
        EventGraphExecution.setWorkerExecutionAllowed(true);
        EventGraphShapes.Shape shape = shape();
        List<AnimGraphInstance> crowd = crowd(shape, 4);
        step(crowd, 0);
        assertTrue(helper, "sealed", crowd.get(0).eventGraphsReadyForWorker());

        for (AnimGraphInstance instance : crowd) {
            ((EventGraphExecution) instance.eventGraph()).graphEdited();
        }
        assertTrue(
                helper, "an edited graph is back to warming up", !crowd.get(0).eventGraphsReadyForWorker());

        step(crowd, 1);
        assertTrue(helper, "and seals again on its next run", crowd.get(0).eventGraphsReadyForWorker());
        helper.succeed();
    }

    // ---- fixture ----

    /**
     * The benchmark's locomotion graph, reused rather than rebuilt.
     *
     * <p>It is the realistic shape — a stateful damper, a branch, native vector calls, several
     * variables — and building a second one here would mean this test proved concurrency over a
     * graph nothing resembles. Its builders became package-private for exactly this.
     */
    private static EventGraphShapes.Shape shape() {
        return EventGraphShapes.shape("locomotion", 18, EventGraphShapes::wireLocomotion);
    }

    /** {@code count} instances, each with its own executor over ONE shared graph — the real shape. */
    private static List<AnimGraphInstance> crowd(EventGraphShapes.Shape shape, int count) {
        return EventGraphShapes.crowd(shape, count, true);
    }

    private static void step(List<AnimGraphInstance> crowd, int frame) {
        for (AnimGraphInstance instance : crowd) {
            instance.update(1f / 60f);
        }
    }

    private static void stepInParallel(ForkJoinPool pool, List<AnimGraphInstance> crowd, int frame) {
        int slices = 4;
        List<ForkJoinTask<?>> tasks = new ArrayList<>(slices);
        for (int slice = 0; slice < slices; slice++) {
            int from = crowd.size() * slice / slices;
            int to = crowd.size() * (slice + 1) / slices;
            tasks.add(pool.submit(() -> {
                for (int i = from; i < to; i++) {
                    crowd.get(i).update(1f / 60f);
                }
            }));
        }
        for (ForkJoinTask<?> task : tasks) {
            task.join();
        }
    }

    /** What the Event Graph computed, read back out of the parameter block. */
    private static int derived(AnimGraphInstance instance) {
        int speed = instance.paramIndex("Speed");
        return speed < 0 ? Integer.MIN_VALUE : Float.floatToRawIntBits(instance.getParam(speed));
    }
}
