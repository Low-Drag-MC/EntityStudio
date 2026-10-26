package com.lowdragmc.entitystudio.core.effects;

import org.jetbrains.annotations.Nullable;

/**
 * One rule bolted onto an effect — Unreal's {@code UGameplayEffectComponent} ({@code GameplayEffectComponent.h:32}),
 * which as of 5.3 is how everything that is not a modifier is expressed. An effect is a bag of modifiers and a bag of
 * components, so a game can add a rule without the effect type growing a field.
 *
 * <p>⚠️ A component holds no runtime state ({@code :21-24}: "should not contain any runtime manipulated data"): one
 * component object is shared by every application of that effect on every body. What changes per application lives
 * on {@link ActiveEffect}.
 *
 * <p>The six hooks, in the order they can fire:
 * <ol>
 *   <li>{@link #canApply} — before anything happens. False means the application never occurred.</li>
 *   <li>{@link #onAdded} — it is on. Returning false means "on but inhibited", not removed — see
 *       {@link ActiveEffect}.</li>
 *   <li>{@link #onExecuted} — an instant application, or one tick of a periodic one.</li>
 *   <li>{@link #onInhibitionChanged} — it woke, or went to sleep. ⚠️ Including the first time: an effect that
 *       arrives awake is told {@code false} once every component has said so in {@link #onAdded}, as Unreal's is
 *       ({@code SetActiveGameplayEffectInhibit} from {@code GameplayEffect.cpp:4589}); one that arrives dormant is
 *       told nothing until it wakes. So what a component holds for the effect's awake life — a tag, a blocked
 *       ability, a granted one — goes on here, never in {@code onAdded}.</li>
 *   <li>{@link #onApplied} — the application landed, whatever its duration: after an instant one executed, a lasting
 *       one went on, a stack landed — and never for one that was refused.</li>
 *   <li>{@link #onRemoved} — it is off, for any reason.</li>
 * </ol>
 */
public interface EffectComponent {

    /** What kind it is, for the asset and for a debug line. */
    String kind();

    /**
     * Whether this rule lets the effect apply at all.
     *
     * @param target whoever would receive it
     * @param spec   the application being prepared
     * @return false to refuse the whole application
     */
    default boolean canApply(EffectTarget target, EffectSpec spec) {
        return true;
    }

    /**
     * The effect applied — whatever its duration. Unreal's {@code OnGameplayEffectApplied}.
     *
     * <p>⚠️ Not the same moment as {@link #onAdded}: an instant effect never becomes active, so it never gets an
     * {@code onAdded}. A rule for every application (remove other effects, cancel abilities) belongs here; a rule
     * about the effect's life on the body (hold a tag, be inhibited) belongs there.
     *
     * <p>After the application landed — an instant one executed, a lasting one on, a stack on its effect — as Unreal's
     * comes after its container took it ({@code AbilitySystemComponent.cpp:1165}): one that was refused, a sixth hit a
     * full stack turned away, is never told. {@code spec} is what the effect is made of then (Unreal's
     * {@code OurCopyOfSpec}).
     */
    default void onApplied(EffectTarget target, EffectSpec spec) {
    }

    /**
     * The effect has been added to the body — lasting effects only, since an instant one never is.
     *
     * @return false to inhibit it — it stays on the body, dormant, and its modifiers do not count ("while stunned,
     *         your regeneration is suspended")
     */
    default boolean onAdded(EffectTarget target, ActiveEffect active) {
        return true;
    }

    /** An instant application, or one tick of a periodic effect. */
    default void onExecuted(EffectTarget target, EffectSpec spec) {
    }

    /**
     * It went to sleep, or woke — and, with {@code false}, it arrived awake: see the class note. What a component holds
     * for the effect's awake life goes on with {@code false} and comes off with {@code true} or in {@link #onRemoved}.
     */
    default void onInhibitionChanged(EffectTarget target, ActiveEffect active, boolean inhibited) {
    }

    /** It is off — expired, removed, or its owner is going away. */
    default void onRemoved(EffectTarget target, ActiveEffect active) {
    }

    /**
     * What a component acts on: whoever has the effect. An interface so that {@code core} does not know what an
     * {@code AbilitySystemComponent} is, and all of this can be tested without a world.
     */
    interface EffectTarget {

        /**
         * Whether this is the copy that decides — Unreal's {@code OwnerIsNetAuthority}. A client runs the components
         * too, for what it holds as a copy or a prediction, and what only the authority may do (cancel abilities,
         * remove other effects, apply what a removal brings) asks this first.
         */
        default boolean hasAuthority() {
            return true;
        }

        /** The numbers. */
        com.lowdragmc.entitystudio.core.attributes.AttributeContainer attributes();

