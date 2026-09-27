package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.movement.MoverDebugCategory;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>Every {@link DebugCategory} anyone has registered</b> — Unreal's
 * {@code IGameplayDebugger::RegisterCategory}.
 *
 * <p>Global and append-only, like the movement registries, and registering twice under one id hands
 * back the first registration. The order is the order they were registered in, which is the order the
 * surfaces draw them in.
 *
 * <p>⚠️ <b>Both sides must register the same ones</b>, and at common setup: a category is a reading
 * the server takes and a client decodes. One the client lacks is skipped rather than fatal — see
 * {@link DebugReading#STREAM_CODEC} — but it is also never shown.
 */
public final class DebugCategories {

    private static final Map<String, DebugCategory<?>> BY_ID = new LinkedHashMap<>();
    /**
     * A snapshot of {@link #BY_ID}'s values, replaced whole on every registration: the server thread
     * collects and the client thread describes, and neither should take a lock to read a list that
     * stops changing once setup is over.
     */
    private static volatile List<DebugCategory<?>> all = List.of();

    private DebugCategories() {
    }

    /**
     * Adds a category to both surfaces. Call it from common setup, on both sides.
     *
     * @return what is registered under that id now — {@code category}, or whatever got there first
     */
    @SuppressWarnings("unchecked")
    public static synchronized <R> DebugCategory<R> register(DebugCategory<R> category) {
        DebugCategory<?> existing = BY_ID.get(category.id());
        if (existing != null) {
            return (DebugCategory<R>) existing;
        }
        BY_ID.put(category.id(), category);
        all = List.copyOf(BY_ID.values());
        return category;
    }

    /** The shipped ones — called from {@code EntityStudio}'s common setup. */
    public static void bootstrap() {
        register(AbilityDebugCategory.INSTANCE);
        register(MoverDebugCategory.INSTANCE);
    }

    /** Every registered category, in the order they were registered. */
    public static List<DebugCategory<?>> all() {
        return all;
    }

    /** Those drawn on one side of the overlay, in order. */
    public static List<DebugCategory<?>> on(DebugCategory.Side side) {
        List<DebugCategory<?>> found = new ArrayList<>();
        for (DebugCategory<?> category : all) {
            if (category.side() == side) {
                found.add(category);
            }
        }
        return found;
    }

    @Nullable
    public static DebugCategory<?> byId(String id) {
        for (DebugCategory<?> category : all) {
            if (category.id().equals(id)) {
                return category;
            }
        }
        return null;
    }

    /**
     * <b>Reads a body</b>, every category at once — on the server thread.
     *
     * <p>⚠️ A category that throws costs its own reading and nothing else: this runs inside the
     * server tick, and one mod's broken debug category must not stop the others' or the tick.
     */
    public static DebugReading collect(Entity body) {
        Map<String, Object> readings = new LinkedHashMap<>();
        for (DebugCategory<?> category : all) {
            try {
                Object reading = category.collect(body);
                if (reading != null) {
                    readings.put(category.id(), reading);
                }
            } catch (RuntimeException e) {
                WarnOnce.warn("debug-collect-" + category.id(),
                        "the debugger's '{}' category could not read {}: {}", category.id(), body, e);
            }
        }
        return new DebugReading(body.getId(), readings);
    }

    /**
     * <b>Describes one category of a reading</b> — what both surfaces call, so each says the same
     * lines.
     *
     * <p>⚠️ A category that throws draws its failure instead, in its own panel: this runs while a
     * frame is being drawn, and the other categories — and the frame — must survive it.
     */
    public static <R> void describe(DebugCategory<R> category, DebugReading reading,
                                    @Nullable Entity local, List<DebugLine> into) {
        try {
            category.describe(reading.get(category), local, into);
        } catch (RuntimeException e) {
            WarnOnce.warn("debug-describe-" + category.id(),
                    "the debugger's '{}' category could not describe its reading: {}", category.id(), e);
            into.add(new DebugLine("  could not describe this reading: " + e, DebugLine.BAD));
        }
    }
}
