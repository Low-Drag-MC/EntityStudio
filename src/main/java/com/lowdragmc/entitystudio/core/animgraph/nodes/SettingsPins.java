package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The settings fields an author wired, written into the instance's own copy each update — Unreal's exposed-value
 * handler, which copies a node's pinned properties from their pins into the node before it updates
 * ({@code GetEvaluateGraphExposedInputs().Execute}).
 *
 * <p>Into a copy, not the node's settings: a compiled node is shared by every instance of the graph and only its state
 * slot is per instance, where Unreal's node structs live inside each anim instance and can be written in place. A node
 * with nothing wired keeps the shared object and pays nothing ({@link #instanceCopy}).
 *
 * <p>A field the editor may pin is a top-level {@code float}, {@code boolean} or {@code Vector3f}
 * ({@code SettingsRows}).
 */
public final class SettingsPins {

    /** One wired field: the value or vector pin that drives it, and the field it writes. */
    public record Entry(@Nullable ValuePin pin, @Nullable VectorPin vector, Field field) {
        public Entry(ValuePin pin, Field field) {
            this(pin, null, field);
        }

        public Entry(VectorPin vector, Field field) {
            this(null, vector, field);
        }
    }

    public static final SettingsPins NONE = new SettingsPins(List.of());

    private final List<Entry> entries;

    public SettingsPins(List<Entry> entries) {
        this.entries = List.copyOf(entries);
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** The settings an instance reads: the shared object when nothing is wired, a copy of it otherwise. */
    public Object instanceCopy(Object settings) {
        if (entries.isEmpty() || settings == null) {
            return settings;
        }
        try {
            Constructor<?> constructor = settings.getClass().getConstructor();
            Object copy = constructor.newInstance();
            // shallow but for vectors, which a pin writes into: a nested table is read-only and can stay shared
            for (Field field : settings.getClass().getFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && !Modifier.isFinal(field.getModifiers())) {
                    Object value = field.get(settings);
                    field.set(copy, value instanceof Vector3f vector ? new Vector3f(vector) : value);
                }
            }
            return copy;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot copy " + settings.getClass().getSimpleName(), e);
        }
    }

    /** Evaluates every wired field into {@code settings} — the instance's copy. */
    public void apply(AnimGraphInstance instance, Object settings) {
        // indexed: an iterator is an allocation per node per frame, and a frame allocates nothing
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            try {
                if (entry.vector() != null) {
                    entry.vector().eval(instance, (Vector3f) entry.field().get(settings));
                    continue;
                }
                float value = entry.pin().eval(instance);
                if (entry.field().getType() == boolean.class) {
                    entry.field().setBoolean(settings, value > 0.5f);
                } else {
                    entry.field().setFloat(settings, value);
                }
            } catch (IllegalAccessException e) {
                throw new IllegalStateException("cannot write " + entry.field().getName(), e);
            }
        }
    }
}