        /** What this body owns right now, for a tag requirement to ask. */
        com.lowdragmc.entitystudio.core.tags.GameplayTagContainer ownedTags();

        /**
         * Hears {@code tag} come or go on this body — Unreal's {@code RegisterGameplayTagEvent(Tag, NewOrRemoved)}:
         * {@code changed} told each time its count, its children's included, goes from nothing or to nothing, until the
         * returned handle is run. What a tag requirement is asked again on, as its tags move
         * ({@code TargetTagRequirementsGameplayEffectComponent.cpp:88-97, 120-151}).
         */
        Runnable onTagNewOrRemoved(com.lowdragmc.entitystudio.core.tags.GameplayTag tag, Runnable changed);

        /** Holds a tag for as long as something is on this body — a grant, a block. */
        void addTag(com.lowdragmc.entitystudio.core.tags.GameplayTag tag, int count);

        void removeTag(com.lowdragmc.entitystudio.core.tags.GameplayTag tag, int count);

        /**
         * Lets go of every one of {@code tags} once, as one change — Unreal's {@code UpdateTagMap(Container, -1)}
         * ({@code GameplayEffect.cpp:4971}), whose listeners are told once all of them are off. One at a time here; a
         * body that has listeners tells them once, after the last.
         */
        default void removeTags(com.lowdragmc.entitystudio.core.tags.GameplayTagContainer tags) {
            for (com.lowdragmc.entitystudio.core.tags.GameplayTag tag : tags) {
                removeTag(tag, 1);
            }
        }

        /**
         * Holds one of an effect's cue tags while it is awake — Unreal's {@code UpdateTagMap(…, None)}
         * ({@code GameplayEffect.cpp:4724}): counted on each copy from what that copy holds, never told to anybody.
         */
        default void addCueTag(com.lowdragmc.entitystudio.core.tags.GameplayTag tag) {
            addTag(tag, 1);
        }

        default void removeCueTag(com.lowdragmc.entitystudio.core.tags.GameplayTag tag) {
            removeTag(tag, 1);
        }

        /** One cue's tags let go of together ({@code GameplayEffect.cpp:5040}), as {@link #removeTags}. */
        default void removeCueTags(com.lowdragmc.entitystudio.core.tags.GameplayTagContainer tags) {
            for (com.lowdragmc.entitystudio.core.tags.GameplayTag tag : tags) {
                removeCueTag(tag);
            }
        }

        /** Applies another effect to this body — what Additional Effects and overflow need. */
        boolean apply(EffectSpec spec);

        /**
         * Takes off every active effect matching the query — but none of the effect {@code sparedId} names, which is
         * the one doing the removing: Unreal's Remove Other Effects never takes off its own
         * ({@code RemoveOtherGameplayEffectComponent.cpp:25-48}, the handles of its own definition ignored).
         *
         * @param sparedId the effect whose instances stay, or null for none
         * @return how many went
         */
        int removeMatching(EffectQuery query, @Nullable String sparedId);

        /** Cancels every running ability whose asset tags match — what Cancel Ability Tags needs. */
        int cancelAbilities(com.lowdragmc.entitystudio.core.tags.GameplayTagContainer tags);

        /**
         * Stops abilities whose asset tags match from starting — or, with {@code block} false, takes one such stop back
         * — Unreal's {@code BlockAbilitiesWithTags} / {@code UnBlockAbilitiesWithTags}, counted, what Block Ability
         * Tags holds while its effect is awake.
         */
        default void blockAbilitiesWithTags(com.lowdragmc.entitystudio.core.tags.GameplayTagContainer tags, boolean block) {
        }

        /**
         * Grants an ability because an effect is on — Unreal's {@code GiveAbility} of a spec whose
         * {@code GameplayEffectHandle} is the effect's ({@code AbilitiesGameplayEffectComponent.cpp:60-100}).
         *
         * @param abilityRef the ability
         * @param level      what it is granted at
         * @param inputId    what it answers to, or {@code -1}
         * @param source     the effect granting it
         * @return the grant's handle, or {@code 0} when nothing was granted
         */
        default int grantAbilityFromEffect(String abilityRef, int level, int inputId, ActiveEffect source) {
            return 0;
        }

        /**
         * The grants of {@code abilityRef} that {@code source} made and that are still on the body, by handle — Unreal's
         * {@code FindAbilitySpecsFromGEHandle}, narrowed to one ability: what it looks for before granting again
         * ({@code AbilitiesGameplayEffectComponent.cpp:84-88}) and what a removal policy is applied to.
         */
        default java.util.List<Integer> abilitiesGrantedBy(String abilityRef, ActiveEffect source) {
            return java.util.List.of();
        }

