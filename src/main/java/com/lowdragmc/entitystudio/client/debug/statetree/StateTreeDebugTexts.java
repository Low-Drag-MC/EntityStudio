package com.lowdragmc.entitystudio.client.debug.statetree;

import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Element;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Event;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateHandle;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Kind;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Property;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.SourceType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEventType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.UpdatePhase;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeTexts;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/**
 * How the debugger says an event: Unreal's trace types' {@code GetValueString} (a row) and {@code ToFullString} (its
 * tooltip), in this game's languages. Unreal's words where they have keys of their own, the editor's names for
 * triggers, priorities and selection behaviours.
 */
public final class StateTreeDebugTexts {

    private StateTreeDebugTexts() {}

    /** A phase's name — Unreal's display name, translated. */
    public static Component phase(UpdatePhase phase) {
        return Component.translatable(
                "es.state_tree.debugger.phase." + phase.name().toLowerCase(Locale.ROOT));
    }

    /** An event type's name — Unreal's display name, translated. */
    public static Component type(StateTreeTraceEventType type) {
        return Component.translatable(
                "es.state_tree.debugger.event." + type.name().toLowerCase(Locale.ROOT));
    }

    /** A run status's name — Running, Stopped, Succeeded, Failed, Unset. */
    public static Component status(StateTreeRunStatus status) {
        return Component.translatable(
                "es.state_tree.debugger.status." + status.name().toLowerCase(Locale.ROOT));
    }

    /**
     * A row's text: Unreal's {@code GetValueString} for state, node and log rows, {@code ToFullString} for the rest
     * ({@code SFrameEventViewRow::GetEventDescription}).
     *
     * @param description what the editor calls a node: its description over its defaults, as Unreal's editor's debug
     *                    info provider says it ({@code FStateTreeEditorDebugInfoProvider}); null for the node's name
     */
    public static Component row(Event event, Function<UUID, @Nullable Component> description) {
        return switch (event.kind()) {
            case PHASE -> phaseValue(event);
            case STATE ->
                event.element() == null
                        ? Component.literal("?")
                        : Component.literal(event.element().detail());
            case TASK, EVALUATOR, CONDITION -> nodeValue(event, description);
            case LOG -> Component.literal(event.text() == null ? "" : event.text());
            default -> full(event);
        };
    }

    /** A row's tooltip: Unreal's {@code ToFullString}. */
    public static Component full(Event event) {
        return switch (event.kind()) {
            case PHASE -> phaseValue(event);
            case STATE -> stateFull(event);
            case TASK -> {
                MutableComponent text = nodeFull(event);
                yield text.append(" -> ").append(status(event.status()));
            }
            case EVALUATOR, CONDITION -> nodeFull(event);
            case TRANSITION -> transition(event);
            case LOG -> Component.translatable("es.state_tree.debugger.log", event.text() == null ? "" : event.text());
            case ACTIVE_STATES -> {
                String path = StateTreeDebugHistory.path(event.frames());
                yield path.isEmpty()
                        ? Component.translatable("es.state_tree.debugger.no_active_states")
                        : Component.translatable("es.state_tree.debugger.active_states", path);
            }
            case INSTANCE -> type(event.type());
        };
    }

    /**
     * Unreal's phase value ({@code FStateTreeTracePhaseEvent::GetValueString}): Try Select Behavior on a state is that
     * state's selection behaviour alone, else "Phase 'State'" or the phase.
     */
    private static Component phaseValue(Event event) {
        Element state = event.element();
        if (event.phase() == UpdatePhase.TRY_SELECT_BEHAVIOR && state != null) {
            return Component.translatable(StateTreeTexts.enumKey(SelectionBehavior.values()[state.number()]));
        }
        if (state == null) {
            return phase(event.phase());
        }
        return Component.translatable("es.state_tree.debugger.phase_on", phase(event.phase()), state.name());
    }

    /**
     * Unreal's state tooltip ({@code FStateTreeTraceStateEvent::ToFullString}): "Type 'Path' (Selection Behavior)", the
     * behaviour left off when None.
     */
    private static Component stateFull(Event event) {
        Element state = event.element();
        if (state == null) {
            return type(event.type());
        }
        SelectionBehavior behavior = SelectionBehavior.values()[state.number()];
        if (behavior == SelectionBehavior.NONE) {
            return Component.translatable("es.state_tree.debugger.quoted", type(event.type()), state.detail());
        }
        return Component.translatable(
                "es.state_tree.debugger.state_full",
                type(event.type()),
                state.detail(),
                Component.translatable(StateTreeTexts.enumKey(behavior)));
    }

