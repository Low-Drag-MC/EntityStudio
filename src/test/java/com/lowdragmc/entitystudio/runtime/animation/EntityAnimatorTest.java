package com.lowdragmc.entitystudio.runtime.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ClipResolver;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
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
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Entity-side animation runtime (design doc 16 §3). */
class EntityAnimatorTest {

    private static final int SPINE = 1;
    private static final float EPS = 1e-4f;

    private static Skeleton skeleton() {
        return new Skeleton(
                new Joint[] {new Joint("root", -1), new Joint("spine", 0), new Joint("head", 1)}, new LocalPose(3));
    }

    /** spine-x ramps 0 → 10 over one looping second, so the pose reads out the playhead. */
    private static Clip ramp() {
        Track track =
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0, 0, 0, 10, 0, 0
                });
        return new Clip("walk", 1f, true, new Track[] {track}, Clip.NO_NOTIFIES, null);
    }

    private static AnimGraphBinding binding() {
        IRNode output = new IRNode(UUID.randomUUID(), NodeTypeIds.OUTPUT_POSE, Map.of());
        IRNode player = new IRNode(UUID.randomUUID(), NodeTypeIds.SEQUENCE_PLAYER, Map.of("clip", "walk"));
        IRGraph ir = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.ANIMGRAPH,
                List.of(output, player),
                List.of(new IRWire(player.id(), "pose", output.id(), "result")),
                List.of(),
                Map.of());
        CompileResult result = AnimGraphCompiler.compile(ir);
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        ClipResolver clips = name -> "walk".equals(name) ? ramp() : null;
        return AnimGraphBinding.bind(result.graph(), skeleton(), clips);
    }

    private static float spineX(EntityAnimator animator) {
        return animator.localPose().tx(SPINE);
    }

    // ---- what is shared and what is not

    @Test
    void animatorsShareTheBindingButNotThePlayhead() {
        AnimGraphBinding shared = binding();
        EntityAnimator a = new EntityAnimator(shared);
        EntityAnimator b = new EntityAnimator(shared);

        a.update(0.6f);
        b.update(0.1f);

        assertEquals(6f, spineX(a), EPS);
        assertEquals(1f, spineX(b), EPS);
        // the whole point of the split: one binding, independent state
        assertSame(a.skeleton(), b.skeleton());
        assertNotEquals(spineX(a), spineX(b));
    }

    @Test
    void aFreshAnimatorStartsAtTheBindPose() {
        EntityAnimator animator = new EntityAnimator(binding());
        assertEquals(0f, spineX(animator), EPS);
        assertNotNull(animator.modelPose());
        assertEquals(3, animator.modelPose().size());
    }

    // ---- the context reaches the graph

    @Test
    void contextValuesReachTheGraph() {
        IRNode output = new IRNode(UUID.randomUUID(), NodeTypeIds.OUTPUT_POSE, Map.of());
        IRNode blend = new IRNode(UUID.randomUUID(), NodeTypeIds.BLEND, Map.of());
        IRNode slow = new IRNode(UUID.randomUUID(), NodeTypeIds.SEQUENCE_PLAYER, Map.of("clip", "a"));
        IRNode fast = new IRNode(UUID.randomUUID(), NodeTypeIds.SEQUENCE_PLAYER, Map.of("clip", "b"));
        IRNode getSpeed = new IRNode(UUID.randomUUID(), NodeTypeIds.VAR_GET, Map.of("var", "Speed"));
        IRGraph ir = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.ANIMGRAPH,
                List.of(output, blend, slow, fast, getSpeed),
                List.of(
                        new IRWire(slow.id(), "pose", blend.id(), "a"),
                        new IRWire(fast.id(), "pose", blend.id(), "b"),
                        new IRWire(getSpeed.id(), "out", blend.id(), "alpha"),
                        new IRWire(blend.id(), "pose", output.id(), "result")),
                List.of(new IRVariable("Speed", VarType.FLOAT, 0f)),
                Map.of());
        CompileResult result = AnimGraphCompiler.compile(ir);
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        Track flatA =
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0, 0, 0, 0, 0, 0
                });
        Track flatB =
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    8, 0, 0, 8, 0, 0
                });
        ClipResolver clips = name -> switch (name) {
            case "a" -> new Clip("a", 1f, true, new Track[] {flatA}, Clip.NO_NOTIFIES, null);
            case "b" -> new Clip("b", 1f, true, new Track[] {flatB}, Clip.NO_NOTIFIES, null);
            default -> null;
        };
        EntityAnimator animator = new EntityAnimator(AnimGraphBinding.bind(result.graph(), skeleton(), clips));

        animator.context().setFloat("Speed", 0.25f);
        animator.update(0f);

        assertEquals(2f, spineX(animator), EPS); // 0.25 of the way from 0 to 8
    }

    // ---- update-rate throttling (doc 08 §3, and ESUpdateRate)

    /** One frame as the frame driver runs it: ask the rate, then hand the animator what it said. */
    private static boolean frame(
            EntityAnimator animator,
            ESUpdateRate rate,
            int frameId,
            float deltaSeconds,
            boolean seen,
            float screenRadiusSquared) {
        rate.advance(frameId, deltaSeconds, seen, screenRadiusSquared);
        float step = deltaSeconds + rate.additionalTime();
        if (rate.shouldUpdate()) {
            animator.prepareFrame(step);
        }
        animator.advanceFrame(step, rate);
        return rate.shouldEvaluate();
    }

    /**
     * A throttled animator must play the SAME amount of animation, in coarser steps. Discarding the
     * skipped time would make distant characters move in slow motion and would silently shorten the
     * event windows, which are computed from the time actually advanced.
     *
     * <p>Driven off screen, where the rate is 1 in 4 and interpolation is off — the case where the
     * displayed pose has to land exactly where a full-rate one did, with no blend to hide a
     * discrepancy.
     */
    @Test
    void throttlingCoarsensStepsWithoutLosingTime() {
        EntityAnimator full = new EntityAnimator(binding());
        EntityAnimator throttled = new EntityAnimator(binding());
        ESUpdateRate rate = new ESUpdateRate(0);

        full.update(0.4f);
        boolean[] evaluated = new boolean[5];
        for (int id = 1; id <= 4; id++) {
            evaluated[id] = frame(throttled, rate, id, 0.1f, false, 0f);
        }

        // the first is forced (nothing had been drawn before it), then 1 in 4
        assertTrue(evaluated[1]);
        assertFalse(evaluated[2]);
        assertFalse(evaluated[3]);
        assertTrue(evaluated[4]);
        assertEquals(spineX(full), spineX(throttled), EPS);
    }

    /** Something filling the screen is never throttled, whatever the frame counter says. */
    @Test
    void aSubjectFillingTheScreenEvaluatesEveryFrame() {
        EntityAnimator animator = new EntityAnimator(binding());
        ESUpdateRate rate = new ESUpdateRate(0);

        for (int id = 1; id <= 4; id++) {
            assertTrue(frame(animator, rate, id, 0.1f, true, 0.9f), "frame " + id);
        }
        assertEquals(4f, spineX(animator), EPS);
    }

    /**
     * ⚠️ <b>The interpolated pose has to arrive.</b> A trailing blend whose alpha did not open up as
     * the next evaluation approached would ease towards the target for ever and never reach it, so a
     * distant character would animate at a permanently reduced amplitude — which reads as "the
     * animation is wrong at a distance", not as a rate problem.
     */
    @Test
    void anInterpolatedPoseArrivesBeforeTheNextEvaluation() {
        EntityAnimator interpolated = new EntityAnimator(binding());
        ESUpdateRate rate = new ESUpdateRate(0);
        float distant = 0.05f; // under both thresholds: two frames of skip, interpolated

        // 1 forced, 2 skipped, 3 evaluated (and owed the skipped tenth), 4 and 5 skipped
        boolean[] evaluated = new boolean[6];
        for (int id = 1; id <= 5; id++) {
            evaluated[id] = frame(interpolated, rate, id, 0.1f, true, distant);
        }
        assertTrue(evaluated[1]);
        assertFalse(evaluated[2]);
        assertTrue(evaluated[3]);
        assertFalse(evaluated[4]);
        assertFalse(evaluated[5]);

        // The graph is at 0.3 s — a third of the loop, so 3.0 — because the time skipped at frames
        // 2, 4 and 5 was owed and handed over rather than dropped. And the DISPLAYED pose is there
        // too: frame 5 is the last one before the next evaluation, so its alpha was 1.
        EntityAnimator full = new EntityAnimator(binding());
        full.update(0.3f);
        assertEquals(3f, spineX(full), EPS);
        assertEquals(spineX(full), spineX(interpolated), EPS);
    }

    /** ⚠️ It really does trail, which is the price: mid-way it is behind, and that is the design. */
    @Test
    void anInterpolatedPoseTrailsInBetween() {
        EntityAnimator interpolated = new EntityAnimator(binding());
        ESUpdateRate rate = new ESUpdateRate(0);
        float distant = 0.05f;

        for (int id = 1; id <= 3; id++) {
            frame(interpolated, rate, id, 0.1f, true, distant);
        }
        // frame 3 evaluated to 3.0 but only moved a third of the way there from 1.0
        assertEquals(1f + (3f - 1f) / 3f, spineX(interpolated), EPS);
    }

    // ---- where the Event Graph runs

    /**
     * ⚠️ <b>The author's Event Graph switch, at the seam it actually decides.</b> A blueprint whose
     * graph writes something shared has to be able to keep it on the render thread — and "keeps it on
     * the render thread" must mean it still runs, in {@code prepareFrame}, before the pose graph reads
     * what it wrote. A switch that quietly skipped it instead would be a character that stops
     * reacting, which is the failure this is worth a test for.
     */
    @Test
    void theEventGraphSwitchDecidesWhichHalfRunsIt() {
        EntityAnimator animator = new EntityAnimator(binding());
        CountingRunner runner = new CountingRunner(true);
        animator.instance().setEventGraph(runner);

        // allowed to leave, and it says it is ready: prepare does not run it — the tree walk will
        animator.prepareFrame(0.1f, true);
        assertEquals(0, runner.runsInPrepare);
        animator.advanceFrame(0.1f, null);
        assertEquals(1, runner.runs);

        // refused: it runs here instead, and the tree walk must not run it a second time
        animator.prepareFrame(0.1f, false);
        assertEquals(2, runner.runs);
        animator.advanceFrame(0.1f, null);
        assertEquals(2, runner.runs, "⚠️ once per step, whichever half ran it");
    }

    /** A runner that is not ready stays on the render thread whatever the switch says. */
    @Test
    void aRunnerThatIsNotReadyIsNeverHandedOver() {
        EntityAnimator animator = new EntityAnimator(binding());
        CountingRunner runner = new CountingRunner(false);
        animator.instance().setEventGraph(runner);

        animator.prepareFrame(0.1f, true);

        assertEquals(1, runner.runsInPrepare, "not ready, so prepare ran it");
    }

    private static final class CountingRunner implements EventGraphRunner {
        private final boolean ready;
        int runs;
        int runsInPrepare;
        private boolean inPrepare;

        CountingRunner(boolean ready) {
            this.ready = ready;
        }

        @Override
        public void run(AnimGraphInstance instance, float deltaSeconds) {
            runs++;
            if (inPrepare) {
                runsInPrepare++;
            }
        }

        @Override
        public boolean readyForWorker() {
            // asked exactly once per prepare, and only from prepare — which is what makes it a usable
            // marker for "the call that follows came from there"
            inPrepare = true;
            return ready;
        }
    }

    // ---- binding cache

    @Test
    void cacheBuildsOncePerAssetPair() {
        AnimBindingCache cache = new AnimBindingCache();
        int[] builds = {0};

        AnimGraphBinding first = cache.get("abp", "fox", () -> {
            builds[0]++;
            return binding();
        });
        AnimGraphBinding second = cache.get("abp", "fox", () -> {
            builds[0]++;
            return binding();
        });

        assertSame(first, second);
        assertEquals(1, builds[0]);
        assertEquals(1, cache.size());
    }

    @Test
    void differentAssetPairsGetDifferentBindings() {
        AnimBindingCache cache = new AnimBindingCache();
        AnimGraphBinding fox = cache.get("abp", "fox", EntityAnimatorTest::binding);
        AnimGraphBinding amy = cache.get("abp", "amy", EntityAnimatorTest::binding);

        assertNotEquals(fox, amy);
        assertEquals(2, cache.size());
    }

    /** A broken asset must not be retried every frame — that is a per-frame compile in disguise. */
    @Test
    void failuresAreCachedAndNotRetried() {
        AnimBindingCache cache = new AnimBindingCache();
        int[] attempts = {0};

        assertNull(cache.get("abp", "missing", () -> {
            attempts[0]++;
            return null;
        }));
        assertNull(cache.get("abp", "missing", () -> {
            attempts[0]++;
            return null;
        }));

        assertEquals(1, attempts[0]);
        assertNotNull(cache.failure("abp", "missing"));
    }

    @Test
    void aThrowingBuilderIsRecordedRatherThanPropagated() {
        AnimBindingCache cache = new AnimBindingCache();
        assertNull(cache.get("abp", "broken", () -> {
            throw new IllegalStateException("bad asset");
        }));
        assertTrue(cache.failure("abp", "broken").contains("bad asset"));
    }

    @Test
    void invalidateLetsAReSavedAssetRebuild() {
        AnimBindingCache cache = new AnimBindingCache();
        int[] builds = {0};
        cache.get("abp", "fox", () -> {
            builds[0]++;
            return binding();
        });
        cache.invalidate("abp", "fox");
        cache.get("abp", "fox", () -> {
            builds[0]++;
            return binding();
        });
        assertEquals(2, builds[0]);
    }
}
