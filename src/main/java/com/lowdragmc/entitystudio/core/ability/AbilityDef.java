package com.lowdragmc.entitystudio.core.ability;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Something a body can be granted and then do — Unreal's {@code UGameplayAbility}, as an authored asset.
 *
 * <p>The body is this asset's own graph, with its own entry points ({@code Activate Ability},
 * {@code On End Ability}), library and variables, deserialised into an {@code EsAbilityGraph} and run by an
 * {@code AbilityActivation}. Stored as a tag rather than a parsed graph, as {@code ScriptComponent} keeps a script:
 * the server, the editor and a test each build their own from it.
 *
 * <p>The gates are {@link AbilitySettings}, beside the graph rather than in it — Unreal's class defaults — because
 * each is enforced before the graph is entered.
 *
 * <p>The graph is null for an asset with none, such as an ability
 * {@linkplain com.lowdragmc.entitystudio.runtime.ability.GameplayAbility written in Java}.
 *
 * @param id       the asset's name — the reference that named it, as for an effect
 * @param graph    the ability's graph, as saved; null for one with no graph at all
 * @param settings the gates — tags, cost, cooldown
 */
public record AbilityDef(String id, @Nullable CompoundTag graph, AbilitySettings settings) {

    /** A reference, as an id — case-folded, for the reason {@code EffectDef.idOf} gives. */
    public static String idOf(String ref) {
        return ref == null ? "" : ref.toLowerCase(Locale.ROOT);
    }

    public AbilityDef {
        id = idOf(id);
        // An empty tag is folded to null: an empty graph and no graph are one state.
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
     * <p>⚠️ Not "whether there is anything to run" — a Java ability has no graph; ask
     * {@code AbilityActivation.hasEntry()} for that.
     */
    public boolean hasGraph() {
        return graph != null;
    }
}
