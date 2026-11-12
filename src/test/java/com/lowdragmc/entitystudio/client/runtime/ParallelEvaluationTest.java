package com.lowdragmc.entitystudio.client.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.ClipResolver;
import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRVariable;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.animation.EntityAnimator;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * <b>Evaluating a crowd on several threads produces exactly what evaluating it on one does.</b>
 *
 * <p>This is the test the parallel half was not allowed to ship without. The reason a hundred
 * entities can be evaluated at once is that they share an immutable binding and own everything
 * mutable — and "share an immutable binding" was an <i>assumption</i> until something checked it.
 * The half that is genuinely not safe to share, the Event Graph, is deliberately not in this path;
 * see {@code AnimGraphInstance.runEventGraphs}.
 *
 * <p>Exact equality, not a tolerance: this is the same arithmetic in a different order of
 * <i>scheduling</i>, not a different order of operations, so anything but bit-identical output means
 * two animators reached each other. A tolerance here would hide precisely the bug being looked for.
 */
class ParallelEvaluationTest {

    private static final int CROWD = 240;
    private static final int JOINTS = 3;

    @AfterEach
    void restore() {
        ESAnimParallel.setEnabled(true);
    }

    // ---- fixture: one binding, many animators ----

    private static Skeleton skeleton() {
        return new Skeleton(
                new Joint[] {new Joint("root", -1), new Joint("spine", 0), new Joint("head", 1)},
                new LocalPose(JOINTS));
    }

