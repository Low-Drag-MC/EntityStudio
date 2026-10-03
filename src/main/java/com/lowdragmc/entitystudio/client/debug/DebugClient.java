package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.DebugPayloads;
import com.lowdragmc.entitystudio.runtime.debug.DebugReceiver;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * <b>The client's side of the debug subscription</b>: tells the server what the open debug surfaces
 * are looking at.
 *
 * <p>⚠️ Here rather than next to {@link DebugReceiver}, which holds the state: {@code runtime} may not
 * reference {@code net.minecraft.client} and {@code ArchitectureGuardTest} enforces it — the first
 * version of this lived in {@code runtime.debug} and the guard failed the build, which is the guard
 * doing its job. The receiver decides <i>what</i> to send; this sends it.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class DebugClient {

    private DebugClient() {
    }

    /**
     * Drains what the surfaces asked for, once a tick.
     *
     * <p>⚠️ On the tick and not per frame: the surfaces declare what they want while they draw,
     * which happens more often than a tick, so draining per frame would consider the same unchanged
     * set three times for every one that could matter. The set is a subscription, not a reading — it
     * does not need to be fresher than the readings it asks for.
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        DebuggerWindow.quietTheUnseen();
        List<ComponentAddress> watch = DebugReceiver.drainWanted();
        if (watch == null) {
            return;
        }
        // ⚠️ Not while disconnecting: the tick after a world closes still runs, and a send on a dead
        // connection is an exception in the client thread rather than a dropped message.
        if (Minecraft.getInstance().getConnection() == null) {
            return;
        }
        PacketDistributor.sendToServer(new DebugPayloads.Watch(watch));
    }

    /**
     * ⚠️ Leaving a world must not leave a subscription, a stale reading, or a window describing a
     * body that no longer exists.
     */
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        DebugReceiver.reset();
        DebuggerWindow.closeAll();
        com.lowdragmc.entitystudio.runtime.navigation.NavDebugView.reset();
    }
}
