package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>What a listener knows of one body, for a script</b> — Unreal's {@code FActorPerceptionBlueprintInfo}
 * ({@code AIPerceptionComponent.h:181-201}): the body, the last stimulus of each sense that perceived it, and whether it
 * was hostile or friendly when first perceived.
 *
 * @param target            the body; none for one the listener knows nothing of
 * @param lastSensedStimuli the last stimulus of each sense that perceived it
 * @param hostile           whether it was hostile when first perceived
 * @param friendly          whether it was friendly when first perceived
 */
@ScriptStruct
@ScriptClass(category = "es_ai/es_perception")
public record ActorPerception(@ScriptProperty @Nullable Entity target,
                              @ScriptProperty List<AIStimulus> lastSensedStimuli,
                              @ScriptProperty boolean hostile, @ScriptProperty boolean friendly) {
}
