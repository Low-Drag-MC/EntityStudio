package com.lowdragmc.entitystudio.client.input;

import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Turns a {@link KeySpec} into what it is worth right now.
 *
 * <p><b>The only object in this project that reads a keyboard</b>, which is the position
 * {@code PlayerInputSampler} used to hold. The difference is that it no longer knows what any key
 * <i>means</i>: it answers "what is {@code vanilla:key.jump} worth" and has never heard of jumping.
 *
 * <h2>Overrides, and why they are here rather than in a test</h2>
 *
 * <p>A scripted test cannot press a key. The previous arrangement worked around that by swapping the
 * player's whole {@code Input} object for a stub — which stopped working the moment the input path
 * stopped going through {@code Input}, and which never exercised the interesting half anyway. So
 * this layer takes overrides: {@link #hold} makes a key read as held for everything downstream, and
 * the whole chain (modifiers, triggers, accumulation, the blueprint) runs on it exactly as it does
 * for a person. Unreal ships the same facility for the same reason
 * ({@code IEnhancedInputSubsystemInterface::InjectInputForAction}).
 */
public final class ClientKeys {

    private static final Map<String, KeyMapping> VANILLA_BY_NAME = new HashMap<>();
    /**
     * Keyed by the whole spec rather than by a string it used to be spelled as: two kinds may name
     * the same id ({@code key.jump} is both a vanilla mapping and nothing at all as a raw key), and
     * a record's equality settles that without anything having to be re-encoded to compare it.
     */
    private static final Map<KeySpec, Float> OVERRIDES = new HashMap<>();

    private ClientKeys() {
    }

    /**
     * What this key is worth this tick, and how many edges it saw.
     *
     * @param value    the level: 1 for a held button, the delta for an axis
     * @param presses  down-edges counted during the tick — see {@link ClientKeyEdges}
     * @param releases up-edges
     */
    public record Sample(InputValue value, int presses, int releases) {
        public static final Sample NOTHING = new Sample(InputValue.of(0f), 0, 0);
    }

    public static Sample sample(KeySpec spec) {
        Float override = OVERRIDES.get(spec);
        if (override != null) {
            // an overridden key reports no edges: a test that wants a tap says so by holding for a
            // tick and releasing, which is what a person does. Synthesising edges here would let a
            // test pass against a trigger that only works because it was handed its answer
            return new Sample(InputValue.of(override), 0, 0);
        }
        if (spec.isEmpty()) {
            return Sample.NOTHING;
        }
        // exhaustive, with no default arm — a fourth kind stops compiling here, which is where it
        // has to be answered rather than silently sampling as nothing
        return switch (spec.kind()) {
            case VANILLA -> vanilla(spec.id());
            case RAW -> raw(spec.id());
            case AXIS -> axis(spec.id());
        };
    }

    /**
     * A vanilla {@link KeyMapping} by its translation key.
     *
     * <p>⚠️ Read through {@code isDown()}, which is where the conflict context and the key modifier
     * are applied — so a mapping that is only active in a GUI, or that needs Shift held, behaves the
     * way the rest of the game expects. Reading the raw physical key instead would make our bindings
     * the only ones in the game that ignore the player's own configuration.
     */
    private static Sample vanilla(String name) {
        KeyMapping mapping = findVanilla(name);
        if (mapping == null) {
            return Sample.NOTHING;
        }
        InputConstants.Key key = mapping.getKey();
        return new Sample(InputValue.of(mapping.isDown() ? 1f : 0f),
                ClientKeyEdges.presses(key), ClientKeyEdges.releases(key));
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
        Minecraft minecraft = Minecraft.getInstance();
        long window = minecraft.getWindow().getWindow();
        boolean down = switch (key.getType()) {
            case KEYSYM -> InputConstants.isKeyDown(window, key.getValue());
            case MOUSE -> org.lwjgl.glfw.GLFW.glfwGetMouseButton(window, key.getValue())
                    == org.lwjgl.glfw.GLFW.GLFW_PRESS;
            case SCANCODE -> false;   // no way to poll one; the edge counts still work
        };
        // ⚠️ Only while the game has the mouse: a raw key answers the OS, which does not know a
        // chat box is open. A vanilla mapping is filtered by its conflict context; this is the
        // nearest equivalent, and without it typing "w" into chat walks the character.
        if (minecraft.screen != null) {
            down = false;
        }
        return new Sample(InputValue.of(down ? 1f : 0f),
                ClientKeyEdges.presses(key), ClientKeyEdges.releases(key));
    }

    /**
     * An analogue axis.
     *
     * <p>⚠️ <b>Two pairs, and they are not the same question.</b> {@code look.*} is how far the
     * camera <i>actually turned</i> — a result, for a script that wants to react to the view moving
     * without owning it. {@code mouse.*} is what the mouse <i>asked for</i>, taken from
     * {@code MouseHandler.turnPlayer} after its sensitivity curve, cinematic smoothing, spyglass
     * factor and inverted-Y and before anything turned anybody, so a script binding it is the thing
     * that decides. Reading {@code look.*} while also driving the camera is reading your own output.
     *
     * <p>See {@code ClientMouse} and {@code MouseHandlerMixin} for how little of vanilla is taken to
     * make the second pair possible.
     */
    private static Sample axis(String name) {
        return switch (name) {
            case KeyCatalogue.MOUSE_X -> new Sample(InputValue.of(ClientMouse.x()), 0, 0);
            case KeyCatalogue.MOUSE_Y -> new Sample(InputValue.of(ClientMouse.y()), 0, 0);
            case KeyCatalogue.VIEW_TURNED_YAW ->
                    new Sample(InputValue.of(ClientLookDelta.yaw()), 0, 0);
            case KeyCatalogue.VIEW_TURNED_PITCH ->
                    new Sample(InputValue.of(ClientLookDelta.pitch()), 0, 0);
            default -> Sample.NOTHING;
        };
    }

    // ---- test overrides ----

    /**
     * Makes a key read as this value until {@link #clearOverrides}.
     *
     * <p>⚠️ <b>Letting go of one key is {@code hold(spec, 0f)}, not removing its override.</b> There
     * was a {@code release(KeySpec)} here that removed one, and it is gone because what it left
     * behind was worse than nothing: an un-overridden key falls through to the real device, which off
     * a client thread is a null {@code Minecraft} and on one is whatever the person at the machine
     * happens to be pressing. A key at rest has a level and the level is zero; saying so is both
     * truthful and the thing that works everywhere.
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