    private static Component nodeValue(Event event, Function<UUID, @Nullable Component> description) {
        Element node = event.element();
        if (node == null) {
            return Component.literal("?");
        }
        Component described = node.id() == null ? null : description.apply(node.id());
        return described != null ? described : Component.literal(node.name());
    }

    /** Unreal's node tooltip ({@code FStateTreeTraceNodeEvent::ToFullString}): "Type 'Name (Struct)'". */
    private static MutableComponent nodeFull(Event event) {
        Element node = event.element();
        String name = node == null ? "?" : node.name();
        String struct = node == null ? "" : node.detail();
        return Component.translatable("es.state_tree.debugger.quoted", type(event.type()), name + " (" + struct + ")");
    }

    /**
     * Unreal's transition ({@code FStateTreeTraceTransitionEvent}): "Type 'Trigger': [(Tag: 'X') ]go to State
     * 'Target'[ (Priority: P)]", the trigger the source's kind for one no asset holds.
     */
    public static Component transition(Event event) {
        Element transition = event.element();
        Component trigger = event.source() == SourceType.ASSET && transition != null
                ? Component.translatable(StateTreeTexts.triggerKey(transition.number()))
                : Component.translatable(
                        "es.state_tree.debugger.source." + event.source().name().toLowerCase(Locale.ROOT));
        String requiredEvent = event.source() == SourceType.ASSET && transition != null ? transition.name() : "";
        Component target = target(event);
        MutableComponent sentence = Component.translatable(
                "es.state_tree.debugger.transition", type(event.type()), trigger, requiredEvent, target);
        if (event.priority() != TransitionPriority.NONE) {
            sentence.append(Component.translatable(
                    "es.state_tree.debugger.priority",
                    Component.translatable(StateTreeTexts.enumKey(event.priority()))));
        }
        return sentence;
    }

    /**
     * A transition's target: the state's name, or what Unreal's handle describes itself as
     * ({@code FStateTreeStateHandle::Describe}).
     */
    private static Component target(Event event) {
        if (event.target() != null) {
            return Component.literal(event.target().name());
        }
        int handle = event.targetHandle();
        if (handle == StateTreeStateHandle.SUCCEEDED) {
            return status(StateTreeRunStatus.SUCCEEDED);
        }
        if (handle == StateTreeStateHandle.FAILED) {
            return status(StateTreeRunStatus.FAILED);
        }
        if (handle == StateTreeStateHandle.STOPPED) {
            return status(StateTreeRunStatus.STOPPED);
        }
        return Component.translatable("es.state_tree.debugger.invalid");
    }

    /** A data row: "Name = Value", its depth as Unreal's four spaces ({@code GenerateElementsForProperties}). */
    public static Component property(Property property) {
        return Component.literal("    ".repeat(property.depth()) + property.name() + " = " + property.value());
    }

    /** A time in ticks as seconds, as the timeline's ruler writes it. */
    public static String seconds(long ticks) {
        return String.format(Locale.ROOT, "%.2f", ticks / 20.0);
    }

    /** What the toolbar says of the run now. */
    public static Component runStatus(@Nullable StateTreeDebugSnapshot snapshot) {
        if (snapshot == null) {
            return Component.translatable("es.state_tree.debugger.waiting");
        }
        if (!snapshot.running()) {
            return Component.translatable("es.state_tree.debugger.not_running");
        }
        return snapshot.paused()
                ? Component.translatable("es.state_tree.debugger.paused")
                : status(snapshot.runStatus());
    }

    /** Whether an event closes a scope, with no row of its own (Unreal's {@code SFrameEventsView::RequestRefresh}). */
    static boolean closes(Event event) {
        return (event.kind() == Kind.STATE
                        && (event.type() == StateTreeTraceEventType.ON_ENTERED
                                || event.type() == StateTreeTraceEventType.ON_EXITED
                                || event.type() == StateTreeTraceEventType.POP))
                || (event.kind() == Kind.PHASE && event.type() == StateTreeTraceEventType.POP);
    }

    /** Whether an event opens a scope its following events nest in. */
    static boolean opens(Event event) {
        return (event.kind() == Kind.STATE
                        && (event.type() == StateTreeTraceEventType.ON_ENTERING
                                || event.type() == StateTreeTraceEventType.ON_EXITING
                                || event.type() == StateTreeTraceEventType.PUSH))
                || (event.kind() == Kind.PHASE && event.type() == StateTreeTraceEventType.PUSH);
    }
}
