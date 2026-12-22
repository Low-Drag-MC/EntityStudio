package com.lowdragmc.entitystudio.client.runtime;

import net.neoforged.bus.api.Event;

/**
 * Posted on the game bus as this client leaves the world it is in, its level and player still there and the level's
 * {@code LevelEvent.Unload} to come: it logs out, or the server takes it back to be configured — a proxy sending it on
 * to another server — of which NeoForge's {@code ClientPlayerNetworkEvent.LoggingOut} says nothing. Not posted for a
 * change of dimension.
 *
 * <p>On the network thread when a connection drops, as {@code LoggingOut} is; and with no world at all, as Minecraft
 * makes sure of having none before it starts one.
 */
public final class LeavingWorldEvent extends Event {}
