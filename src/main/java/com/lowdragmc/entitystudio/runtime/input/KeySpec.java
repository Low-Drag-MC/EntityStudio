package com.lowdragmc.entitystudio.runtime.input;

import java.util.Locale;

/**
 * Which physical thing feeds a mapping — Unreal's {@code FKey}, adapted to a game that already has a controls
 * screen.
 *
 * <p>A {@linkplain KeyKind kind} and an id: the kind says which registry the id is looked up in, the id is that
 * registry's own name — {@code key.jump} for a vanilla mapping, {@code key.keyboard.c} for a physical key,
 * {@code mouse.x} for an axis. Two fields rather than one {@code "vanilla:key.jump"} string, whose mistyped prefix
 * sampled as silence instead of failing.
 *
 * <p>Sampling needs {@code net.minecraft.client}, which this layer may not name; the samplers live in
 * {@code client/input} and switch on {@link #kind()}.
 */
public record KeySpec(KeyKind kind, String id) {

    /** Bound to nothing. Samples as silence, and is what a fresh binding starts as. */
    public static final KeySpec NONE = new KeySpec(KeyKind.VANILLA, "");

    public KeySpec {
        if (kind == null) {
            kind = KeyKind.VANILLA;
        }
        if (id == null) {
            id = "";
        }
    }

    /** A vanilla key mapping by its translation key — {@code key.jump}, {@code key.forward}. */
    public static KeySpec vanilla(String keyMappingName) {
        return new KeySpec(KeyKind.VANILLA, keyMappingName);
    }

    /** A physical key by {@code InputConstants} name — {@code key.keyboard.c}. */
    public static KeySpec raw(String inputConstantsName) {
        return new KeySpec(KeyKind.RAW, inputConstantsName);
    }

    /** An analogue axis — {@code mouse.x}, {@code view.turned_yaw}. See {@code KeyCatalogue}. */
    public static KeySpec axis(String axisName) {
        return new KeySpec(KeyKind.AXIS, axisName);
    }

    public boolean isEmpty() {
        return id.isEmpty();
    }

    @Override
    public String toString() {
        return kind.name().toLowerCase(Locale.ROOT) + ":" + id;
    }
}
