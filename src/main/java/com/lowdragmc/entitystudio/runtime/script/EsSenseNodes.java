package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.ScriptSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.SenseEvent;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import java.util.List;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where a sense's graph is entered</b> — Unreal's {@code UAISense_Blueprint} events ({@code AISense_Blueprint.h:
 * 33-63}): {@code On Update} with what was reported since, answered by a {@link ReturnNode} with the seconds until the
 * next; and the listener and pawn notifications. What the graph does in them is the sense's script functions
 * ({@code ScriptSense}): its listeners, and — what Unreal's lacks — telling a listener it perceived something.
 *
 * <p>Declared against {@link EsSenseGraph} only: nothing else runs them.
 */
public final class EsSenseNodes {

    public static final String GROUP = "es_sense_graph";

    private EsSenseNodes() {}

    /** Class-load trigger — {@link EsSenseGraph}'s constructor calls it. */
    public static void init() {}

    /**
     * <b>One entry of a sense's graph, run</b> — put on the run as its {@code extra}: the sense, what the entry is told,
     * and, for {@code On Update}, the answer its {@link ReturnNode} gives.
     */
    public static final class Run {
        private final ScriptSense sense;
        private final List<SenseEvent> events;

        @Nullable
        private final AIPerceptionComponent listener;

        @Nullable
        private final Entity body;

        private boolean answered;
        private float timeUntilNextUpdate;

        public Run(
                ScriptSense sense,
                List<SenseEvent> events,
                @Nullable AIPerceptionComponent listener,
                @Nullable Entity body) {
            this.sense = sense;
            this.events = events;
            this.listener = listener;
            this.body = body;
        }

        public ScriptSense sense() {
            return sense;
        }

        /** What its first {@code Return Node} said, or null when none was reached. */
        @Nullable
        public Float answer() {
            return answered ? timeUntilNextUpdate : null;
        }

        void answer(float seconds) {
            if (!answered) {
                answered = true;
                timeUntilNextUpdate = seconds;
            }
        }
    }

    @Nullable
    static Run runOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(Run.class);
    }

    /**
     * <b>On Update</b> — Unreal's {@code OnUpdate}: the sense's turn, with every event reported to it since the last.
     * Answer with a {@link ReturnNode}: seconds until the next turn, 0 for every tick; reaching none is 0, as Unreal's
     * function returns its result's default. Reporting an event asks for a turn at once whatever was answered.
     */
    @NodeAttribute(name = "es_sense_on_update", group = GROUP, graphTypes = EsSenseGraph.class)
    public static class OnUpdate extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** What was reported to the sense since its last turn ({@code Report Perception Event}). */
        @OutputPort
        public List<SenseEvent> eventsToProcess;

        @Override
        public void execute(ExecContext ctx) {
            Run run = runOf(ctx);
            ctx.setOutput("eventsToProcess", run == null ? List.of() : run.events);
            ctx.flow("next");
        }
    }

    /** <b>On Listener Registered</b> — Unreal's {@code OnListenerRegistered}: a perception with this sense came. */
    @NodeAttribute(name = "es_sense_on_listener_registered", group = GROUP, graphTypes = EsSenseGraph.class)
    public static class OnListenerRegistered extends ListenerEntry {}

    /** <b>On Listener Updated</b> — Unreal's {@code OnListenerUpdated}: one changed its team or its senses. */
    @NodeAttribute(name = "es_sense_on_listener_updated", group = GROUP, graphTypes = EsSenseGraph.class)
    public static class OnListenerUpdated extends ListenerEntry {}

    /** <b>On Listener Unregistered</b> — Unreal's {@code OnListenerUnregistered}: one went, most often with its body. */
    @NodeAttribute(name = "es_sense_on_listener_unregistered", group = GROUP, graphTypes = EsSenseGraph.class)
    public static class OnListenerUnregistered extends ListenerEntry {}

    /** The three listener notifications' shape: the body and its perception. */
    public abstract static class ListenerEntry extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** The listener's body. */
        @OutputPort
        public Entity actorListener;
        /** The listener: the body's perception. */
        @OutputPort
        public AIPerceptionComponent perceptionComponent;

        @Override
        public void execute(ExecContext ctx) {
            Run run = runOf(ctx);
            ctx.setOutput("actorListener", run == null ? null : run.body);
            ctx.setOutput("perceptionComponent", run == null ? null : run.listener);
            ctx.flow("next");
        }
    }

    /**
     * <b>On New Pawn</b> — Unreal's {@code OnNewPawn}: a living body came into the level, when the sense's settings ask
     * to be told.
     */
    @NodeAttribute(name = "es_sense_on_new_pawn", group = GROUP, graphTypes = EsSenseGraph.class)
    public static class OnNewPawn extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** The body that came. */
        @OutputPort
        public Entity newPawn;

        @Override
        public void execute(ExecContext ctx) {
            Run run = runOf(ctx);
            ctx.setOutput("newPawn", run == null ? null : run.body);
            ctx.flow("next");
        }
    }

    /**
     * <b>Return Node</b> — {@code On Update}'s answer: seconds until the sense's next turn. The first one reached
     * answers; the flow is not stopped there ({@link ScriptAnswer}'s note). Reached anywhere else, it answers nobody.
     */
    @NodeAttribute(name = "es_sense_return", group = GROUP, graphTypes = EsSenseGraph.class)
    public static class ReturnNode extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        /** Seconds until the next turn; 0 for every tick. */
        @InputPort(display = "es.node.member.return_value")
        public float returnValue;

        @Override
        public void execute(ExecContext ctx) {
            Run run = runOf(ctx);
            if (run == null) {
                WarnOnce.warn(
                        "sense-return-unasked",
                        "a sense's Return Node was reached outside On Update — it" + " answers nobody there");
                return;
            }
            run.answer(ctx.getFloat("returnValue", 0f));
        }
    }
}
