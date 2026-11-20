package com.lowdragmc.entitystudio.runtime.tags;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemSettings;
import com.lowdragmc.entitystudio.core.effects.BuiltInEffects;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.IncomingHealingExecution;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import java.util.ArrayList;
import java.util.List;

/**
 * The standard tags — the shared vocabulary every project, add-on and example speaks, declared at common setup on both
 * sides as Unreal's {@code UE_DEFINE_GAMEPLAY_TAG} declares the engine's own and Lyra's {@code LyraGameplayTags} its
 * project's (doc 71).
 *
 * <p>Why a vocabulary at all: "in the air", "blocking", "stunned" each named once, so two add-ons that never heard of
 * each other agree — a cleanse removes any mod's stun, a "cannot act while stunned" rule holds against any mod's.
 * Something a game names for itself alone goes under its own segment ({@code cooldown.<mod>.<move>},
 * {@code state.<mod>.<thing>}) in a table ({@code es_tags} assets), never at the top of a standard root.
 *
 * <p>The roots each say one kind of thing: {@code ability.*} what an ability is, {@code state.*} what a body is right
 * now, {@code event.*} what happened, {@code input.*} what was pressed, {@code cooldown.*}, {@code effect.*} what an
 * effect is, {@code data.*} the names Set By Caller numbers go under, {@code cue.*} the looks, {@code team.*} the
 * sides. A key pressed is never an event: "pressed guard" is input, "blocked a blow" is {@code event.guard.blocked}.
 *
 * <p>Most are names only — nothing in the framework reads them, and they mean what the convention says because
 * everyone uses them that way; what makes a body stunned is an effect granting {@link #STATE_CC_STUNNED}. The few the
 * framework itself writes or reads say so. The movement tags are the mover's ({@code MoverTags}); the activation
 * failure ones are {@link AbilitySystemSettings}'s defaults.
 */
public final class EsGameplayTags {

    private static final String SOURCE = EntityStudio.MODID;

    /** Every tag below with its comment, declared by {@link #bootstrap} in this order. */
    private static final List<String[]> DECLARED = new ArrayList<>();

    private static GameplayTag tag(String name, String comment) {
        DECLARED.add(new String[] {name, comment});
        return GameplayTag.of(name);
    }

    /** One the framework names elsewhere, declared here with the rest. */
    private static GameplayTag tag(GameplayTag tag, String comment) {
        DECLARED.add(new String[] {tag.name(), comment});
        return tag;
    }

    // ---- the roots ----

    public static final GameplayTag ABILITY =
            tag("ability", "What an ability is — matched by cancel, block and interrupt rules");
    public static final GameplayTag STATE =
            tag("state", "What a body is right now — held while an effect, a window or an ability holds it");
    public static final GameplayTag COOLDOWN =
            tag("cooldown", "An ability is on cooldown while its cooldown tag is held");
    public static final GameplayTag EVENT =
            tag("event", "Something that happened — sent to an ability system once, may start abilities");
    public static final GameplayTag CUE = tag("cue", "A look — sound, particles, shake — played by tag");
    public static final GameplayTag DATA =
            tag("data", "The name a number is passed into an effect under (Set By Caller)");
    public static final GameplayTag INPUT = tag("input", "What was pressed — never what happened");
    public static final GameplayTag EFFECT = tag("effect", "What an effect is — for immunity, removal and stacking");
    /** The root a team's tag sits under — what Set Team puts a body on (doc 52 §4.19.21). */
    public static final GameplayTag TEAM =
            tag("team", "A side — what Set Team puts a body on; how sides take each other is a team settings table's");

    // ---- life and death ----

    /** Held by a body whose health reached zero, from the moment it died (doc 52 §4.18.7). Written by the framework. */
    public static final GameplayTag STATE_DEAD = tag("state.dead", "Health reached zero");
    /**
     * Held while a dead body is still dying — a death ability lists it among the tags its activation owns — and the body
     * stays in the world until it goes ({@code BodyDeaths}). Read by the framework.
     */
    public static final GameplayTag STATE_DYING =
            tag("state.dying", "Dead and still dying — the body stays until this goes");
    /** Sent to a body's ability system when it dies, from its killer — Lyra's {@code GameplayEvent.Death}. */
    public static final GameplayTag EVENT_DEATH =
            tag("event.death", "This body died — instigator the killer, magnitude the killing blow");
    /**
     * Sent to the killer's ability system as its victim dies, beside {@link #EVENT_DEATH} — what Lyra broadcasts as its
     * elimination message: a kill that heals, a streak.
     */
    public static final GameplayTag EVENT_KILL =
            tag("event.kill", "This body killed — target the one that died, magnitude the killing blow");

    public static final GameplayTag STATE_INVULNERABLE =
            tag("state.invulnerable", "Takes no damage — what an invulnerability effect grants beside its immunity");

    // ---- doing something ----

