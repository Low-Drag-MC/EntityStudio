package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The rules an effect can be given</b> — Unreal's eleven shipped
 * {@code UGameplayEffectComponent}s, plus the one Minecraft needs.
 *
 * <p>Each is small on purpose. The value is not in any one of them; it is that "what else does this
 * effect do" is a <b>list</b> rather than a growing pile of fields, so a game can add a rule the
 * framework never thought of and every effect asset keeps the same shape.
 *
 * <p>⚠️⚠️ None of them holds runtime state — see {@link EffectComponent}.
 */
public final class EffectComponents {

    private EffectComponents() {
    }

    /**
     * <b>Tags this effect has</b> — Unreal's {@code UAssetTagsGameplayEffectComponent}.
     *
     * <p>Not granted to anybody: they describe the <i>effect</i>, and are what a query like "remove
     * every poison" or "am I immune to fire effects" matches against.
     */
    public record AssetTags(GameplayTagContainer tags) implements EffectComponent {
        public static final String KIND = "asset_tags";

        public AssetTags {
            tags = tags == null ? GameplayTagContainer.EMPTY : tags;
        }

        @Override
        public String kind() {
            return KIND;
        }
    }

    /**
     * <b>Tags held on the target while this is on them</b> — Unreal's
     * {@code UTargetTagsGameplayEffectComponent}.
     *
     * <p>The commonest component there is, and the join between the effect layer and everything that
     * gates on tags: a stun effect grants {@code state.stunned}, and every ability blocked by that
     * tag is blocked without knowing the stun exists.
     *
     * <p>⚠️ Removed when the effect is removed <b>or inhibited</b> — a dormant stun must not keep
     * stunning.
     */
    public record GrantTagsToTarget(GameplayTagContainer tags) implements EffectComponent {
        public static final String KIND = "grant_tags";

        public GrantTagsToTarget {
            tags = tags == null ? GameplayTagContainer.EMPTY : tags;
        }

        @Override
        public String kind() {
            return KIND;
        }

        @Override
        public boolean onAdded(EffectTarget target, ActiveEffect active) {
            for (GameplayTag tag : tags) {
                target.addTag(tag, 1);
            }
            return true;
        }

        @Override
        public void onInhibitionChanged(EffectTarget target, ActiveEffect active, boolean inhibited) {
            for (GameplayTag tag : tags) {
                if (inhibited) {
                    target.removeTag(tag, 1);
                } else {
                    target.addTag(tag, 1);
                }
            }
        }

        @Override
        public void onRemoved(EffectTarget target, ActiveEffect active) {
            if (!active.isInhibited()) {
                for (GameplayTag tag : tags) {
                    target.removeTag(tag, 1);
                }
            }
        }
    }

    /**
     * <b>What the target must and must not have</b> — Unreal's
     * {@code UTargetTagRequirementsGameplayEffectComponent}, which is <b>three</b> requirements and
     * the difference between them is the whole design:
     *
     * <ul>
     *   <li><b>application</b> — checked once. Failing means the effect never applies.</li>
     *   <li><b>ongoing</b> — checked continuously. Failing means the effect is <b>inhibited</b>, not
     *       removed: it waits, dormant, and comes back when the requirement is met again.</li>
     *   <li><b>removal</b> — checked continuously. Meeting it <b>removes</b> the effect for good.</li>
     * </ul>
     *
     * <p>⚠️ "Suspended while stunned" and "cured by a potion" are the middle and the last, and
     * getting them the wrong way round is a buff that either never comes back or never goes away.
     */
    public record TargetTagRequirements(GameplayTagRequirements application,
                                        GameplayTagRequirements ongoing,
                                        GameplayTagQuery removal) implements EffectComponent {
        public static final String KIND = "target_tag_requirements";

        @Override
        public String kind() {
            return KIND;
        }

        @Override
        public boolean canApply(EffectTarget target, EffectSpec spec) {
            return application == null || application.met(target.ownedTags());
        }

        @Override
        public boolean onAdded(EffectTarget target, ActiveEffect active) {
            return ongoing == null || ongoing.met(target.ownedTags());
        }

        /** Whether the target now meets the ongoing requirement — the applier re-asks this each tick. */
        public boolean ongoingMet(EffectTarget target) {
            return ongoing == null || ongoing.met(target.ownedTags());
        }

        /** Whether the target now matches the removal query. */
        public boolean shouldRemove(EffectTarget target) {
            return removal != null && !removal.isEmpty() && removal.matches(target.ownedTags());
        }
    }

