package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTrace;
import com.lowdragmc.entitystudio.runtime.debug.ComponentCommand;
import com.lowdragmc.entitystudio.runtime.debug.ComponentCommands;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Unit;

/**
 * <b>What the state tree debugger asks the server</b> (doc 55): the run recorded while its tab is open, the breakpoints to stop
 * at — Unreal's {@code FStateTreeDebuggerBreakpoint}s, kept by the run's recording and shared by every debugger looking at it
 * — and Resume and Step once one has.
 *
 * <p>⚠️ The three that can freeze the world, or let it go on, need what {@code /tick} needs: operator level 3.
 */
public final class StateTreeDebugCommands {

    /** What {@code /tick freeze} needs ({@code TickCommand}: {@code hasPermission(3)}). */
    static final int FREEZES = 3;

    /** One breakpoint set ({@code on}) or taken off. */
    public record Toggle(StateTreeTrace.Breakpoint breakpoint, boolean on) {
        static final StreamCodec<RegistryFriendlyByteBuf, Toggle> STREAM_CODEC = StreamCodec.composite(
                StateTreeDebugSnapshot.BREAKPOINT_CODEC,
                Toggle::breakpoint,
                ByteBufCodecs.BOOL,
                Toggle::on,
                Toggle::new);
    }

    /**
     * Unreal's recording, held by one debugger — its tab, named by {@code holder} — every second while the tab is open, in front
     * or not ({@link StateTreeComponent#TRACE_LEASE_TICKS}).
     */
    public static final ComponentCommand<StateTreeComponent, UUID> RECORD = ComponentCommand.of(
            "es:state_tree/record",
            StateTreeComponent.class,
            UUIDUtil.STREAM_CODEC,
            (asker, component, holder) -> component.startRecording(asker.server, holder));

    /** The tab closed: its hold let go — the recording, its breakpoints and a freeze they made with it, when it was the last. */
    public static final ComponentCommand<StateTreeComponent, UUID> STOP = ComponentCommand.of(
            "es:state_tree/stop",
            StateTreeComponent.class,
            UUIDUtil.STREAM_CODEC,
            (asker, component, holder) -> component.stopRecording(asker.server, holder));

    /** A breakpoint set or taken off on the run being recorded — nothing while none is. */
    public static final ComponentCommand<StateTreeComponent, Toggle> BREAKPOINT = ComponentCommand.of(
            "es:state_tree/breakpoint",
            StateTreeComponent.class,
            FREEZES,
            Toggle.STREAM_CODEC,
            (asker, component, toggle) -> {
                StateTreeTrace trace = component.instanceData().trace();
                if (trace != null) {
                    trace.setBreakpoint(toggle.breakpoint(), toggle.on());
                }
            });

    /** Unreal's Resume: the run let go on from where a breakpoint stopped it. */
    public static final ComponentCommand<StateTreeComponent, Unit> RESUME = ComponentCommand.of(
            "es:state_tree/resume",
            StateTreeComponent.class,
            FREEZES,
            StreamCodec.unit(Unit.INSTANCE),
            (asker, component, unit) -> StateTreeDebugBreak.resume(asker.server, component));

    /** One tick on from a breakpoint, frozen again after it — Unreal's play-in-editor frame step. */
    public static final ComponentCommand<StateTreeComponent, Unit> STEP = ComponentCommand.of(
            "es:state_tree/step",
            StateTreeComponent.class,
            FREEZES,
            StreamCodec.unit(Unit.INSTANCE),
            (asker, component, unit) -> StateTreeDebugBreak.step(asker.server, component));

    private StateTreeDebugCommands() {}

    public static void register() {
        ComponentCommands.register(RECORD);
        ComponentCommands.register(STOP);
        ComponentCommands.register(BREAKPOINT);
        ComponentCommands.register(RESUME);
        ComponentCommands.register(STEP);
    }
}