    public static final GameplayTag STATE_ACTING =
            tag("state.acting", "Doing a move or a skill — usually the tag an ability's activation owns");
    public static final GameplayTag STATE_COMMITTED = tag(
            "state.committed",
            "In the part of a move that cannot be cancelled — a parent: a move's own parts go under it");
    public static final GameplayTag STATE_CASTING = tag("state.casting", "Winding up or channelling a skill");
    public static final GameplayTag STATE_CHARGING = tag("state.charging", "Holding a charge");
    public static final GameplayTag STATE_AIMING = tag("state.aiming", "Aiming");

    // ---- guard ----

    public static final GameplayTag STATE_GUARD = tag("state.guard", "Any defensive state — a parent");
    public static final GameplayTag STATE_GUARD_BLOCKING = tag("state.guard.blocking", "Holding a block");
    public static final GameplayTag STATE_GUARD_PARRY_WINDOW =
            tag("state.guard.parry_window", "A blow landing now is parried");
    public static final GameplayTag STATE_GUARD_BROKEN =
            tag("state.guard.broken", "Guard broken — cannot block for a while");

    // ---- crowd control ----

    public static final GameplayTag STATE_CC =
            tag("state.cc", "Any crowd control — a parent: ask it to cover every kind, a mod's own included");
    public static final GameplayTag STATE_CC_STUNNED = tag("state.cc.stunned", "Stunned — cannot move or act");
    public static final GameplayTag STATE_CC_STAGGERED = tag("state.cc.staggered", "Staggered — reeling from a blow");
    public static final GameplayTag STATE_CC_KNOCKED_DOWN = tag("state.cc.knocked_down", "Knocked to the ground");
    public static final GameplayTag STATE_CC_AIRBORNE =
            tag("state.cc.airborne", "Knocked into the air — open to blows that follow it up");
    public static final GameplayTag STATE_CC_ROOTED = tag("state.cc.rooted", "Rooted — cannot move, can act");
    public static final GameplayTag STATE_CC_SILENCED =
            tag("state.cc.silenced", "Silenced — cannot use skills, can move and attack");
    public static final GameplayTag STATE_SUPER_ARMOR =
            tag("state.super_armor", "Super armour — takes damage, but is neither interrupted nor staggered");
    public static final GameplayTag STATE_POISE_BROKEN = tag("state.poise_broken", "Poise broken — open to a finisher");

    // ---- conditions ----

    public static final GameplayTag STATE_BURNING = tag("state.burning", "Burning");
    public static final GameplayTag STATE_POISONED = tag("state.poisoned", "Poisoned");

    // ---- what an ability is ----

    public static final GameplayTag ABILITY_ATTACK = tag("ability.attack", "A basic attack — a combo's swings");
    public static final GameplayTag ABILITY_ATTACK_HEAVY = tag("ability.attack.heavy", "A heavy attack");
    public static final GameplayTag ABILITY_SKILL = tag("ability.skill", "A skill — a move with a cooldown or a cost");
    public static final GameplayTag ABILITY_SKILL_ULTIMATE = tag("ability.skill.ultimate", "An ultimate");
    public static final GameplayTag ABILITY_DODGE = tag("ability.dodge", "A dodge");
    public static final GameplayTag ABILITY_BLOCK = tag("ability.block", "A block");
    public static final GameplayTag ABILITY_PARRY = tag("ability.parry", "An active parry");
    public static final GameplayTag ABILITY_REACTION =
            tag("ability.reaction", "Any reaction to a blow — a parent: cancel or block every reaction at once");
    public static final GameplayTag ABILITY_REACTION_HIT =
            tag("ability.reaction.hit", "Reacting to a blow that got through — a flinch, a knockback");
    public static final GameplayTag ABILITY_REACTION_BLOCKED =
            tag("ability.reaction.blocked", "Reacting to a blow blocked");
    public static final GameplayTag ABILITY_REACTION_PARRY = tag("ability.reaction.parry", "The move after a parry");

    // ---- how rules treat an ability, beside what it is ----

    public static final GameplayTag ABILITY_BEHAVIOR =
            tag("ability.behavior", "How rules treat an ability — beside what it is, never instead of it");
    /**
     * An ability a crowd-control effect's Block Ability Tags lets through when it lists this among its exceptions — a
     * cleanse stays a skill and still starts while stunned.
     */
    public static final GameplayTag ABILITY_BEHAVIOR_USABLE_WHILE_CC = tag(
            "ability.behavior.usable_while_cc",
            "Usable while crowd-controlled — a crowd-control effect's block lets it through");

    // ---- why an activation failed: AbilitySystemSettings' defaults ----

