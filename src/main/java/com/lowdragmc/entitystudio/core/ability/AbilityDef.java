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
 * on. A Custom Script Event on a shared script has none of those, and no amount of adding to it produces
 * them: six abilities on one character were six blocks in one graph reading one another's
 * variables, and "this ability" had no meaning inside any of them.
 *
 * <p>So the payload is a graph model, deserialised into an {@code EsAbilityGraph} and run by an
 * {@code AbilityActivation}. Stored as a tag rather than a parsed graph for the reason
 * {@code ScriptComponent} keeps a script as one: the server, the editor and a test each build their
 * own from it, and the library stays lazy.
 *
 * <h2>The gates are {@link AbilitySettings}, beside the graph rather than in it</h2>
 *
 * <p>⚠️ Which is Unreal's arrangement — they are class defaults, not nodes — and the reason is that
 * every one of them is enforced <b>before</b> the graph is entered. A gate written as the first
 * branch of the graph is a gate that has already run the ability.
 *
 * <p>⚠️⚠️ Still to come: Unreal's instancing policy (doc 33 §32.3). The activation routes — by handle, by tag, by
 * event and by input — are done.
 *
 * <h2>⚠️ The graph is nullable, and that is the honest shape</h2>
 *
 * <p>It used to be normalised to an empty {@code CompoundTag}, so an ability
 * {@linkplain com.lowdragmc.entitystudio.runtime.ability.GameplayAbility written in Java} carried a
 * graph it would never run and "no body" was indistinguishable from "a body with nothing in it".
 * Null now means what it says: this asset has no graph, and whatever runs it is not a graph.
 *
 * @param id       the asset's name — the reference that named it, as for an effect
 * @param graph    the ability's graph, as saved; <b>null</b> for one with no graph at all
 * @param settings the gates — tags, cost, cooldown
 */
public record AbilityDef(String id, @Nullable CompoundTag graph, AbilitySettings settings) {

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
        // ⚠️ An empty tag is folded to null rather than kept: a graph asset that was saved with
        // nothing in it and an ability that has no graph are the same thing to everything that
        // reads this, and two spellings of one state is how `hasGraph` came to be needed at all.
        graph = graph == null || graph.isEmpty() ? null : graph;
        settings = settings == null ? AbilitySettings.NONE : settings;
    }

    /** An ability with a body and no gates — what an author has until they add one. */
    public static AbilityDef of(String id, @Nullable CompoundTag graph) {
        return new AbilityDef(id, graph, AbilitySettings.NONE);
    }

    public static AbilityDef of(String id, @Nullable CompoundTag graph, AbilitySettings settings) {
        return new AbilityDef(id, graph, settings);
    }

    /**
     * Whether this asset carries a graph.
     *
     * <p>⚠️ <b>Not</b> "whether there is anything to run" — that was the old wording and it is wrong
     * now: an ability registered in Java has no graph and plenty to run. Ask
     * {@code AbilityActivation.hasEntry()} for that question, which is the one that knows about
     * both routes.
     */
    public boolean hasGraph() {
        return graph != null;
    }
}
