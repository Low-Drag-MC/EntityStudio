package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Element;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.ElementKind;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Event;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Frame;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Kind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A recorded run as the debugger reads it</b> — {@link StateTreeTrace}'s events with each state, node and transition they
 * name resolved into the words Unreal's trace types say them with ({@code StateTreeTraceTypes.cpp}): a state's name and its
 * path from the root, a node's name and type, a transition's required event.
 */
public final class StateTreeTraceExport {

    private StateTreeTraceExport() {}

    /**
     * The run read: what it is doing now, and — while it is recorded — what it did from {@code fromTick} on, the newest
     * {@code maxEvents} of it.
     *
     * @param trace  the recording, or null when nobody records the run: then there are no events, and {@code since} is -1
     * @param frozen whether the debugger holds the world frozen for the trace — at its breakpoint, or a step on from it
     */
    public static StateTreeDebugSnapshot snapshot(
            @Nullable StateTreeTrace trace,
            StateTreeInstanceData data,
            String tree,
            boolean running,
            boolean paused,
            long gameTime,
            long fromTick,
            int maxEvents,
            boolean frozen) {
        Elements elements = new Elements();
        List<StateTreeTraceEvent> recorded = trace == null ? List.of() : trace.eventsFrom(fromTick);
        if (recorded.size() > maxEvents) {
            recorded = recorded.subList(recorded.size() - maxEvents, recorded.size());
        }
        List<Event> events = new ArrayList<>(recorded.size());
        for (StateTreeTraceEvent event : recorded) {
            events.add(elements.event(event));
        }
        StateTreeExecutionState exec = data.executionState();
        List<Frame> active = new ArrayList<>(exec.activeFrames.size());
        for (StateTreeExecutionFrame frame : exec.activeFrames) {
            List<Element> states = new ArrayList<>(frame.activeStates.num());
            for (int i = 0; i < frame.activeStates.num(); i++) {
                states.add(elements.state(frame.tree, frame.activeStates.get(i)));
            }
            active.add(new Frame(frame.tree.name(), List.copyOf(states)));
        }
        StateTreeTraceEvent hit = trace == null ? null : trace.hit();
        return new StateTreeDebugSnapshot(
                gameTime,
                tree,
                running,
                paused,
                exec.treeRunStatus,
                trace == null ? -1 : trace.since(),
                trace == null ? 0 : trace.lastSeq(),
                trace == null ? 0 : trace.execution(),
                List.copyOf(events),
                List.copyOf(active),
                hit == null ? 0 : hit.seq(),
                frozen,
                trace == null ? List.of() : trace.breakpoints());
    }

    /** Each tree's elements, made once per reading however many events name them. */
    private static final class Elements {
        private final Map<StateTree, Map<Long, Element>> made = new IdentityHashMap<>();

        Event event(StateTreeTraceEvent event) {
            StateTree tree = event.tree();
            Element element = null;
            Element target = null;
            if (tree != null) {
                element = switch (event.kind()) {
                    case STATE, PHASE -> state(tree, event.index());
                    case TASK, EVALUATOR, CONDITION -> node(tree, event.index());
                    case TRANSITION -> transition(tree, event.index());
                    default -> null;
                };
                if (event.kind() == Kind.TRANSITION) {
                    target = state(tree, event.target());
                }
            }
            List<Frame> frames = List.of();
            if (event.frames() != null) {
                List<Frame> list = new ArrayList<>(event.frames().size());
                for (StateTreeTraceEvent.Frame frame : event.frames()) {
                    List<Element> states = new ArrayList<>(frame.states().length);
                    for (int handle : frame.states()) {
                        Element state = state(frame.tree(), handle);
                        if (state != null) {
                            states.add(state);
                        }
                    }
                    list.add(new Frame(frame.tree().name(), List.copyOf(states)));
                }
                frames = List.copyOf(list);
            }
            return new Event(
                    event.seq(),
                    event.tick(),
                    event.execution(),
                    event.kind(),
                    event.type(),
                    event.phase(),
                    element,
                    target,
                    event.target(),
                    event.status(),
                    event.priority(),
                    event.source(),
                    event.verbosity(),
                    event.text(),
                    event.data() == null ? List.of() : event.data(),
                    frames);
        }

