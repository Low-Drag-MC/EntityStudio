package com.lowdragmc.entitystudio.client.input;

import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

/**
 * Turns a {@link KeySpec} into what it is worth right now. It does not know what any key means: it answers "what is
 * {@code vanilla:key.jump} worth" and has never heard of jumping.
 *
 * <p>Overrides live here because a scripted test cannot press a key. {@link #hold} makes a key read as held for
 * everything downstream, so the whole chain (modifiers, triggers, accumulation, the blueprint) runs as it does for a
 * person; stubbing the player's {@code Input} object instead skipped that half, and broke once input stopped going
 * through {@code Input}. Unreal ships the same facility for the same reason
 * ({@code IEnhancedInputSubsystemInterface::InjectInputForAction}).
 */
public final class ClientKeys {

    private static final Map<String, KeyMapping> VANILLA_BY_NAME = new HashMap<>();
    /**
     * Keyed by the whole spec: two kinds may name the same id ({@code key.jump} is a vanilla mapping and nothing at all
     * as a raw key), and a record's equality tells them apart.
     */
    private static final Map<KeySpec, Float> OVERRIDES = new HashMap<>();

    private ClientKeys() {}

    /**
     * What this key is worth now, and how many edges it saw.
     *
     * @param value    the level: 1 for a held button, the delta for an axis
     * @param presses  down-edges counted since the last evaluation — see {@link ClientKeyEdges}
     * @param releases up-edges
     */
    public record Sample(InputValue value, int presses, int releases) {
        public static final Sample NOTHING = new Sample(InputValue.of(0f), 0, 0);
    }

    public static Sample sample(KeySpec spec) {
        Float override = OVERRIDES.get(spec);
        if (override != null) {
            // an overridden key reports no edges: a test that wants a tap holds and then releases, as a person does.
            // Synthesised edges would let a test pass against a trigger that only works because it was handed its
            // answer
            return new Sample(InputValue.of(override), 0, 0);
        }
        if (spec.isEmpty()) {
            return Sample.NOTHING;
        }
        // no default arm, so a fourth kind stops compiling here rather than silently sampling as nothing
        return switch (spec.kind()) {
            case VANILLA -> vanilla(spec.id());
            case RAW -> raw(spec.id());
            case AXIS -> axis(spec.id());
        };
    }

    /**
     * A vanilla {@link KeyMapping} by its translation key. Read through {@code isDown()}, where the conflict context
     * and the key modifier are applied, so a mapping only active in a GUI or needing Shift behaves as the rest of the
     * game expects; reading the physical key would ignore the player's own configuration.
     */
    private static Sample vanilla(String name) {
        KeyMapping mapping = findVanilla(name);
        if (mapping == null) {
            return Sample.NOTHING;
        }
        InputConstants.Key key = mapping.getKey();
        return new Sample(
                InputValue.of(mapping.isDown() ? 1f : 0f), ClientKeyEdges.presses(key), ClientKeyEdges.releases(key));
    }

    /** The physical key a mapping is on now, by {@code InputConstants} name; empty when unbound or unknown. */
    static String currentKey(String name) {
        KeyMapping mapping = findVanilla(name);
        return mapping == null || mapping.isUnbound() ? "" : mapping.getKey().getName();
    }

    /** A physical key as the controls screen names it; {@code name} for one {@code InputConstants} does not know. */
    static String keyName(String name) {
        try {
            InputConstants.Key key = InputConstants.getKey(name);
            return key == InputConstants.UNKNOWN ? name : key.getDisplayName().getString();
        } catch (IllegalArgumentException e) {
            return name;
        }
    }

    @Nullable
    private static KeyMapping findVanilla(String name) {
        KeyMapping cached = VANILLA_BY_NAME.get(name);
        if (cached != null) {
            return cached;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.options == null) {
            return null;
        }
        // options.keyMappings is the registry every mod's mappings are appended to, so this finds
        // third-party bindings as readily as vanilla's own
        for (KeyMapping mapping : minecraft.options.keyMappings) {
            if (mapping.getName().equals(name)) {
                VANILLA_BY_NAME.put(name, mapping);
                return mapping;
            }
        }
        return null;
    }

    /**
     * A physical key, bypassing the controls screen entirely — see {@link KeySpec}.
     */
    private static Sample raw(String name) {
        InputConstants.Key key;
        try {
            key = InputConstants.getKey(name);
        } catch (IllegalArgumentException e) {
            return Sample.NOTHING;
        }
        if (key == InputConstants.UNKNOWN) {
            return Sample.NOTHING;
        }
        // Only while the game has the input, and not a key a screen still holds: a raw key answers the OS, which
        // does not know a chat box is open. The nearest equivalent of a vanilla mapping's conflict context; without
        // it typing "w" into chat walks the character, and the click that closes a menu, still down as it closes,
        // attacks. The edges are filtered the same way where they are counted (ClientKeyEdges)
        boolean down = ClientKeyEdges.gameHasInput()
                && !ClientKeyEdges.heldElsewhere(key)
                && ClientKeyEdges.physicallyDown(
                        Minecraft.getInstance().getWindow().getWindow(), key);
        return new Sample(InputValue.of(down ? 1f : 0f), ClientKeyEdges.presses(key), ClientKeyEdges.releases(key));
    }

    /**
     * An analogue axis. Two pairs, answering different questions: {@code view.turned_*} is how far the camera actually
     * turned, for a script reacting to the view without owning it; {@code mouse.*} is what the mouse asked for, taken
     * from {@code MouseHandler.turnPlayer} after vanilla's filtering and before anything turned anybody
     * ({@code ClientMouse}), so a script binding it decides. Reading {@code view.turned_*} while also driving the
     * camera is reading your own output.
     */
    private static Sample axis(String name) {
        return switch (name) {
            case KeyCatalogue.MOUSE_X -> new Sample(InputValue.of(ClientMouse.x()), 0, 0);
            case KeyCatalogue.MOUSE_Y -> new Sample(InputValue.of(ClientMouse.y()), 0, 0);
            case KeyCatalogue.VIEW_TURNED_YAW -> new Sample(InputValue.of(ClientLookDelta.yaw()), 0, 0);
            case KeyCatalogue.VIEW_TURNED_PITCH -> new Sample(InputValue.of(ClientLookDelta.pitch()), 0, 0);
            default -> Sample.NOTHING;
        };
    }

    // ---- test overrides ----

    /**
     * Makes a key read as this value until {@link #clearOverrides}.
     *
     * <p>Letting go of one key is {@code hold(spec, 0f)}, not removing its override (a {@code release} that did was
     * removed): an un-overridden key falls through to the real device, which off a client thread is a null
     * {@code Minecraft} and on one is whatever the person at the machine is pressing.
     */
    public static void hold(KeySpec spec, float value) {
        OVERRIDES.put(spec, value);
    }

    /** Hands every key back to the device. Teardown, and the end of a scenario. */
    public static void clearOverrides() {
        OVERRIDES.clear();
    }

    /** Drops the cached name lookups — a key rebind changes which physical key a mapping means. */
    public static void forgetCaches() {
        VANILLA_BY_NAME.clear();
    }
}
