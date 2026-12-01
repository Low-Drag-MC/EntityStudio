package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The rules an effect can be given — eleven of Unreal's twelve shipped {@code UGameplayEffectComponent}s (all but
 * Custom Can Apply), plus the one Minecraft needs. None of them holds runtime state — see {@link EffectComponent}.
 */
public final class EffectComponents {

    private EffectComponents() {}

    /**
     * Tags this effect has — Unreal's {@code UAssetTagsGameplayEffectComponent}. Not granted to anybody: they describe
     * the effect, for a query like "remove every poison" to match.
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
     * Tags held on the target while this is on them — Unreal's {@code UTargetTagsGameplayEffectComponent}: a stun
     * grants {@code state.stunned}, and every ability blocked by that tag is blocked without knowing the stun exists.
     *
     * <p>Held while the effect is awake — taken off when it goes to sleep or comes off: a dormant stun must not keep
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
        public void onInhibitionChanged(EffectTarget target, ActiveEffect active, boolean inhibited) {
            if (inhibited) {
                target.removeTags(tags); // together, as Unreal's come off
                return;
            }
            for (GameplayTag tag : tags) {
                target.addTag(tag, 1); // a tag at a time, as Unreal's go on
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
     * What the target must and must not have — Unreal's {@code UTargetTagRequirementsGameplayEffectComponent}, three
     * requirements:
     *
     * <ul>
     *   <li>application — checked once. Failing means the effect never applies.</li>
     *   <li>ongoing — checked again as its tags come and go. Failing means the effect is inhibited, not removed: it
     *       waits, dormant, and comes back when the requirement is met again ("suspended while stunned").</li>
     *   <li>removal — checked again as its tags come and go. Meeting it removes the effect for good ("cured by a
     *       potion").</li>
     * </ul>
     */
    public record TargetTagRequirements(
            GameplayTagRequirements application, GameplayTagRequirements ongoing, GameplayTagQuery removal)
            implements EffectComponent {
        public static final String KIND = "target_tag_requirements";

        @Override
        public String kind() {
            return KIND;
        }

        /**
         * The application requirement met — and, where taking it off is this copy's to do, the removal one not yet met:
         * an effect that would come off as it went on is refused, as by Unreal's {@code CanGameplayEffectApply}.
         */
        @Override
        public boolean canApply(EffectTarget target, EffectSpec spec) {
            return (application == null || application.met(target.ownedTags()))
                    && !(target.hasAuthority() && shouldRemove(target));
        }

        @Override
        public boolean onAdded(EffectTarget target, ActiveEffect active) {
            return ongoing == null || ongoing.met(target.ownedTags());
        }

        /**
         * Whether the target now meets the ongoing requirement — asked again each time one of {@link #listenedTags}
         * comes or goes.
         */
        public boolean ongoingMet(EffectTarget target) {
            return ongoing == null || ongoing.met(target.ownedTags());
        }

        /**
         * The tags whose coming and going it is asked again on — Unreal's binding as the effect goes on
         * ({@code OnActiveGameplayEffectAdded}): every tag of the ongoing requirement, and of the removal one where
         * removing it is this copy's to do ({@code withRemoval}: the authority's).
         */
        public Set<GameplayTag> listenedTags(boolean withRemoval) {
            Set<GameplayTag> tags = new LinkedHashSet<>();
            if (ongoing != null) {
                ongoing.ignore().forEach(tags::add);
                ongoing.require().forEach(tags::add);
                tags.addAll(ongoing.query().tags());
            }
            if (withRemoval && removal != null) {
                tags.addAll(removal.tags());
            }
            return tags;
        }

        /** Whether the target now matches the removal query. */
        public boolean shouldRemove(EffectTarget target) {
            return removal != null && !removal.isEmpty() && removal.matches(target.ownedTags());
        }
    }