    public static final GameplayTag ABILITY_ACTIVATE_FAIL = tag(
            AbilitySystemSettings.ACTIVATE_FAIL, "Why an ability did not start — given to whoever hears the refusal");
    public static final GameplayTag ABILITY_ACTIVATE_FAIL_CAN_ACTIVATE =
            tag(AbilitySystemSettings.ACTIVATE_FAIL_CAN_ACTIVATE, "The ability's own Can Activate said no");
    public static final GameplayTag ABILITY_ACTIVATE_FAIL_COOLDOWN =
            tag(AbilitySystemSettings.ACTIVATE_FAIL_COOLDOWN, "On cooldown");
    public static final GameplayTag ABILITY_ACTIVATE_FAIL_COST =
            tag(AbilitySystemSettings.ACTIVATE_FAIL_COST, "Cannot pay the cost");
    public static final GameplayTag ABILITY_ACTIVATE_FAIL_NETWORKING =
            tag(AbilitySystemSettings.ACTIVATE_FAIL_NETWORKING, "Not this copy's to start — it runs on the other side");
    public static final GameplayTag ABILITY_ACTIVATE_FAIL_TAGS_BLOCKED =
            tag(AbilitySystemSettings.ACTIVATE_FAIL_TAGS_BLOCKED, "A tag blocks it — stunned, for one");
    public static final GameplayTag ABILITY_ACTIVATE_FAIL_TAGS_MISSING =
            tag(AbilitySystemSettings.ACTIVATE_FAIL_TAGS_MISSING, "A tag it needs is missing");
    public static final GameplayTag ABILITY_ACTIVATE_FAIL_INTERRUPT_WINDOW = tag(
            AbilitySystemSettings.ACTIVATE_FAIL_INTERRUPT_WINDOW,
            "What it would cancel is not in a window that lets it");

    // ---- what happened ----

    public static final GameplayTag EVENT_HIT_TAKEN = tag("event.hit.taken", "A blow got through to this body");
    public static final GameplayTag EVENT_HIT_LANDED = tag("event.hit.landed", "This body's blow got through");
    public static final GameplayTag EVENT_GUARD_BLOCKED = tag("event.guard.blocked", "This body blocked a blow");
    public static final GameplayTag EVENT_GUARD_PARRIED = tag("event.guard.parried", "This body parried a blow");
    public static final GameplayTag EVENT_GUARD_BROKEN = tag("event.guard.broken", "This body's guard was broken");
    public static final GameplayTag EVENT_ATTACK_BLOCKED =
            tag("event.attack.blocked", "This body's blow was blocked — told to the attacker");
    public static final GameplayTag EVENT_ATTACK_PARRIED =
            tag("event.attack.parried", "This body's blow was parried — told to the attacker");

    // ---- Set By Caller names ----

    /** What the built-in damage formula reads. */
    public static final GameplayTag DATA_DAMAGE =
            tag(DamageExecution.DAMAGE_CALLER, "Damage — what the built-in damage formula reads");
    /** What the built-in healing reads. */
    public static final GameplayTag DATA_HEALING =
            tag(IncomingHealingExecution.HEALING_CALLER, "Healing — what the built-in healing reads");

    public static final GameplayTag DATA_KNOCKUP = tag("data.knockup", "How high a blow knocks its victim, blocks");

    // ---- what an effect is ----

    public static final GameplayTag EFFECT_DAMAGE = tag("effect.damage", "Deals damage");
    /** Every one of Minecraft's own hits, as the effect it arrives through. Written by the framework. */
    public static final GameplayTag EFFECT_DAMAGE_VANILLA = tag(
            BuiltInEffects.VANILLA_DAMAGE, "Minecraft's own hit, as the effect a body with an ability system takes");

    public static final GameplayTag EFFECT_DAMAGE_UNBLOCKABLE =
            tag("effect.damage.unblockable", "Damage a guard does not stop");
    public static final GameplayTag EFFECT_HEALING = tag("effect.healing", "Heals");
    /** Minecraft's own healing, as the effect it arrives through. Written by the framework. */
    public static final GameplayTag EFFECT_HEALING_VANILLA =
            tag(BuiltInEffects.VANILLA_HEALING, "Minecraft's own healing — regeneration, a potion — as an effect");

    public static final GameplayTag EFFECT_BUFF = tag("effect.buff", "Good for whoever has it — what a dispel removes");
    public static final GameplayTag EFFECT_DEBUFF =
            tag("effect.debuff", "Bad for whoever has it — what a cleanse removes");

    // ---- looks ----

    public static final GameplayTag CUE_HIT = tag("cue.hit", "A blow landing — sparks, a sound");
    public static final GameplayTag CUE_HIT_BLOCKED = tag("cue.hit.blocked", "A blow blocked");
    public static final GameplayTag CUE_HIT_PARRIED = tag("cue.hit.parried", "A blow parried");

    private static boolean bootstrapped;

    private EsGameplayTags() {}

    public static synchronized void bootstrap() {
        if (bootstrapped) {
            return;
        }
        bootstrapped = true;
        for (String[] declared : DECLARED) {
            GameplayTags.define(declared[0], declared[1], SOURCE);
        }
    }
}
