package com.lowdragmc.entitystudio.runtime.input;

/**
 * Which physical thing feeds a mapping — Unreal's {@code FKey}, adapted to a game that already has
 * a controls screen.
 *
 * <p><b>One string, with a prefix that says what kind of thing it names.</b>
 *
 * <table>
 *   <tr><th>form</th><th>means</th><th>remappable by the player</th></tr>
 *   <tr><td>{@code vanilla:key.jump}</td><td>a Minecraft {@code KeyMapping}, by its translation
 *       key</td><td><b>yes</b> — the controls screen, key conflicts, the lot</td></tr>
 *   <tr><td>{@code raw:key.keyboard.c}</td><td>a physical key, by {@code InputConstants}'
 *       name</td><td>no</td></tr>
 *   <tr><td>{@code axis:mouse.x}</td><td>an analogue axis rather than a button</td><td>no</td></tr>
 * </table>
 *
 * <p>⚠️ <b>Prefer {@code vanilla:} and it is not a style preference.</b> A {@code KeyMapping} is
 * where Minecraft keeps "what this player bound this to" and where it detects two mods claiming one
 * key. A {@code raw:} binding is invisible to both: it cannot be rebound in the options screen and
 * it will happily fire at the same time as whatever else is on that key. It exists because an
 * authored action has no way to register a {@code KeyMapping} — those are declared at mod
 * initialisation, and a data asset is read long after — so the choice is a raw key or no key.
 *
 * <p>Sampling one of these needs {@code net.minecraft.client}, which this layer may not name; the
 * samplers live in {@code client/input} and are looked up by {@link #kind()}. That is the same split
 * the rest of the project makes between a component and its drawer.
 */
public record KeySpec(String id) {

    public static final KeySpec NONE = new KeySpec("");

    public static final String VANILLA = "vanilla";
    public static final String RAW = "raw";
    public static final String AXIS = "axis";

    public KeySpec {
        if (id == null) {
            id = "";
        }
    }

    /** A vanilla key mapping by its translation key — {@code key.jump}, {@code key.forward}. */
    public static KeySpec vanilla(String keyMappingName) {
        return new KeySpec(VANILLA + ":" + keyMappingName);
    }

    /** A physical key by {@code InputConstants} name — {@code key.keyboard.c}. */
    public static KeySpec raw(String inputConstantsName) {
        return new KeySpec(RAW + ":" + inputConstantsName);
    }

    /** An analogue axis — {@code mouse.x}, {@code mouse.y}. */
    public static KeySpec axis(String axisName) {
        return new KeySpec(AXIS + ":" + axisName);
    }

    public boolean isEmpty() {
        return id.isEmpty();
    }

    /** The part before the colon. Empty when the spec is malformed, which samples as nothing. */
    public String kind() {
        int colon = id.indexOf(':');
        return colon < 0 ? "" : id.substring(0, colon);
    }

    /** The part after the colon. */
    public String value() {
        int colon = id.indexOf(':');
        return colon < 0 ? "" : id.substring(colon + 1);
    }

    @Override
    public String toString() {
        return id;
    }
}
