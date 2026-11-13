package com.lowdragmc.entitystudio.core.debug;

import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTrace;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Property;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEventType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.UpdatePhase;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

/**
 * What the server read off a state tree for the debugger (doc 55): the run as it is now, and what it did in the last
 * few ticks — Unreal's trace events ({@code 52-research/ue-debugger.md} §1), each naming the state, node or transition
 * it is about by its editor id and the words the server has for it, so a client without the asset can still say what
 * happened.
 *
 * @param gameTime    the game tick it was read in
 * @param tree        the asset the component runs
 * @param running     whether the component's tree runs
 * @param paused      whether its logic is paused
 * @param runStatus   the tree's run status
 * @param since       the tick the recording began in — nothing before it was recorded
 * @param seq         the number of the last event recorded when it was read, 0 for none — what a reading with no events
 *                    still says: whether the client has missed any
 * @param execution   the run being recorded (Unreal's "Execution #N"), 0 before the first
 * @param events      the events of the last few ticks, oldest first — they overlap the last reading's; {@link Event#seq} tells
 *                    them apart
 * @param active      the active states now, root frame first
 * @param hitSeq      the event a breakpoint stopped at, or 0
 * @param frozen      whether the debugger holds the world frozen for this run — at its breakpoint, or a step on from it
 * @param breakpoints the breakpoints the server holds, shared by every debugger looking at the run — what the client shows
 */
