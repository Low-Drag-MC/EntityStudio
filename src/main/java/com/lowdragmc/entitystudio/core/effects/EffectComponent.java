package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.Subscription;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * One rule bolted onto an effect — Unreal's {@code UGameplayEffectComponent}, which as of 5.3 is how everything that
 * is not a modifier is expressed. An effect is a bag of modifiers and a bag of components, so a game can add a rule
 * without the effect type growing a field.
 *
 * <p>A component holds no runtime state (Unreal's: "should not contain any runtime manipulated data"): one component
 * object is shared by every application of that effect on every body. What changes per application lives on
 * {@link ActiveEffect}.
 *
 * <p>The six hooks, in the order they can fire:
 * <ol>
 *   <li>{@link #canApply} — before anything happens. False means the application never occurred.</li>
 *   <li>{@link #onAdded} — it is on. Returning false means "on but inhibited", not removed — see
 *       {@link ActiveEffect}.</li>
 *   <li>{@link #onExecuted} — an instant application, or one tick of a periodic one.</li>
 *   <li>{@link #onInhibitionChanged} — it woke, or went to sleep. Including the first time: an effect that arrives
 *       awake is told {@code false} once every component has said so in {@link #onAdded}, as Unreal's is
 *       ({@code SetActiveGameplayEffectInhibit} from {@code InternalOnActiveGameplayEffectAdded}); one that arrives
 *       dormant is told nothing until it wakes. So what a component holds for the effect's awake life — a tag, a
 *       blocked ability, a granted one — goes on here, never in {@code onAdded}.</li>
 *   <li>{@link #onApplied} — the application landed, whatever its duration: after an instant one executed, a lasting
 *       one went on, a stack landed — and never for one that was refused.</li>
 *   <li>{@link #onRemoved} — it is off, the body still there.</li>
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
     * <p>Not the same moment as {@link #onAdded}: an instant effect never becomes active, so it never gets an
     * {@code onAdded}. A rule for every application (remove other effects, cancel abilities) belongs here; a rule
     * about the effect's life on the body (hold a tag, be inhibited) belongs there.
     *
     * <p>After the application landed — an instant one executed, a lasting one on, a stack on its effect — as Unreal's
     * comes after its container took it ({@code ApplyGameplayEffectSpecToSelf}): one that was refused, a sixth hit a
     * full stack turned away, is never told. {@code spec} is what the effect is made of then (Unreal's
     * {@code OurCopyOfSpec}).
     */
    default void onApplied(EffectTarget target, EffectSpec spec) {}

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
    default void onExecuted(EffectTarget target, EffectSpec spec) {}

    /**
     * It went to sleep, or woke — and, with {@code false}, it arrived awake: see the class note. What a component holds
     * for the effect's awake life goes on with {@code false} and comes off with {@code true} or in {@link #onRemoved}.
     */
    default void onInhibitionChanged(EffectTarget target, ActiveEffect active, boolean inhibited) {}

    /**
     * It is off — expired or removed. Not told when the body itself goes (killed and gone, unloaded, logged out), as
     * Unreal does not when an actor is destroyed: what a component put anywhere but on the body has to end by itself.
     */
    default void onRemoved(EffectTarget target, ActiveEffect active) {}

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
        AttributeContainer attributes();

        /** What this body owns right now, for a tag requirement to ask. */
        GameplayTagContainer ownedTags();

        /**
         * Hears {@code tag} come or go on this body — Unreal's {@code RegisterGameplayTagEvent(Tag, NewOrRemoved)}:
         * {@code changed} told each time its count, its children's included, goes from nothing or to nothing, until the
         * returned handle is run. What a tag requirement is asked again on, as its tags move.
         */
        Subscription onTagNewOrRemoved(GameplayTag tag, Runnable changed);

        /** Holds a tag for as long as something is on this body — a grant, a block. */
        void addTag(GameplayTag tag, int count);

        void removeTag(GameplayTag tag, int count);

        /**
         * Lets go of every one of {@code tags} once, as one change — Unreal's {@code UpdateTagMap(Container, -1)},
         * whose listeners are told once all of them are off. One at a time here; a body that has listeners tells them
         * once, after the last.
         */
        default void removeTags(GameplayTagContainer tags) {
            for (GameplayTag tag : tags) {
                removeTag(tag, 1);
            }
        }

        /**
         * Holds one of an effect's cue tags while it is awake — Unreal's {@code UpdateTagMap(…, None)}: counted on each
         * copy from what that copy holds, never told to anybody.
         */
        default void addCueTag(GameplayTag tag) {
            addTag(tag, 1);
        }

        default void removeCueTag(GameplayTag tag) {
            removeTag(tag, 1);
        }

        /** One cue's tags let go of together, as {@link #removeTags}. */
        default void removeCueTags(GameplayTagContainer tags) {
            for (GameplayTag tag : tags) {
                removeCueTag(tag);
            }
        }

        /**
         * Applies another effect to this body, from inside the application of one — what additional, conditional and
         * overflow effects land by. Not always in the container that asks: one made for a single hit keeps nothing.
         *
         * @param sourceId as {@link ActiveEffects#apply}'s
         * @return whether it landed
         */
        boolean apply(EffectSpec spec, int sourceId);

        /**
         * Takes off every active effect matching the query — but none of the effect {@code sparedId} names, which is
         * the one doing the removing: Unreal's Remove Other Effects never takes off its own (the handles of its own
         * definition ignored).
         *
         * @param sparedId the effect whose instances stay, or null for none
         * @return how many went
         */
        int removeMatching(EffectQuery query, @Nullable String sparedId);

        /**
         * Cancels every running ability whose asset tags match {@code tags} and none of {@code except} — what Cancel
         * Ability Tags needs.
         */
        int cancelAbilities(GameplayTagContainer tags, GameplayTagContainer except);

        /**
         * Stops abilities whose asset tags match from starting — or, with {@code block} false, takes one such stop back
         * — Unreal's {@code BlockAbilitiesWithTags} / {@code UnBlockAbilitiesWithTags}, counted, what Block Ability
         * Tags holds while its effect is awake. An ability matching {@code except} is not stopped by this one.
         */
        default void blockAbilitiesWithTags(GameplayTagContainer tags, GameplayTagContainer except, boolean block) {}

        /**
         * Grants an ability because an effect is on — Unreal's {@code GiveAbility} of a spec whose
         * {@code GameplayEffectHandle} is the effect's (the Abilities component's {@code GrantAbilities}).
         *
         * @param abilityRef the ability
         * @param level      what it is granted at
         * @param inputId    the input id it answers to, or {@code -1}
         * @param inputTags  the input tags it answers to
         * @param source     the effect granting it
         * @return the grant's handle, or {@code 0} when nothing was granted
         */
        default int grantAbilityFromEffect(
                String abilityRef, int level, int inputId, GameplayTagContainer inputTags, ActiveEffect source) {
            return 0;
        }

        /**
         * The grants of {@code abilityRef} that {@code source} made and that are still on the body, by handle — Unreal's
         * {@code FindAbilitySpecsFromGEHandle}, narrowed to one ability: what it looks for before granting again and
         * what a removal policy is applied to.
         */
        default List<Integer> abilitiesGrantedBy(String abilityRef, ActiveEffect source) {
            return List.of();
        }

        /** Takes a grant back now, ending it if it runs — Unreal's {@code ClearAbility}. */
        default void clearAbility(int handle) {}

        /** Takes a grant back once it is no longer running — Unreal's {@code SetRemoveAbilityOnEnd}. */
        default void setRemoveAbilityOnEnd(int handle) {}

        /**
         * Gives this body a vanilla potion effect beside a gameplay effect — what Apply Vanilla Mob Effect holds.
         *
         * @param source the gameplay effect it lasts as long as — or null for an instant one's single moment
         */
        default void addVanillaMobEffect(String effectId, int amplifier, @Nullable ActiveEffect source) {}

        /** Takes back the vanilla potion effect {@link #addVanillaMobEffect} gave for {@code source}, if it is still that one. */
        default void removeVanillaMobEffect(String effectId, int amplifier, ActiveEffect source) {}

        /**
         * Whose numbers these are, for a rule that does something to it no attribute and no tag says (sets it alight,
         * turns it round). Null outside a level.
         */
        @Nullable
        default Entity body() {
            return null;
        }

        /** A random number in {@code [0,1)} — so a chance-to-apply is testable. */
        float random();

        /** The active effect list, for Immunity and Remove Other Effects to look through. */
        List<ActiveEffect> active();

        /** Where this is, for a component that needs a world. Null outside one. */
        @Nullable
        default Level level() {
            return null;
        }

        /**
         * What {@code context}'s instigator holds now — Unreal's {@code FGameplayEffectContext::GetOwnedGameplayTags},
         * which every spec it makes reads again as it is made ({@code RecaptureSourceActorTags}): an effect a removal
         * brings long after the application sees the applier as it is then. Empty when the instigator is gone or holds
         * no tags; null when the context names nobody or this body cannot look anyone up, and what the spec it came
         * from captured stands.
         */
        @Nullable
        default GameplayTagContainer instigatorTags(EffectContext context) {
            return null;
        }

        /**
         * Health goes down by this much — the number an execution worked out, handed to whoever knows what health is
         * for this body.
         *
         * <p>A question, not a subtraction: for a {@code LivingEntity} Minecraft owns the health. Writing
         * {@code es:health} directly skips death, aggro, armour, absorption, invulnerability frames and enchantments,
         * and hits a creative player anyway. An ability system on a {@code LivingEntity} routes it through
         * {@code hurt()} with the attacker's damage source; anything else moves {@code es:health}, which is its health.
         * The default does that, so a body in a unit test needs no world.
         *
         * @param amount how much, always positive
         * @param spec   what is doing it — for the attacker, which a damage source needs
         * @return false when the body refused it — invulnerable, a teammate's, cancelled by a parry — and the effect's
         *         damage did not land. One that took it and lost no health to it (golden hearts) answers true.
         */
        default boolean damage(float amount, EffectSpec spec) {
            moveHealth(-amount);
            return true;
        }

        /** The same, upwards. @param amount how much, always positive */
        default void heal(float amount, EffectSpec spec) {
            moveHealth(amount);
        }

        /**
         * Shoves the body away from the effect's instigator — {@link EffectComponents.Knockback}. The only shove an
         * effect gives: its damage is dealt unshoved. A target with no world does nothing with it, nor does one in super
         * armour.
         *
         * @param amount in Minecraft's knockback units; its melee is 0.4
         */
        default void knockback(float amount, EffectSpec spec) {}

        /**
         * Throws the body straight up — {@link EffectComponents.Knockup}. A target that cannot be moved does nothing,
         * nor does one in super armour.
         *
         * @param height in blocks, more than 0
         */
        default void knockup(float height, EffectSpec spec) {}

        /**
         * Whether an effect's shove or throw would not move this body — one kept from harm. What a knock-up asks before
         * it lands, so the airborne state it gives is not held by a body left on the ground.
         */
        default boolean refusesDisplacement() {
            return false;
        }

        /** What {@link #damage} and {@link #heal} come to when nothing knows better. */
        private void moveHealth(float delta) {
            String id = AttributeSets.HEALTH;
            if (attributes().has(id)) {
                writeBase(id, attributes().base(id) + delta);
            }
        }

        /**
         * An effect writing an attribute's base directly — a plain modifier, not a damage event.
         *
         * <p>For a {@code LivingEntity}, {@code es:health} is a view of Minecraft's health bar. The body answers with
         * {@code setHealth}, not {@code hurt}: as in Unreal, a gameplay effect modifying Health just changes the
         * number — no damage source, no attacker, no red flash, no aggro. Damage is the meta attribute path.
         */
        default void writeBase(String attributeId, float value) {
            attributes().setBase(attributeId, value);
        }
    }
}