    /**
     * Abilities this effect stops from starting — Unreal's
     * {@code UBlockAbilityTagsGameplayEffectComponent}: while the effect is awake, an ability whose asset tags match
     * one of these is refused, as by another ability's Block Abilities With Tag — the same count, the same gate
     * ({@code BlockAbilitiesWithTags} on wake, {@code UnBlock…} on sleep or removal). What is already running is not
     * stopped; that is Cancel Ability Tags.
     *
     * <p>On every copy that holds the effect, as Unreal's: a client refuses the ability too, rather than predicting
     * one the server will not start.
     *
     * <p>Ours: {@code except} lets an ability through that matches it, however it matches {@code tags} — a stun blocks
     * {@code ability.skill} except {@code ability.behavior.usable_while_cc}, so a cleanse stays a skill and still starts
     * (es-builtin-res sheet). Only this effect's block: another effect blocking the same tags without the exception
     * still stops
     * it. Unreal's component has no exception; there every ability lists what blocks it instead.
     *
     * @param tags   abilities matching any of these, each with its parents, may not start
     * @param except unless they match any of these
     */
    public record BlockAbilityTags(GameplayTagContainer tags, GameplayTagContainer except) implements EffectComponent {
        public static final String KIND = "block_abilities";

        public BlockAbilityTags {
            tags = tags == null ? GameplayTagContainer.EMPTY : tags;
            except = except == null ? GameplayTagContainer.EMPTY : except;
        }

        /** A block with no exception — Unreal's. */
        public BlockAbilityTags(GameplayTagContainer tags) {
            this(tags, GameplayTagContainer.EMPTY);
        }

        @Override
        public String kind() {
            return KIND;
        }

        @Override
        public void onInhibitionChanged(EffectTarget target, ActiveEffect active, boolean inhibited) {
            target.blockAbilitiesWithTags(tags, except, !inhibited);
        }

        @Override
        public void onRemoved(EffectTarget target, ActiveEffect active) {
            if (!active.isInhibited()) {
                target.blockAbilitiesWithTags(tags, except, false);
            }
        }
    }

    /**
     * Abilities this effect cancels when it lands — Unreal's {@code cancel} half. Once, on application: "being stunned
     * stops you casting" is {@link BlockAbilityTags}; "being stunned interrupts what you are casting" is this.
     *
     * <p>Ours: {@code except} spares an ability that matches it, as {@link BlockAbilityTags#except} lets one start — a
     * cleanse let through a stun is not then cancelled by the next one. Unreal's {@code CancelAbilities} takes the same
     * pair, with tags and without.
     *
     * @param tags   abilities matching any of these are cancelled
     * @param except unless they match any of these
     */
    public record CancelAbilityTags(GameplayTagContainer tags, GameplayTagContainer except) implements EffectComponent {
        public static final String KIND = "cancel_abilities";

        public CancelAbilityTags {
            tags = tags == null ? GameplayTagContainer.EMPTY : tags;
            except = except == null ? GameplayTagContainer.EMPTY : except;
        }

        /** A cancel with no exception — Unreal's. */
        public CancelAbilityTags(GameplayTagContainer tags) {
            this(tags, GameplayTagContainer.EMPTY);
        }

        @Override
        public String kind() {
            return KIND;
        }

        /** On every application, not only a lasting one: an instant stun still interrupts. */
        @Override
        public void onApplied(EffectTarget target, EffectSpec spec) {
            // the authority's alone, as Unreal's CancelOwnerAbilities is
            if (!tags.isEmpty() && target.hasAuthority()) {
                target.cancelAbilities(tags, except);
            }
        }
    }

    /**
     * Effects this one refuses to let land — Unreal's {@code UImmunityGameplayEffectComponent}. It guards other
     * applications, not itself: "immune to poison for ten seconds" is a ten-second effect with this on it.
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
         * Whether this active effect turns away {@code incoming} — Unreal 5.8's {@code ImmunityQueries}: any query that
         * asks something and answers it. Asset tags are asked of all of them, the effect's own and the ones its
         * application added (Unreal's {@code GetAllAssetTags}): a poison an attack tagged {@code poison} is still a
         * poison.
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
     * Effects this one takes off when it lands — Unreal's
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
         * Unreal 5.8's {@code RemoveGameplayEffectQueries}: every effect any query that asks something answers comes
         * off, every stack of it.
         *
         * <p>On every application: an antidote is usually instant, and would never fire otherwise. And never its own
         * effect: a stance that replaces other stances leaves the stack it just landed on alone — for every query, where
         * Unreal's moves its list of handles to spare into the first query and leaves the rest without it (a
         * {@code MoveTemp} inside its loop over the queries).
         */
        @Override
        public void onApplied(EffectTarget target, EffectSpec spec) {
            // removal is never predicted: Unreal's returns off the authority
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
     * A chance of not applying at all — Unreal's {@code UChanceToApplyGameplayEffectComponent}.
     *
     * <p>Rolled wherever {@code canApply} runs: on the authority, and on a client predicting the
     * application — which rolls its own, as Unreal's does, and whose prediction the server's answer replaces either
     * way.
     *
     * @param chance 0 for never, 1 for always, at the application's level — Unreal's {@code ChanceToApplyToTarget}, a
     *               scalable float: a stun likelier the stronger the hit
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

        /**
         * Unreal's test, to the letter: a chance short of one turns away a roll above it
         * ({@code CanGameplayEffectApply}).
         */
        @Override
        public boolean canApply(EffectTarget target, EffectSpec spec) {
            float at = spec.magnitudeOf(chance, target.attributes());
            return at >= 1f - 1e-8f || target.random() <= at;
        }
    }

