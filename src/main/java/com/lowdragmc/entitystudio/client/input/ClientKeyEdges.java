package com.lowdragmc.entitystudio.client.input;

import com.lowdragmc.entitystudio.EntityStudio;
import com.mojang.blaze3d.platform.InputConstants;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;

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
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ClientKeyEdges {

    private static final Map<InputConstants.Key, int[]> COUNTS = new HashMap<>();

    private ClientKeyEdges() {
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        record(InputConstants.getKey(event.getKey(), event.getScanCode()), event.getAction());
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
        if (action == GLFW.GLFW_PRESS) {
            counts[0]++;
        } else if (action == GLFW.GLFW_RELEASE) {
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
