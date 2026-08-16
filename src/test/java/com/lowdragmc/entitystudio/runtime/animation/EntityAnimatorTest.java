package com.lowdragmc.entitystudio.runtime.animation;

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
import com.lowdragmc.entitystudio.core.clip.ClipEvent;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Entity-side animation runtime (design doc 16 §3). */
class EntityAnimatorTest {

    private static final int SPINE = 1;
    private static final float EPS = 1e-4f;

    private static Skeleton skeleton() {
        return new Skeleton(new Joint[]{
                new Joint("root", -1), new Joint("spine", 0), new Joint("head", 1)}, new LocalPose(3));
    }

    /** spine-x ramps 0 → 10 over one looping second, so the pose reads out the playhead. */
    private static Clip ramp() {
        Track track = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{0, 0, 0, 10, 0, 0});
        return new Clip("walk", 1f, true, new Track[]{track}, new ClipEvent[0], null);
    }

    private static AnimGraphBinding binding() {
        IRNode output = new IRNode(UUID.randomUUID(), NodeTypeIds.OUTPUT_POSE, Map.of());
        IRNode player = new IRNode(UUID.randomUUID(), NodeTypeIds.SEQUENCE_PLAYER, Map.of("clip", "walk"));
        IRGraph ir = new IRGraph(IRGraph.CURRENT_VERSION, IRGraph.ANIMGRAPH,
                List.of(output, player),
                List.of(new IRWire(player.id(), "pose", output.id(), "result")),
                List.of(), Map.of());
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
        IRGraph ir = new IRGraph(IRGraph.CURRENT_VERSION, IRGraph.ANIMGRAPH,
                List.of(output, blend, slow, fast, getSpeed),
                List.of(new IRWire(slow.id(), "pose", blend.id(), "a"),
                        new IRWire(fast.id(), "pose", blend.id(), "b"),
                        new IRWire(getSpeed.id(), "out", blend.id(), "alpha"),
                        new IRWire(blend.id(), "pose", output.id(), "result")),
                List.of(new IRVariable("Speed", VarType.FLOAT, 0f)), Map.of());
        CompileResult result = AnimGraphCompiler.compile(ir);
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        Track flatA = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{0, 0, 0, 0, 0, 0});
        Track flatB = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{8, 0, 0, 8, 0, 0});
        ClipResolver clips = name -> switch (name) {
            case "a" -> new Clip("a", 1f, true, new Track[]{flatA}, new ClipEvent[0], null);
            case "b" -> new Clip("b", 1f, true, new Track[]{flatB}, new ClipEvent[0], null);
            default -> null;
        };
        EntityAnimator animator =
                new EntityAnimator(AnimGraphBinding.bind(result.graph(), skeleton(), clips));

        animator.context().setFloat("Speed", 0.25f);
        animator.update(0f);

        assertEquals(2f, spineX(animator), EPS);   // 0.25 of the way from 0 to 8
    }

    // ---- update-rate throttling (doc 08 §3)

    /**
     * A throttled animator must play the SAME amount of animation, in coarser steps. Discarding the
     * skipped time would make distant characters move in slow motion and would silently shorten the
     * event windows, which are computed from the time actually advanced.
     */
    @Test
    void throttlingCoarsensStepsWithoutLosingTime() {
        EntityAnimator full = new EntityAnimator(binding());
        EntityAnimator throttled = new EntityAnimator(binding());

        full.update(0.4f);
        assertFalse(throttled.updateThrottled(0.1f, 4, 1));
        assertFalse(throttled.updateThrottled(0.1f, 4, 2));
        assertFalse(throttled.updateThrottled(0.1f, 4, 3));
        assertTrue(throttled.updateThrottled(0.1f, 4, 4));

        assertEquals(spineX(full), spineX(throttled), EPS);
    }

    @Test
    void throttleOfOneEvaluatesEveryFrame() {
        EntityAnimator animator = new EntityAnimator(binding());
        assertTrue(animator.updateThrottled(0.1f, 1, 1));
        assertTrue(animator.updateThrottled(0.1f, 1, 2));
        assertEquals(2f, spineX(animator), EPS);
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
