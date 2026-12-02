package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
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
 * <p>And attribute sets, as Lyra's grants them ({@code GrantedAttributes}): what its abilities and effects count with
 * (a weapon's ammunition), given with the set and taken back with it. Given first, where Lyra gives them last, so an
 * effect of the set finds what it modifies.
 *
 * @param id            the asset's name — the reference that named it, as for an ability
 * @param abilities     one grant per row, in the order they are given
 * @param effects       put on the body after the abilities, at level 1, each with its own numbers
 * @param attributeSets attribute set references, given before the abilities
 */
public record AbilitySetDef(String id, List<Entry> abilities, List<EffectEntry> effects, List<String> attributeSets) {

    /**
     * One row — Unreal's {@code FGameplayAbilityBindInfo}: the ability, and the input that starts it, by id or by tag.
     *
     * @param ability   the ability's reference
     * @param inputId   the input id its grant carries; {@link AbilitySpec#NO_INPUT} for none
     * @param inputTags the input tags it answers to — Lyra's {@code InputTag}, put among the grant's dynamic tags. Several
     *                  where Lyra's row has one: a combo takes the presses of every input its graph's links name, and
     *                  hears them only through the tags its grant answers to
     */
    public record Entry(String ability, int inputId, GameplayTagContainer inputTags) {

        public Entry {
            ability = ability == null ? "" : ability;
            inputId = inputId < 0 ? AbilitySpec.NO_INPUT : inputId;
            inputTags = inputTags == null ? GameplayTagContainer.EMPTY : inputTags.copy();
        }

        /** By an input id alone. */
        public Entry(String ability, int inputId) {
            this(ability, inputId, GameplayTagContainer.EMPTY);
        }

        /** By input tags alone. */
        public Entry(String ability, GameplayTag... inputTags) {
            this(ability, AbilitySpec.NO_INPUT, GameplayTagContainer.of(inputTags));
        }
    }

    public AbilitySetDef {
        id = AbilityDef.idOf(id);
        abilities = abilities == null ? List.of() : List.copyOf(abilities);
        effects = effects == null ? List.of() : List.copyOf(effects);
        attributeSets = attributeSets == null
                ? List.of()
                : attributeSets.stream()
                        .filter(ref -> ref != null && !ref.isEmpty())
                        .distinct()
                        .toList();
    }

    public AbilitySetDef(String id, List<Entry> abilities, List<EffectEntry> effects) {
        this(id, abilities, effects, List.of());
    }

    public AbilitySetDef(String id, List<Entry> abilities) {
        this(id, abilities, List.of());
    }

    public static AbilitySetDef of(String id, Entry... abilities) {
        return new AbilitySetDef(id, List.of(abilities));
    }
}