        @Nullable
        Element state(StateTree tree, int handle) {
            if (!StateTreeStateHandle.isValid(handle)
                    || StateTreeStateHandle.isCompletion(handle)
                    || handle >= tree.states.length) {
                return null;
            }
            return made(
                    tree,
                    ElementKind.STATE,
                    handle,
                    () -> new Element(
                            ElementKind.STATE,
                            tree.name(),
                            handle,
                            tree.stateIdOf(handle),
                            stateName(tree, tree.states[handle]),
                            statePath(tree, handle),
                            tree.states[handle].selectionBehavior.ordinal()));
        }

        @Nullable
        Element node(StateTree tree, int index) {
            if (index < 0 || index >= tree.nodes.length) {
                return null;
            }
            StateTreeNodeBase node = tree.nodes[index];
            String type = node.getClass().getSimpleName();
            return made(
                    tree,
                    ElementKind.NODE,
                    index,
                    () -> new Element(
                            ElementKind.NODE,
                            tree.name(),
                            index,
                            tree.nodeIdOf(index),
                            node.name.isEmpty() ? type : node.name,
                            type,
                            kindOf(node)));
        }

        @Nullable
        Element transition(StateTree tree, int index) {
            if (index < 0 || index >= tree.transitions.length) {
                return null;
            }
            StateTreeCompactTransition transition = tree.transitions[index];
            return made(
                    tree,
                    ElementKind.TRANSITION,
                    index,
                    () -> new Element(
                            ElementKind.TRANSITION,
                            tree.name(),
                            index,
                            tree.transitionIdOf(index),
                            requiredEvent(transition.requiredEvent),
                            "",
                            transition.trigger));
        }

        private Element made(StateTree tree, ElementKind kind, int index, Supplier<Element> make) {
            return made.computeIfAbsent(tree, t -> new HashMap<>())
                    .computeIfAbsent(((long) kind.ordinal() << 32) | (index & 0xFFFFFFFFL), key -> make.get());
        }
    }

    private static int kindOf(StateTreeNodeBase node) {
        if (node instanceof StateTreeTaskBase) {
            return StateTreeDebugSnapshot.NODE_TASK;
        }
        if (node instanceof StateTreeEvaluatorBase) {
            return StateTreeDebugSnapshot.NODE_EVALUATOR;
        }
        if (node instanceof StateTreeConditionBase) {
            return StateTreeDebugSnapshot.NODE_CONDITION;
        }
        if (node instanceof StateTreeConsiderationBase) {
            return StateTreeDebugSnapshot.NODE_CONSIDERATION;
        }
        return StateTreeDebugSnapshot.NODE_OTHER;
    }

    /**
     * Unreal's {@code GetStateName} ({@code StateTreeTraceTypes.cpp:16-31}): a Linked Asset state "Name > [Asset]", a Linked
     * state "Name > Subtree", else its name.
     */
    static String stateName(StateTree tree, StateTreeCompactState state) {
        if (state.linkedAsset != null && !state.linkedAsset.isEmpty()) {
            return state.name + " > [" + shortName(state.linkedAsset) + "]";
        }
        if (StateTreeStateHandle.isValid(state.linkedState) && state.linkedState < tree.states.length) {
            return state.name + " > " + tree.states[state.linkedState].name;
        }
        return state.name;
    }

    /** Unreal's state event value ({@code StateTreeTraceTypes.cpp:258-286}): the state's names from its root, dotted. */
    static String statePath(StateTree tree, int handle) {
        List<String> names = new ArrayList<>();
        for (int h = handle; StateTreeStateHandle.isValid(h) && h < tree.states.length; h = tree.states[h].parent) {
            names.add(stateName(tree, tree.states[h]));
        }
        return String.join(".", names.reversed());
    }

    /**
     * A transition's required event as Unreal's transition event writes it ({@code StateTreeTraceTypes.cpp:142-162}) —
     * "(Tag: 'X', Payload: 'Y') ", its double space before Payload left out — or empty when it requires none.
     */
    static String requiredEvent(StateTreeEventDesc desc) {
        String text = StateTreeTraceText.event(desc.tag(), desc.payloadClass());
        return text.isEmpty() ? "" : text + " ";
    }

    /** An asset reference as a name: its file's, without folders or the type — {@code DebugText.shortId}'s rule. */
    static String shortName(String ref) {
        String text = ref;
        int open = text.indexOf('(');
        int close = text.lastIndexOf(')');
        if (open >= 0 && close > open) {
            text = text.substring(open + 1, close);
        }
        int slash = Math.max(text.lastIndexOf('/'), text.lastIndexOf('\\'));
        if (slash >= 0) {
            text = text.substring(slash + 1);
        }
        int dot = text.indexOf('.');
        return dot > 0 ? text.substring(0, dot) : text;
    }
}