    /**
     * Shoves the receiver away from whoever applied it, as the effect lands — ours: an Unreal effect moves no body (a
     * knockback there is an ability's root motion task, or a launch on the mover), and a component is what lets one
     * effect asset do it. The only shove an effect gives: its damage is dealt unshoved ({@code EsDamageSource#is}), so
     * a blow that should push lists this beside its damage. Once per application, whatever the effect's duration; on
     * the authority, as an instant effect only executes there. A body in {@code state.invulnerable}, or one Minecraft
     * keeps from harm, is not moved ({@link EffectTarget#refusesDisplacement}); nor is one in {@code state.super_armor},
     * the rest of the effect landing on it all the same ({@link EffectTarget#knockback}).
     *
     * @param strength how hard, in Minecraft's knockback units (its melee is 0.4) — a parameter ({@code data.knockback}),
     *                 a number, anything a magnitude can be. The receiver's knockback resistance and
     *                 {@code es:vanilla_knockback} apply, as they do to Minecraft's own
     */
    public record Knockback(EffectMagnitude strength) implements EffectComponent {
        public static final String KIND = "knockback";
        /** A knockback given no strength: Minecraft's own melee shove. */
        public static final float DEFAULT_STRENGTH = 0.4f;

        public Knockback {
            strength = strength == null ? EffectMagnitude.constant(DEFAULT_STRENGTH) : strength;
        }

        @Override
        public String kind() {
            return KIND;
        }

        @Override
        public void onApplied(EffectTarget target, EffectSpec spec) {
            if (!target.hasAuthority()) {
                return;
            }
            float amount = spec.magnitudeOf(strength, target.attributes());
            if (amount > 0f) {
                target.knockback(amount, spec);
            }
        }
    }

    /**
     * Throws the receiver straight up, as the effect lands — ours, for the same reason as {@link Knockback}: it lands
     * where it rose from, its own movement held for the flight, a body Minecraft moves lent a mover for it. Once per
     * application, on the authority. The effect does not land at all on a body that would not be moved — see
     * {@link #canApply}. One in {@code state.super_armor} is not thrown either, but the effect lands, its damage with
     * it: the throw is skipped ({@link EffectTarget#knockup}).
     *
     * @param height how high, in blocks — a parameter ({@code data.knockup}), a number, anything a magnitude can be; zero
     *               or less throws nothing
     */
    public record Knockup(EffectMagnitude height) implements EffectComponent {
        public static final String KIND = "knockup";
        /** A knock-up given no height: a blow that lifts, not one that launches. */
        public static final float DEFAULT_HEIGHT = 1.5f;

        public Knockup {
            height = height == null ? EffectMagnitude.constant(DEFAULT_HEIGHT) : height;
        }

        @Override
        public String kind() {
            return KIND;
        }

        /**
         * Not on a body nothing can throw: whatever else the effect gives for the flight — the built-in knock-up's
         * airborne state and its hold on the body's movement — is not held by a body left on the ground.
         */
        @Override
        public boolean canApply(EffectTarget target, EffectSpec spec) {
            return !target.refusesDisplacement();
        }

        @Override
        public void onApplied(EffectTarget target, EffectSpec spec) {
            if (!target.hasAuthority()) {
                return;
            }
            float lift = spec.magnitudeOf(height, target.attributes());
            if (lift > 0f) {
                target.knockup(lift, spec);
            }
        }
    }

