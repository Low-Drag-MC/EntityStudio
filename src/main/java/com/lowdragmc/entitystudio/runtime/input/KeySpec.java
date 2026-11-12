package com.lowdragmc.entitystudio.runtime.input;

import java.util.Locale;

/**
 * Which physical thing feeds a mapping — Unreal's {@code FKey}, adapted to a game that already has a
 * controls screen.
 *
 * <p><b>A {@linkplain KeyKind kind} and an id.</b> The kind says which registry the id is looked up
 * in; the id is that registry's own name for the thing — {@code key.jump} for a vanilla mapping,
 * {@code key.keyboard.c} for a physical key, {@code mouse.x} for an axis.
 *
 * <p>⚠️ <b>It was one string with the kind glued on the front</b>, {@code "vanilla:key.jump"}, and
 * every use of it began by taking that apart. Two accessors scanned for the colon; the sampler's
 * {@code switch} compared strings and needed a {@code default} arm for a prefix that had been
 * mistyped; a spec built by hand could carry a kind nothing would ever match, and it would sample as
 * silence rather than as an error. Splitting it is not tidiness — it is the difference between a
 * malformed spec being a value the type system permits and one it does not.
 *
 * <p>Sampling one needs {@code net.minecraft.client}, which this layer may not name; the samplers
 * live in {@code client/input} and switch on {@link #kind()}. That is the same split the rest of the
 * project makes between a component and its drawer.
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
