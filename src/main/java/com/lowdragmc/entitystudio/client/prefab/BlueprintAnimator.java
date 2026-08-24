package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Turns the display's clock into an amount of time, and hands it to the component.
 *
 * <p>That is the whole job. Everything about <i>what</i> a graph does when advanced is on the
 * component, where both sides can reach it; what is here is the one thing a server has no honest
 * answer to — how long since this machine last drew a frame.
 */
public final class BlueprintAnimator implements IPrefabAnimator<AnimationBlueprintComponent> {

    public static final BlueprintAnimator INSTANCE = new BlueprintAnimator();

    /**
     * Per-component clock baseline.
     *
     * <p>Weakly keyed on purpose: a component that leaves the tree takes its entry with it, and no
     * lifecycle hook has to reach from {@code runtime} into {@code client} to say so — which would
     * be the dependency this whole split exists to remove. {@code ESComponent} does not override
     * {@code equals}, so this is identity-keyed.
     */
    private final Map<AnimationBlueprintComponent, Baseline> baselines = new WeakHashMap<>();

    private static final class Baseline {
        long nanos;
        int epoch;
    }

    /** Longest gap a single frame may charge the playhead for. */
    private static final float MAX_FRAME_SECONDS = 0.25f;

    private BlueprintAnimator() {
    }

    @Override
    public void update(AnimationBlueprintComponent component, float partialTicks) {
        component.resolveNow();
        var owner = component.owner();
        if (owner == null) {
            return;
        }
        var tree = owner.tree();
        boolean running = component.isPlaying() && tree != null && tree.isPlaying();
        Baseline baseline = baselines.computeIfAbsent(component, key -> new Baseline());
        if (!running || baseline.epoch != component.timelineEpoch()) {
            // paused, or the timeline jumped: drop the baseline so the next call charges nothing for
            // the gap. Without it, un-pausing after ten seconds advances the playhead ten seconds.
            baseline.nanos = 0;
            baseline.epoch = component.timelineEpoch();
        }
        if (!running) {
            // still maintains the layer links and re-poses, and still costs what a pose costs —
            // so it is measured too, or a scene full of paused subjects reads as free
            StudioProfiler.beginEval();
            component.advance(0f);
            StudioProfiler.endEval();
            return;
        }
        long now = System.nanoTime();
        float seconds = baseline.nanos == 0 ? 0f : (now - baseline.nanos) / 1_000_000_000f;
        baseline.nanos = now;
        // a stalled frame (asset load, window drag) must not teleport every playhead. Clamped here
        // and not in advance(), because "the display hitched" is a fact about this clock — a fixed
        // simulation tick coming from somewhere else has no business being altered
        // Measured here because this is where pose evaluation happens. The counter existed and had
        // no caller: it used to be taken inside the renderer, and when advancing the graph moved out
        // of drawing into its own per-frame object the instrumentation did not follow. So es_bench
        // reported eval=0.000ms for every tier, and "92% of the cost is evaluation" stopped being
        // something anything checked.
        StudioProfiler.beginEval();
        component.advance(Math.min(seconds, MAX_FRAME_SECONDS));
        StudioProfiler.endEval();
    }
}
