package com.lowdragmc.entitystudio.core.ability;

import java.util.List;

/**
 * Abilities to give a body, each bound to an input — Unreal's {@code UGameplayAbilitySet}
 * ({@code GameplayAbilitySet.h}), as an authored asset. This is where a grant's {@link AbilitySpec#inputId() input id}
 * is chosen; a grant from an Ability System's plain list has none, so no key starts it.
 *
 * <p>Unreal gives every row level 1 ({@code GameplayAbilitySet.cpp:22-31}), and so does this.
 *
 * <p>⚠️ Differs: a row may bind no input ({@link AbilitySpec#NO_INPUT}), which Unreal's
 * {@code EGameplayAbilityInputBinds} cannot say — though it is what Unreal's {@code FGameplayAbilitySpec} defaults to
 * ({@code INDEX_NONE}).
 *
 * @param id        the asset's name — the reference that named it, as for an ability
 * @param abilities one grant per row, in the order they are given
 */
public record AbilitySetDef(String id, List<Entry> abilities) {

    /**
     * One row — Unreal's {@code FGameplayAbilityBindInfo}: the ability, and the input that starts it.
     *
     * @param ability the ability's reference
     * @param inputId the input id its grant carries; {@link AbilitySpec#NO_INPUT} for none
     */
    public record Entry(String ability, int inputId) {

        public Entry {
            ability = ability == null ? "" : ability;
            inputId = inputId < 0 ? AbilitySpec.NO_INPUT : inputId;
        }
    }

    public AbilitySetDef {
        id = AbilityDef.idOf(id);
        abilities = abilities == null ? List.of() : List.copyOf(abilities);
    }

    public static AbilitySetDef of(String id, Entry... abilities) {
        return new AbilitySetDef(id, List.of(abilities));
    }
}
