package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;

/**
 * How an ability's run stands with the other side of the network, as a graph reads it off the ability's Current
 * Activation Info. Only its activation mode can be read.
 *
 * @param activationMode the server's run, a client's the server started, one predicted and not yet answered, confirmed,
 *                       or refused
 * @implNote Unreal's {@code FGameplayAbilityActivationInfo}; its Blueprints too read only the activation mode.
 */
@ScriptStruct
@ScriptClass(category = "es_ability_graph")
public record GameplayAbilityActivationInfo(@ScriptProperty AbilityActivation.ActivationMode activationMode) {}