    /**
     * <b>Abilities this effect stops from running</b> — Unreal's
     * {@code UBlockAbilityTagsGameplayEffectComponent}. Held as tags on the target for as long as the
     * effect is, so the gate is the same one every other block goes through.
     */
    public record BlockAbilityTags(GameplayTagContainer tags) implements EffectComponent {
        public static final String KIND = "block_abilities";

        public BlockAbilityTags {
            tags = tags == null ? GameplayTagContainer.EMPTY : tags;
        }

        @Override
        public String kind() {
            return KIND;
        }
    }

    /**
     * <b>Abilities this effect cancels when it lands</b> — Unreal's {@code cancel} half.
     *
     * <p>⚠️ Once, on application — not continuously. "Being stunned stops you casting" is
     * {@link BlockAbilityTags}; "being stunned interrupts what you are casting" is this, and a game
     * usually wants both.
     */
    public record CancelAbilityTags(GameplayTagContainer tags) implements EffectComponent {
        public static final String KIND = "cancel_abilities";

        public CancelAbilityTags {
            tags = tags == null ? GameplayTagContainer.EMPTY : tags;
        }

        @Override
        public String kind() {
            return KIND;
        }

        /** ⚠️ On every application, not only a lasting one: an instant stun still interrupts. */
        @Override
        public void onApplied(EffectTarget target, EffectSpec spec) {
            // the authority's alone, as Unreal's is (CancelAbilityTagsGameplayEffectComponent.cpp:78)
            if (!tags.isEmpty() && target.hasAuthority()) {
                target.cancelAbilities(tags);
            }
        }
    }

    /**
     * <b>Effects this one refuses to let land</b> — Unreal's
     * {@code UImmunityGameplayEffectComponent}.
     *
     * <p>⚠️ It guards <i>other</i> applications, not itself: an effect carrying this component sits
     * on a body and turns away anything whose asset tags match the query. "Immune to poison for ten
     * seconds" is a ten-second effect with this on it.
     */
    public record Immunity(GameplayTagQuery query) implements EffectComponent {
        public static final String KIND = "immunity";

        @Override
        public String kind() {
            return KIND;
        }

        /** Whether this active effect turns away {@code incoming}. */
        public boolean blocks(EffectSpec incoming) {
            return query != null && !query.isEmpty() && query.matches(incoming.def().assetTags());
        }
    }

    /**
     * <b>Effects this one takes off when it lands</b> — Unreal's
     * {@code URemoveOtherGameplayEffectComponent}. A cure, a dispel, a stance that replaces another.
     */
    public record RemoveOtherEffects(GameplayTagQuery query) implements EffectComponent {
        public static final String KIND = "remove_others";

        @Override
        public String kind() {
            return KIND;
        }

        /** ⚠️ On every application: an antidote is usually instant, and would never fire otherwise. */
        @Override
        public void onApplied(EffectTarget target, EffectSpec spec) {
            // removal is never predicted (RemoveOtherGameplayEffectComponent.cpp:20)
            if (query != null && !query.isEmpty() && target.hasAuthority()) {
                target.removeMatching(query);
            }
        }
    }

    /**
     * <b>A chance of not applying at all</b> — Unreal's
     * {@code UChanceToApplyGameplayEffectComponent}.
     *
     * <p>⚠️ Rolled wherever {@code canApply} runs: on the authority, and on a client predicting the
     * application — which rolls its own, as Unreal's does ({@code ChanceToApplyGameplayEffectComponent.cpp:23-35}),
     * and whose prediction the server's answer replaces either way.
     */
    public record ChanceToApply(float chance) implements EffectComponent {
        public static final String KIND = "chance";

