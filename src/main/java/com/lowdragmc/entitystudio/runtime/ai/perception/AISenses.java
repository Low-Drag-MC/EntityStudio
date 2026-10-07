package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightSenseConfig;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * <b>Every sense anyone has declared</b> (doc 50 §6.3) — Unreal's sense classes, by id: what each level's
 * {@link PerceptionSystem} makes one of, and what an {@code ai_perception}'s list offers a config of.
 *
 * <p>By id, never by index: a saved config is its sense's id and its own fields. Unreal numbers its senses in the
 * order they were first used ({@code AISense.cpp:91-101}) and so must never put a number anywhere it lasts; here
 * nothing does.
 */
public final class AISenses {

    public static final String SIGHT = SightSense.ID;
    public static final String HEARING = HearingSense.ID;
    public static final String DAMAGE = DamageSense.ID;

    private record Entry(Supplier<? extends AISense> sense, Supplier<? extends AISenseConfig> config) {
    }

    private static final Map<String, Entry> BY_ID = new LinkedHashMap<>();

    static {
        register(SIGHT, SightSense::new, SightSenseConfig::new);
        register(HEARING, HearingSense::new, HearingSenseConfig::new);
        register(DAMAGE, DamageSense::new, DamageSenseConfig::new);
    }

    private AISenses() {
    }

    /** Declares a sense: what each level makes of it, and a fresh config of it with its defaults. */
    public static synchronized void register(String id, Supplier<? extends AISense> sense,
                                             Supplier<? extends AISenseConfig> config) {
        BY_ID.putIfAbsent(id, new Entry(sense, config));
    }

    public static synchronized boolean contains(String id) {
        return BY_ID.containsKey(id);
    }

    /** The sense's own instance for a level, or null when nothing declares {@code id}. */
    @Nullable
    static synchronized AISense createSense(String id) {
        Entry entry = BY_ID.get(id);
        return entry == null ? null : entry.sense().get();
    }

    /** A fresh config of the sense, with its defaults, or null when nothing declares {@code id}. */
    @Nullable
    public static synchronized AISenseConfig createConfig(String id) {
        Entry entry = BY_ID.get(id);
        return entry == null ? null : entry.config().get();
    }

    /** The declared senses, in the order they were — the order the Inspector offers them. */
    public static synchronized List<String> ids() {
        return List.copyOf(BY_ID.keySet());
    }

    /** The translation key of a sense's name — {@code es:sight} is {@code es.perception.sense.es.sight}. */
    public static String nameKey(String id) {
        return "es.perception.sense." + id.replace(':', '.');
    }
}
