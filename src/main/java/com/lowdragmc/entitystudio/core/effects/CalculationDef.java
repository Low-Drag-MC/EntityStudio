package com.lowdragmc.entitystudio.core.effects;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * <b>A damage formula an author drew</b> — Unreal's {@code UGameplayEffectExecutionCalculation}
 * Blueprint, as an asset (doc 33 §19, §24).
 *
 * <p>The same document shape an {@link com.lowdragmc.entitystudio.core.ability.AbilityDef} has, for
 * the same reason: a graph <b>and</b> the class defaults around it, which Unreal shows in a Details
 * panel beside the Blueprint and which cannot live on a node an author can delete.
 *
 * @param id       the asset's name — the reference an effect's execution row names
 * @param graph    the formula's graph, as saved; null for one nobody has drawn yet
 * @param settings the class defaults — see {@link CalculationSettings}
 */
public record CalculationDef(String id, @Nullable CompoundTag graph, CalculationSettings settings) {

    /** A reference, as an id — case-folded, for the reason {@code EffectDef.idOf} gives. */
    public static String idOf(String ref) {
        return ref == null ? "" : ref.toLowerCase(Locale.ROOT);
    }

    public CalculationDef {
        id = idOf(id);
        graph = graph == null || graph.isEmpty() ? null : graph;
        settings = settings == null ? CalculationSettings.NONE : settings;
    }

    public static CalculationDef of(String id, @Nullable CompoundTag graph) {
        return new CalculationDef(id, graph, CalculationSettings.NONE);
    }

    /** Whether this asset carries a graph to run. */
    public boolean hasGraph() {
        return graph != null;
    }
}
