package com.lowdragmc.entitystudio.runtime.tags;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.BuiltInEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;

/**
 * The tags the framework itself names, declared at common setup on both sides — Unreal's
 * {@code UE_DEFINE_GAMEPLAY_TAG} for the engine's own.
 *
 * <p>Few, on purpose. What is here is the roots a picker opens on, so the convention is visible before an author has
 * written a table — {@code ability.*} for what a thing can do, {@code state.*} for what it is, {@code cooldown.*},
 * {@code event.*}, {@code cue.*}, {@code data.*} for the tags Set By Caller numbers are passed under, {@code input.*}
 * for the bindings, {@code team.*} for the sides — and the handful of tags framework code reads or writes itself.
 * Everything a game names is a table's business ({@code es_tags} assets), not this class's; an add-on declares its own
 * the same way from its own constructor.
 *
 * <p>The convention is Unreal's community one (Lyra, the Action RPG sample), not an engine rule; it is the shape every
 * tutorial assumes, which is why it is the default here. Nothing in the framework matches on a root.
 */
public final class EsGameplayTags {

    private static final String SOURCE = EntityStudio.MODID;

    public static final GameplayTag ABILITY = GameplayTag.of("ability");
    public static final GameplayTag STATE = GameplayTag.of("state");
    public static final GameplayTag COOLDOWN = GameplayTag.of("cooldown");
    public static final GameplayTag EVENT = GameplayTag.of("event");
    public static final GameplayTag CUE = GameplayTag.of("cue");
    public static final GameplayTag DATA = GameplayTag.of("data");
    public static final GameplayTag INPUT = GameplayTag.of("input");
    public static final GameplayTag EFFECT = GameplayTag.of("effect");
    /** The root a team's tag sits under — what Set Team puts a body on (doc 52 §4.19.21). */
    public static final GameplayTag TEAM = GameplayTag.of("team");

    /** Held by a body whose health reached zero, from the moment it died (doc 52 §4.18.7). */
    public static final GameplayTag STATE_DEAD = GameplayTag.of("state.dead");
    /**
     * Held while a dead body is still dying — a death ability lists it among the tags its activation owns — and the body
     * stays in the world until it goes ({@code BodyDeaths}).
     */
    public static final GameplayTag STATE_DYING = GameplayTag.of("state.dying");
    /** Sent to a body's ability system when it dies, from its killer — Lyra's {@code GameplayEvent.Death}. */
    public static final GameplayTag EVENT_DEATH = GameplayTag.of("event.death");

    private static boolean bootstrapped;

    private EsGameplayTags() {}

    public static synchronized void bootstrap() {
        if (bootstrapped) {
            return;
        }
        bootstrapped = true;
        GameplayTags.define(
                ABILITY.name(), "What a thing can do — one child per ability, matched by Cancel/Block", SOURCE);
        GameplayTags.define(
                STATE.name(),
                "What a thing is right now — stunned, armed, dead; granted by effects and windows",
                SOURCE);
        GameplayTags.define(COOLDOWN.name(), "An ability is on cooldown while its cooldown tag is held", SOURCE);
        GameplayTags.define(
                EVENT.name(), "Something that happened — sent to an ability system, may trigger abilities", SOURCE);
        GameplayTags.define(CUE.name(), "A cosmetic response — sound, effect, shake — addressed by tag", SOURCE);
        GameplayTags.define(DATA.name(), "The tag a number is passed into an effect under (SetByCaller)", SOURCE);
        GameplayTags.define(INPUT.name(), "An input binding an ability activates from", SOURCE);
        GameplayTags.define(EFFECT.name(), "What an effect is — for immunity, removal and stacking queries", SOURCE);
        GameplayTags.define(
                TEAM.name(),
                "A side — what Set Team puts a body on; how sides take each other is a team " + "settings table's",
                SOURCE);
        GameplayTags.define(STATE_DEAD.name(), "Health reached zero", SOURCE);
        GameplayTags.define(STATE_DYING.name(), "Dead and still dying — the body stays until this goes", SOURCE);
        GameplayTags.define(
                EVENT_DEATH.name(), "This body died — instigator the killer, magnitude the killing blow", SOURCE);
        GameplayTags.define(
                BuiltInEffects.VANILLA_DAMAGE.name(),
                "Minecraft's own hit, as the effect a body with an ability system takes it through",
                SOURCE);
        GameplayTags.define(
                BuiltInEffects.VANILLA_HEALING.name(),
                "Minecraft's own healing — regeneration, a potion — as the effect it arrives through",
                SOURCE);
    }
}
