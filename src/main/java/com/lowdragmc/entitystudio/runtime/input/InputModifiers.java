package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.input.modifiers.DeadZoneModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.NegateModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.ResponseCurveModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.ScalarModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.ScaleByDeltaTimeModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.SmoothModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.SwizzleModifier;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** Every kind of {@link InputModifier} anyone has declared. See {@link InputTriggers}. */
public final class InputModifiers {

    /**
     * What the {@code +} on a modifier list adds: the one a key's binding most often needs, as S and D on a 2D move do.
     * Not the first id by alphabet, Dead Zone, which does nothing to a key.
     */
    public static final String FRESH = NegateModifier.ID;

    private static final Map<String, Supplier<InputModifier>> BY_ID = new LinkedHashMap<>();

    static {
        register(NegateModifier.ID, NegateModifier::new);
        register(SwizzleModifier.ID, SwizzleModifier::new);
        register(DeadZoneModifier.ID, DeadZoneModifier::new);
        register(ScalarModifier.ID, ScalarModifier::new);
        register(ScaleByDeltaTimeModifier.ID, ScaleByDeltaTimeModifier::new);
        register(SmoothModifier.ID, SmoothModifier::new);
        register(ResponseCurveModifier.ID, ResponseCurveModifier::new);
    }

    private InputModifiers() {}

    public static synchronized void register(String id, Supplier<InputModifier> factory) {
        BY_ID.putIfAbsent(id, factory);
    }

    /** A fresh instance with default settings, or null when nothing claims that id. */
    public static synchronized InputModifier create(String id) {
        Supplier<InputModifier> factory = BY_ID.get(id);
        return factory == null ? null : factory.get();
    }

    public static synchronized Set<String> ids() {
        return Set.copyOf(BY_ID.keySet());
    }

    /** A kind's name in the lang file: {@code es:negate} → {@code es.input.modifier.es_negate}. See {@link InputTriggers}. */
    public static String labelKey(String id) {
        return "es.input.modifier." + id.replace(':', '_');
    }
}
