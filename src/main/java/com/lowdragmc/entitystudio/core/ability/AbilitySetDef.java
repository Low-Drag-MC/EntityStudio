package com.lowdragmc.entitystudio.core.ability;

import java.util.List;

/**
 * <b>Abilities to give a body, each bound to an input</b> — Unreal's {@code UGameplayAbilitySet}
 * ({@code GameplayAbilitySet.h}), as an authored asset.
 *
 * <p>A grant made from an Ability System's plain list has no input: it can be started by a script, a
 * trigger or another ability, but pressing a key starts nothing and {@code Wait Input Release} never
 * hears the key go up, because both go through the grant's {@link AbilitySpec#inputId() input id}.
 * This is where that id is chosen: one row per grant, the ability and the input that drives it, so a
 * character's whole set of moves is one asset that another character can be given as well.
 *
 * <p>Unreal gives every row level 1 ({@code GameplayAbilitySet.cpp:22-31}), and so does this.
 *
 * <p>⚠️ A row may bind <b>no</b> input ({@link AbilitySpec#NO_INPUT}), which Unreal's row cannot say —
 * its input is an {@code EGameplayAbilityInputBinds} value, and that enum has no "none". A spec with
 * none is what Unreal's own {@code FGameplayAbilitySpec} defaults to ({@code INDEX_NONE}), so the set
 * can also carry the moves a character is given but does not start from a key.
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
