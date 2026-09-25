package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTask;

/**
 * <b>A task that takes results away</b> — Unreal's {@code UTargetingFilterTask_BasicFilterTemplate}
 * ({@code TargetingFilterTask_BasicFilterTemplate.cpp:20–56}): every result is asked once, and a true
 * answer removes it.
 *
 * <p>⚠️ <b>The order of what stays is kept.</b> Unreal walks the results backwards and removes with
 * {@code RemoveAtSwap}, which moves the last result into the hole — so a filter placed after a sort
 * quietly un-sorts it. Stricter than Unreal on purpose.
 */
public abstract class FilterTask extends TargetingTask {

    /** Unreal's {@code ShouldFilterTarget}: true takes the result out. */
    protected abstract boolean shouldRemove(TargetingRequest request, TargetingResult result);

    @Override
    public final void execute(TargetingRequest request) {
        request.results().removeIf(result -> shouldRemove(request, result));
    }
}
