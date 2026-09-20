package com.lowdragmc.entitystudio.runtime.combat;

import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>What the author wrote on the attack window</b>, carried by every hit it produces and
 * interpreted by nobody in the framework (design doc 32 §3.2): a tag — {@code Light},
 * {@code Heavy}, {@code GuardBreak} — and a set of named values — a damage number, a multiplier,
 * the id of a status effect. Unreal has no exact counterpart because a GAS ability carries its
 * own numbers; here the window is authored on the montage and the script that answers the hit
 * reads what the window said.
 *
 * <p>Values are strings because that is what a Details row edits; {@link #number} reads one as a
 * float for the common case.
 *
 * @param tag    the window's name — what {@code On Hit} filters on
 * @param effect the {@code es_effect} the window applies to whatever it hits, or empty. ⚠️ A field
 *               of its own rather than a reserved key in {@code data}: it is the one value the
 *               <b>framework</b> reads rather than the author's graph, so it gets a picker in the
 *               Details pane instead of a text row somebody has to know the spelling of — the rule
 *               this project has been bitten by three times (doc 33 §14)
 * @param data   the named values, in the order they were authored; never null, unmodifiable
 */
public record HitPayload(String tag, String effect, Map<String, String> data) {

    public static final HitPayload EMPTY = new HitPayload("", "", Map.of());

    public HitPayload {
        tag = tag == null ? "" : tag;
        effect = effect == null ? "" : effect;
        data = data == null ? Map.of() : data;
    }

    /** Whether this window applies an effect of its own when it lands. */
    public boolean hasEffect() {
        return !effect.isEmpty();
    }

    /** One from the window's rows; blank keys are skipped, a repeated key keeps its last value. */
    public static HitPayload of(String tag, List<? extends Entry> entries) {
        return of(tag, "", entries);
    }

    public static HitPayload of(String tag, String effect, List<? extends Entry> entries) {
        if (entries == null || entries.isEmpty()) {
            return new HitPayload(tag, effect, Map.of());
        }
        Map<String, String> data = new LinkedHashMap<>();
        for (Entry entry : entries) {
            if (entry != null && !entry.key().isBlank()) {
                data.put(entry.key(), entry.value() == null ? "" : entry.value());
            }
        }
        return new HitPayload(tag, effect, Collections.unmodifiableMap(data));
    }

    /** The value under {@code key}, or null. */
    @Nullable
    public String get(String key) {
        return data.get(key);
    }

    public boolean has(String key) {
        return data.containsKey(key);
    }

    /** The value under {@code key} as a number, or {@code fallback} when absent or not one. */
    public float number(String key, float fallback) {
        String raw = data.get(key);
        if (raw == null) {
            return fallback;
        }
        try {
            return Float.parseFloat(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** One authored row: a key and its value. */
    public interface Entry {
        String key();

        String value();
    }
}
