package com.lowdragmc.entitystudio.core.effects;

import org.jetbrains.annotations.Nullable;

/**
 * <b>One rule bolted onto an effect</b> — Unreal's {@code UGameplayEffectComponent}
 * ({@code GameplayEffectComponent.h:32}), which as of 5.3 is how everything that is not a modifier
 * is expressed. Its own header says the monolithic effect is deprecated in favour of these.
 *
 * <p>The shape is worth understanding before the list: an effect is <b>a bag of modifiers and a bag
 * of components</b>. Grants a tag? A component. Refuses to apply while the target is immune? A
 * component. Removes other effects when it lands? A component. Every one of them is a small class
 * with the same six hooks, which is why a game can add a rule nobody thought of without the effect
 * type growing a field.
 *
 * <p>⚠️⚠️ <b>A component holds no runtime state.</b> Unreal's header says it in capitals
 * ({@code :21-24}: "should not contain any runtime manipulated data") for a reason that bites: one
 * component object is shared by every application of that effect on every body in the world. What
 * changes per application lives on {@link ActiveEffect}.
 *
 * <p>The six hooks, in the order they can fire:
 * <ol>
 *   <li>{@link #canApply} — before anything happens. False means the application never occurred.</li>
 *   <li>{@link #onAdded} — it is on. ⚠️ Returning <b>false</b> means "on but <b>inhibited</b>", which
 *       is not the same as removed — see {@link ActiveEffect}.</li>
 *   <li>{@link #onExecuted} — an instant application, or one tick of a periodic one.</li>
 *   <li>{@link #onInhibitionChanged} — it woke, or went to sleep. ⚠️ Including the first time: an effect that
 *       arrives awake is told {@code false} once every component has said so in {@link #onAdded}, as Unreal's is
 *       ({@code SetActiveGameplayEffectInhibit} from {@code GameplayEffect.cpp:4589}); one that arrives dormant is
 *       told nothing until it wakes. So what a component holds for the effect's <i>awake</i> life — a tag, a
 *       blocked ability, a granted one — goes on here and never in {@code onAdded}, which runs before anyone knows
 *       whether it will be awake.</li>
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
     * The effect applied — <b>whatever its duration</b>. Unreal's {@code OnGameplayEffectApplied}.
     *
     * <p>⚠️⚠️ This and {@link #onAdded} are not the same moment, and the difference is the thing
     * that is easy to get wrong: an <b>instant</b> effect never becomes active, so it never gets an
     * {@code onAdded} — it lands and is over. A rule that has to happen on every application (remove
     * other effects, cancel abilities) belongs here; a rule about the effect's <i>life on the body</i>
     * (hold a tag, be inhibited) belongs there. Putting "remove other effects" in {@code onAdded} is
     * an antidote that only works if it is a lasting antidote, which is a bug a test found.
     *
     * <p>⚠️ After the application <b>landed</b> — an instant one executed, a lasting one on, a stack on its effect —
     * as Unreal's comes after its container took it ({@code AbilitySystemComponent.cpp:1165}): one that was refused,
     * a sixth hit a full stack turned away, is never told. {@code spec} is what the effect is made of then (Unreal's
     * {@code OurCopyOfSpec}).
     */
    default void onApplied(EffectTarget target, EffectSpec spec) {
    }

    /**
     * The effect has been added to the body — lasting effects only, since an instant one never is.
     *
     * @return ⚠️ <b>false to inhibit it</b> — it stays on the body, dormant, and its modifiers do
     *         not count. This is how "while stunned, your regeneration is suspended" works without
     *         removing and re-adding the regeneration.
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
     * What a component acts on: whoever has the effect, seen as the three things every component
     * needs and nothing else.
     *
     * <p>⚠️ An interface rather than the component itself, so that {@code core} keeps not knowing
     * what an {@code AbilitySystemComponent} is — the same split every other {@code core} package
     * here has, and what lets all of this be tested without a world.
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

        /** Holds a tag for as long as something is on this body — a grant, a block. */
        void addTag(com.lowdragmc.entitystudio.core.tags.GameplayTag tag, int count);

        void removeTag(com.lowdragmc.entitystudio.core.tags.GameplayTag tag, int count);

        /**
         * Lets go of every one of {@code tags} once, as one change — Unreal's {@code UpdateTagMap(Container, -1)}
         * ({@code GameplayEffect.cpp:4971}), whose listeners are told once all of them are off; one at a time here.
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
         * What {@code context}'s instigator holds <b>now</b> — Unreal's {@code FGameplayEffectContext::GetOwnedGameplayTags}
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
         * <b>Health goes down by this much</b> — the number an execution worked out, handed to
         * whoever knows what health <i>is</i> for this body.
         *
         * <h2>⚠️⚠️⚠️ Why this is a question and not a subtraction</h2>
         *
         * <p>Because for a {@code LivingEntity} <b>Minecraft owns the health</b>, not us. Writing
         * {@code es:health} directly gives a number that is not the player's health bar: no death,
         * no death message, no aggro, no armour, no absorption, no invulnerability frames, no
         * enchantments — and a creative player takes it anyway. That was the state of this layer
         * through M1–M3a, and the gameplay example's "20 → 19 → 18 → 17" was moving a number nobody
         * else could see.
         *
         * <p>So the effect layer stops at "this hit is worth 3" and the body decides: an ability
         * system on a {@code LivingEntity} routes it through {@code hurt()} with the attacker's
         * damage source, so all of the above happens; anything else moves {@code es:health} and that
         * <i>is</i> its health.
         *
         * <p>⚠️ The default is the old behaviour, and deliberately: a body in a unit test has no
         * world and no entity, and the whole effect layer stays testable in milliseconds because of
         * it.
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
         * <b>How far this hit shoves</b> — see {@link
         * com.lowdragmc.entitystudio.core.attributes.AttributeSets#KNOCKBACK}.
         *
         * <p>⚠️⚠️ <b>It replaces Minecraft's, it does not add to it</b>, which is why it arrives
         * before the damage does: {@code hurt()} applies vanilla's own on the way through, so the
         * body has to already know the author has an opinion. A target with no world does nothing
         * with it — there is nothing to shove.
         *
         * @param amount in Minecraft's knockback units; its melee is 0.4, and 0 means "do not move
         *               them", which is a thing an author must be able to say
         */
        default void knockback(float amount, EffectSpec spec) {
        }

        /**
         * <b>The meta pass is over.</b> Called once after every meta attribute of one execution has
         * been consumed, whether any of them were set or not.
         *
         * <p>⚠️ Its own method because {@link #knockback} has to take effect <i>across</i> the
         * damage that follows it — the body holds "the author said what the shove is" for the rest
         * of the pass so that {@code hurt()}'s own knockback can be refused, and something has to
         * put that down again. Leaving it set would silently suppress the next unrelated shove.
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
         * <b>An effect writing an attribute's base directly</b> — a plain modifier, not a damage
         * event.
         *
         * <h2>⚠️⚠️⚠️ Why a body gets a say in this at all</h2>
         *
         * <p>Because for a {@code LivingEntity}, {@code es:health} is a <b>view of Minecraft's health
         * bar</b>, and a view cannot be written to. An effect that set the base straight into the
         * container moved a number that is brought back in line with the body on the very next tick
         * — so a {@code −1 health} buff did nothing at all, silently, on exactly the bodies that
         * matter.
         *
         * <p>⚠️ And the answer is {@code setHealth}, <b>not</b> {@code hurt}. This is the distinction
         * Unreal draws and it is worth being exact about: a gameplay effect modifying the Health
         * attribute just changes the number — no damage source, no attacker, no red flash, no aggro,
         * no interrupted meal. Damage is the <i>other</i> path, the meta attribute one, which exists
         * precisely so that "a number changed" and "something hit me" are different events.
         */
        default void writeBase(String attributeId, float value) {
            attributes().setBase(attributeId, value);
        }
    }
}
