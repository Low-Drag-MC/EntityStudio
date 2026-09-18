package com.lowdragmc.entitystudio.core.ability;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * <b>Something a body can be given and then do</b> — Unreal's {@code UGameplayAbility}, as an
 * authored asset.
 *
 * <p>An ability is not a function call. It is a thing that is <b>granted</b> (so that having it and
 * using it are different questions), that can be <b>refused</b> (by a cost it cannot pay, a cooldown,
 * a tag it is blocked by), that <b>runs over time</b> and can be interrupted, and that <b>ends</b>.
 * A body that can do six things has six of these on it, and every gate the designer wants is a
 * property of one of them rather than a branch in a script.
 *
 * <h2>The body is a graph — this asset's own</h2>
 *
 * <p>⚠️⚠️ <b>It used to be the name of a custom event on the owner's script</b>, which was the
 * shortest thing that made M1's loop run and was the wrong shape. An ability's graph has its own
 * entry points ({@code Activate Ability}, {@code On End Ability}), its own library (the
 * ability-scoped calls and the tasks), its own variables, and an activation with a lifetime to run
 * on. A Custom Event on a shared script has none of those, and no amount of adding to it produces
 * them: six abilities on one character were six blocks in one graph reading one another's
 * variables, and "this ability" had no meaning inside any of them.
 *
 * <p>So the payload is a graph model, deserialised into an {@code EsAbilityGraph} and run by an
 * {@code AbilityActivation}. Stored as a tag rather than a parsed graph for the reason
 * {@code ScriptComponent} keeps a script as one: the server, the editor and a test each build their
 * own from it, and the library stays lazy.
 *
 * <p>⚠️⚠️ <b>The gates are not here yet</b> (doc 33 §6.1b, M4): the four tag sets (cancel / block /
 * required / blocked), cost and cooldown as effects applied to oneself, instancing policy, the four
 * activation routes. Each is a field on this record when the machinery that reads it lands.
 *
 * @param id    the asset's name — the reference that named it, as for an effect
 * @param graph the ability's graph, as saved; empty for an ability with no body yet
 */
public record AbilityDef(String id, CompoundTag graph) {

    /**
     * <b>A reference, as an id</b> — case-folded; see {@code EffectDef.idOf} for why the id is not
     * simply the reference and why every comparison has to come through a method rather than an
     * {@code equals} on a raw string.
     */
    public static String idOf(String ref) {
        return ref == null ? "" : ref.toLowerCase(Locale.ROOT);
    }

    public AbilityDef {
        id = idOf(id);
        graph = graph == null ? new CompoundTag() : graph;
    }

    public static AbilityDef of(String id, @Nullable CompoundTag graph) {
        return new AbilityDef(id, graph);
    }

    /** Whether there is anything to run. An ability with no graph is a grant and nothing else. */
    public boolean hasGraph() {
        return !graph.isEmpty();
    }
}
