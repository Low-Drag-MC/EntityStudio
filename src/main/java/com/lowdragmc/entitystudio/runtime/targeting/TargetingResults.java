package com.lowdragmc.entitystudio.runtime.targeting;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import java.util.List;
import net.minecraft.world.entity.Entity;

/**
 * What a finished search found — what Perform Targeting Async Action, Perform Filtering Async Action, Perform Targeting
 * Request and Perform Filtering Request hand over and Execute Targeting Request returns.
 *
 * @param targets    the bodies, in the preset's order
 * @param hitResults where each was found
 * @param targetData the same as target data, one hit each — for an effect or a wait
 * @implNote Unreal's hand the request's handle to read it from ({@code FTargetingRequestHandle}); its plugin has no
 *           conversion to target data.
 */
@ScriptStruct
@ScriptClass(category = "es_targeting")
public record TargetingResults(
        @ScriptProperty List<Entity> targets,
        @ScriptProperty List<HitResult> hitResults,
        @ScriptProperty TargetDataHandle targetData) {

    /** Nothing found. */
    public static final TargetingResults NONE = new TargetingResults(List.of(), List.of(), TargetDataHandle.EMPTY);

    public static TargetingResults of(TargetingRequest request) {
        return new TargetingResults(request.actors(), request.hitResults(), request.toTargetData());
    }
}
