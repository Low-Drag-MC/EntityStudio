package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.fixed;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.number;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.shortId;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.CompiledStateMachine;
import com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.StateMachineNode;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.runtime.debug.DebugText;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/**
 * An animation blueprint's debugger, Unreal's Animation Blueprint debugging, read only: in the window, the blueprint's
 * own graphs with the pose flowing through them, states lit by weight with their popups and crossfades in flight,
 * every player's playhead, and the variables' live values beside them ({@link AbpDebugSection}); in {@code F3 + E},
 * which state each machine is in, the montages playing and the variables.
 *
 * <p>Client only, and that is not a shortcut: the server never runs the pose graph, the Event Graph or a state machine
 * (doc 16 §4.1). What is shown is this machine's instance, the one the body is drawn from.
 */
public final class AnimationBlueprintDebugger implements ComponentDebugger<AnimationBlueprintComponent> {

    public static final AnimationBlueprintDebugger INSTANCE = new AnimationBlueprintDebugger();

    private AnimationBlueprintDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.animation_blueprint";
    }

    @Override
    public void describe(DebugContext<AnimationBlueprintComponent> context, List<DebugLine> into) {
        AnimationBlueprintComponent component = context.local();
        if (component != null) {
            lines(component, component.instance(), into);
        }
    }

    @Override
    public DebugSection createSection(DebugContext<AnimationBlueprintComponent> context) {
        return new AbpDebugSection(context);
    }

    /**
     * What a blueprint's instance is doing, as lines: its state machines, its montages, its variables.
     *
     * @param instance the instance to describe — the component's own, or one of its linked layers'
     */
    public static void lines(
            AnimationBlueprintComponent component, @Nullable AnimGraphInstance instance, List<DebugLine> into) {
        lines(component, instance, component.blueprintRef(), into);
    }

    /**
     * The same, headed by {@code blueprintRef}: the overlay's when one of the linked layers is being shown, whose
     * variables and machines are the lines below — headed by the base's, they read as the base's.
     */
    public static void lines(
            AnimationBlueprintComponent component,
            @Nullable AnimGraphInstance instance,
            String blueprintRef,
            List<DebugLine> into) {
        into.add(new DebugLine("Blueprint  " + shortId(blueprintRef), HEADING));
        if (instance == null) {
            // said rather than left blank: an instance appears once its blueprint, skeleton and
            // clips have all resolved on this machine, and "not yet" is the usual answer to "why
            // is it in its bind pose"
            into.add(new DebugLine("  not running — its assets have not all resolved here", BAD));
            return;
        }
        machines(instance, into);
        montages(component, into);
        rigidBodies(component, instance, into);
        variables(instance, into);
    }

    /**
     * Each Rigid Body node (doc 56 §18): the asset it simulates, whether it ran this frame, its bodies, the frame's steps
     * and what they cost, and what of the world is in its simulation.
     */
    private static void rigidBodies(
            AnimationBlueprintComponent component, AnimGraphInstance instance, List<DebugLine> into) {
        List<RigidBodyNode> nodes = instance.nodesOf(RigidBodyNode.class);
        if (nodes.isEmpty()) {
            return;
        }
        into.add(new DebugLine("Rigid bodies  " + RigidBodySimulation.liveWorlds() + " worlds", HEADING));
        for (RigidBodyNode node : nodes) {
            String ref = node.overrideAssetRef(instance);
            String asset = !ref.isEmpty()
                    ? shortId(ref)
                    : node.asset(instance) != null
                            ? shortId(component.physicsAssetRef().ref()) + " (the body's)"
                            : "no physics asset";
            RigidBodySolver solver = node.solver(instance);
            if (solver == null) {
                into.add(new DebugLine("  " + asset + "  not simulated yet", DIM));
                continue;
            }
            RigidBodySolver.Stats stats = solver.stats();
            boolean running = node.hasEvaluated(instance);
            StringBuilder text = new StringBuilder("  " + asset + (running ? "" : "  [not running]") + "  "
                    + stats.simulated() + "/" + stats.bodies() + " simulated · " + stats.steps() + " steps "
                    + fixed(stats.stepMillis()) + " ms");
            if (stats.deferred()) {
                text.append(" deferred");
            }
            if (stats.terrainSections() + stats.entityProxies() + stats.bodyCopies() > 0) {
                text.append(" · world ")
                        .append(stats.terrainSections())
                        .append(" sections ")
                        .append(stats.entityProxies())
                        .append(" entities ")
                        .append(stats.bodyCopies())
                        .append(" bodies");
            }
            into.add(new DebugLine(text.toString(), running ? WHITE : DIM));
        }
    }

    /**
     * Each machine that ran this frame: the state it is in, its share and how long it has been there, and
     * every crossfade still in flight. A machine on the side of a blend that is not showing is frozen in
     * whatever state it was last in, so it is not listed — it would be describing a moment that is gone.
     */
    private static void machines(AnimGraphInstance instance, List<DebugLine> into) {
        List<StateMachineNode> machines = instance.nodesOf(StateMachineNode.class);
        boolean headed = false;
        for (StateMachineNode machine : machines) {
            if (!machine.updatedThisFrame(instance)) {
                continue;
            }
            if (!headed) {
                into.add(new DebugLine("State machines", HEADING));
                headed = true;
            }
            CompiledStateMachine compiled = machine.machine();
            int current = machine.currentState(instance);
            StringBuilder text = new StringBuilder("  " + compiled.name() + "  "
                    + compiled.state(current).name() + " " + percent(machine.stateWeight(instance, current))
                    + " · " + String.format(Locale.ROOT, "%.1fs", machine.stateTime(instance, current)));
            List<StateMachineNode.ActiveTransition> active = machine.activeTransitions(instance);
            for (StateMachineNode.ActiveTransition transition : active) {
                // the state's own weight, not 1 − alpha: with crossfades stacked, a newer one scales
                // everything before it, and "1 − alpha" is only the oldest's share
                text.append("  ← ")
                        .append(compiled.state(transition.from()).name())
                        .append(' ')
                        .append(percent(machine.stateWeight(instance, transition.from())));
            }
            into.add(new DebugLine(text.toString(), active.isEmpty() ? WHITE : MODIFIED));
        }
    }

    private static void montages(AnimationBlueprintComponent component, List<DebugLine> into) {
        List<MontageInstance> playing = component.montages().instances();
        if (playing.isEmpty()) {
            return;
        }
        into.add(new DebugLine("Montages", HEADING));
        for (MontageInstance montage : playing) {
            StringBuilder text = new StringBuilder("  " + shortId(montage.assetRef()));
            String section = montage.currentSection();
            if (section != null && !section.isEmpty()) {
                text.append("  ").append(section);
            }
            text.append("  ")
                    .append(fixed(montage.position()))
                    .append("s  ×")
                    .append(number(montage.playRate()))
                    .append("  w ")
                    .append(fixed(montage.weight()));
            if (montage.isStopped()) {
                text.append("  [blending out]");
            } else if (!montage.isPlaying()) {
                text.append("  [paused]");
            }
            into.add(new DebugLine(text.toString(), montage.isStopped() ? DIM : MODIFIED));
        }
    }

    /** Every variable, as its instance holds it now — Unreal's debug-object values in My Blueprint. */
    private static void variables(AnimGraphInstance instance, List<DebugLine> into) {
        ParameterTable params = instance.binding().graph().params();
        if (params.variableCount() == 0) {
            return;
        }
        into.add(new DebugLine("Variables", HEADING));
        for (int i = 0; i < params.variableCount(); i++) {
            into.add(new DebugLine("  " + params.name(i) + "  " + value(instance, params, i), WHITE));
        }
    }

    /** One variable's value, written the way its type reads. */
    static String value(AnimGraphInstance instance, ParameterTable params, int index) {
        VarType type = params.type(index);
        if (type.isReference()) {
            int lane = instance.refIndex(params.name(index));
            Object ref = lane < 0 ? null : instance.getRef(lane);
            // a library path by its short name; anything else — a body, an object — as every debugger writes it
            return ref instanceof String text ? shortId(text) : DebugText.value(ref);
        }
        int slot = params.slotOf(index);
        int width = params.width(index);
        if (type == VarType.BOOL) {
            return instance.getParam(slot) != 0f ? "true" : "false";
        }
        if (type == VarType.INT) {
            return String.valueOf(Math.round(instance.getParam(slot)));
        }
        if (width <= 1) {
            return number(instance.getParam(slot));
        }
        StringBuilder text = new StringBuilder();
        for (int c = 0; c < width; c++) {
            text.append(c == 0 ? "" : ", ").append(fixed(instance.getParam(slot + c)));
        }
        return text.toString();
    }

    private static String percent(float weight) {
        return Math.round(weight * 100f) + "%";
    }
}
