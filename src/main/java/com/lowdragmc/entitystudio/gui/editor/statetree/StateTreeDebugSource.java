package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTrace;
import java.util.Locale;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A running tree the editor's views show</b> (doc 55) — Unreal's {@code FStateTreeDebugger} as its States view reads it: the
 * states active at the moment looked at (its yellow ring, {@code SStateTreeViewRow.cpp:1318-1333}) and the breakpoints set (its
 * red dots, {@code :313-328, 526-543, 947-970}). An editor opened for the debugger has one ({@link StateTreeEditorView#debugView});
 * an editor opened to edit has none, and draws none of it.
 *
 * <p>Asked every frame a row draws: answers are looked up, not worked out.
 */
public interface StateTreeDebugSource {

    /** Unreal's ring round an active state, {@code FLinearColor::Yellow} ({@code SStateTreeViewRow.cpp:1318-1333}). */
    int ACTIVE = 0xFFFFFF00;
    /** Unreal's debugger accents ({@code StateTreeStyle.cpp:84-104}): green for a success, red for a failure and a breakpoint. */
    int GREEN = 0xFF8BC24A;

    int RED = 0xFFFF4040;
    /** …and yellow for a warning, a selected state, a task still running. */
    int YELLOW = 0xFFFFDC1A;

    /** How long a state has been in, as the debugger says it: in seconds, to the tenth. */
    static String inState(long ticks) {
        return String.format(Locale.ROOT, "%.1fs", ticks / 20f);
    }

    /** Whether the state is active at the moment looked at — the live one, or the one scrubbed to. */
    boolean isStateActive(UUID state);

    /**
     * How many ticks the state had been in at that moment, or -1 when it is not active or that is not known. Not Unreal's:
     * its timeline's bar is the only measure it gives.
     */
    long ticksInState(UUID state);

    /**
     * What an active state's task last said up to that moment, or null — Running, Succeeded, Failed. Not Unreal's: its States
     * view marks nothing on a task.
     */
    @Nullable
    StateTreeRunStatus taskStatus(UUID task);

    /** Whether a breakpoint of {@code type} is set on the state, task or transition. */
    boolean hasBreakpoint(UUID element, StateTreeTrace.Breakpoint.Type type);

    /** Sets the breakpoint, or takes it off — Unreal's Break on Enter / Exit / Transition. */
    void toggleBreakpoint(UUID element, StateTreeTrace.Breakpoint.Type type);

    /** Whether any breakpoint is set on the element. */
    default boolean hasAnyBreakpoint(UUID element) {
        for (StateTreeTrace.Breakpoint.Type type : StateTreeTrace.Breakpoint.Type.values()) {
            if (hasBreakpoint(element, type)) {
                return true;
            }
        }
        return false;
    }
}