    /** Two clips and a blend, so each animator's own parameter decides its own pose. */
    private static AnimGraphBinding binding() {
        IRNode output = new IRNode(UUID.randomUUID(), NodeTypeIds.OUTPUT_POSE, Map.of());
        IRNode blend = new IRNode(UUID.randomUUID(), NodeTypeIds.BLEND, Map.of());
        IRNode slow = new IRNode(UUID.randomUUID(), NodeTypeIds.SEQUENCE_PLAYER, Map.of("clip", "a"));
        IRNode fast = new IRNode(UUID.randomUUID(), NodeTypeIds.SEQUENCE_PLAYER, Map.of("clip", "b"));
        IRNode speed = new IRNode(UUID.randomUUID(), NodeTypeIds.VAR_GET, Map.of("var", "Speed"));
        IRGraph ir = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.ANIMGRAPH,
                List.of(output, blend, slow, fast, speed),
                List.of(
                        new IRWire(slow.id(), "pose", blend.id(), "a"),
                        new IRWire(fast.id(), "pose", blend.id(), "b"),
                        new IRWire(speed.id(), "out", blend.id(), "alpha"),
                        new IRWire(blend.id(), "pose", output.id(), "result")),
                List.of(new IRVariable("Speed", VarType.FLOAT, 0f)),
                Map.of());
        CompileResult result = AnimGraphCompiler.compile(ir);
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        ClipResolver clips = name -> switch (name) {
            case "a" -> ramp("a", 4f);
            case "b" -> ramp("b", 9f);
            default -> null;
        };
        return AnimGraphBinding.bind(result.graph(), skeleton(), clips);
    }

    private static Clip ramp(String name, float to) {
        Track track =
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0, 0, 0, to, to * 0.5f, 0
                });
        return new Clip(name, 1f, true, new Track[] {track}, Clip.NO_NOTIFIES, null);
    }

    /** One entity's worth of animation, split the way the real component is. */
    private static final class Subject extends ESComponent {
        private final EntityAnimator animator;
        private final float speed;
        private float step;
        final AtomicInteger evaluations = new AtomicInteger();

        Subject(AnimGraphBinding shared, int index) {
            this.animator = new EntityAnimator(shared);
            // every subject a different one, so a leak between them shows up as a wrong pose rather
            // than as a coincidence
            this.speed = 0.3f + index * 0.0017f;
            animator.context().setFloat("Speed", index / (float) CROWD);
        }

        @Override
        public String type() {
            return "es_test_parallel_subject";
        }

        @Override
        public void updateFrame(float deltaSeconds) {
            step = deltaSeconds * speed;
            animator.prepareFrame(step);
        }

        @Override
        public void evaluateFrame() {
            for (int i = 0; i < repeats; i++) {
                animator.advanceFrame(step, null);
            }
            evaluations.incrementAndGet();
            THREADS.add(Thread.currentThread().getName());
        }

        /**
         * How much work one subject is. One for the correctness tests; a lot for the one that asks
         * whether the pool really spread it — see {@link #theWorkIsActuallySpreadOverThreads}.
         */
        int repeats = 1;

        float[] pose() {
            ModelPose model = animator.modelPose();
            float[] out = new float[JOINTS * 16];
            for (int joint = 0; joint < JOINTS; joint++) {
                model.matrix(joint).get(out, joint * 16);
            }
            return out;
        }
    }

    /** Which threads ran a worker half, so "it was parallel" is asserted rather than assumed. */
    private static final java.util.Set<String> THREADS = ConcurrentHashMap.newKeySet();

    private static List<Subject> crowd(AnimGraphBinding shared) {
        List<Subject> subjects = new ArrayList<>(CROWD);
        for (int i = 0; i < CROWD; i++) {
            subjects.add(new Subject(shared, i));
        }
        return subjects;
    }

    private static void frame(List<Subject> subjects, float dt) {
        for (Subject subject : subjects) {
            subject.updateFrame(dt);
        }
        ESAnimParallel.submit(new ArrayList<>(subjects));
        ESAnimParallel.await();
    }

    // ---- the property ----

    @Test
    void aCrowdEvaluatedOnManyThreadsMatchesTheSameCrowdOnOne() {
        AnimGraphBinding shared = binding();
        List<Subject> serial = crowd(shared);
        List<Subject> parallel = crowd(shared);
        assertSame(
                serial.get(0).animator.skeleton(),
                parallel.get(9).animator.skeleton(),
                "the point of the exercise: one binding behind all of them");

        for (int round = 0; round < 12; round++) {
            ESAnimParallel.setEnabled(false);
            frame(serial, 1f / 60f);
            ESAnimParallel.setEnabled(true);
            frame(parallel, 1f / 60f);

            for (int i = 0; i < CROWD; i++) {
                assertArrayEquals(
                        serial.get(i).pose(), parallel.get(i).pose(), "subject " + i + " diverged on round " + round);
            }
        }
    }

    /** And it really was more than one thread, or the test above proves nothing. */
    /**
     * ⚠️ <b>With a real amount of work in it</b>, and the first version of this test is why. Two
     * hundred subjects of three joints each finish in tens of microseconds — one worker drained the
     * whole queue before the others were even scheduled, and the test called that a bug in the pool.
     * It was a bug in the test: a scheduler is allowed to decide one thread is enough for work that
     * is over before it can hand it out. Spreading is only a meaningful claim about work that lasts.
     */
    @Test
    void theWorkIsActuallySpreadOverThreads() {
        Assumptions.assumeTrue(
                Runtime.getRuntime().availableProcessors() > 2, "one core: there is nothing to spread over");
        THREADS.clear();
        ESAnimParallel.setEnabled(true);
        List<Subject> subjects = crowd(binding());
        for (Subject subject : subjects) {
            subject.repeats = 60;
        }

        // several frames rather than one, so a slow first hand-off cannot decide the answer
        for (int i = 0; i < 4; i++) {
            frame(subjects, 1f / 60f);
        }

        assertTrue(
                THREADS.stream().anyMatch(name -> name.startsWith("es-anim-")),
                "the pool never got any of it: " + THREADS);
        assertTrue(
                THREADS.size() > 1,
                "everything ran on " + THREADS + " (cpus="
                        + Runtime.getRuntime().availableProcessors() + " pool="
                        + ESAnimParallel.workerCount() + ")");
    }

    @Test
    void everySubjectIsEvaluatedExactlyOnce() {
        List<Subject> subjects = crowd(binding());
        for (int round = 1; round <= 5; round++) {
            frame(subjects, 1f / 60f);
            for (Subject subject : subjects) {
                assertEquals(round, subject.evaluations.get());
            }
        }
    }

    /**
     * ⚠️ One blueprint that throws must not take the rest of the slice with it. Those entities would
     * freeze in whatever pose they happened to be in — which reads as a rendering bug, is nowhere
     * near the blueprint that caused it, and would come and go as the pool sliced the list differently.
     */
    @Test
    void oneFailingSubjectDoesNotStopTheOthers() {
        List<Subject> subjects = crowd(binding());
        List<ESComponent> work = new ArrayList<>(subjects);
        work.add(CROWD / 2, new ESComponent() {
            @Override
            public String type() {
                return "es_test_parallel_thrower";
            }

            @Override
            public void evaluateFrame() {
                throw new IllegalStateException("a blueprint went wrong");
            }
        });
        for (Subject subject : subjects) {
            subject.updateFrame(1f / 60f);
        }

        ESAnimParallel.submit(work);
        ESAnimParallel.await();

        for (Subject subject : subjects) {
            assertEquals(1, subject.evaluations.get());
        }
    }

    /** A handful of subjects is not worth a hand-off, so it runs where it is. */
    @Test
    void asmallListStaysOnTheCallingThread() {
        AnimGraphBinding shared = binding();
        List<ESComponent> few = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            few.add(new Subject(shared, i));
        }
        assertEquals(1, ESAnimParallel.submit(few));
        ESAnimParallel.await();
    }
}
