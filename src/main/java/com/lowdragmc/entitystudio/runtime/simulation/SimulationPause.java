package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeDebugBreak;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTickRateManager;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Unreal's Pause, Resume and Frame Skip for a simulation ({@code FPlayWorldCommandCallbacks}; doc 63 §11.10), on the
 * server's own freeze — {@code /tick freeze}, the one a state tree breakpoint makes — so the world is paused whoever
 * paused it, and Resume lets either go, as Unreal's does (a state tree breakpoint there is a play-in-editor pause,
 * {@code SStateTreeDebuggerView::OnBreakpointHit}).
 *
 * <p>The whole server stands still, every world and everyone in it (the user's choice over freezing the sandbox alone),
 * players themselves apart, as under {@code /tick freeze}. Unreal's pause stops the pawn too.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class SimulationPause {

    /** Whether the server was frozen before the first of the sandboxes open now was made; null with none open. */
    @Nullable
    private static Boolean frozenBefore;

    private SimulationPause() {}

    public static void pause(MinecraftServer server) {
        ServerTickRateManager rates = server.tickRateManager();
        if (!rates.isFrozen()) {
            rates.setFrozen(true);
        }
    }

    public static void resume(MinecraftServer server) {
        StateTreeDebugBreak.resumeAll(server);
    }

    /** One tick on, paused again after it. */
    public static void step(MinecraftServer server) {
        if (server.tickRateManager().isFrozen()) {
            StateTreeDebugBreak.stepAll(server);
        }
    }

    /** A sandbox put into the world: the freeze it found remembered, unless a simulation is running already. */
    static void opening(MinecraftServer server) {
        if (frozenBefore == null) {
            frozenBefore = server.tickRateManager().isFrozen();
        }
    }

    /**
     * The last simulation over, its sandbox now only closing: a world frozen since the first began — paused, or stopped
     * at a breakpoint — goes on, as one started next starts running, as Unreal's does; one frozen before stays so.
     * Decided now, not when the closing is done: a freeze made in between is not the simulation's.
     */
    static void over(MinecraftServer server) {
        Boolean was = frozenBefore;
        frozenBefore = null;
        if (Boolean.FALSE.equals(was) && server.tickRateManager().isFrozen()) {
            resume(server);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        frozenBefore = null;
    }
}
