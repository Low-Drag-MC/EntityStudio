package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemReading;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionReading;
import com.lowdragmc.entitystudio.runtime.collision.ColliderReading;
import com.lowdragmc.entitystudio.runtime.control.ControllerReading;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMoverReading;
import com.lowdragmc.entitystudio.runtime.movement.MoverReading;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptReading;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeReading;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingReading;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Every {@link ComponentReading} anyone has registered</b>, and which of them apply to a component.
 *
 * <p>Global and append-only; registering an id twice hands back the first registration. Call
 * {@link #register} at common setup, on both sides — one the client lacks is skipped on the way in
 * ({@link ComponentReport#STREAM_CODEC}) rather than fatal, but also never shown.
 *
 * <p>Which readings apply to a class is worked out once per class and kept
 * ({@link DebugClassChain}), and forgotten whenever something registers — the same shape as
 * {@code MemberTargets}.
 */
public final class ComponentReadings {

    private static final Map<String, ComponentReading<?, ?>> BY_ID = new LinkedHashMap<>();
    /** class → the readings registered on exactly that class, in registration order. */
    private static final Map<Class<?>, List<ComponentReading<?, ?>>> BY_TARGET = new LinkedHashMap<>();
    /** class → every reading that applies to it, base class first. Cleared by {@link #register}. */
    private static final Map<Class<?>, List<ComponentReading<?, ?>>> RESOLVED = new ConcurrentHashMap<>();
    /**
     * {@link #BY_ID}, replaced whole on registration: the server thread collects and the client thread
     * decodes, and neither should lock a map that stops changing once setup is over.
     */
    private static volatile Map<String, ComponentReading<?, ?>> byIdView = Map.of();

    private ComponentReadings() {}

    /**
     * Adds a reading. Call it from common setup, on both sides.
     *
     * @return what is registered under that id now — {@code reading}, or whatever got there first
     */
    @SuppressWarnings("unchecked")
    public static synchronized <C, R> ComponentReading<C, R> register(ComponentReading<C, R> reading) {
        ComponentReading<?, ?> existing = BY_ID.get(reading.id());
        if (existing != null) {
            if (existing != reading) {
                // two mods choosing one id: the second is not shown, and that should not be silent
                WarnOnce.warn(
                        "debug-reading-id-" + reading.id(),
                        "a debugger reading '{}' is already registered ({}); {} was not added",
                        reading.id(),
                        existing,
                        reading);
            }
            return (ComponentReading<C, R>) existing;
        }
        BY_ID.put(reading.id(), reading);
        BY_TARGET.computeIfAbsent(reading.target(), k -> new ArrayList<>()).add(reading);
        byIdView = Map.copyOf(BY_ID);
        RESOLVED.clear();
        return reading;
    }

    /** The shipped ones — called from {@code EntityStudio}'s common setup. */
    public static void bootstrap() {
        register(MoverReading.INSTANCE);
        register(CharacterMoverReading.INSTANCE);
        register(AbilitySystemReading.INSTANCE);
        register(ColliderReading.INSTANCE);
        register(ControllerReading.INSTANCE);
        register(PerceptionReading.INSTANCE);
        register(ScriptReading.INSTANCE);
        register(MotionWarpingReading.INSTANCE);
        register(StateTreeReading.INSTANCE);
    }

    @Nullable
    public static ComponentReading<?, ?> byId(String id) {
        return byIdView.get(id);
    }

    /** Every reading that applies to a component of {@code type}, base class first. */
    public static List<ComponentReading<?, ?>> forClass(Class<?> type) {
        List<ComponentReading<?, ?>> found = RESOLVED.get(type);
        return found != null ? found : resolve(type);
    }

    /**
     * ⚠️ Resolves <b>and stores</b> under the registry's lock: stored outside it, a {@link #register} that
     * cleared the cache between the two would have the stale list put straight back, for good.
     */
    private static synchronized List<ComponentReading<?, ?>> resolve(Class<?> type) {
        List<ComponentReading<?, ?>> cached = RESOLVED.get(type);
        if (cached != null) {
            return cached;
        }
        List<ComponentReading<?, ?>> found = new ArrayList<>();
        for (Class<?> level : DebugClassChain.of(type)) {
            List<ComponentReading<?, ?>> here = BY_TARGET.get(level);
            if (here != null) {
                found.addAll(here);
            }
        }
        List<ComponentReading<?, ?>> result = List.copyOf(found);
        RESOLVED.put(type, result);
        return result;
    }

    /**
     * <b>Reads a component</b>, every reading that applies to it — on the server thread.
     *
     * <p>⚠️ A reading that throws costs its own entry and nothing else: this runs inside the server
     * tick, and one mod's broken debugger must not stop the others' or the tick.
     */
    public static ComponentReport collect(ComponentAddress address, ESComponent component) {
        Map<String, Object> readings = new LinkedHashMap<>();
        for (ComponentReading<?, ?> reading : forClass(component.getClass())) {
            try {
                Object value = read(reading, component);
                if (value != null) {
                    readings.put(reading.id(), value);
                }
            } catch (Exception | LinkageError e) {
                // ⚠️ LinkageError too: this is the server tick, and another mod's reading that reaches for a
                // class this side lacks (a client one, on a dedicated server) must cost its entry, not the tick
                WarnOnce.warn(
                        "debug-read-" + reading.id(),
                        "the debugger's '{}' reading could not read {}: {}",
                        reading.id(),
                        component,
                        e);
            }
        }
        return new ComponentReport(address, true, readings);
    }

    @SuppressWarnings("unchecked")
    private static <C> Object read(ComponentReading<C, ?> reading, ESComponent component) {
        return reading.read((C) component);
    }
}
