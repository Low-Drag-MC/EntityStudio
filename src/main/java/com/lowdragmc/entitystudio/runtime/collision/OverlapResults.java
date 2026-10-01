package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import net.minecraft.world.entity.Entity;

import java.util.List;

/**
 * <b>What an overlap found</b> — Unreal's {@code OutActors} and the {@code bool} its overlaps answer, with a row per
 * volume beside them.
 *
 * @param actors  every entity found, each once
 * @param results everything found, a row per volume or body — so a caller can tell a head from a shield
 * @param any     false when nothing was found
 */
@ScriptStruct
@ScriptClass(category = "es_collision", threadSafe = true)
public record OverlapResults(@ScriptProperty List<Entity> actors, @ScriptProperty List<OverlapResult> results,
                             @ScriptProperty boolean any) {

    /** The three answers out of an overlap's rows. */
    public static OverlapResults of(List<OverlapResult> results) {
        return new OverlapResults(OverlapResult.entities(results), results, !results.isEmpty());
    }
}
