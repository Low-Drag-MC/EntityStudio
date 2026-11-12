package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTrace;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceExport;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import com.lowdragmc.entitystudio.runtime.debug.DebugNetwork;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What the server reads off a state tree</b> (doc 55) — the run is the server's alone (unless it runs on clients too), so
 * a client shows it only through this: its active states and status, and while the debugger records it
 * ({@link StateTreeDebugCommands#RECORD}) the events of the last few ticks — a little more than the time since the reading
 * before, so none falls between two; the client tells the overlap apart by their numbers.
 *
 * <p>⚠️ Reading it does not record it: {@code F3 + E} reads every component of the body under the crosshair, and a glance at
 * a mob is not a reason to trace its every tick.
 */
public final class StateTreeReading implements ComponentReading<StateTreeComponent, StateTreeDebugSnapshot> {

    public static final StateTreeReading INSTANCE = new StateTreeReading();

    /** The ticks a reading looks back over — the debugger's period and two to spare. */
    static final int WINDOW_TICKS = DebugNetwork.PERIOD_TICKS + 2;
    /** A tree writing more than this in a window is pathological; the newest are sent and the client sees the gap. */
    static final int MAX_EVENTS = 3000;

    private StateTreeReading() {}

    @Override
    public String id() {
        return "es:state_tree";
    }

    @Override
    public Class<StateTreeComponent> target() {
        return StateTreeComponent.class;
    }

    @Override
    public StreamCodec<? super RegistryFriendlyByteBuf, StateTreeDebugSnapshot> codec() {
        return StateTreeDebugSnapshot.STREAM_CODEC;
    }

    @Nullable
    @Override
    public StateTreeDebugSnapshot read(StateTreeComponent component) {
        StateTreeTrace trace = component.instanceData().trace();
        long now = component.gameTime();
        return StateTreeTraceExport.snapshot(
                trace,
                component.instanceData(),
                component.getStateTree(),
                component.isRunning(),
                component.isPaused(),
                now,
                now - WINDOW_TICKS,
                MAX_EVENTS,
                trace != null && StateTreeDebugBreak.frozenFor(trace));
    }
}