public record StateTreeDebugSnapshot(
        long gameTime,
        String tree,
        boolean running,
        boolean paused,
        StateTreeRunStatus runStatus,
        long since,
        long seq,
        int execution,
        List<Event> events,
        List<Frame> active,
        long hitSeq,
        boolean frozen,
        List<StateTreeTrace.Breakpoint> breakpoints) {

    /** What an element is. */
    public enum ElementKind {
        STATE,
        NODE,
        TRANSITION
    }

    /**
     * A state, a node or a transition of a compiled tree, as the debugger shows it.
     *
     * @param asset  the tree it is in — the root's or a linked asset's
     * @param index  its compiled index: a state's handle, a node's or a transition's index
     * @param id     its editor id, null when the tree was not compiled from an editor
     * @param name   a state's name as Unreal's trace writes it ("Name > [Asset]" for a linked asset), a node's name, a
     *               transition's required event as Unreal writes it ("(Tag: 'X') ") or empty
     * @param detail a state's path from its root ("Root.Combat.Attack"), a node's type name; empty for a transition
     * @param number a state's selection behavior (ordinal), a node's kind ({@link #NODE_TASK}…), a transition's trigger
     */
    public record Element(
            ElementKind kind, String asset, int index, @Nullable UUID id, String name, String detail, int number) {}

    public static final int NODE_TASK = 0;
    public static final int NODE_EVALUATOR = 1;
    public static final int NODE_CONDITION = 2;
    public static final int NODE_CONSIDERATION = 3;
    public static final int NODE_OTHER = 4;

    /** One frame's active states, root first, in the tree it runs. */
    public record Frame(String asset, List<Element> states) {}

    /**
     * One traced event — {@link StateTreeTraceEvent} with its element resolved.
     *
     * @param element      the state ({@code STATE}, and a phase's state), node or transition it is about, or null
     * @param target       a transition's target state, null when it is not a state (the tree's end, none)
     * @param targetHandle a transition's target handle as compiled — what says "Succeeded" or "Failed" when {@link #target} is
     *                     null
     */
    public record Event(
            long seq,
            long tick,
            int execution,
            StateTreeTraceEvent.Kind kind,
            StateTreeTraceEventType type,
            UpdatePhase phase,
            @Nullable Element element,
            @Nullable Element target,
            int targetHandle,
            StateTreeRunStatus status,
            TransitionPriority priority,
            StateTreeTraceEvent.SourceType source,
            StateTreeTraceEvent.Verbosity verbosity,
            @Nullable String text,
            List<Property> data,
            List<Frame> frames) {}

    /**
     * The elements go first, once, and the events name them by their place: a tick of a busy tree names the same few
     * states and nodes dozens of times, and each would otherwise carry its id, its asset and its words every time.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, StateTreeDebugSnapshot> STREAM_CODEC =
            StreamCodec.of(StateTreeDebugSnapshot::write, StateTreeDebugSnapshot::read);

    /** A breakpoint on the wire — in a reading, and in the debugger's toggle of one. */
    public static final StreamCodec<ByteBuf, StateTreeTrace.Breakpoint> BREAKPOINT_CODEC = StreamCodec.composite(
            ByteBufCodecs.idMapper(i -> StateTreeTrace.Breakpoint.Type.values()[i], Enum::ordinal),
            StateTreeTrace.Breakpoint::type,
            UUIDUtil.STREAM_CODEC,
            StateTreeTrace.Breakpoint::element,
            StateTreeTrace.Breakpoint::new);

    private static void write(RegistryFriendlyByteBuf buf, StateTreeDebugSnapshot s) {
        Map<Element, Integer> table = new LinkedHashMap<>();
        for (Event event : s.events) {
            index(table, event.element);
            index(table, event.target);
            for (Frame frame : event.frames) {
                frame.states.forEach(state -> index(table, state));
            }
        }
        for (Frame frame : s.active) {
            frame.states.forEach(state -> index(table, state));
        }
        buf.writeVarLong(s.gameTime);
        buf.writeUtf(s.tree);
        buf.writeBoolean(s.running);
        buf.writeBoolean(s.paused);
        buf.writeByte(s.runStatus.ordinal());
        buf.writeVarLong(s.since);
        buf.writeVarLong(s.seq);
        buf.writeVarInt(s.execution);
        buf.writeVarInt(table.size());
        for (Element element : table.keySet()) {
            buf.writeByte(element.kind.ordinal());
            buf.writeUtf(element.asset);
            buf.writeVarInt(element.index);
            buf.writeBoolean(element.id != null);
            if (element.id != null) {
                buf.writeUUID(element.id);
            }
            buf.writeUtf(element.name);
            buf.writeUtf(element.detail);
            buf.writeVarInt(element.number);
        }
        buf.writeVarInt(s.events.size());
        for (Event event : s.events) {
            buf.writeVarLong(event.seq);
            buf.writeVarLong(event.tick);
            buf.writeVarInt(event.execution);
            buf.writeByte(event.kind.ordinal());
            buf.writeByte(event.type.ordinal());
            buf.writeByte(event.phase.ordinal());
            buf.writeVarInt(event.element == null ? 0 : table.get(event.element) + 1);
            buf.writeVarInt(event.target == null ? 0 : table.get(event.target) + 1);
            buf.writeVarInt(event.targetHandle + 1);
            buf.writeByte(event.status.ordinal());
            buf.writeByte(event.priority.ordinal());
            buf.writeByte(event.source.ordinal());
            buf.writeByte(event.verbosity.ordinal());
            buf.writeBoolean(event.text != null);
            if (event.text != null) {
                buf.writeUtf(event.text);
            }
            buf.writeVarInt(event.data.size());
            for (Property property : event.data) {
                buf.writeVarInt(property.depth());
                buf.writeUtf(property.name());
                buf.writeUtf(property.value());
            }
            writeFrames(buf, event.frames, table);
        }
        writeFrames(buf, s.active, table);
        buf.writeVarLong(s.hitSeq);
        buf.writeBoolean(s.frozen);
        buf.writeVarInt(s.breakpoints.size());
        for (StateTreeTrace.Breakpoint breakpoint : s.breakpoints) {
            BREAKPOINT_CODEC.encode(buf, breakpoint);
        }
    }

    private static StateTreeDebugSnapshot read(RegistryFriendlyByteBuf buf) {
        long gameTime = buf.readVarLong();
        String tree = buf.readUtf();
        boolean running = buf.readBoolean();
        boolean paused = buf.readBoolean();
        StateTreeRunStatus runStatus = StateTreeRunStatus.values()[buf.readByte()];
        long since = buf.readVarLong();
        long lastSeq = buf.readVarLong();
        int execution = buf.readVarInt();
        int elements = buf.readVarInt();
        List<Element> table = new ArrayList<>(elements);
        for (int i = 0; i < elements; i++) {
            ElementKind kind = ElementKind.values()[buf.readByte()];
            String asset = buf.readUtf();
            int index = buf.readVarInt();
            UUID id = buf.readBoolean() ? buf.readUUID() : null;
            table.add(new Element(kind, asset, index, id, buf.readUtf(), buf.readUtf(), buf.readVarInt()));
        }
        int count = buf.readVarInt();
        List<Event> events = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            long seq = buf.readVarLong();
            long tick = buf.readVarLong();
            int eventExecution = buf.readVarInt();
            StateTreeTraceEvent.Kind kind = StateTreeTraceEvent.Kind.values()[buf.readByte()];
            StateTreeTraceEventType type = StateTreeTraceEventType.values()[buf.readByte()];
            UpdatePhase phase = UpdatePhase.values()[buf.readByte()];
            Element element = element(table, buf.readVarInt());
            Element target = element(table, buf.readVarInt());
            int targetHandle = buf.readVarInt() - 1;
            StateTreeRunStatus status = StateTreeRunStatus.values()[buf.readByte()];
            TransitionPriority priority = TransitionPriority.values()[buf.readByte()];
            StateTreeTraceEvent.SourceType source = StateTreeTraceEvent.SourceType.values()[buf.readByte()];
            StateTreeTraceEvent.Verbosity verbosity = StateTreeTraceEvent.Verbosity.values()[buf.readByte()];
            String text = buf.readBoolean() ? buf.readUtf() : null;
            int properties = buf.readVarInt();
            List<Property> data = new ArrayList<>(properties);
            for (int p = 0; p < properties; p++) {
                data.add(new Property(buf.readVarInt(), buf.readUtf(), buf.readUtf()));
            }
            events.add(new Event(
                    seq,
                    tick,
                    eventExecution,
                    kind,
                    type,
                    phase,
                    element,
                    target,
                    targetHandle,
                    status,
                    priority,
                    source,
                    verbosity,
                    text,
                    List.copyOf(data),
                    readFrames(buf, table)));
        }
        List<Frame> active = readFrames(buf, table);
        long hitSeq = buf.readVarLong();
        boolean frozen = buf.readBoolean();
        int breakpointCount = buf.readVarInt();
        List<StateTreeTrace.Breakpoint> breakpoints = new ArrayList<>(breakpointCount);
        for (int i = 0; i < breakpointCount; i++) {
            breakpoints.add(BREAKPOINT_CODEC.decode(buf));
        }
        return new StateTreeDebugSnapshot(
                gameTime,
                tree,
                running,
                paused,
                runStatus,
                since,
                lastSeq,
                execution,
                List.copyOf(events),
                active,
                hitSeq,
                frozen,
                List.copyOf(breakpoints));
    }

    private static void index(Map<Element, Integer> table, @Nullable Element element) {
        if (element != null) {
            table.putIfAbsent(element, table.size());
        }
    }

    @Nullable
    private static Element element(List<Element> table, int index) {
        return index == 0 ? null : table.get(index - 1);
    }

    private static void writeFrames(RegistryFriendlyByteBuf buf, List<Frame> frames, Map<Element, Integer> table) {
        buf.writeVarInt(frames.size());
        for (Frame frame : frames) {
            buf.writeUtf(frame.asset);
            buf.writeVarInt(frame.states.size());
            for (Element state : frame.states) {
                buf.writeVarInt(table.get(state));
            }
        }
    }

    private static List<Frame> readFrames(RegistryFriendlyByteBuf buf, List<Element> table) {
        int count = buf.readVarInt();
        List<Frame> frames = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String asset = buf.readUtf();
            int states = buf.readVarInt();
            List<Element> list = new ArrayList<>(states);
            for (int s = 0; s < states; s++) {
                list.add(table.get(buf.readVarInt()));
            }
            frames.add(new Frame(asset, List.copyOf(list)));
        }
        return List.copyOf(frames);
    }
}
