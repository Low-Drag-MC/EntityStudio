package com.lowdragmc.entitystudio.runtime.targeting;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import net.minecraft.world.entity.Entity;

import java.util.List;

/**
 * <b>What a finished search found</b> — what the two {@code Perform Targeting} tasks hand over, where Unreal's hand the
 * request's handle to read it from ({@code FTargetingRequestHandle}).
 *
 * @param targets    the bodies, in the preset's order
 * @param hitResults where each was found
 * @param targetData the same as target data, one hit each — for an effect or a wait; Unreal's plugin has no such
 *                   conversion
 */
@ScriptStruct
@ScriptClass(category = "es_targeting")
public record TargetingResults(@ScriptProperty List<Entity> targets, @ScriptProperty List<HitResult> hitResults,
                               @ScriptProperty TargetDataHandle targetData) {

    /** Nothing found. */
    public static final TargetingResults NONE = new TargetingResults(List.of(), List.of(), TargetDataHandle.EMPTY);

    public static TargetingResults of(TargetingRequest request) {
        return new TargetingResults(request.actors(), request.hitResults(), request.toTargetData());
    }
}
