package com.lowdragmc.entitystudio.client.input;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.simulation.GameViewInput;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import org.lwjgl.glfw.GLFW;

/**
 * How many times each key went down and up since the last evaluation — what polling cannot tell you. A key pressed
 * and released between two evaluations is down at neither, and a comparison of levels sees nothing; "the key I
 * definitely pressed did nothing" gets reported as "the game feels laggy".
 *
 * <p>The GLFW callbacks arrive on the main thread from the window poll, between frames, so no synchronisation is
 * needed and the counts belong to the evaluation that follows, which drains them.
 *
 * <p>Counted, not latched: two presses before one evaluation are two presses, which a trigger counting taps has to
 * see.
 *
 * <p>Only while the game has the input. A screen (pause menu, chat, the editor) has the keyboard and mouse while it is
 * up, and the callbacks fire for a click on a menu button exactly as for one in the world; counting them turned every
 * click in the pause menu or the editor into an attack. So nothing is counted while the game lacks the input
 * ({@link #gameHasInput}), and a key down while it does — pressed in the screen, or held when the screen came up —
 * stays the screen's until it comes up ({@link #heldElsewhere}). That is Unreal's {@code FlushPressedKeys} when the
 * viewport loses focus, after which Enhanced Input ignores a key still held until it is released and pressed again.
 * Vanilla does the same to the mouse: a screen releases its buttons ({@code KeyMapping.releaseAll}) and closing it
 * does not give them back — the click that closes a menu is the menu's.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ClientKeyEdges {

    private static final Map<InputConstants.Key, int[]> COUNTS = new HashMap<>();
    /** Keys that went down, or were down, while a screen had the input — until they come up. */
    private static final Set<InputConstants.Key> HELD_ELSEWHERE = new HashSet<>();
    /** Whether the game had the input at the last {@link #track()}, so the moment it loses it is seen. */
    private static boolean hadInput = true;

    private ClientKeyEdges() {}

    /**
     * Whether the game has the keyboard and mouse: no screen and no overlay has them. Vanilla's own rule
     * ({@code MouseHandler} and {@code KeyboardHandler} hand input to the screen instead of the key mappings) and,
     * since single player pauses only under a screen, "paused" too.
     */
    public static boolean gameHasInput() {
        Minecraft minecraft = Minecraft.getInstance();
        // no game at all — a unit test driving the runtime through overrides: no screen can have it
        return minecraft == null
                || minecraft.getOverlay() == null
                        && (minecraft.screen == null
                                // the editor's screen is up, and the game is played inside its Game view (doc 63 §11)
                                || GameViewInput.captured());
    }

    /** Whether {@code key} is down on a screen's account — see the class note. It reads as up. */
    public static boolean heldElsewhere(InputConstants.Key key) {
        return HELD_ELSEWHERE.contains(key);
    }

    /**
     * Notices the game losing the input: every key physically down then becomes the screen's. Called
     * once per frame, before anything samples a key.
     */
    public static void track() {
        boolean hasInput = gameHasInput();
        if (hadInput && !hasInput) {
            long window = Minecraft.getInstance().getWindow().getWindow();
            for (InputConstants.Key key : COUNTS.keySet()) {
                if (physicallyDown(window, key)) {
                    HELD_ELSEWHERE.add(key);
                }
            }
        }
        hadInput = hasInput;
    }

    /** What the device says, whoever has it. */
    static boolean physicallyDown(long window, InputConstants.Key key) {
        return switch (key.getType()) {
            case KEYSYM -> InputConstants.isKeyDown(window, key.getValue());
            case MOUSE -> GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS;
            case SCANCODE -> false; // no way to poll one
        };
    }

    /** The key of the F3 combo handled in the key event under way; none otherwise */
    private static int debugCombo = GLFW.GLFW_KEY_UNKNOWN;

    /**
     * F3 + {@code key} was a debug combo, handled — vanilla's or ours: vanilla clicks no key mapping for one
     * ({@code KeyboardHandler.keyPress}), and nor does this, or F3 + V would also fire whatever a prefab binds to
     * V. Its release is the combo's as well. Set during the key event, before {@link #onKey} hears it;
     * {@code GLFW_KEY_UNKNOWN} as one begins.
     */
    public static void debugComboHandled(int key) {
        debugCombo = key;
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        InputConstants.Key key = InputConstants.getKey(event.getKey(), event.getScanCode());
        if (event.getAction() == GLFW.GLFW_PRESS && event.getKey() == debugCombo) {
            debugCombo = GLFW.GLFW_KEY_UNKNOWN;
            if (key != InputConstants.UNKNOWN) {
                HELD_ELSEWHERE.add(key);
            }
            return;
        }
        record(key, event.getAction());
    }

    /**
     * {@code Pre} rather than {@code Post}, so a press is counted even if something later cancels the click: a record
     * of what the person did, not of what the game decided to do about it.
     */
    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        record(InputConstants.Type.MOUSE.getOrCreate(event.getButton()), event.getAction());
    }

    private static void record(InputConstants.Key key, int action) {
        if (key == InputConstants.UNKNOWN) {
            return;
        }
        // GLFW_REPEAT is deliberately not a press: the OS key-repeat would turn holding a key into a stream of taps.
        // Repeating on purpose is what PulseTrigger is for, at a rate the author chose.
        int[] counts = COUNTS.computeIfAbsent(key, k -> new int[2]);
        boolean hasInput = gameHasInput();
        if (action == GLFW.GLFW_PRESS) {
            if (!hasInput) {
                HELD_ELSEWHERE.add(key); // the screen's press, and its release whenever it comes
                return;
            }
            // a press is a transition from up, so whatever held it elsewhere has let it go — even if
            // that release was never heard
            HELD_ELSEWHERE.remove(key);
            counts[0]++;
        } else if (action == GLFW.GLFW_RELEASE) {
            if (HELD_ELSEWHERE.remove(key) || !hasInput) {
                return; // coming up from a press the game never had
            }
            counts[1]++;
        }
    }

    /** How many times this key went down since the last {@link #drain()}. */
    public static int presses(InputConstants.Key key) {
        int[] counts = COUNTS.get(key);
        return counts == null ? 0 : counts[0];
    }

    /** …and up. */
    public static int releases(InputConstants.Key key) {
        int[] counts = COUNTS.get(key);
        return counts == null ? 0 : counts[1];
    }

    /**
     * Forgets the counts. Called once per frame, after the evaluation that read them. The entries are kept and
     * zeroed rather than removed: one small array per key ever touched, bounded by the keyboard.
     */
    public static void drain() {
        for (int[] counts : COUNTS.values()) {
            counts[0] = 0;
            counts[1] = 0;
        }
    }
}
