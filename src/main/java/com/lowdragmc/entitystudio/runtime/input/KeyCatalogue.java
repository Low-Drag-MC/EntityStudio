package com.lowdragmc.entitystudio.runtime.input;

import java.util.List;
import java.util.function.Function;

/**
 * <b>What keys exist to be picked from, asked of the machine that has a keyboard.</b>
 *
 * <p>Editing a binding means choosing between the player's own key bindings and a raw key, and both
 * lists come from the running game: {@code Options.keyMappings} is the registry <b>every mod</b>
 * appends to, so reading it is what makes another mod's binding offerable without this file knowing
 * it exists. It is also the exact registry {@code ClientKeys} resolves a spec against — a
 * hand-written list would start out equal to it and drift, and a name that no longer resolves is a
 * binding that silently never fires.
 *
 * <p>The same inversion {@link ActionSource} makes, for the same reason: {@code runtime} may not
 * name {@code net.minecraft.client}, and a dedicated server holding a prefab has no keyboard to ask.
 * Answering an empty list there is correct — nothing on a server is editing a binding.
 */
public final class KeyCatalogue {

    /** The kinds a binding may name, in the order the editor offers them. */
    public static final List<String> KINDS = List.of(KeySpec.VANILLA, KeySpec.RAW, KeySpec.AXIS);

    /** What the two device-backed kinds can be, plus how to show one to a person. */
    public interface Source {
        /** Translation keys of every registered {@code KeyMapping} — the controls screen's list. */
        List<String> vanillaKeys();

        /** Every physical key {@code InputConstants} can name. */
        List<String> rawKeys();
    }

    /** Answers nothing — a server, or a client before setup. */
    private static final Source NONE = new Source() {
        @Override
        public List<String> vanillaKeys() {
            return List.of();
        }

        @Override
        public List<String> rawKeys() {
            return List.of();
        }
    };

    private static Source current = NONE;

    private KeyCatalogue() {
    }

    /** Installed once by the client at setup. Passing null uninstalls. */
    public static void install(Source source) {
        current = source == null ? NONE : source;
    }

    /**
     * The candidates for one kind.
     *
     * <p>The axis list is here rather than behind the interface because it is not a device question:
     * there are exactly two axes and they are named by this package.
     */
    public static List<String> candidates(String kind) {
        return switch (kind) {
            case KeySpec.VANILLA -> current.vanillaKeys();
            case KeySpec.RAW -> current.rawKeys();
            case KeySpec.AXIS -> List.of("look.yaw", "look.pitch");
            default -> List.of();
        };
    }

    /**
     * How to show a candidate.
     *
     * <p>A key mapping's id is {@code key.forward}; what the player calls it is "Walk Forwards",
     * which is what the controls screen shows and therefore what they will look for. Falling back to
     * the id keeps a mapping whose language file is missing pickable rather than blank.
     */
    public static Function<String, String> labeller() {
        return value -> {
            String translated = net.minecraft.network.chat.Component.translatable(value).getString();
            return translated.equals(value) ? value : translated + "  (" + value + ")";
        };
    }
}