    /**
     * More effects, applied with this one and as it comes off — Unreal 5.8's
     * {@code UAdditionalEffectsGameplayEffectComponent}: a fire attack that also applies a burn; "when the freeze wears
     * off they are slowed, but a freeze broken early shatters".
     *
     * @param onApplicationCopyDataFromOriginalSpec whether what it applies on landing is made from this application —
     *                                              its level, context, Set By Caller numbers and the rest, Unreal's
     *                                              {@code InitializeFromLinkedSpec} — rather than afresh from its
     *                                              context and level
     * @param onApplication         applied with each application of this one, each when the applier holds its required
     *                              source tags — and, by its removal policy, taken off as this one comes off
     * @param onCompleteAlways      applied as this one comes off, however it ends
     * @param onCompleteNormal      applied as it comes off by running out
     * @param onCompletePrematurely applied as it is taken off before it ran out
     */
    public record AdditionalEffects(
            boolean onApplicationCopyDataFromOriginalSpec,
            List<ConditionalEffect> onApplication,
            List<String> onCompleteAlways,
            List<String> onCompleteNormal,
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
            this(
                    false,
                    onApplication == null
                            ? List.of()
                            : onApplication.stream().map(ConditionalEffect::of).toList(),
                    onCompleteAlways,
                    List.of(),
                    List.of());
        }

        /**
         * What comes on as it comes off — Unreal's {@code OnCompleteNormal} or {@code OnCompletePrematurely} by how it
         * ended, then {@code OnCompleteAlways}.
         */
        public List<String> onComplete(boolean premature) {
            List<String> byHow = premature ? onCompletePrematurely : onCompleteNormal;
            if (onCompleteAlways.isEmpty()) {
                return byHow;
            }
            List<String> all = new ArrayList<>(byHow);
            all.addAll(onCompleteAlways);
            return all;
        }

