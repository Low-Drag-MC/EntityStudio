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

    /** What the two device-backed kinds can be. */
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
    public static List<String> candidates(KeyKind kind) {
        return switch (kind) {
            case VANILLA -> current.vanillaKeys();
            case RAW -> current.rawKeys();
            case AXIS -> AXES;
        };
    }

    /**
     * <b>The mouse, as the game filtered it, before anything turned anybody.</b>
     *
     * <p>Bind these to take the camera over: while an active context mentions one, the mouse stops
     * turning the player by itself and whatever the script does with the value is what happens. See
     * {@code ClientMouse} for why these are vanilla's units rather than degrees, and
     * {@code MouseHandlerMixin} for how little is taken.
     */
    public static final String MOUSE_X = "mouse.x";
    public static final String MOUSE_Y = "mouse.y";

    /**
     * <b>How far the camera actually turned</b> — a result, not a request.
     *
     * <p>⚠️ Different question from {@link #MOUSE_X}, and both are worth having. A script that wants
     * to <i>react</i> to the view moving — a lean, a flick-to-dodge — reads these and leaves the
     * camera alone; one that wants to <i>be</i> the camera reads the mouse. Reading these while also
     * driving the camera is reading your own output.
     */
    public static final String LOOK_YAW = "look.yaw";
    public static final String LOOK_PITCH = "look.pitch";

    private static final List<String> AXES = List.of(MOUSE_X, MOUSE_Y, LOOK_YAW, LOOK_PITCH);

    /** Whether this axis is one the mouse feeds, which is what decides who gets to turn the player. */
    public static boolean isMouseAxis(KeySpec key) {
        return key.kind() == KeyKind.AXIS
                && (MOUSE_X.equals(key.id()) || MOUSE_Y.equals(key.id()));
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
