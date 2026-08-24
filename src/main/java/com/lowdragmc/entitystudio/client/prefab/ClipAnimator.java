package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * The single-clip counterpart of {@link BlueprintAnimator} — same job, same reason.
 *
 * <p>Sampling a clip at a time is on the component, because it is the same arithmetic wherever it
 * runs and a server-authoritative montage needs exactly it. Measuring how long a frame took is here.
 */
public final class ClipAnimator implements IPrefabAnimator<AnimationComponent> {

    public static final ClipAnimator INSTANCE = new ClipAnimator();

    /** Weakly keyed: a component that leaves the tree takes its baseline with it. */
    private final Map<AnimationComponent, long[]> baselines = new WeakHashMap<>();

    /** Longest gap a single frame may charge the playhead for. */
    private static final float MAX_FRAME_SECONDS = 0.25f;

    private ClipAnimator() {
    }

    @Override
    public void update(AnimationComponent component, float partialTicks) {
        component.clip();   // lazy resolution; every consumer goes through this
        var owner = component.owner();
        if (owner == null) {
            return;
        }
        long[] baseline = baselines.computeIfAbsent(component, key -> new long[1]);
        var tree = owner.tree();
        if (!component.isPlaying() || tree == null || !tree.isPlaying()) {
            baseline[0] = 0;   // drop it, or un-pausing charges the playhead for the whole pause
            return;
        }
        long now = System.nanoTime();
        float seconds = baseline[0] == 0 ? 0f : (now - baseline[0]) / 1_000_000_000f;
        baseline[0] = now;
        // clamped here, not in advance(): see BlueprintAnimator
        component.advance(Math.min(seconds, MAX_FRAME_SECONDS));
    }
}
