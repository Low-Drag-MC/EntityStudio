package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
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
     * <p>⚠️ Held while the effect is <b>awake</b> — put on when it is (which is what arriving awake is told as), taken
     * off when it goes to sleep or comes off: a dormant stun must not keep stunning.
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
        public void onInhibitionChanged(EffectTarget target, ActiveEffect active, boolean inhibited) {
            if (inhibited) {
                target.removeTags(tags);   // together, as they come off (GameplayEffect.cpp:4971)
                return;
            }
            for (GameplayTag tag : tags) {
                target.addTag(tag, 1);   // a tag at a time, as they go on (:4663)
            }
        }

        @Override
        public void onRemoved(EffectTarget target, ActiveEffect active) {
            if (!active.isInhibited()) {
                target.removeTags(tags);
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
     * <b>Abilities this effect stops from starting</b> — Unreal's
     * {@code UBlockAbilityTagsGameplayEffectComponent}: while the effect is awake, an ability whose asset tags match
     * one of these is refused, as by another ability's Block Abilities With Tag — the same count, the same gate
     * ({@code BlockAbilitiesWithTags} on wake, {@code GameplayEffect.cpp:4683}; {@code UnBlock…} on sleep or removal,
     * {@code :4991}). What is already running is not stopped; that is Cancel Ability Tags.
     *
     * <p>On every copy that holds the effect, as Unreal's: a client refuses the ability too, rather than predicting
     * one the server will not start.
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

        @Override
        public void onInhibitionChanged(EffectTarget target, ActiveEffect active, boolean inhibited) {
            target.blockAbilitiesWithTags(tags, !inhibited);
        }

        @Override
        public void onRemoved(EffectTarget target, ActiveEffect active) {
            if (!active.isInhibited()) {
                target.blockAbilitiesWithTags(tags, false);
            }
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
    public record Immunity(List<EffectQuery> queries) implements EffectComponent {
        public static final String KIND = "immunity";

        public Immunity {
            queries = queries == null ? List.of() : List.copyOf(queries);
        }

        /** Immune to what one query of its asset tags names — the commonest shape. */
        public Immunity(GameplayTagQuery query) {
            this(query == null || query.isEmpty() ? List.of() : List.of(EffectQuery.ofEffectTags(query)));
        }

        @Override
        public String kind() {
            return KIND;
        }

        /**
         * Whether this active effect turns away {@code incoming} — Unreal 5.8's {@code ImmunityQueries}
         * ({@code ImmunityGameplayEffectComponent.cpp:63-70}): any query that asks something and answers it. Asset tags
         * are asked of all of them, the effect's own and the ones its application added (Unreal's
         * {@code GetAllAssetTags}, {@code GameplayEffect.cpp:6133-6146}): a poison an attack tagged {@code poison} is
         * still a poison.
         */
        public boolean blocks(EffectSpec incoming) {
            for (EffectQuery query : queries) {
                if (!query.isEmpty() && query.matches(incoming)) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * <b>Effects this one takes off when it lands</b> — Unreal's
     * {@code URemoveOtherGameplayEffectComponent}. A cure, a dispel, a stance that replaces another.
     */
    public record RemoveOtherEffects(List<EffectQuery> queries) implements EffectComponent {
        public static final String KIND = "remove_others";

        public RemoveOtherEffects {
            queries = queries == null ? List.of() : List.copyOf(queries);
        }

        /** Takes off what one query of their asset tags names — the commonest shape, a cure. */
        public RemoveOtherEffects(GameplayTagQuery query) {
            this(query == null || query.isEmpty() ? List.of() : List.of(EffectQuery.ofEffectTags(query)));
        }

        @Override
        public String kind() {
            return KIND;
        }

        /**
         * Unreal 5.8's {@code RemoveGameplayEffectQueries} ({@code RemoveOtherGameplayEffectComponent.cpp:25-48}): every
         * effect any query that asks something answers comes off, every stack of it.
         *
         * <p>⚠️ On every application: an antidote is usually instant, and would never fire otherwise. And never its own
         * effect: a stance that replaces other stances leaves the stack it just landed on alone — for every query, where
         * Unreal's moves its list of handles to spare into the first query and leaves the rest without it
         * ({@code :45-48}, {@code MoveTemp} in the loop at {@code :46}).
         */
        @Override
        public void onApplied(EffectTarget target, EffectSpec spec) {
            // removal is never predicted (RemoveOtherGameplayEffectComponent.cpp:20)
            if (!target.hasAuthority()) {
                return;
            }
            for (EffectQuery query : queries) {
                if (!query.isEmpty()) {
                    target.removeMatching(query, spec.def().id());
                }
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
     *
     * @param chance 0 for never, 1 for always, at the application's level — Unreal's {@code ChanceToApplyToTarget}, a
     *               scalable float ({@code ChanceToApplyGameplayEffectComponent.h:34}): a stun likelier the stronger
     *               the hit
     */
    public record ChanceToApply(EffectMagnitude chance) implements EffectComponent {
        public static final String KIND = "chance";

        public ChanceToApply {
            chance = chance == null ? EffectMagnitude.constant(1f) : chance;
        }

        /** The same chance at every level. */
        public ChanceToApply(float chance) {
            this(EffectMagnitude.constant(chance));
        }

        @Override
        public String kind() {
            return KIND;
        }

        /** Unreal's test, to the letter: a chance short of one turns away a roll above it ({@code .cpp:26-32}). */
        @Override
        public boolean canApply(EffectTarget target, EffectSpec spec) {
            float at = spec.magnitudeOf(chance, target.attributes());
            return at >= 1f - 1e-8f || target.random() <= at;
        }
    }

    /**
     * <b>More effects, applied with this one and as it comes off</b> — Unreal 5.8's
     * {@code UAdditionalEffectsGameplayEffectComponent} ({@code AdditionalEffectsGameplayEffectComponent.h:47-64}).
     *
     * <p>How a one-line asset becomes a combo: a fire attack that also applies a burn, and a burn
     * that is its own asset with its own duration and stacking; and the "when the freeze wears off, they are slowed for a
     * second, but a freeze broken early shatters" shape, which has no other home.
     *
     * @param onApplicationCopyDataFromOriginalSpec whether what it applies on landing is made from this application —
     *                                              its level, context, Set By Caller numbers and the rest, Unreal's
     *                                              {@code InitializeFromLinkedSpec} — rather than afresh from its
     *                                              context and level ({@code .cpp:47-55})
     * @param onApplication         applied with each application of this one, each when the applier holds its required
     *                              source tags — and, by its removal policy, taken off as this one comes off
     * @param onCompleteAlways      applied as this one comes off, however it ends
     * @param onCompleteNormal      applied as it comes off by running out
     * @param onCompletePrematurely applied as it is taken off before it ran out
     */
    public record AdditionalEffects(boolean onApplicationCopyDataFromOriginalSpec, List<ConditionalEffect> onApplication,
                                    List<String> onCompleteAlways, List<String> onCompleteNormal,
                                    List<String> onCompletePrematurely)
            implements EffectComponent {
        public static final String KIND = "additional_effects";

        public AdditionalEffects {
            onApplication = onApplication == null ? List.of() : List.copyOf(onApplication);
            onCompleteAlways = onCompleteAlways == null ? List.of() : List.copyOf(onCompleteAlways);
            onCompleteNormal = onCompleteNormal == null ? List.of() : List.copyOf(onCompleteNormal);
            onCompletePrematurely = onCompletePrematurely == null ? List.of() : List.copyOf(onCompletePrematurely);
        }

        /** The common shape: these on landing, with no condition, and those however it comes off. */
        public AdditionalEffects(List<String> onApplication, List<String> onCompleteAlways) {
            this(false, onApplication == null ? List.of()
                            : onApplication.stream().map(ConditionalEffect::of).toList(),
                    onCompleteAlways, List.of(), List.of());
        }

        /**
         * What comes on as it comes off — Unreal's {@code OnCompleteNormal} or {@code OnCompletePrematurely} by how it
         * ended, then {@code OnCompleteAlways} ({@code .cpp:99-104}).
         */
        public List<String> onComplete(boolean premature) {
            List<String> byHow = premature ? onCompletePrematurely : onCompleteNormal;
            if (onCompleteAlways.isEmpty()) {
                return byHow;
            }
            List<String> all = new java.util.ArrayList<>(byHow);
            all.addAll(onCompleteAlways);
            return all;
        }

        @Override
        public String kind() {
            return KIND;
        }
    }

    /**
     * <b>Abilities granted while this is on and awake</b> — Unreal's {@code UAbilitiesGameplayEffectComponent}
     * ({@code AbilitiesGameplayEffectComponent.cpp}): a weapon buff that lets you do something new, taken away with the
     * buff as each grant's {@link AbilityGrant#removalPolicy} says.
     *
     * <p>⚠️ The authority's alone, and never for a prediction: a grant is the server's, told to the owner's client
     * with every other grant ({@code :146-155} binds only {@code IsNetAuthority()}). Granted when the effect wakes —
     * arriving awake is waking — and taken back as the policy says when it sleeps or comes off ({@code :33-57},
     * {@code :157-171}); a grant this effect already made is not made twice ({@code :84-88}).
     */
    public record GrantAbilities(List<AbilityGrant> abilities) implements EffectComponent {
        public static final String KIND = "grant_abilities";

        /** What happens to an ability the effect granted, when the effect sleeps or comes off — Unreal's
         * {@code EGameplayEffectGrantedAbilityRemovePolicy} ({@code GameplayAbilitySpec.h:49-57}). */
        public enum RemovalPolicy {
            /** Taken away at once — running, it is ended (Unreal's {@code ClearAbility}). */
            CANCEL_ABILITY_IMMEDIATELY,
            /** Taken away once it is not running, so a cast under way finishes (Unreal's {@code SetRemoveAbilityOnEnd}). */
            REMOVE_ABILITY_ON_END,
            /** Left granted — the effect gave it for good. */
            DO_NOTHING
        }

        /**
         * One ability it grants — Unreal's {@code FGameplayAbilitySpecConfig} ({@code AbilitiesGameplayEffectComponent.h:12-32}).
         *
         * @param ability       the ability
         * @param level         what it is granted at, worked out at the effect's level and taken whole — Unreal's
         *                      {@code LevelScalableFloat}, 1 by default
         * @param inputId       the input it answers to, or {@code -1}
         * @param removalPolicy what becomes of it when the effect sleeps or comes off
         */
        public record AbilityGrant(String ability, EffectMagnitude level, int inputId, RemovalPolicy removalPolicy) {
            public AbilityGrant {
                ability = ability == null ? "" : ability;
                level = level == null ? EffectMagnitude.constant(1f) : level;
                inputId = inputId < 0 ? -1 : inputId;
                removalPolicy = removalPolicy == null ? RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY : removalPolicy;
            }

            /** {@code ability} at level 1, no input, taken away at once — Unreal's defaults. */
            public static AbilityGrant of(String ability) {
                return new AbilityGrant(ability, null, -1, null);
            }
        }

        public GrantAbilities {
            abilities = abilities == null ? List.of() : List.copyOf(abilities);
        }

        @Override
        public String kind() {
            return KIND;
        }

        @Override
        public void onInhibitionChanged(EffectTarget target, ActiveEffect active, boolean inhibited) {
            if (!grants(target, active)) {
                return;
            }
            if (inhibited) {
                takeBack(target, active);
                return;
            }
            for (AbilityGrant grant : abilities) {
                if (grant.ability().isEmpty() || !target.abilitiesGrantedBy(grant.ability(), active).isEmpty()) {
                    continue;   // this effect granted it already — Unreal's check on the ability and the handle
                }
                // ⚠️ Taken whole, as Unreal's (int32) cast is (AbilitiesGameplayEffectComponent.cpp:91)
                int level = (int) grant.level().compute(active.spec().level(), null, target.attributes(),
                        active.spec().callerMagnitudes());
                target.grantAbilityFromEffect(grant.ability(), level, grant.inputId(), active);
            }
        }

        @Override
        public void onRemoved(EffectTarget target, ActiveEffect active) {
            if (grants(target, active)) {
                takeBack(target, active);
            }
        }

        /** The authority's own effect: never a client's copy, never a prediction. */
        private static boolean grants(EffectTarget target, ActiveEffect active) {
            return target.hasAuthority() && !active.isMirror() && !active.isPredicted();
        }

        /** Each grant this effect made, as its ability's policy says — Unreal's {@code RemoveAbilities} ({@code :104-144}). */
        private void takeBack(EffectTarget target, ActiveEffect active) {
            for (AbilityGrant grant : abilities) {
                for (int handle : target.abilitiesGrantedBy(grant.ability(), active)) {
                    switch (grant.removalPolicy()) {
                        case CANCEL_ABILITY_IMMEDIATELY -> target.clearAbility(handle);
                        case REMOVE_ABILITY_ON_END -> target.setRemoveAbilityOnEnd(handle);
                        case DO_NOTHING -> {
                        }
                    }
                }
            }
        }
    }

    /**
     * <b>What to show a player</b> — Unreal's {@code UGameplayEffectUIData} component, and its
     * {@code UGameplayEffectUIData_TextOnly}'s description.
     *
     * <p>Carried rather than acted on, as Unreal's is: a HUD asks what is on a body and reads these off — Get Gameplay
     * Effect UI Data, Unreal's {@code GetGameplayEffectUIData} — which is the only way a buff bar can show the right name
     * and icon for an effect a mod added.
     *
     * @param nameKey        what the effect is called to a player — a lang key, or plain text
     * @param descriptionKey what it does, the same way
     * @param icon           a texture, as a resource location
     */
    @ScriptStruct
    @ScriptClass(threadSafe = true)
    public record UIData(@ScriptProperty String nameKey, @ScriptProperty String descriptionKey,
                         @ScriptProperty String icon) implements EffectComponent {
        public static final String KIND = "ui";

        /** An effect with no UI data says nothing. */
        public static final UIData NONE = new UIData("", "", "");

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
     * <p>Held for as long as the effect is on and awake, on the authority — vanilla's own effects reach the client
     * their own way: given when it wakes, lasting as long as the effect has left (or for good, for one that never runs
     * out) and given again when its clock moves, and taken back when it sleeps or comes off. Several effects holding
     * one vanilla effect share it: vanilla holds the strongest level any of them gives, until the last lets go — see
     * the body's {@code VanillaMobEffectHolds}, which also takes one off an entity that loads back with nothing holding
     * it. On a body with an ability system and on a plain vanilla mob alike. An instant effect gives an instantaneous
     * one (Instant Health) once, and a lasting one nothing: there is no life to hold it for.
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

        @Override
        public void onExecuted(EffectTarget target, EffectSpec spec) {
            // an instant effect's one moment: only an instantaneous vanilla effect has anything to do in it
            if (spec.def().duration() == EffectDuration.INSTANT && target.hasAuthority() && !effectId.isEmpty()) {
                target.addVanillaMobEffect(effectId, amplifier, null);
            }
        }

        @Override
        public void onInhibitionChanged(EffectTarget target, ActiveEffect active, boolean inhibited) {
            if (!holds(target, active)) {
                return;
            }
            if (inhibited) {
                target.removeVanillaMobEffect(effectId, amplifier, active);
            } else {
                target.addVanillaMobEffect(effectId, amplifier, active);
            }
        }

        @Override
        public void onRemoved(EffectTarget target, ActiveEffect active) {
            if (holds(target, active) && !active.isInhibited()) {
                target.removeVanillaMobEffect(effectId, amplifier, active);
            }
        }

        /** The authority's own lasting effect. */
        private boolean holds(EffectTarget target, ActiveEffect active) {
            return !effectId.isEmpty() && target.hasAuthority() && !active.isMirror() && !active.isPredicted();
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
