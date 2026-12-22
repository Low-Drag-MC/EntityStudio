package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.notify.ScriptNotifyRunner;
import java.lang.ref.WeakReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.multiplayer.ServerReconfigScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

/** The client's ways out of a world, told of once each and the same way ({@link LeavingWorldEvent}). */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ClientWorldExit {

    private static WeakReference<ClientLevel> unloaded = new WeakReference<>(null);

    private ClientWorldExit() {}

    /**
     * Whether {@code level} has had its {@code LevelEvent.Unload}. Minecraft keeps it as its level after that, for a
     * frame, or as many as its own server takes to stop: nothing is to be made for it any more, as nothing would let go
     * of it again.
     */
    public static boolean isUnloaded(@Nullable ClientLevel level) {
        return level != null && unloaded.get() == level;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        NeoForge.EVENT_BUS.post(new LeavingWorldEvent());
    }

    /** The server takes the client back to be configured ({@code ClientPacketListenerMixin}). */
    public static void onReconfigured() {
        NeoForge.EVENT_BUS.post(new LeavingWorldEvent());
    }

    /**
     * The level left to be configured is unloaded: NeoForge posts that itself from 21.1.230 on, before the screen
     * opens, and before that nobody did — every mod's tables kept the level for good.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onScreenOpening(ScreenEvent.Opening event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (event.getNewScreen() instanceof ServerReconfigScreen && level != null && !isUnloaded(level)) {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel level) {
            unloaded = new WeakReference<>(level);
            // after the level's trees, whose going may run a notify
            ScriptNotifyRunner.releaseClientSide();
        }
    }
}
