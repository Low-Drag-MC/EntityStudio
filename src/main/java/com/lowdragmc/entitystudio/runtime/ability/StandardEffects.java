package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.CustomMagnitudes;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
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
 * The effects that ship (es-builtin-res sheet): damage, healing, a shared cooldown, a tag held for a while,
 * the crowd controls,
 * burning and poison, the defensive states, a cleanse, poise worn and broken, and the resources coming back and spent —
 * each the standard tag it gives together with the rules that make the tag mean something, so a project does not build
 * its own stun that one mod's dodge can escape and another's cannot.
 *
 * <p>Plain effects, registered as Java ones are ({@link GameplayEffects#register}): they show in the resource panel
 * beside the authored ones, an attack window or an ability names them like any other, and a project that wants its
 * own stun copies one and edits it. The numbers are parameters — {@code data.duration}, {@code data.damage}, … — each
 * with a default for when the applier passes none, so a bare stun still lasts a second.
 *
 * <p>Shared by the crowd controls: given again they start their clock over rather than stacking up time; none lands
 * on a body holding {@code state.super_armor} ({@link #SUPER_ARMOR}) or {@code state.cc_immune} ({@link #CC_IMMUNE});
 * they block and cancel attacks, skills, dodges, blocks and parries — not hit reactions or a death — except an ability
 * marked {@code ability.behavior.usable_while_cc}; and they come off at death.
 */
public final class StandardEffects {

    public static final String DAMAGE = "es:damage";
    public static final String HEALING = "es:healing";
    public static final String COOLDOWN = AbilitySettings.BUILT_IN_COOLDOWN;
    /**
     * A tag held for a while and nothing else: lasts its {@code data.duration} (a second unsaid) and grants whatever the
     * applier adds to that one application — a script's Add Granted Tag, Java's {@code addDynamicGrantedTags} — so
     * holding {@code state.casting} for two seconds needs no effect of its own. Each application is a copy of its own.
     * Not from an attack window or a combo move: those hand an effect numbers, not tags.
     */
    public static final String TIMED_STATE = "es:timed_state";

    public static final String STUN = "es:stun";
    public static final String STAGGER = "es:stagger";
    public static final String KNOCKDOWN = "es:knockdown";
    public static final String KNOCKUP = "es:knockup";
    public static final String KNOCKBACK = "es:knockback";
    public static final String ROOT = "es:root";
    public static final String SILENCE = "es:silence";
    /**
     * The attacks only — {@code ability.attack}, heavy ones with it — blocked and cancelled; moving and skills free, as
     * silence is the other way round. On a body Minecraft fights for, its attacks are what is held back
     * ({@code VanillaActions}): a swing, a bow drawn, a fuse, what it lets fly.
     */
    public static final String DISARM = "es:disarm";

    public static final String BURNING = "es:burning";
    public static final String POISON = "es:poison";
    /**
     * Minecraft's own wither, at its first level, for {@code data.duration} (10 seconds unsaid, a wither skeleton's
     * blow): its bites and {@code state.withered} are Minecraft's, so a bite names no applier for the kill; milk takes
     * the wither off and leaves this effect, as it leaves every one of ours (doc 87 §8-5).
     */
    public static final String WITHER = "es:wither";
    /**
     * The damage types burning and poison bite with, data in {@code data/es/damage_type}: neither reduced by armour
     * ({@code minecraft:bypasses_armor}), and burning a fire ({@code minecraft:is_fire}), which fire resistance refuses.
     */
    public static final String BURNING_DAMAGE_TYPE = "es:burning";

    public static final String POISON_DAMAGE_TYPE = "es:poison";
    public static final String INVULNERABLE = "es:invulnerable";
    /**
     * {@code state.super_armor}: the blow taken, not the control — every built-in crowd control and
     * {@link #KNOCKBACK} refused, and the knock components on any effect leave the body where it is, the rest of that
     * effect landing ({@code AbilitySystemComponent} and {@code PlainBodyTarget} skip the push). Every knockback of
     * Minecraft's is refused too — a mob's blow, an arrow's hit and a Punch bow's extra push, a script's Apply Damage or
     * Knock Back: the body's knockback resistance is held at 1 ({@code VanillaAttributeBridge.holdFirm}). An explosion
     * still pushes it. A project's own control, force, launch or move checks the tag itself.
     */
    public static final String SUPER_ARMOR = "es:super_armor";

    public static final String CC_IMMUNE = "es:cc_immune";
    public static final String GUARD_BROKEN = "es:guard_broken";
    public static final String CLEANSE = "es:cleanse";
    /**
     * Wears the target's poise by {@code data.poise_damage} ({@link #DEFAULT_POISE_DAMAGE} unsaid) and pauses its coming
     * back ({@link #POISE_REGEN_PAUSE}). Not on a body in {@code state.invulnerable}, which takes no blow, nor on one
     * already broken; on one in super armour all the same — that keeps the controls off, not the wear. A body
     * without the {@code es:poise} set has nothing worn. Not by a blow's damage: one that should wear lists this
     * beside it, as it lists a knockback.
     */
    public static final String POISE_DAMAGE = "es:poise_damage";
    /**
     * What the framework puts on a body whose poise ran out unless its ability system names another
     * ({@code AbilitySystemComponent.setPoiseBreakEffect}): {@code state.poise_broken} for {@code data.duration}
     * (3 seconds unsaid — and the framework's own break says nothing, so 3; a longer break is a copy with another
     * duration, named there), and as it comes off, however, {@link #POISE_REFILL}. The state and nothing more — it
     * stops no movement and cancels no ability: what a break does (a stagger, a finisher's opening) is the game's, by
     * {@code event.poise.broken}.
     */
    public static final String POISE_BROKEN = "es:poise_broken";
    /**
     * {@link #POISE_BROKEN} and a stagger in one, 2 seconds unsaid: for a Poise Break Effect whose break is the opening
     * itself. A stagger beside the break would be refused by a body whose poise is its super armour
     * ({@link #POISE_ARMOR}), which this ends.
     */
    public static final String POISE_BROKEN_STAGGER = "es:poise_broken_stagger";
    /**
     * Super armour for as long as the body's poise holds: put on once and for good, asleep while the poise is broken.
     * Not a buff, so nothing that takes buffs off takes it.
     */
    public static final String POISE_ARMOR = "es:poise_armor";
    /** {@link #CC_IMMUNE} for good, as a body born with it: not a buff either. */
    public static final String CC_IMMUNE_INNATE = "es:cc_immune_innate";
    /** The target's poise back to its {@code es:max_poise} at once — how a break ends. */
    public static final String POISE_REFILL = "es:poise_refill";
    /**
     * Poise back by {@code es:poise_regen} a second, for as long as it is on — put on by nobody but the game: the
     * bodies it wants regenerating are its own call. Asleep while broken or paused ({@code state.regen_paused.poise}).
     */
    public static final String POISE_REGEN = "es:poise_regen";
    /** {@code state.regen_paused.poise} for {@code es:poise_regen_delay} seconds — given by {@link #POISE_DAMAGE}. */
    public static final String POISE_REGEN_PAUSE = "es:poise_regen_pause";
    /** Stamina back by {@code es:stamina_regen} a second, as {@link #POISE_REGEN} does poise. */
    public static final String STAMINA_REGEN = "es:stamina_regen";
    /**
     * {@code state.regen_paused.stamina} for {@code es:stamina_regen_delay} seconds — what an effect spending stamina
     * puts on as a follow-up (Additional Effects), so it waits before coming back.
     */
    public static final String STAMINA_REGEN_PAUSE = "es:stamina_regen_pause";
    /** {@code data.cost} stamina off at once, and its coming back paused — an ability's Cost, a dodge's. */
    public static final String STAMINA_COST = "es:stamina_cost";
    /** Mana back by {@code es:mana_regen} a second, as {@link #STAMINA_REGEN} does stamina. */
    public static final String MANA_REGEN = "es:mana_regen";
    /** {@code state.regen_paused.mana} for {@code es:mana_regen_delay} seconds — given by {@link #MANA_COST}. */
    public static final String MANA_REGEN_PAUSE = "es:mana_regen_pause";
    /** {@code data.cost} mana off at once, and its coming back paused — a spell's Cost. */
    public static final String MANA_COST = "es:mana_cost";
    /**
     * {@code state.in_combat} for {@code data.duration} (5 seconds unsaid — and the framework says nothing, so 5),
     * starting over each time it is given again: what the framework puts on both sides of every attack
     * ({@code InCombat}) unless a body's ability system names another. Neither a buff nor a debuff, so a cleanse
     * leaves it; off at death.
     */
    public static final String IN_COMBAT = "es:in_combat";

    /** Poise a blow wears when it says nothing. */
    public static final float DEFAULT_POISE_DAMAGE = 10f;
    /** How often a regeneration adds its share, seconds: a quarter of its rate each time. */
    private static final float REGEN_PERIOD = 0.25f;

    /** How long a knock-up's flight is, from its {@code data.knockup} — the custom magnitude its duration reads. */
    public static final String KNOCKUP_FLIGHT = "es:knockup_flight_time";

    public static final float DEFAULT_KNOCKUP_HEIGHT = EffectComponents.Knockup.DEFAULT_HEIGHT;

    public static final float DEFAULT_KNOCKBACK = EffectComponents.Knockback.DEFAULT_STRENGTH;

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

    /**
     * Registers them all, replacing earlier ones of the same names. After the standard tags are declared. Called from
     * work EntityStudio's common setup queues, so another mod's own setup body runs before it — see
     * {@link GameplayEffects} for when they can be asked for.
     */
    public static void register() {
        CustomMagnitudes.register(KNOCKUP_FLIGHT, new KnockupFlight());

        GameplayEffects.register(EffectDef.builder(DAMAGE)
                .execution(DamageExecution.ID)
                .component(assetTags(EsGameplayTags.EFFECT_DAMAGE))
                .build());
        GameplayEffects.register(EffectDef.builder(HEALING)
                .modifier(EffectModifier.of(
                        AttributeSets.HEALING,
                        ModOp.ADD_BASE,
                        EffectMagnitude.setByCaller(EsGameplayTags.DATA_HEALING)))
                .component(assetTags(EsGameplayTags.EFFECT_HEALING))
                .cue(shows(EsGameplayTags.CUE_HEALED))
                .build());
        GameplayEffects.register(EffectDef.builder(COOLDOWN)
                .lasting(duration(1f))
                .component(assetTags(EsGameplayTags.EFFECT_COOLDOWN))
                .build());
        GameplayEffects.register(
                EffectDef.builder(TIMED_STATE).lasting(duration(1f)).build());

        GameplayEffects.register(control(STUN, 1f, EsGameplayTags.STATE_CC_STUNNED, true)
                .component(blocksActions())
                .component(cancelsActions())
                .cue(shows(EsGameplayTags.CUE_STUNNED))
                .build());
        GameplayEffects.register(control(STAGGER, 0.5f, EsGameplayTags.STATE_CC_STAGGERED, true)
                .component(blocksActions())
                .component(cancelsActions())
                .build());
        GameplayEffects.register(control(KNOCKDOWN, 1.5f, EsGameplayTags.STATE_CC_KNOCKED_DOWN, true)
                .component(blocksActions())
                .component(cancelsActions())
                .build());
        // in the air exactly as long as the throw lasts: the duration is worked out from the same height
        GameplayEffects.register(controlled(KNOCKUP, EffectMagnitude.custom(KNOCKUP_FLIGHT))
                .component(grants(EsGameplayTags.STATE_CC_AIRBORNE, EsGameplayTags.STATE_MOVEMENT_STOPPED))
                .component(blocksActions())
                .component(cancelsActions())
                // not on at all rather than airborne on the ground: the throw it brings is refused
                // (refusesDisplacement)
                .component(unlessTargetHas(EsGameplayTags.STATE_INVULNERABLE))
                .component(new EffectComponents.Knockup(
                        EffectMagnitude.setByCaller(EsGameplayTags.DATA_KNOCKUP).withWhenUnset(DEFAULT_KNOCKUP_HEIGHT)))
                .build());
        GameplayEffects.register(EffectDef.builder(KNOCKBACK)
                .component(new EffectComponents.Knockback(EffectMagnitude.setByCaller(EsGameplayTags.DATA_KNOCKBACK)
                        .withWhenUnset(DEFAULT_KNOCKBACK)))
                .component(assetTags(EsGameplayTags.EFFECT_DEBUFF))
                .component(unlessTargetHas(EsGameplayTags.STATE_SUPER_ARMOR, EsGameplayTags.STATE_INVULNERABLE))
                .build());
        // moves no more, acts as it likes
        GameplayEffects.register(control(ROOT, 2f, EsGameplayTags.STATE_CC_ROOTED, true)
                .cue(shows(EsGameplayTags.CUE_ROOTED))
                .build());
        // acts and moves, casts nothing
        GameplayEffects.register(control(SILENCE, 3f, EsGameplayTags.STATE_CC_SILENCED, false)
                .component(new EffectComponents.BlockAbilityTags(
                        GameplayTagContainer.of(EsGameplayTags.ABILITY_SKILL), USABLE_WHILE_CC))
                .component(new EffectComponents.CancelAbilityTags(
                        GameplayTagContainer.of(EsGameplayTags.ABILITY_SKILL), USABLE_WHILE_CC))
                .cue(shows(EsGameplayTags.CUE_SILENCED))
                .build());
        // moves and casts, attacks nothing
        GameplayEffects.register(control(DISARM, 3f, EsGameplayTags.STATE_CC_DISARMED, false)
                .component(new EffectComponents.BlockAbilityTags(
                        GameplayTagContainer.of(EsGameplayTags.ABILITY_ATTACK), USABLE_WHILE_CC))
                .component(new EffectComponents.CancelAbilityTags(
                        GameplayTagContainer.of(EsGameplayTags.ABILITY_ATTACK), USABLE_WHILE_CC))
                .cue(shows(EsGameplayTags.CUE_DISARMED))
                .build());

        GameplayEffects.register(overTime(
                        BURNING,
                        4f,
                        EsGameplayTags.STATE_BURNING,
                        EsGameplayTags.EFFECT_DAMAGE_FIRE,
                        BURNING_DAMAGE_TYPE)
                .cue(shows(EsGameplayTags.CUE_BURNING))
                .build());
        GameplayEffects.register(overTime(
                        POISON,
                        6f,
                        EsGameplayTags.STATE_POISONED,
                        EsGameplayTags.EFFECT_DAMAGE_POISON,
                        POISON_DAMAGE_TYPE)
                .cue(shows(EsGameplayTags.CUE_POISONED))
                .build());
        GameplayEffects.register(EffectDef.builder(WITHER)
                .lasting(duration(10f))
                .component(new EffectComponents.ApplyVanillaMobEffect("minecraft:wither", 0))
                .component(assetTags(EsGameplayTags.EFFECT_DEBUFF, EsGameplayTags.EFFECT_REMOVE_ON_DEATH))
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .build());

        GameplayEffects.register(state(INVULNERABLE, 1f, EsGameplayTags.STATE_INVULNERABLE, EsGameplayTags.EFFECT_BUFF)
                .build());
        GameplayEffects.register(state(SUPER_ARMOR, 1f, EsGameplayTags.STATE_SUPER_ARMOR, EsGameplayTags.EFFECT_BUFF)
                .build());
        GameplayEffects.register(state(CC_IMMUNE, 2f, EsGameplayTags.STATE_CC_IMMUNE, EsGameplayTags.EFFECT_BUFF)
                .component(refusesControls())
                .build());
        GameplayEffects.register(EffectDef.builder(CC_IMMUNE_INNATE)
                .infinite()
                .component(grants(EsGameplayTags.STATE_CC_IMMUNE))
                .component(refusesControls())
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .build());
        GameplayEffects.register(
                state(GUARD_BROKEN, 1.5f, EsGameplayTags.STATE_GUARD_BROKEN, EsGameplayTags.EFFECT_DEBUFF)
                        .component(new EffectComponents.BlockAbilityTags(
                                GameplayTagContainer.of(EsGameplayTags.ABILITY_BLOCK, EsGameplayTags.ABILITY_PARRY)))
                        .component(new EffectComponents.CancelAbilityTags(
                                GameplayTagContainer.of(EsGameplayTags.ABILITY_BLOCK, EsGameplayTags.ABILITY_PARRY)))
                        .cue(shows(EsGameplayTags.CUE_GUARD_BROKEN))
                        .build());
        GameplayEffects.register(EffectDef.builder(CLEANSE)
                .component(new EffectComponents.RemoveOtherEffects(
                        GameplayTagQuery.matchingAny(GameplayTagContainer.of(EsGameplayTags.EFFECT_DEBUFF))))
                .cue(shows(EsGameplayTags.CUE_CLEANSED))
                .build());

        // poise: worn, broken at 0 (the one rule in code, AbilitySystemComponent.breakPoise), refilled as the break
        // ends, and back over time while a game has put the regeneration on — every step an effect but the break
        GameplayEffects.register(EffectDef.builder(POISE_DAMAGE)
                .modifier(EffectModifier.of(
                        AttributeSets.POISE,
                        ModOp.ADD_BASE,
                        EffectMagnitude.setByCaller(EsGameplayTags.DATA_POISE_DAMAGE, -1f)
                                .withWhenUnset(DEFAULT_POISE_DAMAGE)))
                .component(unlessTargetHas(EsGameplayTags.STATE_INVULNERABLE, EsGameplayTags.STATE_POISE_BROKEN))
                .component(new EffectComponents.AdditionalEffects(List.of(POISE_REGEN_PAUSE), List.of()))
                .build());
        GameplayEffects.register(poiseBreak(POISE_BROKEN, 3f)
                .component(grants(EsGameplayTags.STATE_POISE_BROKEN))
                .build());
        GameplayEffects.register(poiseBreak(POISE_BROKEN_STAGGER, 2f)
                .component(grants(
                        EsGameplayTags.STATE_POISE_BROKEN,
                        EsGameplayTags.STATE_CC_STAGGERED,
                        EsGameplayTags.STATE_MOVEMENT_STOPPED))
                .component(blocksActions())
                .component(cancelsActions())
                .build());
        GameplayEffects.register(EffectDef.builder(POISE_ARMOR)
                .infinite()
                .component(grants(EsGameplayTags.STATE_SUPER_ARMOR))
                .component(sleepsWhileTargetHas(EsGameplayTags.STATE_POISE_BROKEN))
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .build());
        GameplayEffects.register(EffectDef.builder(POISE_REFILL)
                .modifier(EffectModifier.of(AttributeSets.POISE, ModOp.OVERRIDE, ofTarget(AttributeSets.MAX_POISE, 1f)))
                .build());
        GameplayEffects.register(regen(
                POISE_REGEN,
                AttributeSets.POISE,
                AttributeSets.POISE_REGEN,
                EsGameplayTags.STATE_REGEN_PAUSED_POISE,
                EsGameplayTags.STATE_POISE_BROKEN));
        GameplayEffects.register(
                pause(POISE_REGEN_PAUSE, AttributeSets.POISE_REGEN_DELAY, EsGameplayTags.STATE_REGEN_PAUSED_POISE));

        // stamina and mana: each back over time while its regeneration is on, and spent by a cost that pauses it
        GameplayEffects.register(regen(
                STAMINA_REGEN,
                AttributeSets.STAMINA,
                AttributeSets.STAMINA_REGEN,
                EsGameplayTags.STATE_REGEN_PAUSED_STAMINA));
        GameplayEffects.register(pause(
                STAMINA_REGEN_PAUSE, AttributeSets.STAMINA_REGEN_DELAY, EsGameplayTags.STATE_REGEN_PAUSED_STAMINA));
        GameplayEffects.register(cost(STAMINA_COST, AttributeSets.STAMINA, STAMINA_REGEN_PAUSE));
        GameplayEffects.register(regen(
                MANA_REGEN, AttributeSets.MANA, AttributeSets.MANA_REGEN, EsGameplayTags.STATE_REGEN_PAUSED_MANA));
        GameplayEffects.register(
                pause(MANA_REGEN_PAUSE, AttributeSets.MANA_REGEN_DELAY, EsGameplayTags.STATE_REGEN_PAUSED_MANA));
        GameplayEffects.register(cost(MANA_COST, AttributeSets.MANA, MANA_REGEN_PAUSE));

        GameplayEffects.register(EffectDef.builder(IN_COMBAT)
                .lasting(duration(5f))
                .component(assetTags(EsGameplayTags.EFFECT_REMOVE_ON_DEATH))
                .component(grants(EsGameplayTags.STATE_IN_COMBAT))
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .build());
    }

    /**
     * {@code data.cost} off the target's {@code value} at once — nothing when unsaid, and said so once, as a cost that
     * forgot its amount is a mistake — and {@code pause} put on, so it waits before coming back. Carries
     * {@code effect.cost}, as {@code es:cooldown} carries {@code effect.cooldown}, so a query for costs finds it.
     */
    private static EffectDef cost(String id, String value, String pause) {
        return EffectDef.builder(id)
                .modifier(EffectModifier.of(
                        value, ModOp.ADD_BASE, EffectMagnitude.setByCaller(EsGameplayTags.DATA_COST, -1f)))
                .component(new EffectComponents.AdditionalEffects(List.of(pause), List.of()))
                .component(assetTags(EsGameplayTags.EFFECT_COST))
                .build();
    }

    /** The target's {@code attribute}, times {@code coefficient}, as it is at each use. */
    private static EffectMagnitude ofTarget(String attribute, float coefficient) {
        return EffectMagnitude.fromAttribute(
                coefficient, AttributeCapture.of(attribute, AttributeCapture.Side.TARGET, false), 0f, 0f);
    }

    /**
     * For as long as it is on, {@code value} back by the target's {@code rate} a second, a share every
     * {@link #REGEN_PERIOD} — one of it on a body however often it is put on, the way an Unreal project's regeneration
     * effect is applied once at spawn — asleep while the target holds any of {@code asleepWhile}.
     */
    private static EffectDef regen(String id, String value, String rate, GameplayTag... asleepWhile) {
        return EffectDef.builder(id)
                .infinite()
                .every(REGEN_PERIOD, false)
                .modifier(EffectModifier.of(value, ModOp.ADD_BASE, ofTarget(rate, REGEN_PERIOD)))
                .component(sleepsWhileTargetHas(asleepWhile))
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .build();
    }

    /** {@code tag} for the target's {@code delay} seconds, from the last time it was put on. */
    private static EffectDef pause(String id, String delay, GameplayTag tag) {
        return EffectDef.builder(id)
                .lasting(ofTarget(delay, 1f))
                .component(grants(tag))
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .build();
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
                // either tag refuses it, whatever put it on the body — the built-in effect, a game's own, a window, a
                // loose tag. Super armour takes the blow and not the control; es:cc_immune's own immunity refuses any
                // effect giving a state.cc tag besides, a mod's own crowd control among them. Super armour answers for
                // the framework's controls only: a project's own checks the tag in its own conditions
                .component(unlessTargetHas(EsGameplayTags.STATE_SUPER_ARMOR, EsGameplayTags.STATE_CC_IMMUNE))
                // given again, the clock starts over; the time does not add up
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK);
    }

    /**
     * Damage every second for {@code data.duration} — {@code data.damage} a tick, 1 when the applier passes none. Into
     * the damage meta attribute rather than through the damage formula: the formula would read the applier's attack
     * power when no number is passed; a hurt it still is, with its attacker, its flash and its events.
     *
     * <p>The first tick as it lands, so it does not look like nothing happened for a second, then one every second up to
     * and including the one it runs out on: four seconds of burning bite five times, six of poison seven.
     *
     * <p>Each tick is dealt as {@code damageType}, whoever applied it: dealt as the applier's own attack, a mob's poison
     * was reduced by armour and a body's own was not.
     */
    private static EffectDef.Builder overTime(
            String id, float seconds, GameplayTag state, GameplayTag kind, String damageType) {
        return EffectDef.builder(id)
                .lasting(duration(seconds))
                .every(EffectMagnitude.constant(1f), true)
                .modifier(EffectModifier.of(
                        AttributeSets.DAMAGE,
                        ModOp.ADD_BASE,
                        EffectMagnitude.setByCaller(EsGameplayTags.DATA_DAMAGE).withWhenUnset(1f)))
                .component(new EffectComponents.DamageType(damageType))
                .component(assetTags(EsGameplayTags.EFFECT_DEBUFF, kind, EsGameplayTags.EFFECT_REMOVE_ON_DEATH))
                .component(grants(state))
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK);
    }

    /**
     * What a body's poise running out puts on it, for {@code data.duration}: a state as the defensive ones are, gone with
     * its body as a crowd control is, the poise refilled as it comes off.
     */
    private static EffectDef.Builder poiseBreak(String id, float seconds) {
        return EffectDef.builder(id)
                .lasting(duration(seconds))
                .component(assetTags(EsGameplayTags.EFFECT_DEBUFF, EsGameplayTags.EFFECT_REMOVE_ON_DEATH))
                .component(new EffectComponents.AdditionalEffects(List.of(), List.of(POISE_REFILL)))
                .cue(shows(EsGameplayTags.CUE_POISE_BROKEN))
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK);
    }

    /** Refuses whatever gives a {@code state.cc} tag — by what an effect gives, so a mod's own crowd control too. */
    private static EffectComponents.Immunity refusesControls() {
        return new EffectComponents.Immunity(
                List.of(EffectQuery.matchAnyOwningTags(GameplayTagContainer.of(EsGameplayTags.STATE_CC))));
    }

    /** What the body looks like while the effect is on it ({@code StandardCues} answers it). */
    private static EffectCue shows(GameplayTag cue) {
        return EffectCue.of(GameplayTagContainer.of(cue));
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
        return new EffectComponents.CancelAbilityTags(ACTIONS, USABLE_WHILE_CC);
    }

    /** Refused by a body holding any of {@code tags}. */
    private static EffectComponents.TargetTagRequirements unlessTargetHas(GameplayTag... tags) {
        return new EffectComponents.TargetTagRequirements(
                new GameplayTagRequirements(GameplayTagContainer.EMPTY, GameplayTagContainer.of(tags), null),
                null,
                null);
    }

    /** On the body still, and doing nothing, while it holds any of {@code tags}. */
    private static EffectComponents.TargetTagRequirements sleepsWhileTargetHas(GameplayTag... tags) {
        return new EffectComponents.TargetTagRequirements(
                null,
                new GameplayTagRequirements(GameplayTagContainer.EMPTY, GameplayTagContainer.of(tags), null),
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
            return List.of(EffectParameter.fallingBackTo(EsGameplayTags.DATA_KNOCKUP, DEFAULT_KNOCKUP_HEIGHT));
        }
    }
}
