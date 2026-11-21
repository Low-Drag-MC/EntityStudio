package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * An effect a setting names, and the numbers it is handed: its parameters (Unreal's Set By Caller). What a field naming
 * an effect holds wherever the effect is put on for it — an attack window's effects, a combo move's start effects, an
 * ability's costs — so an effect that reads a number (a stun's seconds, a cost's amount) can be named there and given
 * it. Unreal has no such field: its ability makes each spec and gives it its numbers in code, which this is the data
 * form of.
 *
 * @param effect     the effect's reference, empty for none
 * @param parameters the numbers its spec is given, by tag — the only ones it gets
 */
public record EffectEntry(String effect, List<Parameter> parameters) {

    public static final EffectEntry EMPTY = new EffectEntry("", List.of());

    /** One number handed to an effect, under its tag. */
    public record Parameter(GameplayTag tag, float value) {

        public Parameter {
            tag = tag == null ? GameplayTag.NONE : tag;
        }
    }

    public EffectEntry {
        effect = effect == null ? "" : effect;
        parameters = parameters == null ? List.of() : List.copyOf(parameters);
    }

    public static EffectEntry of(@Nullable String effect) {
        return new EffectEntry(effect, List.of());
    }

    /** Every reference in {@code effects} given nothing. */
    public static List<EffectEntry> of(@Nullable List<String> effects) {
        List<EffectEntry> entries = new ArrayList<>();
        if (effects != null) {
            for (String effect : effects) {
                entries.add(of(effect));
            }
        }
        return List.copyOf(entries);
    }

    /** The same effect, with {@code tag} given {@code value} — replacing what it was given under it. */
    public EffectEntry with(GameplayTag tag, float value) {
        return new EffectEntry(effect, put(parameters, tag, value));
    }

    /** The same numbers, for another effect. */
    public EffectEntry withEffect(@Nullable String effect) {
        return new EffectEntry(effect, parameters);
    }

    public EffectEntry withParameters(@Nullable List<Parameter> parameters) {
        return new EffectEntry(effect, parameters);
    }

    public boolean isEmpty() {
        return effect.isEmpty();
    }

    /** The tags it is given numbers under; a row with no tag yet gives nothing, as {@link #giveTo} says. */
    public List<GameplayTag> tags() {
        return parameters.stream()
                .map(Parameter::tag)
                .filter(GameplayTag::isValid)
                .toList();
    }

    /** Gives a spec of the effect its numbers; a row with no tag gives nothing. */
    public void giveTo(EffectSpec spec) {
        for (Parameter parameter : parameters) {
            if (parameter.tag().isValid()) {
                spec.setByCaller(parameter.tag(), parameter.value());
            }
        }
    }

    /** {@code rows} with {@code tag} given {@code value}: in its place when it is there, last when it is not. */
    public static List<Parameter> put(List<Parameter> rows, GameplayTag tag, float value) {
        List<Parameter> put = new ArrayList<>(rows);
        for (int i = 0; i < put.size(); i++) {
            if (put.get(i).tag() == tag) {
                put.set(i, new Parameter(tag, value));
                return List.copyOf(put);
            }
        }
        put.add(new Parameter(tag, value));
        return List.copyOf(put);
    }
}
