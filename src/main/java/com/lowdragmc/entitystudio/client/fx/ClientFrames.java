package com.lowdragmc.entitystudio.client.fx;

import net.minecraft.client.Minecraft;

/** The frame the client is in the middle of drawing — what a spawn that happens between two ticks anchors against. */
public final class ClientFrames {

    private ClientFrames() {
    }

    /**
     * How far the current frame is into the tick, {@code [0, 1]}; {@code 1} where there is no
     * client to ask.
     *
     * <p>{@code false} is the entity form of vanilla's partial tick, and an effect is anchored to
     * an entity. {@code Minecraft.getTimer().getGameTimeDeltaPartialTick(runsNormally)} answers the
     * frozen game's real fraction for {@code true} and the paused one for {@code false}, and vanilla
     * draws an entity with {@code !isEntityFrozen} — so a body that is frozen is drawn at its tick
     * and an effect on its hand must be too, or it drifts off a body that is standing still. LDLib2
     * passes {@code false} everywhere for the same reason.
     */
    public static float partialTicks() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft == null ? 1f : minecraft.getTimer().getGameTimeDeltaPartialTick(false);
    }
}
