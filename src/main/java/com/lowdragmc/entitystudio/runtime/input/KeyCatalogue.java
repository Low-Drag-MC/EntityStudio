package com.lowdragmc.entitystudio.runtime.input;

import java.util.List;
import java.util.function.Function;
import net.minecraft.network.chat.Component;

/**
 * What keys exist to be picked from, asked of the machine that has a keyboard.
 *
 * <p>Both lists come from the running game. {@code Options.keyMappings} is the registry every mod appends to, so
 * another mod's binding is offered without this file knowing it, and it is the registry {@code ClientKeys} resolves a
 * spec against: a hand-written list would drift, and a name that no longer resolves never fires.
 *
 * <p>Inverted like {@link ActionSource}: {@code runtime} may not name {@code net.minecraft.client}. A dedicated server
 * answers empty lists, which is correct — nothing there edits a binding.
 */
public final class KeyCatalogue {

    /** What the two device-backed kinds can be. */
    public interface Source {
        /** Translation keys of every registered {@code KeyMapping} — the controls screen's list. */
        List<String> vanillaKeys();

        /** Every physical key {@code InputConstants} can name. */
        List<String> rawKeys();

        /**
         * The physical key a {@code KeyMapping} is on now, by {@code InputConstants} name ({@code key.keyboard.space});
         * empty when it is unbound or there is no such mapping.
         */
        default String currentKey(String vanillaKey) {
            return "";
        }

        /** What the player calls a physical key ("Space", "W"); the name itself when this side cannot say. */
        default String keyName(String rawKey) {
            return rawKey;
        }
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

    private KeyCatalogue() {}

    /** Installed once by the client at setup. Passing null uninstalls. */
    public static void install(Source source) {
        current = source == null ? NONE : source;
    }

    /**
     * The candidates for one kind. The axis list is here rather than behind the interface because it is not a device
     * question: the axes are a fixed list named by this package.
     */
    public static List<String> candidates(KeyKind kind) {
        return switch (kind) {
            case VANILLA -> current.vanillaKeys();
            case RAW -> current.rawKeys();
            case AXIS -> AXES;
        };
    }

    /**
     * The mouse, as the game filtered it, before anything turned anybody.
     *
     * <p>Bind these to take the camera over: while an active context mentions one, the mouse stops turning the player
     * by itself and the script decides. In vanilla's units, not degrees (see {@code ClientMouse}); see
     * {@code MouseHandlerMixin} for how little is taken.
     */
    public static final String MOUSE_X = "mouse.x";

    public static final String MOUSE_Y = "mouse.y";

    /**
     * How far the view actually turned this frame — a result, not a request.
     *
     * <p>A script that reacts to the view moving (a lean, a flick-to-dodge) reads these; one that is the camera reads
     * the mouse. Reading these while driving the camera feeds its output back into it, which shows up as "the
     * sensitivity feels high". Named "view turned", not "look", because these are a delta, not where you look.
     *
     * <p>Not the mouse scaled: against the pitch clamp the mouse still asks every frame while these report zero.
     */
    public static final String VIEW_TURNED_YAW = "view.turned_yaw";

    public static final String VIEW_TURNED_PITCH = "view.turned_pitch";

    private static final List<String> AXES = List.of(MOUSE_X, MOUSE_Y, VIEW_TURNED_YAW, VIEW_TURNED_PITCH);

    /** See {@link Source#currentKey}. */
    public static String currentKey(String vanillaKey) {
        return current.currentKey(vanillaKey);
    }

    /**
     * The key {@code key} is pressed by: a key binding's is the physical key it is on now, as a raw key; a raw key and
     * an axis are themselves, and so is a key binding that is on no key this side can name. What two contexts compare
     * to know they bind the same key — Raw Key Space and the Key Binding {@code key.jump} on Space are one key.
     */
    public static KeySpec physicalKey(KeySpec key) {
        if (key.kind() != KeyKind.VANILLA || key.isEmpty()) {
            return key;
        }
        String now = current.currentKey(key.id());
        return now.isEmpty() ? key : KeySpec.raw(now);
    }

    /**
     * What a binding's title calls its key: the key a key binding is on now ("Space"), a raw key's name, an axis's
     * name; a key binding on no key by its own name ("Jump").
     */
    public static String shortName(KeySpec key) {
        if (key.isEmpty()) {
            return "";
        }
        return switch (key.kind()) {
            case VANILLA -> {
                String now = current.currentKey(key.id());
                yield now.isEmpty() ? translatedOr(key.id()) : current.keyName(now);
            }
            case RAW -> current.keyName(key.id());
            case AXIS -> translatedOr(axisLabelKey(key.id()), key.id());
        };
    }

    private static String translatedOr(String key) {
        return translatedOr(key, key);
    }

    private static String translatedOr(String key, String otherwise) {
        String translated = Component.translatable(key).getString();
        return translated.equals(key) ? otherwise : translated;
    }

    /** Whether this axis is one the mouse feeds, which is what decides who gets to turn the player. */
    public static boolean isMouseAxis(KeySpec key) {
        return key.kind() == KeyKind.AXIS && (MOUSE_X.equals(key.id()) || MOUSE_Y.equals(key.id()));
    }

    /**
     * How to show a candidate: the controls screen's name ("Walk Forwards") with the id ({@code key.forward}). Falls
     * back to the id alone when there is no translation, so the entry is never blank.
     *
     * <p>A key's id is its own lang key; an axis's is a name of this package's, so it is named under
     * {@link #axisLabelKey}.
     */
    public static Function<String, String> labeller(KeyKind kind) {
        return value -> {
            String key = kind == KeyKind.AXIS ? axisLabelKey(value) : value;
            String translated = Component.translatable(key).getString();
            return translated.equals(key) ? value : translated + "  (" + value + ")";
        };
    }

    /** An axis's name in the lang file: {@code mouse.x} → {@code es.input.axis.mouse.x}. */
    public static String axisLabelKey(String id) {
        return "es.input.axis." + id;
    }
}
