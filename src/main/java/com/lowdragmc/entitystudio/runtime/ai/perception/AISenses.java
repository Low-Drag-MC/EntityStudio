package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.PredictionSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.PredictionSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TeamSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TeamSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TouchSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TouchSenseConfig;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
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
    public static final String TOUCH = TouchSense.ID;
    public static final String TEAM = TeamSense.ID;
    public static final String PREDICTION = PredictionSense.ID;

    /** @param sense null for a kind of config with no sense of its own — {@link ScriptSenseConfig}'s */
    private record Entry(@Nullable Supplier<? extends AISense> sense, Supplier<? extends AISenseConfig> config) {
    }

    private static final Map<String, Entry> BY_ID = new LinkedHashMap<>();
    /** Where senses that are not declared here come from, for a choice to offer them — the sense assets of a library. */
    private static final List<Supplier<? extends Collection<String>>> SENSE_SOURCES = new ArrayList<>();

    static {
        register(SIGHT, SightSense::new, SightSenseConfig::new);
        register(HEARING, HearingSense::new, HearingSenseConfig::new);
        register(DAMAGE, DamageSense::new, DamageSenseConfig::new);
        register(TOUCH, TouchSense::new, TouchSenseConfig::new);
        register(TEAM, TeamSense::new, TeamSenseConfig::new);
        register(PREDICTION, PredictionSense::new, PredictionSenseConfig::new);
        registerConfigType(ScriptSenseConfig.TYPE, ScriptSenseConfig::new);
    }

    private AISenses() {
    }

    /** Declares a sense: what each level makes of it, and a fresh config of it with its defaults. */
    public static synchronized void register(String id, Supplier<? extends AISense> sense,
                                             Supplier<? extends AISenseConfig> config) {
        BY_ID.putIfAbsent(id, new Entry(sense, config));
    }

    /**
     * Declares a kind of config that names its sense in a field, with no sense of its own — offered in an
     * {@code ai_perception}'s list and kept on disk under {@code type} ({@link AISenseConfig#configType}).
     */
    public static synchronized void registerConfigType(String type, Supplier<? extends AISenseConfig> config) {
        BY_ID.putIfAbsent(type, new Entry(null, config));
    }

    /**
     * Adds where more senses come from, for the choices that offer senses ({@link #senseIds}) — an editor's sense
     * assets. Called where the library is, never where a level runs.
     */
    public static synchronized void addSenseSource(Supplier<? extends Collection<String>> source) {
        SENSE_SOURCES.add(source);
    }

    /** Whether {@code id} is a sense declared here — not a sense asset, not a kind of config alone. */
    public static synchronized boolean contains(String id) {
        Entry entry = BY_ID.get(id);
        return entry != null && entry.sense() != null;
    }

    /** The sense's own instance for a level, or null when nothing declares {@code id} as a sense. */
    @Nullable
    static synchronized AISense createSense(String id) {
        Entry entry = BY_ID.get(id);
        return entry == null || entry.sense() == null ? null : entry.sense().get();
    }

    /** A fresh config of the kind {@code type}, with its defaults, or null when nothing declares it. */
    @Nullable
    public static synchronized AISenseConfig createConfig(String type) {
        Entry entry = BY_ID.get(type);
        return entry == null ? null : entry.config().get();
    }

    /**
     * The kinds of config, in the order they were declared — what an {@code ai_perception}'s list offers: the declared
     * senses, and {@link ScriptSenseConfig#TYPE}. Not a list of senses — {@link #senseIds} is.
     */
    public static synchronized List<String> configTypes() {
        return List.copyOf(BY_ID.keySet());
    }

    /**
     * Every sense there is to name — the declared ones, then the sense assets an editor's library holds — for a
     * choice of a sense: a pin, a field, a stimulus's sense.
     */
    public static List<String> senseIds() {
        List<String> ids = new ArrayList<>();
        List<Supplier<? extends Collection<String>>> sources;
        synchronized (AISenses.class) {
            BY_ID.forEach((id, entry) -> {
                if (entry.sense() != null) {
                    ids.add(id);
                }
            });
            sources = List.copyOf(SENSE_SOURCES);
        }
        // ⚠️ outside the lock: a source is an editor's library, which may read files — a level's thread asking what
        // is declared should not wait on it
        for (Supplier<? extends Collection<String>> source : sources) {
            for (String id : source.get()) {
                if (!ids.contains(id)) {
                    ids.add(id);
                }
            }
        }
        return ids;
    }

    /** The translation key of a sense's name — {@code es:sight} is {@code es.perception.sense.es.sight}. */
    private static String nameKey(String id) {
        return "es.perception.sense." + id.replace(':', '.');
    }

    /**
     * What to show for a sense or a kind of config: the declared ones' translated names, a sense asset by its reference
     * as it is.
     */
    public static synchronized String displayKey(String id) {
        return BY_ID.containsKey(id) ? nameKey(id) : id;
    }
}
