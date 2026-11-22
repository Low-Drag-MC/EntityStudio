package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import java.util.List;

/**
 * Abilities to give a body, each bound to an input — Unreal's {@code UGameplayAbilitySet}, as an authored asset. This
 * is where a grant's {@link AbilitySpec#inputId() input id} is chosen; a grant from an Ability System's plain list has
 * none, so no key starts it.
 *
 * <p>Every row is given at level 1, as Unreal's {@code GiveAbilities} does.
 *
 * <p>Differs: a row may bind no input ({@link AbilitySpec#NO_INPUT}), which Unreal's
 * {@code EGameplayAbilityInputBinds} cannot say — though it is what Unreal's {@code FGameplayAbilitySpec} defaults to
 * ({@code INDEX_NONE}).
 *
 * <p>And effects, as Lyra's ability set grants them beside its abilities ({@code GrantedGameplayEffects}): put on the
 * body as the set is given and taken off with it — what a body carries for as long as it has the set (a regeneration,
 * a passive), each with the numbers it is handed. Any effect: the set does not know what they are for.
 *
 * @param id        the asset's name — the reference that named it, as for an ability
 * @param abilities one grant per row, in the order they are given
 * @param effects   put on the body after the abilities, at level 1, each with its own numbers
 */
public record AbilitySetDef(String id, List<Entry> abilities, List<EffectEntry> effects) {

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
        effects = effects == null ? List.of() : List.copyOf(effects);
    }

    /** Abilities only. */
    public AbilitySetDef(String id, List<Entry> abilities) {
        this(id, abilities, List.of());
    }

    public static AbilitySetDef of(String id, Entry... abilities) {
        return new AbilitySetDef(id, List.of(abilities));
    }
}
