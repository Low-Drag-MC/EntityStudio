package com.lowdragmc.entitystudio.runtime.input;

/**
 * What sort of physical thing a {@link KeySpec} names.
 *
 * <ul>
 *   <li>{@link #VANILLA}: a Minecraft {@code KeyMapping} by its translation key ({@code key.jump}). The player can
 *       rebind it, and key conflicts are shown.
 *   <li>{@link #RAW}: a physical key by {@code InputConstants}' name ({@code key.keyboard.c}). Not rebindable.
 *   <li>{@link #AXIS}: an analogue axis ({@code view.turned_yaw}). Not rebindable.
 * </ul>
 *
 * <p>Prefer {@link #VANILLA}: a {@code KeyMapping} is where Minecraft keeps the player's binding and detects two mods
 * claiming one key. A {@link #RAW} binding is invisible to both — it cannot be rebound and fires alongside whatever
 * else is on that key. It exists because an authored action cannot register a {@code KeyMapping} (those are declared
 * at mod initialisation, long before a data asset is read), so the choice is a raw key or none.
 *
 * <p>An enum, not a string prefix, so a malformed kind is unrepresentable and every switch over it is exhaustive.
 */
public enum KeyKind {

    /** A key mapping the player owns. */
    VANILLA("es.input.key_kind.vanilla"),

    /** A physical key, straight from the device. */
    RAW("es.input.key_kind.raw"),

    /** An analogue axis, from the fixed list in {@link KeyCatalogue}. */
    AXIS("es.input.key_kind.axis");

    private final String translationKey;

    KeyKind(String translationKey) {
        this.translationKey = translationKey;
    }

    /** What the editor's "key source" row calls this. */
    public String translationKey() {
        return translationKey;
    }
}
