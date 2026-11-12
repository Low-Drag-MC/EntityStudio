package com.lowdragmc.entitystudio.client.debug.statetree;

import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Event;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Kind;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEventType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.UpdatePhase;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeDebugSource;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * <b>One row of what a tick did</b> — an event, or one of its data rows — and how a tick's events become rows: Unreal's frame
 * events tree ({@code SStateTreeFrameEventsView.cpp:297-422}, ue-debugger.md §3.6). An event that opens a scope (a phase, a
 * state entering, exiting or being ticked) takes the rows after it until the event that closes it, which makes no row of its
 * own; a scope that ends empty is dropped.
 *
 * <p>⚠️ But for one thing: a state entered or exited is kept when nothing happened in it, where Unreal drops it (§6 #7) — a
 * state with no tasks never appears under its Enter States.
 */
public final class StateTreeFrameEventRow implements ITreeNode<Integer, StateTreeFrameEventRow> {

    /** Unreal's row colours ({@code StateTreeStyle.cpp:84-104}): its accents the debugger's own, and the plain foreground. */
    private static final int GREEN = StateTreeDebugSource.GREEN;

    private static final int RED = StateTreeDebugSource.RED;
    private static final int YELLOW = StateTreeDebugSource.YELLOW;
    private static final int FOREGROUND = 0xFFC0C0C0;

    @Nullable
    final Event event;

    @Nullable
    final StateTreeFrameEventRow parent;

    final Component text;
    final Component tooltip;
    final int key;
    /** Drawn dimmer: a data row, a verbose line. */
    final boolean subdued;
    /** A data row or a node's own words: the row it is under starts folded (Unreal's rule). */
    final boolean folded;

    @Nullable
    final Component icon;

    final boolean bold;
    final List<StateTreeFrameEventRow> children = new ArrayList<>();
    /** The event that closed this row's scope, or 0. */
    long closedBy;

    private final int dimension;

    StateTreeFrameEventRow(
            @Nullable Event event,
            @Nullable StateTreeFrameEventRow parent,
            Component text,
            Component tooltip,
            int key,
            boolean subdued,
            boolean folded,
            @Nullable Component icon,
            boolean bold) {
        this.event = event;
        this.parent = parent;
        this.text = text;
        this.tooltip = tooltip;
        this.key = key;
        this.subdued = subdued;
        this.folded = folded;
        this.icon = icon;
        this.bold = bold;
        this.dimension = parent == null ? 0 : parent.dimension + 1;
    }

    /** The rows of one tick's events, under a root row of no event. */
    public static StateTreeFrameEventRow build(List<Event> events, Function<UUID, @Nullable Component> description) {
        StateTreeFrameEventRow root = new StateTreeFrameEventRow(
                null, null, Component.empty(), Component.empty(), 0, false, false, null, false);
        List<StateTreeFrameEventRow> stack = new ArrayList<>();
        int key = 1;
        for (Event event : events) {
            if (event.kind() == Kind.INSTANCE) {
                continue;
            }
            StateTreeFrameEventRow top = stack.isEmpty() ? root : stack.getLast();
            if (StateTreeDebugTexts.closes(event)) {
                if (stack.isEmpty()) {
                    continue;
                }
                StateTreeFrameEventRow scope = stack.removeLast();
                scope.closedBy = event.seq();
                boolean enteredOrExited = scope.event != null
                        && scope.event.kind() == Kind.STATE
                        && (scope.event.type() == StateTreeTraceEventType.ON_ENTERING
                                || scope.event.type() == StateTreeTraceEventType.ON_EXITING);
                if (scope.children.isEmpty() && !enteredOrExited && scope.parent != null) {
                    scope.parent.children.remove(scope);
                }
                continue;
            }
            boolean subdued = event.kind() == Kind.LOG && event.verbosity() == StateTreeTraceEvent.Verbosity.VERBOSE;
            StateTreeFrameEventRow row = new StateTreeFrameEventRow(
                    event,
                    top,
                    StateTreeDebugTexts.row(event, description),
                    StateTreeDebugTexts.full(event),
                    key++,
                    subdued,
                    subdued,
                    icon(event),
                    event.kind() == Kind.PHASE);
            top.children.add(row);
            for (StateTreeTraceEvent.Property property : event.data()) {
                row.children.add(new StateTreeFrameEventRow(
                        null,
                        row,
                        StateTreeDebugTexts.property(property),
                        Component.translatable(
                                "es.state_tree.debugger.property", property.name() + " = " + property.value()),
                        key++,
                        true,
                        true,
                        null,
                        false));
            }
            if (event.text() != null
                    && (event.kind() == Kind.TASK
                            || event.kind() == Kind.EVALUATOR
                            || event.kind() == Kind.CONDITION)) {
                // the node's own words, as Unreal's Verbose log row under it (SStateTreeFrameEventsView.cpp:258-264)
                row.children.add(new StateTreeFrameEventRow(
                        null,
                        row,
                        Component.literal(event.text()),
                        Component.literal(event.text()),
                        key++,
                        true,
                        true,
                        null,
                        false));
            }
            if (StateTreeDebugTexts.opens(event)) {
                stack.add(row);
            }
        }
        return root;
    }

    /** Unreal's row icon ({@code SStateTreeDebuggerViewRow.cpp:65-165}), as a glyph and its colour; null for none. */
    @Nullable
    static Component icon(Event event) {
        return switch (event.kind()) {
            case PHASE ->
                event.phase() == UpdatePhase.ENTER_STATES
                        ? glyph("→", FOREGROUND)
                        : event.phase() == UpdatePhase.EXIT_STATES
                                ? glyph("←", FOREGROUND)
                                : event.phase() == UpdatePhase.STATE_COMPLETED ? glyph("✔", GREEN) : null;
            case LOG ->
                switch (event.verbosity()) {
                    case ERROR -> glyph("✖", RED);
                    case WARNING -> glyph("⚠", YELLOW);
                    default -> null;
                };
            case STATE -> event.type() == StateTreeTraceEventType.ON_STATE_SELECTED ? glyph("➜", YELLOW) : null;
            case TASK -> {
                boolean result = event.type() == StateTreeTraceEventType.ON_ENTERED
                        || event.type() == StateTreeTraceEventType.ON_TICKED
                        || event.type() == StateTreeTraceEventType.ON_TASK_COMPLETED;
                if (!result || event.status() == StateTreeRunStatus.RUNNING) {
                    yield null;
                }
                yield event.status() == StateTreeRunStatus.SUCCEEDED ? glyph("✔", GREEN) : glyph("✖", RED);
            }
            case CONDITION ->
                switch (event.type()) {
                    case PASSED, FORCED_SUCCESS -> glyph("✔", GREEN);
                    case FAILED, FORCED_FAILURE, INTERNAL_FORCED_FAILURE -> glyph("✖", RED);
                    default -> null;
                };
            default -> null;
        };
    }

    private static Component glyph(String glyph, int colour) {
        return Component.literal(glyph).withColor(colour & 0xFFFFFF);
    }

    /** The row of the event numbered {@code seq} — or, for one that closes a scope, the scope's — or null. */
    @Nullable
    public StateTreeFrameEventRow find(long seq) {
        if (event != null && (event.seq() == seq || closedBy == seq)) {
            return this;
        }
        for (StateTreeFrameEventRow child : children) {
            StateTreeFrameEventRow found = child.find(seq);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Its words, as the tree shows them — the icon's glyph first. */
    public String plain() {
        return (icon == null ? "" : icon.getString() + " ") + text.getString();
    }

    /** It and everything under it, one row a line, indented by depth — for a test to read the nesting. */
    public String outline() {
        StringBuilder out = new StringBuilder();
        outline(out, 0);
        return out.toString();
    }

    private void outline(StringBuilder out, int depth) {
        for (StateTreeFrameEventRow child : children) {
            out.append("  ".repeat(depth)).append(child.plain()).append('\n');
            child.outline(out, depth + 1);
        }
    }

    @Override
    public int getDimension() {
        return dimension;
    }

    @NotNull
    @Override
    public Integer getKey() {
        return key;
    }

    @Nullable
    @Override
    public StateTreeFrameEventRow getContent() {
        return this;
    }

    @Nullable
    @Override
    public StateTreeFrameEventRow getParent() {
        return parent;
    }

    @NotNull
    @Override
    public List<StateTreeFrameEventRow> getChildren() {
        return children;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StateTreeFrameEventRow other && key == other.key;
    }

    @Override
    public int hashCode() {
        return key;
    }

    @Override
    public String toString() {
        return plain();
    }
}
