package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTask;

/**
 * A task that takes results away — Unreal's {@code UTargetingFilterTask_BasicFilterTemplate::Execute}: every result
 * is asked once, and a true answer removes it.
 *
 * <p>The order of what stays is kept. Unreal walks the results backwards and removes with {@code RemoveAtSwap}, which
 * moves the last result into the hole — so a filter placed after a sort quietly un-sorts it. Stricter than Unreal on
 * purpose.
 */
public abstract class FilterTask extends TargetingTask {

    /** Unreal's {@code ShouldFilterTarget}: true takes the result out. */
    protected abstract boolean shouldRemove(TargetingRequest request, TargetingResult result);

    @Override
    public final void execute(TargetingRequest request) {
        request.results().removeIf(result -> shouldRemove(request, result));
    }
}
