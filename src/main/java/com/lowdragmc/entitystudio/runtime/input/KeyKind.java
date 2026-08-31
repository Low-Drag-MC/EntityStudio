package com.lowdragmc.entitystudio.runtime.input;

/**
 * What sort of physical thing a {@link KeySpec} names.
 *
 * <p>Three kinds, and the difference between the first two is the only one that matters to a player:
 *
 * <table>
 *   <tr><th>kind</th><th>the id names</th><th>the player can rebind it</th></tr>
 *   <tr><td>{@link #VANILLA}</td><td>a Minecraft {@code KeyMapping}, by its translation key —
 *       {@code key.jump}</td><td><b>yes</b> — the controls screen, key conflicts, the lot</td></tr>
 *   <tr><td>{@link #RAW}</td><td>a physical key, by {@code InputConstants}' name —
 *       {@code key.keyboard.c}</td><td>no</td></tr>
 *   <tr><td>{@link #AXIS}</td><td>an analogue axis rather than a button —
 *       {@code view.turned_yaw}</td><td>no</td></tr>
 * </table>
 *
 * <p>⚠️ <b>Prefer {@link #VANILLA}, and it is not a style preference.</b> A {@code KeyMapping} is
 * where Minecraft keeps "what this player bound this to" and where it detects two mods claiming one
 * key. A {@link #RAW} binding is invisible to both: it cannot be rebound in the options screen and it
 * will happily fire at the same time as whatever else is on that key. It exists because an authored
 * action has no way to register a {@code KeyMapping} — those are declared at mod initialisation, and
 * a data asset is read long afterwards — so the choice is a raw key or no key.
 *
 * <p>⚠️ <b>This was a prefix on the front of a string</b>, and every reader took it apart again:
 * {@code kind()} scanned for a colon, {@code value()} scanned for the same colon, and a {@code switch}
 * over the result needed a {@code default} arm for a spelling no compiler could rule out. An enum
 * makes the malformed case unrepresentable and makes the switches exhaustive — which is what says a
 * fourth kind cannot be added without every reader being made to answer for it.
 */
public enum KeyKind {

    /** A key mapping the player owns. See the warning above. */
    VANILLA("es.input.key_kind.vanilla"),

    /** A physical key, straight from the device. */
    RAW("es.input.key_kind.raw"),

    /** An analogue axis. There are exactly two and this package names them. */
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