        @Override
        public String kind() {
            return KIND;
        }
    }

    /**
     * Abilities granted while this is on and awake — Unreal's {@code UAbilitiesGameplayEffectComponent}: a weapon buff
     * that lets you do something new, taken away with the buff as each grant's {@link AbilityGrant#removalPolicy} says.
     *
     * <p>The authority's alone, and never for a prediction: a grant is the server's, told to the owner's client with
     * every other grant (Unreal's {@code OnActiveGameplayEffectAdded} binds only {@code IsNetAuthority()}). Granted
     * when the effect wakes — arriving awake is waking — and taken back as the policy says when it sleeps or comes off
     * ({@code OnInhibitionChanged}, {@code OnActiveGameplayEffectRemoved}); a grant this effect already made is not
     * made twice ({@code GrantAbilities}).
     */
    public record GrantAbilities(List<AbilityGrant> abilities) implements EffectComponent {
        public static final String KIND = "grant_abilities";

        /**
         * What happens to an ability the effect granted, when the effect sleeps or comes off — Unreal's
         * {@code EGameplayEffectGrantedAbilityRemovePolicy}.
         */
        public enum RemovalPolicy {
            /** Taken away at once — running, it is ended (Unreal's {@code ClearAbility}). */
            CANCEL_ABILITY_IMMEDIATELY,
            /** Taken away once it is not running, so a cast under way finishes (Unreal's {@code SetRemoveAbilityOnEnd}). */
            REMOVE_ABILITY_ON_END,
            /** Left granted — the effect gave it for good. */
            DO_NOTHING
        }

        /**
         * One ability it grants — Unreal's {@code FGameplayAbilitySpecConfig}.
         *
         * @param ability       the ability
         * @param level         what it is granted at, worked out at the effect's level and taken whole — Unreal's
         *                      {@code LevelScalableFloat}, 1 by default
         * @param inputId       the input id it answers to, or {@code -1}
         * @param inputTags     the input tags it answers to — an input action carrying one presses it, as an ability
         *                      set's row's do
         * @param removalPolicy what becomes of it when the effect sleeps or comes off
         * @implNote The input tags are ours: Unreal's {@code FGameplayAbilitySpecConfig} binds by input id alone; ours
         *           binds keys by tag, so an effect without them could grant an ability no key reaches.
         */
        public record AbilityGrant(
                String ability,
                EffectMagnitude level,
                int inputId,
                GameplayTagContainer inputTags,
                RemovalPolicy removalPolicy) {
            public AbilityGrant {
                ability = ability == null ? "" : ability;
                level = level == null ? EffectMagnitude.constant(1f) : level;
                inputId = inputId < 0 ? -1 : inputId;
                inputTags = inputTags == null ? new GameplayTagContainer() : inputTags.copy();
                removalPolicy = removalPolicy == null ? RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY : removalPolicy;
            }

            /** One answering to no input tag. */
            public AbilityGrant(String ability, EffectMagnitude level, int inputId, RemovalPolicy removalPolicy) {
                this(ability, level, inputId, null, removalPolicy);
            }

            /** {@code ability} at level 1, no input, taken away at once — Unreal's defaults. */
            public static AbilityGrant of(String ability) {
                return new AbilityGrant(ability, null, -1, null, null);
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
                if (grant.ability().isEmpty()
                        || !target.abilitiesGrantedBy(grant.ability(), active).isEmpty()) {
                    continue; // this effect granted it already — Unreal's check on the ability and the handle
                }
                // taken whole, as Unreal's (int32) cast in GrantAbilities is
                int level = (int) grant.level()
                        .compute(
                                active.spec().level(),
                                null,
                                target.attributes(),
                                active.spec().callerMagnitudes());
                target.grantAbilityFromEffect(grant.ability(), level, grant.inputId(), grant.inputTags(), active);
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

        /** Each grant this effect made, as its ability's policy says — Unreal's {@code RemoveAbilities}. */
        private void takeBack(EffectTarget target, ActiveEffect active) {
            for (AbilityGrant grant : abilities) {
                for (int handle : target.abilitiesGrantedBy(grant.ability(), active)) {
                    switch (grant.removalPolicy()) {
                        case CANCEL_ABILITY_IMMEDIATELY -> target.clearAbility(handle);
                        case REMOVE_ABILITY_ON_END -> target.setRemoveAbilityOnEnd(handle);
                        case DO_NOTHING -> {}
                    }
                }
            }
        }
    }

    /**
     * What to show a player about an effect: its name, what it does and its icon.
     *
     * <p>Carried rather than acted on: a HUD asks what is on a body and reads these off — Get Gameplay Effect UI Data —
     * which is the only way a buff bar can show the right name and icon for an effect a mod added.
     *
     * @param nameKey        what the effect is called to a player — a lang key, or plain text
     * @param descriptionKey what it does, the same way
     * @param icon           a texture, as a resource location
     * @implNote Unreal's {@code UGameplayEffectUIData} component, and its {@code UGameplayEffectUIData_TextOnly}'s
     *           description; carried rather than acted on, as Unreal's is ({@code GetGameplayEffectUIData}).
     */
    @ScriptStruct
    @ScriptClass(threadSafe = true)
    public record UIData(
            @ScriptProperty String nameKey, @ScriptProperty String descriptionKey, @ScriptProperty String icon)
            implements EffectComponent {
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
     * Ours, which Unreal has no need of: a vanilla potion effect alongside, so that what goes through vanilla's own
     * {@code MobEffectInstance} — particles, the milk bucket, other mods' checks — agrees with the effect.
     *
     * <p>Held for as long as the effect is on and awake, on the authority — vanilla's own effects reach the client
     * their own way: given when it wakes, lasting as long as the effect has left (or for good, for one that never runs
     * out) and given again when its clock moves, and taken back when it sleeps or comes off. Several effects holding
     * one vanilla effect share it: vanilla holds the strongest level any of them gives, until the last lets go — see
     * the body's {@code VanillaMobEffectHolds}, which also takes one off an entity that loads back with nothing holding
     * it. An instant effect gives an instantaneous one (Instant Health) once, and a lasting one nothing.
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

    /**
     * Ours: the Minecraft damage type the effect's damage is dealt as, every time it lands — an instant hit, each bite of
     * a periodic one. Without it, the damage is dealt as its instigator's own kind (a player's or a mob's attack), so
     * whether armour or fire resistance applies would depend on who applied it. The type's tags decide what Minecraft
     * does with the hit: {@code minecraft:bypasses_armor}, {@code minecraft:is_fire} (fire resistance refuses it), the
     * death message. Read where the damage is dealt ({@code EsDamage.effectSource}); the instigator stays the attacker,
     * for the kill credit.
     *
     * @param damageType a registered damage type id, {@code es:burning}; one that is not registered falls back to the
     *     instigator's kind
     */
    public record DamageType(String damageType) implements EffectComponent {
        public static final String KIND = "damage_type";

        public DamageType {
            damageType = damageType == null ? "" : damageType;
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
