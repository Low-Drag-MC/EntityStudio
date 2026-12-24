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
 * project's (es-builtin-res sheet).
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

    /**
     * Takes no damage while held — Lyra's {@code Gameplay.DamageImmunity}, read where Lyra reads it, before a hit
     * lands: a hit on a body holding it is refused ({@code VanillaDamageBridge}), unless the hit is one that goes
     * through invulnerability ({@code /kill}, the void). Read by the framework.
     */
    public static final GameplayTag STATE_INVULNERABLE = tag(
            "state.invulnerable",
            "Takes no damage while held, nor is knocked back or up — every hit refused but the void and /kill");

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
    public static final GameplayTag STATE_CC_DISARMED =
            tag("state.cc.disarmed", "Disarmed — cannot attack, can move and use skills");
    /**
     * Super armour: every built-in crowd control and {@code es:knockback} is refused by a body holding it, whatever put
     * it there, and the knock components on any effect leave it where it is — the rest of that effect, its damage, still
     * lands. No knockback of Minecraft's moves it either: a mob's blow, an arrow's hit and a Punch bow's extra push, a
     * script's push — its knockback resistance is held at 1 while it holds this ({@code VanillaAttributeBridge.holdFirm});
     * an explosion still pushes it. Read by the built-in effects, the knock components and the attribute bridge; a
     * project's own control, force or move checks it itself.
     */
    public static final GameplayTag STATE_SUPER_ARMOR = tag(
            "state.super_armor",
            "Super armour — takes damage, but no built-in crowd control lands, nothing knocks it back and no effect "
                    + "knocks it up");
    /**
     * Immune to crowd control: every built-in crowd control is refused by a body holding it, as by super armour —
     * whatever put it there. Read by the built-in effects, not by the framework.
     */
    public static final GameplayTag STATE_CC_IMMUNE =
            tag("state.cc_immune", "Immune to crowd control — the built-in controls do not land while it is held");
    /**
     * Its poise ran out ({@code es:poise}): held by the break effect the framework puts on — the built-in
     * {@code es:poise_broken} unless the body's ability system names another — the poise full again as it goes. The
     * state alone — no movement stopped, no ability cancelled. Read by the framework.
     */
    public static final GameplayTag STATE_POISE_BROKEN = tag(
            "state.poise_broken",
            "Poise broken — the state alone: nothing is stopped or cancelled, what a break does is the game's");
    /** A number's coming back waits — a parent; the built-in regenerations sleep while their child is held. */
    public static final GameplayTag STATE_REGEN_PAUSED =
            tag("state.regen_paused", "A number's coming back waits a moment after it was spent or worn");
    /** Held by {@code es:poise_regen_pause}, which wearing poise puts on: {@code es:poise_regen} sleeps. */
    public static final GameplayTag STATE_REGEN_PAUSED_POISE =
            tag("state.regen_paused.poise", "Poise waits before coming back — it was worn a moment ago");
    /** Held by {@code es:stamina_regen_pause}, which a stamina cost puts on: {@code es:stamina_regen} sleeps. */
    public static final GameplayTag STATE_REGEN_PAUSED_STAMINA =
            tag("state.regen_paused.stamina", "Stamina waits before coming back — it was spent a moment ago");
    /** Held by {@code es:mana_regen_pause}, which {@code es:mana_cost} puts on: {@code es:mana_regen} sleeps. */
    public static final GameplayTag STATE_REGEN_PAUSED_MANA =
            tag("state.regen_paused.mana", "Mana waits before coming back — it was spent a moment ago");
    /**
     * Fighting, or a moment ago: held by the effect the framework puts on both sides each time an attack reaches a body
     * ({@code InCombat}) — {@code es:in_combat} unless the body's ability system names another — for that effect's
     * seconds after the last attack. Out of combat is this tag gone.
     */
    public static final GameplayTag STATE_IN_COMBAT =
            tag("state.in_combat", "In combat — attacked, or attacked something, a moment ago");

    // ---- what the framework holds back ----

    /**
     * Lyra's {@code Gameplay.MovementStopped}: while held, the body's own movement input is held back — every lockable
     * field of every move block (walking, jumping, crouching…), as an Input Lock Window holds them; a push, a launch and
     * gravity still move it. Read by the framework: {@code AbilitySystemComponent} on its mover, {@code VanillaActions}
     * on a body Minecraft moves.
     */
    public static final GameplayTag STATE_MOVEMENT_STOPPED = tag(
            "state.movement_stopped",
            "Cannot move itself — its move input held back; pushes and gravity still move it");
    /**
     * Lyra's {@code Gameplay.AbilityInputBlocked}: while held, a press of an ability's input starts and tells nothing — a
     * cutscene, a dialogue. Abilities started otherwise (an event, a script) are not stopped. Read by the framework.
     */
    public static final GameplayTag STATE_ABILITY_INPUT_BLOCKED =
            tag("state.ability_input_blocked", "Takes no ability input — a cutscene, a dialogue");

    // ---- conditions ----

    /** Held too while Minecraft has the body on fire ({@code VanillaStates}). */
    public static final GameplayTag STATE_BURNING = tag("state.burning", "Burning");
    /** Held too while the body has Minecraft's poison ({@code VanillaStates}). */
    public static final GameplayTag STATE_POISONED = tag("state.poisoned", "Poisoned");
    /** Held while the body has Minecraft's wither, and only then ({@code VanillaStates}): es:wither is that wither. */
    public static final GameplayTag STATE_WITHERED = tag("state.withered", "Withered");

    public static final GameplayTag STATE_FROZEN = tag("state.frozen", "Frozen");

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
    /**
     * A death ability — what plays a body's death out: the one kind a dead body still starts
     * ({@link #ABILITY_ACTIVATE_FAIL_IS_DEAD}), and what a rule blocking everything else leaves alone.
     */
    public static final GameplayTag ABILITY_DEATH =
            tag("ability.death", "A death ability — the only kind a dead body still starts");

    // ---- how rules treat an ability, beside what it is ----

    public static final GameplayTag ABILITY_BEHAVIOR =
            tag("ability.behavior", "How rules treat an ability — beside what it is, never instead of it");
    /**
     * An ability a crowd-control effect's Block Ability Tags lets through and its Cancel Ability Tags spares when they
     * list this among their exceptions — a cleanse stays a skill, still starts while stunned and runs on through it.
     */
    public static final GameplayTag ABILITY_BEHAVIOR_USABLE_WHILE_CC = tag(
            "ability.behavior.usable_while_cc",
            "Usable while crowd-controlled — a crowd-control effect neither blocks nor cancels it");
    /**
     * Lyra's {@code Ability.Behavior.SurvivesDeath}: not cancelled by the teardown a death runs (the ability system's
     * Clear On Death on). Read by the framework.
     */
    public static final GameplayTag ABILITY_BEHAVIOR_SURVIVES_DEATH =
            tag("ability.behavior.survives_death", "Not cancelled when its body dies and the death clears the rest");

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
    public static final GameplayTag ABILITY_ACTIVATE_FAIL_IS_DEAD =
            tag(AbilitySystemSettings.ACTIVATE_FAIL_IS_DEAD, "The body is dead, and this is no death ability");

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
    /** Sent by the framework the moment a body's poise runs out, to that body, the one who broke it as instigator. */
    public static final GameplayTag EVENT_POISE_BROKEN =
            tag("event.poise.broken", "This body's poise ran out — where a stagger or a finisher is started from");

    public static final GameplayTag EVENT_AI = tag("event.ai", "What an AI's senses found — a parent");
    public static final GameplayTag EVENT_AI_SEEN = tag("event.ai.seen", "The AI saw something it looks for");
    public static final GameplayTag EVENT_AI_HEARD = tag("event.ai.heard", "The AI heard something it listens for");
    public static final GameplayTag EVENT_AI_LOST = tag("event.ai.lost", "The AI lost what it was following");

    // ---- what was pressed (how a press starts an ability is the input category's, es-builtin-res sheet) ----

    public static final GameplayTag INPUT_ATTACK = tag("input.attack", "The attack key");
    public static final GameplayTag INPUT_ATTACK_HEAVY = tag("input.attack.heavy", "The heavy attack key");
    public static final GameplayTag INPUT_SKILL =
            tag("input.skill", "The skill key — a game with several names its own under it");
    public static final GameplayTag INPUT_DODGE = tag("input.dodge", "The dodge key");
    public static final GameplayTag INPUT_BLOCK = tag("input.block", "The block key");
    public static final GameplayTag INPUT_INTERACT = tag("input.interact", "The interact key");
    public static final GameplayTag INPUT_CONFIRM = tag("input.confirm", "Confirm — a target, a choice");
    public static final GameplayTag INPUT_CANCEL = tag("input.cancel", "Cancel — a target, a choice");

    // ---- Set By Caller names ----

    /** What the built-in damage formula reads. */
    public static final GameplayTag DATA_DAMAGE =
            tag(DamageExecution.DAMAGE_CALLER, "Damage — what the built-in damage formula reads");
    /** What the built-in healing reads. */
    public static final GameplayTag DATA_HEALING =
            tag(IncomingHealingExecution.HEALING_CALLER, "Healing — what the built-in healing reads");

    public static final GameplayTag DATA_KNOCKUP = tag("data.knockup", "How high a blow knocks its victim, blocks");
    public static final GameplayTag DATA_KNOCKBACK =
            tag("data.knockback", "How far a blow shoves its victim, in Minecraft's knockback units");
    public static final GameplayTag DATA_COST = tag("data.cost", "How much a cost takes");
    public static final GameplayTag DATA_DURATION = tag("data.duration", "How long, seconds — a cooldown, a stun");
    public static final GameplayTag DATA_POISE_DAMAGE = tag(
            "data.poise_damage",
            "How much poise a blow wears away — read by es:poise_damage; not from an invulnerable body, from one in "
                    + "super armour all the same");

    // ---- what an effect is ----

    public static final GameplayTag EFFECT_DAMAGE = tag("effect.damage", "Deals damage");
    /**
     * Every hit our own code did not deal, on the incoming damage effect it arrives through, whichever effect that is.
     * Written by the framework.
     */
    public static final GameplayTag EFFECT_DAMAGE_VANILLA = tag(
            BuiltInEffects.VANILLA_DAMAGE,
            "A hit no effect or script dealt, on the incoming damage effect a body with an ability system takes");

    public static final GameplayTag EFFECT_DAMAGE_UNBLOCKABLE =
            tag("effect.damage.unblockable", "Damage a guard does not stop");
    // what the damage is made of — on the effect, or on the blow as its attack tags; names only
    public static final GameplayTag EFFECT_DAMAGE_PHYSICAL = tag("effect.damage.physical", "Physical damage");
    public static final GameplayTag EFFECT_DAMAGE_FIRE = tag("effect.damage.fire", "Fire damage");
    public static final GameplayTag EFFECT_DAMAGE_FROST = tag("effect.damage.frost", "Frost damage");
    public static final GameplayTag EFFECT_DAMAGE_LIGHTNING = tag("effect.damage.lightning", "Lightning damage");
    public static final GameplayTag EFFECT_DAMAGE_POISON = tag("effect.damage.poison", "Poison damage");
    public static final GameplayTag EFFECT_DAMAGE_MAGIC = tag("effect.damage.magic", "Magic damage");
    public static final GameplayTag EFFECT_HEALING = tag("effect.healing", "Heals");
    /** Minecraft's own healing, as the effect it arrives through. Written by the framework. */
    public static final GameplayTag EFFECT_HEALING_VANILLA =
            tag(BuiltInEffects.VANILLA_HEALING, "Minecraft's own healing — regeneration, a potion — as an effect");
    /**
     * A critical hit or heal, on the one application that was: the framework has no rule that makes anything critical,
     * whoever decides it says so — an ability with Add Asset Tag before applying, an attack window's attack tags, a
     * formula's Add Asset Tag (This Execution). Read by a formula that multiplies on it, and by Damage Numbers, whose
     * Crit Tags it is by default. Not under {@code effect.damage}: a word there is a kind of damage ({@code DamageKinds}),
     * and a heal can be critical too.
     */
    public static final GameplayTag EFFECT_CRITICAL =
            tag("effect.critical", "A critical hit or heal, on the one application that was");

    public static final GameplayTag EFFECT_BUFF = tag("effect.buff", "Good for whoever has it — what a dispel removes");
    public static final GameplayTag EFFECT_DEBUFF =
            tag("effect.debuff", "Bad for whoever has it — what a cleanse removes");
    public static final GameplayTag EFFECT_COST = tag("effect.cost", "An ability's cost");
    public static final GameplayTag EFFECT_COOLDOWN = tag("effect.cooldown", "An ability's cooldown");
    /**
     * GASDocumentation's {@code Effect.RemoveOnDeath}: an effect with this among its asset tags comes off when its body
     * dies, whether or not the death clears every effect (the ability system's Clear On Death). Read by the framework.
     */
    public static final GameplayTag EFFECT_REMOVE_ON_DEATH =
            tag("effect.remove_on_death", "Taken off when its body dies, whatever else the death keeps");

    // ---- sides ----

    /*
     * Three sides, and nobody put on any of them by default — a developer puts a body on one (Set Team) where they want
     * it (es-builtin-res sheet). Friendly and the monsters take each other as two teams do, hostile;
     * the neutral side is neutral to
     * both, both ways, as Teams.registerStandard declares.
     */

    public static final GameplayTag TEAM_FRIENDLY =
            tag("team.friendly", "The friendly side — the players' and their allies'");

    public static final GameplayTag TEAM_MONSTERS = tag("team.monsters", "The monsters' side");

    public static final GameplayTag TEAM_NEUTRAL = tag("team.neutral", "Neutral to both other sides, both ways");

    // ---- looks ----

    public static final GameplayTag CUE_HIT = tag("cue.hit", "A blow landing — sparks, a sound");
    public static final GameplayTag CUE_HIT_BLOCKED = tag("cue.hit.blocked", "A blow blocked");
    public static final GameplayTag CUE_HIT_PARRIED = tag("cue.hit.parried", "A blow parried");
    public static final GameplayTag CUE_BURNING = tag("cue.burning", "A body burning — played by the built-in burning");
    public static final GameplayTag CUE_POISONED =
            tag("cue.poisoned", "A body poisoned — played by the built-in poison");
    public static final GameplayTag CUE_STUNNED = tag("cue.stunned", "A body stunned — played by the built-in stun");
    public static final GameplayTag CUE_HEALED = tag("cue.healed", "A body healed — played by the built-in healing");
    public static final GameplayTag CUE_CLEANSED =
            tag("cue.cleansed", "A body cleansed — played by the built-in cleanse");
    public static final GameplayTag CUE_ROOTED = tag("cue.rooted", "A body rooted — played by the built-in root");
    public static final GameplayTag CUE_SILENCED =
            tag("cue.silenced", "A body silenced — played by the built-in silence");
    public static final GameplayTag CUE_DISARMED =
            tag("cue.disarmed", "A body disarmed — played by the built-in disarm");
    public static final GameplayTag CUE_GUARD_BROKEN =
            tag("cue.guard_broken", "A body's guard broken — played by the built-in guard break");
    public static final GameplayTag CUE_POISE_BROKEN =
            tag("cue.poise_broken", "A body's poise broken — played by the built-in poise break");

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
