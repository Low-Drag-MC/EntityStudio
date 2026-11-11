package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTrace;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTickRateManager;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * <b>A state tree stopped at a breakpoint</b> (doc 55) — Unreal pauses play-in-editor ({@code SStateTreeDebuggerView.cpp
 * :994-1001}); here the world is frozen, as {@code /tick freeze} freezes it, the tick the breakpoint hit in let finish. The
 * debugger's Resume lets it go on, its Step runs one tick and freezes it again.
 *
 * <p>⚠️ Only a freeze the debugger made is undone by it: a world an operator froze by hand stays frozen, and a breakpoint that
 * hits in it only stops the debugger's view there.
 *
 * <p>Also what lets go of recordings whose debuggers stopped holding them without a word ({@link
 * StateTreeComponent#expireTrace}, every second on the server's own tick, which runs while the world is frozen) — and of a
 * freeze with them: a client gone at a breakpoint lets the world go on.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class StateTreeDebugBreak {

    /** The components being recorded. Server thread. */
    private static final Set<StateTreeComponent> TRACED = Collections.newSetFromMap(new WeakHashMap<>());
    /** The recording whose breakpoint froze the world, or null. */
    @Nullable
    private static StateTreeTrace frozeFor;
    /**
     * Its component — held, not weakly: a body unloaded at a breakpoint (its player walked away from the frozen world) would
     * otherwise go, and with it the only thing that ever lets the world go on.
     */
    @Nullable
    private static StateTreeComponent frozeBy;
    /** A second: how often recordings nobody reads are looked for. */
    private static final int SWEEP_TICKS = 20;

    private StateTreeDebugBreak() {
    }

    static void tracing(StateTreeComponent component) {
        TRACED.add(component);
    }

    /** A breakpoint of {@code trace} hit, on {@code component}'s server: the world frozen, unless it is already. */
    static void hit(StateTreeComponent component, StateTreeTrace trace) {
        if (!(component.level() instanceof ServerLevel level)) {
            return;
        }
        ServerTickRateManager rates = level.getServer().tickRateManager();
        if (!rates.isFrozen()) {
            rates.setFrozen(true);
            frozeFor = trace;
            frozeBy = component;
        }
    }

    /** Whether the debugger holds the world frozen for {@code trace} — at its breakpoint, or a step on from it. */
    public static boolean frozenFor(StateTreeTrace trace) {
        return frozeFor == trace;
    }

    /**
     * Resume: the breakpoint let go of, and the world with it if this component's debugger froze it — by the component, not
     * its recording, which a freeze outlives when the run is started again under it.
     */
    static void resume(MinecraftServer server, StateTreeComponent component) {
        StateTreeTrace trace = component.instanceData().trace();
        if (trace != null) {
            trace.clearHit();
        }
        if (frozeBy == component) {
            unfreeze(server);
        }
    }

    /**
     * Step: one tick run, the world frozen again after it — a breakpoint in it stops the view there, and the debugger shows
     * the world paused either way, with Resume and Step still there.
     */
    static void step(MinecraftServer server, StateTreeComponent component) {
        if (frozeBy != component) {
            return;
        }
        StateTreeTrace trace = component.instanceData().trace();
        if (trace != null) {
            trace.clearHit();
        }
        server.tickRateManager().stepGameIfPaused(1);
    }

    /**
     * A simulation's Resume, which Unreal's breakpoints answer to as well: the world let go whoever froze it, and every
     * breakpoint stopped at with it. ⚠️ Every one: a breakpoint hit while the world was frozen already — in a Frame Skip,
     * in a tree on a player, whom a freeze does not stop — holds no freeze, but its hit would keep its tree from ever
     * stopping again.
     */
    public static void resumeAll(MinecraftServer server) {
        letGoOfHits();
        frozeFor = null;
        frozeBy = null;
        server.tickRateManager().setFrozen(false);
    }

    /** A simulation's Frame Skip: every tree stopped at a breakpoint let go on with the world, for a tick. */
    public static void stepAll(MinecraftServer server) {
        letGoOfHits();
        server.tickRateManager().stepGameIfPaused(1);
    }

    private static void letGoOfHits() {
        for (StateTreeComponent component : TRACED) {
            StateTreeTrace trace = component.instanceData().trace();
            if (trace != null) {
                trace.clearHit();
            }
        }
    }

    /** A recording let go of: a freeze it made goes with it. */
    static void released(MinecraftServer server, StateTreeTrace trace) {
        if (frozeFor == trace) {
            unfreeze(server);
        }
    }

    private static void unfreeze(MinecraftServer server) {
        frozeFor = null;
        frozeBy = null;
        server.tickRateManager().setFrozen(false);
    }

    /**
     * ⚠️ The server's own tick, which goes on while the world is frozen — what lets a recording nobody reads go, and the
     * freeze with it, whatever became of its body.
     */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        // ⚠️ the component that froze the world is among the traced: held, it is never let go of by the weak set
        if (TRACED.isEmpty() || server.getTickCount() % SWEEP_TICKS != 0) {
            return;
        }
        if (frozeBy != null && !server.tickRateManager().isFrozen()) {
            // unfrozen by hand (/tick unfreeze): the stop is over, and a later freeze is not the debugger's to undo
            frozeFor = null;
            frozeBy = null;
        }
        if (frozeBy != null && frozeBy.instanceData().trace() != frozeFor) {
            // the recording that froze it is gone without letting go — nothing would ever let the world go on
            unfreeze(server);
        }
        for (StateTreeComponent component : new ArrayList<>(TRACED)) {
            component.expireTrace(server);
            if (component.instanceData().trace() == null) {
                TRACED.remove(component);
            }
        }
    }

    /** ⚠️ The server going: nothing of it kept, and a freeze it made is the server's own to forget. */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        TRACED.clear();
        frozeFor = null;
        frozeBy = null;
    }
}
