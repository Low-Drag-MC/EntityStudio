package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.combat.BodyTags;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Keeps bodies by the tags they hold — ours; Unreal leaves this to a Blueprint {@code Simple} filter. A body must hold
 * every required tag and none of the ignored ones. A body with no ability system holds those of the lasting effects on
 * it ({@link BodyTags}).
 */
public class TagFilter extends FilterTask {

    @Configurable(name = "es.targeting.tag.required", tips = "es.targeting.tag.required.tips")
    public GameplayTagContainer requiredTags = new GameplayTagContainer();

    @Configurable(name = "es.targeting.tag.ignored", tips = "es.targeting.tag.ignored.tips")
    public GameplayTagContainer ignoredTags = new GameplayTagContainer();

    @Override
    public TargetingTaskTypes.Type<?> type() {
        return TargetingTaskTypes.TAG;
    }

    @Override
    protected boolean shouldRemove(TargetingRequest request, TargetingResult result) {
        GameplayTagContainer held = BodyTags.view(result.actor());
        if (!ignoredTags.isEmpty() && held.hasAny(ignoredTags)) {
            return true;
        }
        return !requiredTags.isEmpty() && !held.hasAll(requiredTags);
    }
}
