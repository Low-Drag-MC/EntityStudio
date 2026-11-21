package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.ConditionalEffect;
import com.lowdragmc.entitystudio.core.effects.CustomMagnitudes;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectParameter;
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.effects.SetByCallerMagnitudes;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.combat.Knockups;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * The effects that ship (doc 71): damage, healing, a shared cooldown, the crowd controls, burning and poison, the
 * defensive states and a cleanse — each the standard tag it gives together with the rules that make the tag mean
 * something, so a project does not build its own stun that one mod's dodge can escape and another's cannot.
 *
 * <p>Plain effects, registered as Java ones are ({@link GameplayEffects#define}): they show in the resource panel
 * beside the authored ones, an attack window or an ability names them like any other, and a project that wants its
 * own stun copies one and edits it. The numbers are parameters — {@code data.duration}, {@code data.damage}, … — each
 * with a default for when the applier passes none, so a bare stun still lasts a second.
 *
 * <p>Shared by the crowd controls: given again they start their clock over rather than stacking up time; nothing
 * that gives a {@code state.cc} tag lands on a body with {@code state.cc_immune} ({@link #CC_IMMUNE}); they block and
 * cancel attacks, skills, dodges, blocks and parries — not hit reactions or a death — except an ability marked
 * {@code ability.behavior.usable_while_cc}; and they come off at death.
 */
public final class StandardEffects {

    public static final String DAMAGE = "es:damage";
    public static final String HEALING = "es:healing";
    public static final String COOLDOWN = AbilitySettings.BUILT_IN_COOLDOWN;
    public static final String TIMED_STATE = "es:timed_state";
    public static final String STUN = "es:stun";
    public static final String STAGGER = "es:stagger";
    public static final String KNOCKDOWN = "es:knockdown";
    public static final String KNOCKUP = "es:knockup";
    /** The throw a knock-up applies as it lands: an instant effect, handed the knock-up's numbers. */
    public static final String KNOCKUP_LAUNCH = "es:knockup_launch";

    public static final String KNOCKBACK = "es:knockback";
    public static final String ROOT = "es:root";
    public static final String SILENCE = "es:silence";
    public static final String BURNING = "es:burning";
    public static final String POISON = "es:poison";
    public static final String INVULNERABLE = "es:invulnerable";
    public static final String SUPER_ARMOR = "es:super_armor";
    public static final String CC_IMMUNE = "es:cc_immune";
    public static final String GUARD_BROKEN = "es:guard_broken";
    public static final String CLEANSE = "es:cleanse";

    /** How long a knock-up's flight is, from its {@code data.knockup} — the custom magnitude its duration reads. */
    public static final String KNOCKUP_FLIGHT = "es:knockup_flight_time";

    /** A knock-up given no height: a blow that lifts, not one that launches. */
    public static final float DEFAULT_KNOCKUP_HEIGHT = 1.5f;

    /** What a crowd control blocks and cancels — the actions, not the reactions. */
    private static final GameplayTagContainer ACTIONS = GameplayTagContainer.of(
            EsGameplayTags.ABILITY_ATTACK,
            EsGameplayTags.ABILITY_SKILL,
            EsGameplayTags.ABILITY_DODGE,
            EsGameplayTags.ABILITY_BLOCK,
            EsGameplayTags.ABILITY_PARRY);

    private static final GameplayTagContainer USABLE_WHILE_CC =
            GameplayTagContainer.of(EsGameplayTags.ABILITY_BEHAVIOR_USABLE_WHILE_CC);

    private StandardEffects() {}

    /** Registers them all, replacing earlier ones of the same names. After the standard tags are declared. */
    public static void register() {
        CustomMagnitudes.define(KNOCKUP_FLIGHT, new KnockupFlight());

        GameplayEffects.define(EffectDef.builder(DAMAGE)
                .execution(DamageExecution.ID)
                .component(assetTags(EsGameplayTags.EFFECT_DAMAGE))
                .build());
        GameplayEffects.define(EffectDef.builder(HEALING)
                .modifier(EffectModifier.of(
                        AttributeSets.HEALING,
                        ModOp.ADD_BASE,
                        EffectMagnitude.setByCaller(EsGameplayTags.DATA_HEALING)))
                .component(assetTags(EsGameplayTags.EFFECT_HEALING))
                .build());
        GameplayEffects.define(EffectDef.builder(COOLDOWN)
                .lasting(duration(1f))
                .component(assetTags(EsGameplayTags.EFFECT_COOLDOWN))
                .build());
        GameplayEffects.define(
                EffectDef.builder(TIMED_STATE).lasting(duration(1f)).build());

        GameplayEffects.define(control(STUN, 1f, EsGameplayTags.STATE_CC_STUNNED, true)
                .component(blocksActions())
                .component(cancelsActions())
                .build());
        GameplayEffects.define(control(STAGGER, 0.5f, EsGameplayTags.STATE_CC_STAGGERED, true)
                .component(blocksActions())
                .component(cancelsActions())
                .component(unlessSuperArmor())
                .build());
        GameplayEffects.define(control(KNOCKDOWN, 1.5f, EsGameplayTags.STATE_CC_KNOCKED_DOWN, true)
                .component(blocksActions())
                .component(cancelsActions())
                .build());
        // in the air exactly as long as the throw lasts: the duration is worked out from the same height
        GameplayEffects.define(controlled(KNOCKUP, EffectMagnitude.custom(KNOCKUP_FLIGHT))
                .component(grants(EsGameplayTags.STATE_CC_AIRBORNE, EsGameplayTags.STATE_MOVEMENT_STOPPED))
                .component(blocksActions())
                .component(cancelsActions())
                // not on at all rather than airborne on the ground: the throw it brings is refused
                // (refusesDisplacement)
                .component(unlessTargetHas(EsGameplayTags.STATE_INVULNERABLE))
                // the throw as its own instant effect, handed this one's numbers: a lasting effect's modifiers hold a
                // value while it lasts, and a throw is a thing that happens once
                .component(new EffectComponents.AdditionalEffects(
                        true, List.of(ConditionalEffect.of(KNOCKUP_LAUNCH)), List.of(), List.of(), List.of()))
                .build());
        GameplayEffects.define(EffectDef.builder(KNOCKUP_LAUNCH)
                .modifier(EffectModifier.of(
                        AttributeSets.KNOCKUP,
                        ModOp.ADD_BASE,
                        EffectMagnitude.setByCaller(EsGameplayTags.DATA_KNOCKUP).withWhenUnset(DEFAULT_KNOCKUP_HEIGHT)))
                .build());
        GameplayEffects.define(EffectDef.builder(KNOCKBACK)
                .modifier(EffectModifier.of(
                        AttributeSets.KNOCKBACK,
                        ModOp.ADD_BASE,
                        EffectMagnitude.setByCaller(EsGameplayTags.DATA_KNOCKBACK)
                                .withWhenUnset(0.4f)))
                .component(assetTags(EsGameplayTags.EFFECT_DEBUFF))
                .component(unlessTargetHas(EsGameplayTags.STATE_SUPER_ARMOR, EsGameplayTags.STATE_INVULNERABLE))
                .build());
        // moves no more, acts as it likes
        GameplayEffects.define(
                control(ROOT, 2f, EsGameplayTags.STATE_CC_ROOTED, true).build());
        // acts and moves, casts nothing
        GameplayEffects.define(control(SILENCE, 3f, EsGameplayTags.STATE_CC_SILENCED, false)
                .component(new EffectComponents.BlockAbilityTags(
                        GameplayTagContainer.of(EsGameplayTags.ABILITY_SKILL), USABLE_WHILE_CC))
                .component(
                        new EffectComponents.CancelAbilityTags(GameplayTagContainer.of(EsGameplayTags.ABILITY_SKILL)))
                .build());

        GameplayEffects.define(overTime(BURNING, 4f, EsGameplayTags.STATE_BURNING, EsGameplayTags.EFFECT_DAMAGE_FIRE));
        GameplayEffects.define(
                overTime(POISON, 6f, EsGameplayTags.STATE_POISONED, EsGameplayTags.EFFECT_DAMAGE_POISON));

        GameplayEffects.define(state(INVULNERABLE, 1f, EsGameplayTags.STATE_INVULNERABLE, EsGameplayTags.EFFECT_BUFF)
                .build());
        GameplayEffects.define(state(SUPER_ARMOR, 1f, EsGameplayTags.STATE_SUPER_ARMOR, EsGameplayTags.EFFECT_BUFF)
                .build());
        GameplayEffects.define(state(CC_IMMUNE, 2f, EsGameplayTags.STATE_CC_IMMUNE, EsGameplayTags.EFFECT_BUFF)
                // by what an effect gives, so a mod's own crowd control is refused too
                .component(new EffectComponents.Immunity(
                        List.of(EffectQuery.matchAnyOwningTags(GameplayTagContainer.of(EsGameplayTags.STATE_CC)))))
                .build());
        GameplayEffects.define(
                state(GUARD_BROKEN, 1.5f, EsGameplayTags.STATE_GUARD_BROKEN, EsGameplayTags.EFFECT_DEBUFF)
                        .component(new EffectComponents.BlockAbilityTags(
                                GameplayTagContainer.of(EsGameplayTags.ABILITY_BLOCK, EsGameplayTags.ABILITY_PARRY)))
                        .component(new EffectComponents.CancelAbilityTags(
                                GameplayTagContainer.of(EsGameplayTags.ABILITY_BLOCK, EsGameplayTags.ABILITY_PARRY)))
                        .build());
        GameplayEffects.define(EffectDef.builder(CLEANSE)
                .component(new EffectComponents.RemoveOtherEffects(
                        GameplayTagQuery.matchingAny(GameplayTagContainer.of(EsGameplayTags.EFFECT_DEBUFF))))
                .build());
    }

    // ---- the shapes ----

    /** {@code data.duration} seconds, {@code fallback} when the applier passes none. */
    private static EffectMagnitude duration(float fallback) {
        return EffectMagnitude.setByCaller(EsGameplayTags.DATA_DURATION).withWhenUnset(fallback);
    }

    /** A crowd control: given {@code tag} for {@code data.duration}, holding the body still when {@code stops}. */
    private static EffectDef.Builder control(String id, float seconds, GameplayTag tag, boolean stops) {
        return controlled(id, duration(seconds))
                .component(stops ? grants(tag, EsGameplayTags.STATE_MOVEMENT_STOPPED) : grants(tag));
    }

    /** What every crowd control shares, lasting {@code lasting}. */
    private static EffectDef.Builder controlled(String id, EffectMagnitude lasting) {
        return EffectDef.builder(id)
                .lasting(lasting)
                .component(assetTags(EsGameplayTags.EFFECT_DEBUFF, EsGameplayTags.EFFECT_REMOVE_ON_DEATH))
                // given again, the clock starts over; the time does not add up
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK);
    }

    /**
     * Damage every second for {@code data.duration} — {@code data.damage} a tick, 1 when the applier passes none. Into
     * the damage meta attribute rather than through the damage formula: a tick of one against flat armour would be
     * nothing at all; a hurt it still is, with its attacker, its flash and its events.
     */
    private static EffectDef overTime(String id, float seconds, GameplayTag state, GameplayTag kind) {
        return EffectDef.builder(id)
                .lasting(duration(seconds))
                .every(EffectMagnitude.constant(1f), false)
                .modifier(EffectModifier.of(
                        AttributeSets.DAMAGE,
                        ModOp.ADD_BASE,
                        EffectMagnitude.setByCaller(EsGameplayTags.DATA_DAMAGE).withWhenUnset(1f)))
                .component(assetTags(EsGameplayTags.EFFECT_DEBUFF, kind, EsGameplayTags.EFFECT_REMOVE_ON_DEATH))
                .component(grants(state))
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .build();
    }

    /** A state held for {@code data.duration}: given again, the clock starts over. */
    private static EffectDef.Builder state(String id, float seconds, GameplayTag tag, GameplayTag kind) {
        return EffectDef.builder(id)
                .lasting(duration(seconds))
                .component(assetTags(kind))
                .component(grants(tag))
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK);
    }

    private static EffectComponents.AssetTags assetTags(GameplayTag... tags) {
        return new EffectComponents.AssetTags(GameplayTagContainer.of(tags));
    }

    private static EffectComponents.GrantTagsToTarget grants(GameplayTag... tags) {
        return new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(tags));
    }

    private static EffectComponents.BlockAbilityTags blocksActions() {
        return new EffectComponents.BlockAbilityTags(ACTIONS, USABLE_WHILE_CC);
    }

    private static EffectComponents.CancelAbilityTags cancelsActions() {
        return new EffectComponents.CancelAbilityTags(ACTIONS);
    }

    /** Refused by a body in super armour — it takes the blow, not the reel. */
    private static EffectComponents.TargetTagRequirements unlessSuperArmor() {
        return unlessTargetHas(EsGameplayTags.STATE_SUPER_ARMOR);
    }

    /** Refused by a body holding any of {@code tags}. */
    private static EffectComponents.TargetTagRequirements unlessTargetHas(GameplayTag... tags) {
        return new EffectComponents.TargetTagRequirements(
                new GameplayTagRequirements(GameplayTagContainer.EMPTY, GameplayTagContainer.of(tags), null),
                null,
                null);
    }

    /** A knock-up's flight time from the height it is handed — what its airborne state lasts. */
    private static final class KnockupFlight implements CustomMagnitudes.Calculation {
        @Override
        public float compute(
                int level,
                @Nullable AttributeContainer source,
                @Nullable AttributeContainer target,
                @Nullable SetByCallerMagnitudes caller) {
            Float height = caller == null ? null : caller.get(EsGameplayTags.DATA_KNOCKUP);
            return Knockups.flightSeconds(height == null ? DEFAULT_KNOCKUP_HEIGHT : height);
        }

        @Override
        public List<EffectParameter> parameters() {
            return List.of(
                    new EffectParameter(EsGameplayTags.DATA_KNOCKUP, null, "es.parameter.missing.knockup_height"));
        }
    }
}
