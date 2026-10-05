package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;

/**
 * <b>How a run stands with the other side</b> — Unreal's {@code FGameplayAbilityActivationInfo}
 * ({@code GameplayAbilitySpec.h:114-161}), as a graph reads it off the ability's {@code CurrentActivationInfo}: only its
 * activation mode is a graph's to read ({@code :133-134}), as only it is Unreal's Blueprint's.
 *
 * @param activationMode the server's run, a client's the server started, one predicted and not yet answered, confirmed,
 *                       or refused
 */
@ScriptStruct
@ScriptClass(category = "es_ability_graph")
public record GameplayAbilityActivationInfo(@ScriptProperty AbilityActivation.ActivationMode activationMode) {
}
