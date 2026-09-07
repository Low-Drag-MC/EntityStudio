package com.lowdragmc.entitystudio.client.fx;

import net.minecraft.client.Minecraft;

/** The frame the client is in the middle of drawing — what a spawn that happens between two ticks anchors against. */
public final class ClientFrames {

    private ClientFrames() {
    }

    /** How far the current frame is into the tick, {@code [0, 1]}; {@code 1} where there is no client to ask. */
    public static float partialTicks() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft == null ? 1f : minecraft.getTimer().getGameTimeDeltaPartialTick(true);
    }
}