        /** Takes a grant back now, ending it if it runs — Unreal's {@code ClearAbility}. */
        default void clearAbility(int handle) {
        }

        /** Takes a grant back once it is no longer running — Unreal's {@code SetRemoveAbilityOnEnd}. */
        default void setRemoveAbilityOnEnd(int handle) {
        }

        /**
         * Gives this body a vanilla potion effect beside a gameplay effect — what Apply Vanilla Mob Effect holds.
         *
         * @param source the gameplay effect it lasts as long as — or null for an instant one's single moment
         */
        default void addVanillaMobEffect(String effectId, int amplifier, @Nullable ActiveEffect source) {
        }

        /** Takes back the vanilla potion effect {@link #addVanillaMobEffect} gave for {@code source}, if it is still that one. */
        default void removeVanillaMobEffect(String effectId, int amplifier, ActiveEffect source) {
        }

        /** A random number in {@code [0,1)} — so a chance-to-apply is testable. */
        float random();

        /** The active effect list, for Immunity and Remove Other Effects to look through. */
        java.util.List<ActiveEffect> active();

        /** Where this is, for a component that needs a world. Null outside one. */
        @Nullable
        default net.minecraft.world.level.Level level() {
            return null;
        }

        /**
         * What {@code context}'s instigator holds now — Unreal's {@code FGameplayEffectContext::GetOwnedGameplayTags}
         * ({@code GameplayEffectTypes.cpp:391-402}), which every spec it makes reads again as it is made
         * ({@code RecaptureSourceActorTags}, {@code GameplayEffect.cpp:1859-1863}): an effect a removal brings long after
         * the application sees the applier as it is then. Empty when the instigator is gone or holds no tags; null when
         * the context names nobody or this body cannot look anyone up, and what the spec it came from captured stands.
         */
        @Nullable
        default com.lowdragmc.entitystudio.core.tags.GameplayTagContainer instigatorTags(EffectContext context) {
            return null;
        }

        /**
         * Health goes down by this much — the number an execution worked out, handed to whoever knows what health is
         * for this body.
         *
         * <p>⚠️ A question, not a subtraction: for a {@code LivingEntity} Minecraft owns the health. Writing
         * {@code es:health} directly skips death, aggro, armour, absorption, invulnerability frames and enchantments,
         * and hits a creative player anyway. An ability system on a {@code LivingEntity} routes it through
         * {@code hurt()} with the attacker's damage source; anything else moves {@code es:health}, which is its health.
         * The default does that, so a body in a unit test needs no world.
         *
         * @param amount how much, always positive
         * @param spec   what is doing it — for the attacker, which a damage source needs
         */
        default void damage(float amount, EffectSpec spec) {
            moveHealth(-amount);
        }

        /** The same, upwards. @param amount how much, always positive */
        default void heal(float amount, EffectSpec spec) {
            moveHealth(amount);
        }

        /**
         * How far this hit shoves — see {@link
         * com.lowdragmc.entitystudio.core.attributes.AttributeSets#KNOCKBACK}.
         *
         * <p>⚠️ It replaces Minecraft's, it does not add to it, which is why it arrives before the damage:
         * {@code hurt()} applies vanilla's own on the way through, so the body has to already know the author has an
         * opinion. A target with no world does nothing with it.
         *
         * @param amount in Minecraft's knockback units; its melee is 0.4, and 0 means "do not move them"
         */
        default void knockback(float amount, EffectSpec spec) {
        }

        /**
         * The meta pass is over — called once after every meta attribute of one execution has been consumed, set or
         * not.
         *
         * <p>⚠️ The body holds "the author said what the shove is" ({@link #knockback}) across the damage that
         * follows, so that {@code hurt()}'s own knockback can be refused; this puts it down again. Left set, it would
         * suppress the next unrelated shove.
         */
        default void finishMetaPass() {
        }

        /** What {@link #damage} and {@link #heal} come to when nothing knows better. */
        private void moveHealth(float delta) {
            String id = com.lowdragmc.entitystudio.core.attributes.AttributeSets.HEALTH;
            if (attributes().has(id)) {
                writeBase(id, attributes().base(id) + delta);
            }
        }

        /**
         * An effect writing an attribute's base directly — a plain modifier, not a damage event.
         *
         * <p>⚠️ For a {@code LivingEntity}, {@code es:health} is a view of Minecraft's health bar: a base set straight
         * into the container is brought back in line with the body on the next tick. The body answers with
         * {@code setHealth}, not {@code hurt}: as in Unreal, a gameplay effect modifying Health just changes the
         * number — no damage source, no attacker, no red flash, no aggro. Damage is the meta attribute path.
         */
        default void writeBase(String attributeId, float value) {
            attributes().setBase(attributeId, value);
        }
    }
}
