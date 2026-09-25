package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTask;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

import java.util.Comparator;
import java.util.List;

/**
 * <b>A task that ranks results</b> — Unreal's {@code UTargetingSortTask_Base}
 * ({@code TargetingSortTask_Base.cpp:21–90}).
 *
 * <p>Unreal's arithmetic: every result's raw score is divided by the largest raw score (with nothing added
 * when that is zero or less) and <b>added</b> to what the earlier sorts gave it — negated when descending —
 * then the results are ordered by their totals, smallest first. So two sorts rank by the sum of both
 * criteria, each counted from 0 to 1.
 *
 * <p>⚠️ Always a stable sort: Unreal's is stable only with {@code bStableSort}, and its unstable one may
 * shuffle ties. There is no such switch here, because a switch that could only make the answer worse would
 * be one nobody should turn.
 */
public abstract class SortTask extends TargetingTask {

    @Configurable(name = "es.targeting.sort.ascending", tips = "es.targeting.sort.ascending.tips")
    public boolean ascending = true;

    /** Unreal's {@code GetScoreForTarget}: this sort's own measure, before normalising. */
    protected abstract float rawScore(TargetingRequest request, TargetingResult result);

    @Override
    public void execute(TargetingRequest request) {
        List<TargetingResult> results = request.results();
        float[] raw = new float[results.size()];
        float max = 0f;
        for (int i = 0; i < raw.length; i++) {
            raw[i] = rawScore(request, results.get(i));
            max = Math.max(max, raw[i]);
        }
        float sign = ascending ? 1f : -1f;
        for (int i = 0; i < raw.length; i++) {
            // Unreal's SafeDivide: nothing is added when the largest raw score is zero
            results.get(i).addScore(max == 0f ? 0f : raw[i] / max * sign);
        }
        results.sort(Comparator.comparingDouble(TargetingResult::score));
    }
}
