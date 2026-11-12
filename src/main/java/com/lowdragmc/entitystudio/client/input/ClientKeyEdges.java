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
 * <b>How many times each key went down and up during the tick.</b>
 *
 * <p>⚠️ <b>The thing polling cannot tell you.</b> Input is evaluated once per simulation tick,
 * because the request that comes out of it is per tick — so a key pressed and released inside 50 ms
 * is down at neither end of the tick and a comparison of levels sees nothing whatsoever. 50 ms is
 * comfortably inside a human tap, and "the key I definitely pressed did nothing" is the kind of bug
 * that gets reported as "the game feels laggy".
 *
 * <p>The GLFW callbacks fire per frame, so counting there and draining per tick loses nothing. They
 * arrive on the main thread from {@code Minecraft.runTick}'s poll, before the tick loop, which is
 * why no synchronisation is needed and why the counts belong to the tick that follows.
 *
 * <p><b>Counted, not latched.</b> Two presses in one tick are two presses: a trigger counting taps
 * has to be able to see them, and a boolean would merge them into one.
 *
 * <h2>⚠️ Only while the game has the input</h2>
 *
 * <p>A screen — the pause menu, chat, the editor — has the keyboard and mouse while it is up, and a
 * key it had is not the game's: the callbacks fire for a click on a menu button exactly as for a
 * click in the world, and counting them turned every click in the pause menu or the editor into an
 * attack. So nothing is counted while the game lacks the input ({@link #gameHasInput}), and a key
 * that is down while it does — pressed in the screen, or held when the screen came up — stays the
 * screen's until it comes up ({@link #heldElsewhere}). That is Unreal's {@code FlushPressedKeys} when
 * the viewport loses focus ({@code GameViewportClient.cpp:2632}): Enhanced Input ignores a key that
 * is still held until it is released and pressed again ({@code EnhancedPlayerInput.cpp:1021-1063}).
 * Vanilla does the same to the mouse: a screen releases its buttons ({@code KeyMapping.releaseAll})
 * and closing it does not give them back — the click that closes a menu is the menu's.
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
     * <b>Whether the game has the keyboard and mouse</b>: no screen and no overlay has them. Vanilla's
     * own rule — {@code MouseHandler} and {@code KeyboardHandler} hand input to the screen instead of
     * the key mappings — and, since single player pauses only under a screen, "paused" too.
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
     * ({@code KeyboardHandler.keyPress}), and nor does this, or F3 + V would shove Yunling too (her V). Its release is the
     * combo's as well. Set during the key event, before {@link #onKey} hears it; {@code GLFW_KEY_UNKNOWN} as one begins.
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
     * {@code Pre} rather than {@code Post}, so a press is counted even if something later in the
     * frame cancels the click — this is a record of what the person did, not of what the game
     * decided to do about it.
     */
    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        record(InputConstants.Type.MOUSE.getOrCreate(event.getButton()), event.getAction());
    }

    private static void record(InputConstants.Key key, int action) {
        if (key == InputConstants.UNKNOWN) {
            return;
        }
        // GLFW_REPEAT is deliberately not a press: it is the OS's key-repeat, which fires at the
        // typing rate and would turn holding a key into a stream of taps. Repeating on purpose is
        // what PulseTrigger is for, at a rate the author chose.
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
     * Forgets the counts. Called once per tick <b>after</b> the evaluation that read them.
     *
     * <p>The map is kept rather than cleared entry by entry: it holds one small array per key the
     * player has ever touched, which is bounded by the keyboard.
     */
    public static void drain() {
        for (int[] counts : COUNTS.values()) {
            counts[0] = 0;
            counts[1] = 0;
        }
    }
}