        @Override
        public String kind() {
            return KIND;
        }

        @Override
        public boolean canApply(EffectTarget target, EffectSpec spec) {
            return chance >= 1f || target.random() < chance;
        }
    }

    /**
     * <b>More effects, applied with this one</b> — Unreal's
     * {@code UAdditionalEffectsGameplayEffectComponent}.
     *
     * <p>How a one-line asset becomes a combo: a fire attack that also applies a burn, and a burn
     * that is its own asset with its own duration and stacking.
     *
     * @param onApplication applied when this one lands
     * @param onRemoval     ⚠️ applied when it <b>ends</b> — the "and when the freeze wears off, they
     *                      are slowed for a second" shape, which has no other home
     */
    public record AdditionalEffects(List<String> onApplication, List<String> onRemoval)
            implements EffectComponent {
        public static final String KIND = "additional_effects";

        public AdditionalEffects {
            onApplication = onApplication == null ? List.of() : List.copyOf(onApplication);
            onRemoval = onRemoval == null ? List.of() : List.copyOf(onRemoval);
        }

        @Override
        public String kind() {
            return KIND;
        }
    }

    /**
     * <b>Abilities granted while this is on</b> — Unreal's
     * {@code UAbilitiesGameplayEffectComponent}. A weapon buff that lets you do something new, taken
     * away with the buff.
     */
    public record GrantAbilities(List<String> abilities) implements EffectComponent {
        public static final String KIND = "grant_abilities";

        public GrantAbilities {
            abilities = abilities == null ? List.of() : List.copyOf(abilities);
        }

        @Override
        public String kind() {
            return KIND;
        }
    }

    /**
     * <b>What to show a player</b> — Unreal's {@code UUIDataGameplayEffectComponent}.
     *
     * <p>Carried rather than used: nothing in this layer draws anything. A HUD asks the ability
     * system what is on a body and reads these off — which is the only way a buff bar can show the
     * right icon for an effect a mod added.
     */
    public record UIData(String nameKey, String descriptionKey, String icon) implements EffectComponent {
        public static final String KIND = "ui";

        public UIData {
            nameKey = nameKey == null ? "" : nameKey;
            descriptionKey = descriptionKey == null ? "" : descriptionKey;
            icon = icon == null ? "" : icon;
        }

        @Override
        public String kind() {
            return KIND;
        }
    }

    /**
     * <b>⭐ Ours, which Unreal has no need of: a vanilla potion effect alongside</b>.
     *
     * <p>A skin-mode zombie is a real {@code LivingEntity}, and half of what makes Minecraft's world
     * react to it — the particles, the milk bucket, other mods' checks — goes through vanilla's own
     * {@code MobEffectInstance}. An effect that slows somebody should be able to say "and to vanilla
     * this is Slowness", so that the rest of the game agrees.
     *
     * @param effectId vanilla's registry id, {@code minecraft:slowness}
     * @param amplifier vanilla's level, 0-based as vanilla counts them
     */
    public record ApplyVanillaMobEffect(String effectId, int amplifier) implements EffectComponent {
        public static final String KIND = "vanilla_mob_effect";

        public ApplyVanillaMobEffect {
            effectId = effectId == null ? "" : effectId;
        }

        @Override
        public String kind() {
            return KIND;
        }
    }

    /** Every component of a kind on an effect, in the order the asset lists them. */
    public static <T extends EffectComponent> List<T> of(EffectDef def, Class<T> kind) {
        List<T> found = new ArrayList<>(1);
        for (EffectComponent component : def.components()) {
            if (kind.isInstance(component)) {
                found.add(kind.cast(component));
            }
        }
        return found;
    }

    /** The first component of a kind, or null. */
    public static <T extends EffectComponent> T first(EffectDef def, Class<T> kind) {
        for (EffectComponent component : def.components()) {
            if (kind.isInstance(component)) {
                return kind.cast(component);
            }
        }
        return null;
    }
}
