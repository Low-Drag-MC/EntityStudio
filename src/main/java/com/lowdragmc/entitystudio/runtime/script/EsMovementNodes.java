package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.GraphLayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementImpact;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMovers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * <b>What a script does to a body's movement</b> — the graph's way into
 * {@code MoveState.layered}.
 *
 * <p>Every node here queues a {@link LayeredMove}, which is the only way anything outside the solver
 * is allowed to move a mover. There is deliberately no "add impulse" that writes a velocity: a
 * replayed tick is reproduced from a snapshot, a {@code MoveInput} and the world, and a velocity
 * shoved in from the side is in none of the three — so it survives exactly until the first
 * correction and then silently never happened. Unreal's Mover 2.0 removed {@code AddImpulse} for
 * the same reason and has no replacement for it either.
 *
 * <h2>⚠️ Server side, for a layered move</h2>
 *
 * <p>The layered move nodes say so once and do nothing on a client, like {@code Apply Damage}. A move
 * started only on a predicting client is a guess the server never made, and the next correction is
 * right to remove it. Gate the graph on {@code Has Authority}, or run it from a hit, which already
 * arrives on the side that owns the fight.
 *
 * <p>The <b>instant effect</b> nodes (Teleport Body, Jump Impulse, Apply Velocity, Queue Next Mode)
 * run on whichever end runs them, as Unreal's do — see {@code queueInstant}.
 *
 * <h2>⚠️⚠️⚠️ One node, not one per kind</h2>
 *
 * <p>This used to be four nodes — Launch, Push and so on — each a Java {@link LayeredMove} with its
 * pins spelled out, and that was the wrong shape: it made the framework's one extension point
 * ("author a move") reachable only by writing Java, while the graph an author could actually draw
 * had no way in. Every new kind of move meant another node.
 *
 * <p>{@link QueueLayeredMove} is the way in, and it matches
 * {@code UMoverComponent::K2_QueueLayeredMove}: one node, given a move by reference, with the
 * parameters that move declares mirrored onto it as pins. A new kind of move is a new <b>asset</b>,
 * drawn in the editor, and nothing here changes.
 */
public class EsMovementNodes {

    public static final String GROUP = "es_movement";

    private EsMovementNodes() {
    }

    public static void init() {
    }

    /**
     * Who the node was aimed at.
     *
     * <p>Three answers, in order: the pin, the target of the hit this run is answering, and — when
     * there is no hit — <b>the script's own body</b>. The last is Unreal's {@code self} default and
     * it is what makes these nodes usable outside combat: a jump pad, a leap, a dash are all "push
     * me", and a node that could only ever push somebody else would need a Get Host Entity wired
     * into it to say the obvious. {@code Apply Damage} resolves its attacker the same way round.
     */
    @Nullable
    static Entity victim(ExecContext ctx) {
        return victim(ctx.getInput("target", Entity.class, null), EsScriptEnv.contextOf(ctx));
    }

    /** The same three answers for a pure node, which is handed the other kind of context. */
    @Nullable
    static Entity victim(EvalContext ctx) {
        return victim(ctx.getInput("target", Entity.class, null), EsScriptEnv.contextOf(ctx));
    }

    @Nullable
    private static Entity victim(@Nullable Entity wired, @Nullable ScriptContext context) {
        if (wired != null) {
            return wired;
        }
        if (context == null) {
            return null;
        }
        Hit hit = context.extra(Hit.class);
        if (hit != null && hit.target() != null) {
            return hit.target();
        }
        return context.hostEntity();
    }

    /** {@link EsControllerNodes#controllerFor} on whoever {@link #victim} resolves to. */
    @Nullable
    static ControllerComponent controllerFor(ExecContext ctx, String node) {
        return EsControllerNodes.controllerFor(victim(ctx), node);
    }

    /** The pure-node half of {@link #controllerFor(ExecContext, String)}. */
    @Nullable
    static ControllerComponent controllerFor(EvalContext ctx, String node) {
        return EsControllerNodes.controllerFor(victim(ctx), node);
    }

    /**
     * {@code entity}, or nothing for an ability's client run — whose server run of the same graph does
     * what these nodes do, so the client's is neither an action nor a mistake to warn about
     * ({@code AbilityActivation.isClientRun}).
     */
    @Nullable
    private static Entity unlessClientRun(ExecContext ctx, @Nullable Entity entity) {
        return AbilityActivation.isClientRun(EsScriptEnv.contextOf(ctx)) ? null : entity;
    }

    /**
     * Queues a move on the server, refusing on a client — see the class note.
     *
     * <p>⚠️ Through {@link TemporaryMovers}, so it works on a body that has no mover of its own: a
     * vanilla zombie is lent one for the length of the move and has it taken away afterwards. That
     * is the whole reason a knock-up can hang on anything rather than only on our own characters —
     * vanilla's {@code aiStep} subtracts gravity every tick with no seam to suspend it.
     *
     * @return whether it started
     */
    private static boolean queue(@Nullable Entity entity, LayeredMove move, String node) {
        if (entity == null) {
            return false;
        }
        if (entity.level().isClientSide()) {
            WarnOnce.warn("movement-node-client:" + node,
                    "[es] {} ran on a client and did nothing: a layered move is the server's, and the "
                            + "next correction would remove one a client started on its own. Gate the "
                            + "graph on Has Authority.", node);
            return false;
        }
        boolean started = TemporaryMovers.start(entity, move);
        if (!started) {
            WarnOnce.warn("movement-node-no-mover:" + node,
                    "[es] {} did nothing to {}: it has no EntityStudio mover and cannot be lent one.",
                    node, entity.getType().getDescriptionId());
        }
        return started;
    }

    /**
     * Before a script is written out, every {@link QueueLayeredMove} writes down the parameters it
     * is drawn against — the same thing {@code EventParams.mirrorCallers} does for a caller of a
     * custom event, and for the same reason: a load builds one node at a time, so a node whose pins
     * come from <b>another file</b> must carry a copy or it comes back with none of them and drops
     * every wire that was on them.
     */
    public static void mirrorMoveGraphCallers(@Nullable GraphModel model) {
        if (model == null) {
            return;
        }
        // a plain copy, not List.copyOf: the node list keeps a null hole where a deleted node was
        for (var node : new ArrayList<>(model.getNodeModels())) {
            if (!(node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof QueueLayeredMove caller
                    && node instanceof NodeModel nodeModel)) {
                continue;
            }
            String ref = caller.graphRef();
            if (!MoveGraphAssets.resolves(ref)) {
                continue;   // nothing resolves it here; keep whatever copy it already carries
            }
            String packed = EventParams.write(MoveGraphAssets.parameters(ref, ""));
            if (!packed.equals(caller.mirror())) {
                GraphAuthoring.setOption(nodeModel, QueueLayeredMove.MIRROR_OPTION, packed);
            }
        }
    }

    /**
     * <b>Runs an authored movement graph on a body</b> — Unreal's
     * {@code UMoverComponent::K2_QueueLayeredMove}, and the only node that needs to exist for
     * movement.
     *
     * <p>The move is an <b>asset</b>: a graph somebody drew, carrying its own mix mode, priority,
     * duration and finish velocity. The parameters it declares appear here as pins, so a knock-up
     * graph with a {@code height} parameter gives this node a {@code height} pin — which is the
     * whole point, and what makes a Java node per kind of move unnecessary.
     *
     * <p>Or one of Unreal's shipped moves, picked from the same row: a {@link BuiltInMoveGraphs} id
     * queues that Java class, with its properties as the pins — no asset, and nothing to draw.
     *
     * <p>⚠️ Through {@link TemporaryMovers}, so it works on a body that has no mover of its own: a
     * vanilla pig is lent one for the length of the move and has it taken away afterwards. That is
     * what lets a knock-up hang on anything rather than only on our own characters — vanilla's
     * {@code aiStep} subtracts gravity every tick with no seam to suspend it.
     */
    @NodeAttribute(name = "es_queue_layered_move", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class QueueLayeredMove extends AnnotatedNode {

        /** The movement graph asset to run. */
        public static final String GRAPH_OPTION = "graph";
        /**
         * Hidden: the parameters this call was drawn against, packed.
         *
         * <p>⚠️⚠️ Without it the pins exist only while the asset resolves, so a saved script opened
         * on a machine whose library has not loaded — or a dedicated server — comes back with its
         * parameter pins <b>gone and the wires with them</b>. {@code CallCustomEvent} carries one
         * for exactly this and the note there says what it cost to learn.
         */
        public static final String MIRROR_OPTION = "mirror";

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Who to move; unwired, the target of the hit this run is answering, else the script's body. */
        @InputPort
        public Entity target;

        /**
         * <b>Whether to queue it at all.</b> Defaults to yes.
         *
         * <p>⚠️⚠️ Not the same thing as the graph's {@code Contributed} pin, and the difference is
         * the reason this exists. Contributed silences a move that is <b>already running</b> — it
         * still holds its slot, and on a body with no mover of its own it still holds the
         * <b>lent one</b>. This decides whether anything is queued in the first place.
         *
         * <p>Queueing a move that will do nothing is not free and not invisible: the body is driven
         * by us for the move's duration, so vanilla's own knockback, its AI and its pathing are all
         * suspended while a silent move runs out. A melee script that queues a knock-up on every
         * swing and lets a height of zero sort it out takes every mob it touches away from vanilla
         * for a second. Unreal makes the caller branch before {@code K2_QueueLayeredMove} for the
         * same reason; this is that branch, as a pin.
         */
        @InputPort
        public boolean condition = true;

        /** Whether it started: false on a client, on a body nothing can drive, or on a bad reference. */
        @OutputPort
        public boolean queued;

        String graphRef() {
            return optionValue(GRAPH_OPTION, String.class, "");
        }

        /** The parameters this call was last drawn against — see {@link #MIRROR_OPTION}. */
        String mirror() {
            return optionValue(MIRROR_OPTION, String.class, "");
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(GRAPH_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withDefaultValue("")
                    .withConfigurable((value, type) -> IConfigurable.create(group ->
                            group.addConfigurator(InspectorFields.assetRef("es.node.option.move_graph",
                                    ESAssetKinds.MOVE_GRAPH,
                                    () -> value.getValue() instanceof String ref ? ref : "",
                                    value::setValue))))
                    .build();
            ctx.addOption(MIRROR_OPTION, TypeHandles.STRING)
                    .withDefaultValue("")
                    .withoutConfigurator()
                    .build();
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            EsLatentNodes.defineParameterInputs(ctx,
                    MoveGraphAssets.parameters(graphRef(), optionValue(MIRROR_OPTION, String.class, "")));
        }

        @Override
        public void execute(ExecContext ctx) {
            if (!Boolean.TRUE.equals(ctx.getInput("condition", Boolean.class, true))) {
                ctx.setOutput("queued", false);
                ctx.flow("next");
                return;
            }
            String ref = ctx.getOption(GRAPH_OPTION, String.class, "");
            BuiltInMoveGraphs.Entry builtIn = BuiltInMoveGraphs.get(ref);
            if (builtIn != null) {
                // one of Unreal's shipped moves: the Java class itself, filled in from the pins
                Entity body = victim(ctx);
                LayeredMove move = builtIn.create(new PinArguments(
                        EsLatentNodes.readParameterInputs(ctx, builtIn.parameters()), body));
                ctx.setOutput("queued", queue(unlessClientRun(ctx, body), move, "Queue Layered Move"));
                ctx.flow("next");
                return;
            }
            CompiledMoveGraph graph = MoveGraphAssets.compiled(ref);
            if (graph == null) {
                WarnOnce.warn("queue-layered-move-missing:" + ref,
                        "[es] Queue Layered Move names '{}', which no library here has or which does "
                                + "not compile — see the warning naming its errors.", ref);
                ctx.setOutput("queued", false);
                ctx.flow("next");
                return;
            }
            GraphLayeredMove move = GraphLayeredMove.of(graph);
            List<EventParams.Param> declared =
                    MoveGraphAssets.parameters(ref, ctx.getOption(MIRROR_OPTION, String.class, ""));
            for (int i = 0; i < declared.size(); i++) {
                apply(move, declared.get(i), ctx.getInputRaw(EventParams.portId(i)), ref);
            }
            ctx.setOutput("queued", queue(unlessClientRun(ctx, victim(ctx)), move, "Queue Layered Move"));
            ctx.flow("next");
        }

        /**
         * What the pins carry, as a built-in reads them. An untouched pin sends its declared default,
         * so a missing value only comes from a pin nothing could define — and reads as the zero of its
         * kind.
         */
        private record PinArguments(Map<String, Object> values, @Nullable Entity body)
                implements BuiltInMoveGraphs.Arguments {

            @Nullable
            @Override
            public Object value(String name) {
                return values.get(name);
            }
        }

        /**
         * ⚠️ A pin whose name the graph no longer declares is said out loud, once. It means the
         * asset was edited under a saved script — the mirror kept the pin so the wire survived, and
         * silently dropping what it carries is how "I set the height and nothing happened" starts.
         */
        private static void apply(GraphLayeredMove move, EventParams.Param param,
                                  @Nullable Object value, String ref) {
            boolean set = switch (value) {
                case Vector3f vector -> move.setParameter(param.name(), vector.x, vector.y, vector.z);
                case Number number -> move.setParameter(param.name(), number.floatValue());
                case Boolean flag -> move.setParameter(param.name(), flag ? 1f : 0f);
                // ⚠️ Reached only when the graph could not be resolved to declare a pin type at
                // all. An untouched pin of a known type reads back as its type's zero, never as
                // null — which is why the author's default has to be ON the pin, and is.
                case null, default -> true;
            };
            if (!set) {
                WarnOnce.warn("queue-layered-move-param:" + ref + ":" + param.name(),
                        "[es] Queue Layered Move has a '{}' pin that '{}' no longer declares — the "
                                + "graph was edited under this script, and what the pin carries is "
                                + "dropped. Re-pick the asset on the node to refresh its pins.",
                        param.name(), ref);
            }
        }
    }


    /**
     * <b>Ends the pushes a body is under.</b> A parry that cancels a knock-up, a cleanse, a landing
     * that cuts a dash short.
     *
     * <p>⚠️ Every layered move, including a montage's own root motion travel if one is running. That
     * is the honest meaning of "stop being moved by anything but yourself"; a node that quietly
     * spared some kinds would be a cancel that does not cancel.
     */
    @NodeAttribute(name = "es_cancel_movement_effects", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CancelMovementEffects extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        /** How many were ended. */
        @OutputPort
        public int ended;

        @Override
        public void execute(ExecContext ctx) {
            Entity entity = victim(ctx);
            int ended = 0;
            if (entity != null && !entity.level().isClientSide()) {
                // the driving mover only: a body with none has nothing to cancel, and lending it one
                // in order to cancel nothing would be the opposite of what this node is for
                MovementComponent mover = DrivenEntities.drivingMover(entity);
                if (mover != null) {
                    ended = mover.state().layered.size();
                    mover.clearLayeredMoves();
                }
            }
            ctx.setOutput("ended", ended);
            ctx.flow("next");
        }
    }

    /**
     * <b>Where a body is heading, if nothing changes</b> — Unreal's
     * {@code UMoverComponent::GetPredictedTrajectory}.
     *
     * <p>Runs the real movement forward on a copy: every mode, layered move, transition rule and
     * modifier is honoured, because they are the same objects. An AI asking whether it is about to
     * walk off a ledge, a camera leading the body, an animation starting a stop before the body
     * stops.
     *
     * <p>⚠️ <b>An offset, not a place.</b> The answer is relative to where the body is now — add it
     * to the body's own location for a point. It is not a world position because the solver has no
     * position to give, and because a world position is the number a float is worst at.
     *
     * <p>⚠️⚠️ A prediction cannot see walls, cannot see the world change, and assumes the same
     * input is held the whole way. It is a projection of the present, not a promise — read
     * {@code mode} rather than assuming a walking body is still walking at the end of it.
     */
    @NodeAttribute(name = "es_predict_movement", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class PredictMovement extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose; unwired, the target of the hit this run is answering, else the script's own body. */
        @InputPort
        public Entity target;

        /** How far ahead to look, in seconds. */
        @InputPort
        public float seconds = 0.5f;

        /**
         * How many steps to take getting there.
         *
         * <p>⚠️ Fewer steps is not just cheaper, it is <b>different</b>: acceleration and mode
         * changes are decided per step, so two coarse steps do not reach where ten fine ones do.
         * One step per tick — twenty a second — is what the real run does.
         */
        @InputPort
        public int samples = 10;

        /** Where the body will be, <b>relative to where it is now</b>. */
        @OutputPort
        public Vector3f offset;

        /** How fast it will be going, world space. */
        @OutputPort
        public Vector3f velocity;

        /** The movement mode it will be in — a walking body may be falling by then. */
        @OutputPort
        public String mode = "";

        /** Whether that mode is one where the body is on the ground. */
        @OutputPort
        public boolean grounded;

        @Override
        public void execute(ExecContext ctx) {
            MovementComponent mover = DrivenEntities.drivingMover(victim(ctx));
            float ahead = Math.max(0f, ctx.getInput("seconds", Float.class, 0.5f));
            int steps = Math.max(1, ctx.getInput("samples", Integer.class, 10));
            Vector3f offset = new Vector3f();
            Vector3f velocity = new Vector3f();
            String mode = "";
            boolean grounded = false;
            if (mover != null && ahead > 0f) {
                var trajectory = mover.predictTrajectory(ahead / steps, steps);
                trajectory.offsetAt(ahead, offset);
                if (trajectory.count() > 0) {
                    int last = trajectory.count() - 1;
                    velocity.set(trajectory.velocityAt(last));
                    mode = trajectory.modeAt(last);
                    grounded = mover.isGroundedMode(mode);
                }
            } else if (mover == null) {
                WarnOnce.warn("predict-movement-nomover:es_predict_movement",
                        "[es] Predict Movement was aimed at a body with no mover, which has no "
                                + "movement to run forward.");
            }
            ctx.setOutput("offset", offset);
            ctx.setOutput("velocity", velocity);
            ctx.setOutput("mode", mode);
            ctx.setOutput("grounded", grounded);
            ctx.flow("next");
        }
    }

    /**
     * <b>Runs when this body was stopped by something</b> — Unreal's {@code HandleImpact} /
     * {@code OnHandleImpact}, as an event a graph can answer.
     *
     * <p>Movement already <i>recovers</i> from a collision — the body slides along the wall and
     * keeps whatever speed got through. What had no way in was <b>reacting</b> to one: a thud, dust,
     * a stagger, a wall-jump, a charge that breaks what it ran into. The collision flags were read
     * to fix the velocity and then thrown away, in every mode, on every tick.
     *
     * <p>⚠️ <b>Standing on the floor is not an impact.</b> Gravity meets the ground twenty times a
     * second and reporting it would drown everything else; while the body begins a tick grounded,
     * only what was taken horizontally counts. The tick it <i>lands</i> on is not grounded yet, so a
     * landing still fires and says so on {@code landing}.
     *
     * <p>⚠️ Fires on whichever machine <b>simulated</b> the tick — the server always, and the client
     * predicting its own body — and <b>not</b> during a correction's replay, or a wall already hit
     * would be hit again once per replayed tick. A body whose position merely arrives over the wire
     * reports nothing, because it did not work anything out.
     */
    @NodeAttribute(name = "es_on_movement_impact", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMovementImpact extends AnnotatedNode {

        @ExecOutputPort
        public ExecutionFlow next;

        /** Who was stopped. */
        @OutputPort
        public Entity self;

        /**
         * Which way the obstruction pushed back, pointing at the body. Axis aligned, because
         * vanilla's world is: straight into a wall gives its face, a corner gives the diagonal.
         */
        @OutputPort
        public Vector3f normal;

        /**
         * <b>How much speed the obstruction took, in blocks per second.</b> The pin to branch on —
         * brushing a corner and running into a wall raise the same event and very different numbers.
         */
        @OutputPort
        public float lostSpeed;

        /** True when this was the body meeting the ground after being airborne, not hitting a wall. */
        @OutputPort
        public boolean landing;

        /** The movement mode that was running — "hit a wall gliding" is not "hit a wall walking". */
        @OutputPort
        public String mode = "";

        /** What the tick asked to move, in blocks. */
        @OutputPort
        public Vector3f attempted;

        /** What the world allowed, in blocks. */
        @OutputPort
        public Vector3f achieved;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            MovementImpact impact = context == null ? null : context.extra(MovementImpact.class);
            // Null is ordinary rather than a failure: the editor pulls these pins to draw them long
            // before anything has hit anything, and every pin answers its declared default.
            ctx.setOutput("self", impact == null ? null : impact.entity());
            ctx.setOutput("normal", impact == null ? new Vector3f(0f, 1f, 0f)
                    : new Vector3f(impact.normal()));
            ctx.setOutput("lostSpeed", impact == null ? 0f : impact.lostSpeed());
            ctx.setOutput("landing", impact != null && impact.landing());
            ctx.setOutput("mode", impact == null ? "" : impact.modeId());
            ctx.setOutput("attempted", impact == null ? new Vector3f()
                    : new Vector3f(impact.attempted()));
            ctx.setOutput("achieved", impact == null ? new Vector3f()
                    : new Vector3f(impact.achieved()));
            ctx.flow("next");
        }
    }

    /**
     * <b>Starts a modifier on whatever mover is driving {@code entity}</b> — Unreal's
     * {@code QueueMovementModifier}.
     *
     * <p>⚠️ The <b>driving mover only</b>, with no {@link TemporaryMovers} lending, and for a
     * sharper reason than the instant effects below. A modifier changes the terms a <i>mode</i> runs
     * under; a body that has no mover runs no mode of ours, so there are no terms to change. Lending
     * one would produce a mover doing nothing at a modified speed.
     *
     * @return the handle to cancel it with, or {@link MovementModifier#NO_HANDLE}
     */
    private static int queueModifier(@Nullable Entity entity, MovementModifier modifier, String node) {
        MovementComponent mover = modifiableMover(entity, node);
        return mover == null ? MovementModifier.NO_HANDLE : mover.queueModifier(modifier);
    }

    /** The mover a modifier node may reach, saying once why it could not. */
    @Nullable
    private static MovementComponent modifiableMover(@Nullable Entity entity, String node) {
        if (entity == null) {
            return null;
        }
        if (entity.level().isClientSide()) {
            WarnOnce.warn("movement-node-client:" + node,
                    "[es] {} ran on a client and did nothing: a modifier lives in the replicated "
                            + "movement state, so the server decides who is slowed and a client's own "
                            + "would be removed by the next correction. Gate the graph on Has "
                            + "Authority.", node);
            return null;
        }
        MovementComponent mover = DrivenEntities.drivingMover(entity);
        if (mover == null) {
            WarnOnce.warn("movement-node-nomover:" + node,
                    "[es] {} was aimed at a body with no mover, which runs none of our movement modes "
                            + "and so has no settings to modify.", node);
        }
        return mover;
    }

    /**
     * <b>Changes the terms a body moves under, for a while</b> — Unreal's
     * {@code UMoverComponent::QueueMovementModifier}, and the third of Mover's three channels.
     *
     * <p>A layered move <i>proposes motion</i> and an instant effect <i>writes state once</i>. This
     * does neither: it scales, caps or gates the numbers the movement mode is about to use, for as
     * long as it lasts, and then stops. A slow written as a layered move has to know what the body
     * was going to do in order to propose a smaller version of it, so it fights the mode instead of
     * scaling it; a slow written as an instant effect lasts one tick.
     *
     * <p>⭐ <b>The kind's own fields are the pins.</b> A kind declares them with {@code @Configurable}
     * and {@link ModifierKinds} reads them off, so a modifier somebody registers is reachable from a
     * graph with no node written for it — the same arrangement {@link QueueLayeredMove} has with a
     * drawn move, for the same reason.
     */
    @NodeAttribute(name = "es_queue_movement_modifier", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class QueueMovementModifier extends AnnotatedNode {

        /** Which kind of modifier to start. */
        public static final String KIND_OPTION = "kind";

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose; unwired, the target of the hit this run is answering, else the script's own body. */
        @InputPort
        public Entity target;

        /**
         * Seconds. <b>Negative lasts until something cancels it</b>, zero applies for exactly one
         * tick — Unreal's three cases, and why the default is negative rather than 0: a buff whose
         * duration pin was never touched should hold until it is taken away, not vanish on the tick
         * it started.
         */
        @InputPort
        public float duration = -1f;

        /** What cancels it later. {@link MovementModifier#NO_HANDLE} when nothing started. */
        @OutputPort
        public int handle;

        String kind() {
            return optionValue(KIND_OPTION, String.class, ModifierKinds.NONE);
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(KIND_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withDefaultValue(ModifierKinds.NONE)
                    .withConfigurable((value, type) -> IConfigurable.create(group ->
                            group.addConfigurator(new SelectorConfigurator<>(
                                    "es.node.option.modifier_kind",
                                    () -> value.getValue() instanceof String id ? id : ModifierKinds.NONE,
                                    value::setValue, ModifierKinds.NONE, true,
                                    ModifierKinds.choices(), ModifierKinds::label))))
                    .build();
        }

        /**
         * ⚠️ Keyed by field name rather than by position, unlike a drawn move's pins. A kind's
         * fields come from a compiled class, so they change only with the build rather than under an
         * edited asset — which is why there is nothing to mirror. ⚠️ When the build does rename one, a
         * saved script's value on the old pin is dropped without a word (R10 turned {@code tag} into
         * {@code gameplayTags}).
         */
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            String kind = kind();
            for (EventParams.Param param : ModifierKinds.parameters(kind)) {
                var port = ctx.addInputPort(param.name(), param.type())
                        .withDisplayName(Component.translatable(
                                ModifierKinds.paramLabel(kind, param.name())));
                if (param.declaredDefault() != null) {
                    port.withDefaultValue(param.declaredDefault());
                }
                port.build();
            }
        }

        @Override
        public void execute(ExecContext ctx) {
            String kind = ctx.getOption(KIND_OPTION, String.class, ModifierKinds.NONE);
            MovementModifier modifier = ModifierKinds.create(kind);
            int started = MovementModifier.NO_HANDLE;
            if (modifier == null) {
                WarnOnce.warn("queue-modifier-kind:" + kind,
                        "[es] Queue Movement Modifier has no kind picked, or names '{}' which nothing "
                                + "here registered, so it did nothing.", kind);
            } else {
                modifier.duration = ctx.getInput("duration", Float.class, -1f);
                for (EventParams.Param param : ModifierKinds.parameters(kind)) {
                    ModifierKinds.set(modifier, param.name(), ctx.getInputRaw(param.name()));
                }
                started = queueModifier(unlessClientRun(ctx, victim(ctx)), modifier, "Queue Movement Modifier");
            }
            ctx.setOutput("handle", started);
            ctx.flow("next");
        }
    }

    /**
     * <b>Ends one modifier by its handle</b> — Unreal's {@code CancelModifierFromHandle}.
     *
     * <p>⚠️ A handle is <b>local to the machine that minted it</b>, so the one to cancel with is the
     * one {@link QueueMovementModifier} handed back on this side. Storing it in a script variable is
     * what a buff with an early end does.
     */
    @NodeAttribute(name = "es_cancel_movement_modifier", group = GROUP,
            graphTypes = EsScriptGraph.class)
    public static class CancelMovementModifier extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        /** What Queue Movement Modifier handed back. */
        @InputPort
        public int handle;

        /** False when it had already expired or was cancelled — not an error. */
        @OutputPort
        public boolean cancelled;

        @Override
        public void execute(ExecContext ctx) {
            MovementComponent mover = modifiableMover(unlessClientRun(ctx, victim(ctx)), "Cancel Movement Modifier");
            ctx.setOutput("cancelled", mover != null
                    && mover.cancelModifier(ctx.getInput("handle", Integer.class,
                    MovementModifier.NO_HANDLE)));
            ctx.flow("next");
        }
    }

    /**
     * Queues an instant effect on whatever mover is driving {@code entity}.
     *
     * <p>⚠️⚠️ The <b>driving mover only</b>, and no {@link TemporaryMovers} lending — which is the
     * opposite call from {@link #queue}, so it is worth saying why. A layered move lasts, so
     * lending a body a mover for its duration buys something real: a vanilla pig gets to fly. An
     * instant effect writes {@code MoveState} once and is gone, so a mover lent to receive one
     * would hand itself back on the same tick and vanilla's own {@code aiStep} would overwrite the
     * velocity before anything drew a frame. A body with no mover has no movement state to set.
     *
     * <p>For "shove a pig", the layered move channel is the right one and already does it.
     *
     * <p>⭐ <b>On whichever end runs it</b>, as Unreal's {@code QueueInstantMovementEffect} and
     * {@code QueueNextMode} are ({@code MoverComponent.h:390-414}, neither asks for authority): on the
     * server it is the server's, on the owner that predicts the body it is that owner's prediction,
     * and on anybody else's copy the mover answers no ({@link MovementComponent#queueInstantEffect}).
     * A graph both ends run — a montage's events — queues it on both, and the two agree without a
     * correction; one only the server runs reaches the owner as one.
     *
     * <p>⚠️ <b>Except in answer to a hit this end does not decide</b> ({@link Hit#authority()}): a
     * client sweeps too and hears its own copy of every hit, on a different tick from the server's,
     * so a knockback written as {@code On Take Hit → Apply Velocity} would be applied twice. Hits are
     * the server's, as the ability system and a hit's own actions already treat them.
     *
     * @return whether it was queued
     */
    private static boolean queueInstant(ExecContext ctx, @Nullable Entity entity,
                                        com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffect effect,
                                        String node) {
        if (entity == null) {
            return false;
        }
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        Hit hit = context == null ? null : context.extra(Hit.class);
        if (hit != null && !hit.authority()) {
            return false;
        }
        MovementComponent mover = DrivenEntities.drivingMover(entity);
        if (mover == null) {
            WarnOnce.warn("movement-node-nomover:" + node,
                    "[es] {} was aimed at a body with no mover, which has no movement state to set. "
                            + "A lasting push is a layered move — Queue Layered Move — which lends a "
                            + "mover to a body that has none.", node);
            return false;
        }
        return mover.queueInstantEffect(effect);
    }

    /**
     * <b>Puts a body somewhere, this tick</b> — Unreal's {@code FTeleportEffect}.
     *
     * <p>No sweep and no collision: it will place a body inside a wall if that is what it was
     * given. A move that stops at what is in the way is {@code Queue Layered Move}.
     */
    @NodeAttribute(name = "es_teleport_body", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class TeleportBody extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        /** Where to, in world space. */
        @InputPort
        public Vector3f destination;

        /** Which way to face afterwards, in degrees. Leave {@code keepFacing} on to not turn it. */
        @InputPort
        public float yaw;

        /** Off to turn the body to {@code yaw}; on to leave its facing alone. */
        @InputPort
        public boolean keepFacing = true;

        @OutputPort
        public boolean queued;

        @Override
        public void execute(ExecContext ctx) {
            Vector3f to = ctx.getInput("destination", Vector3f.class, null);
            boolean done = false;
            if (to != null) {
                var effect = com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect
                        .to(to.x, to.y, to.z);
                if (!ctx.getInput("keepFacing", Boolean.class, true)) {
                    effect.facing(ctx.getInput("yaw", Float.class, 0f));
                }
                done = queueInstant(ctx, victim(ctx), effect, "Teleport Body");
            }
            ctx.setOutput("queued", done);
            ctx.flow("next");
        }
    }

    /**
     * <b>A kick straight up, once</b> — Unreal's {@code FJumpImpulseEffect}.
     *
     * <p>⚠️ It <b>replaces</b> the vertical speed rather than adding to it, so a body already
     * falling gets the same jump as one standing still. That is deliberate and is Unreal's; for
     * "add to what it is doing", use Apply Velocity with Additive on.
     */
    @NodeAttribute(name = "es_jump_impulse", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class JumpImpulse extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        /** Blocks per second, up. */
        @InputPort
        public float upwardsSpeed = 8f;

        @OutputPort
        public boolean queued;

        @Override
        public void execute(ExecContext ctx) {
            var effect = com.lowdragmc.entitystudio.core.movement.instant.JumpImpulseEffect
                    .of(ctx.getInput("upwardsSpeed", Float.class, 8f));
            ctx.setOutput("queued", queueInstant(ctx, victim(ctx), effect, "Jump Impulse"));
            ctx.flow("next");
        }
    }

    /**
     * <b>An impulse, optionally after forcing a mode</b> — Unreal's {@code FApplyVelocityEffect},
     * and the answer to "where is Add Impulse".
     *
     * <p>⭐ There is no {@code AddImpulse} in Mover either. An impulse has to ride a channel that
     * <b>replays</b>, or the owner predicting it and the server simulating the same tick disagree
     * and the body is corrected every time anybody uses it.
     *
     * <p>⚠️ {@code forceMode} runs first and that is what it is for: an impulse applied to a body
     * still in its walking mode is eaten by ground friction on the same tick. Naming the falling
     * mode is what makes a launch a launch.
     */
    @NodeAttribute(name = "es_apply_velocity", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ApplyVelocity extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        /** Blocks per second, world space. */
        @InputPort
        public Vector3f velocity;

        /** On to add to what the body has; off to replace it. */
        @InputPort
        public boolean additive;

        /** A movement mode to switch to first, or blank to leave the mode alone. */
        @InputPort
        public String forceMode = "";

        @OutputPort
        public boolean queued;

        @Override
        public void execute(ExecContext ctx) {
            Vector3f v = ctx.getInput("velocity", Vector3f.class, null);
            boolean done = false;
            if (v != null) {
                var effect = com.lowdragmc.entitystudio.core.movement.instant.ApplyVelocityEffect
                        .of(v.x, v.y, v.z)
                        .additive(ctx.getInput("additive", Boolean.class, false))
                        .forcing(ctx.getInput("forceMode", String.class, ""));
                done = queueInstant(ctx, victim(ctx), effect, "Apply Velocity");
            }
            ctx.setOutput("queued", done);
            ctx.flow("next");
        }
    }

    /**
     * <b>Puts a body in a movement mode on its next tick</b> — Unreal's
     * {@code UMoverComponent::QueueNextMode}, over {@link MovementComponent#queueNextMode}.
     *
     * <p>What a montage that rises is played in, as in Unreal: flying before it starts, falling
     * after it ends — walking would keep the body on its floor and falling would leave the height to
     * gravity. A mode entered this way is the game's decision, so flight entered by it stays without
     * creative permission until something asks for another mode ({@code MoveState.modeRequested}).
     *
     * <p>⚠️ A request, not a lock: the mode's rules still run afterwards and may disagree — a body
     * sent to falling while standing on the ground is back in walking a tick later, which is the
     * rules working.
     */
    @NodeAttribute(name = "es_queue_next_mode", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class QueueNextMode extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        /** The movement mode id — {@code falling}, {@code flying}, or any mode the body has. */
        @InputPort
        public String mode = "";

        /** On to enter it again even when the body is already in it, running its enter again. */
        @InputPort
        public boolean reenter;

        @OutputPort
        public boolean queued;

        @Override
        public void execute(ExecContext ctx) {
            String mode = ctx.getInput("mode", String.class, "");
            boolean done = false;
            if (mode != null && !mode.isEmpty()) {
                var effect = com.lowdragmc.entitystudio.core.movement.instant.ChangeModeEffect.to(mode)
                        .reentering(ctx.getInput("reenter", Boolean.class, false));
                done = queueInstant(ctx, victim(ctx), effect, "Queue Next Mode");
            }
            ctx.setOutput("queued", done);
            ctx.flow("next");
        }
    }

    /**
     * <b>How fast a body is actually moving</b>, in blocks per second, as the mover sees it.
     *
     * <p>Different from {@code Entity.getDeltaMovement}, which is per <i>tick</i> and which for a
     * driven body is the leftovers of what the mover wrote. This is the simulation's own number, the
     * one the modes and the blueprints blend on.
     */
    @NodeAttribute(name = "es_get_movement_velocity", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetMovementVelocity extends AnnotatedNode {

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        @OutputPort
        public Vector3f velocity = new Vector3f();
        @OutputPort
        public float speed;
        /** Which movement mode it is in — empty when nothing is driving it. */
        @OutputPort
        public String mode = "";

        @Override
        public void evaluate(EvalContext ctx) {
            Entity entity = ctx.getInput("target", Entity.class, null);
            MovementComponent mover = entity == null ? null : DrivenEntities.drivingMover(entity);
            Vector3f out = new Vector3f();
            String mode = "";
            if (mover != null) {
                out.set(mover.state().velocity);
                mode = mover.state().modeId;
            }
            ctx.setOutput("velocity", out);
            ctx.setOutput("speed", out.length());
            ctx.setOutput("mode", mode);
        }
    }

    /**
     * <b>Takes the controls away, or gives them back</b> — Unreal's
     * {@code AController::SetIgnoreMoveInput} and {@code SetIgnoreLookInput}, which is where a
     * cutscene, a stun or a scripted sequence locks a player out.
     *
     * <h2>⭐⭐⭐ They stack, and that is the feature</h2>
     *
     * <p>Unreal's own sentence: <i>consecutive calls stack up and require the same amount of calls
     * to undo</i>. Two things can want the controls at once — a cutscene running while an ability
     * the player fired a moment earlier finishes — and with a counter the cutscene's lock survives
     * the ability's release. A script that locks on the way in and unlocks on the way out composes
     * with every other script that does the same.
     *
     * <p>⚠️⚠️ <b>Which means a graph that locks and never unlocks leaves a player unable to move</b>,
     * and no amount of unlocking by anything else will free them. That is the price of composing;
     * {@code Release All Input Locks} is the way out, and {@code /es lock reset} is the way out
     * when a graph has already shipped.
     *
     * <h2>⚠️ Two different questions</h2>
     *
     * <p><b>Look</b> is the camera: the mouse stops turning the view. <b>Move</b> is the walk, and
     * only the walk — a body that may not walk may still jump, still be aimed by a script and still
     * carry whatever its intent blocks hold. Unreal separates them the same way and gates them in
     * two different places ({@code AddYawInput} and {@code APawn::AddMovementInput}).
     *
     * <p>⚠️⚠️⚠️ Neither is <b>"the body may not turn during this attack"</b>. That is the montage's
     * own doing and it is already the default — a root motion montage claims the body's facing for
     * as long as it plays, because its animation's turn is what the body turns by. The switch is
     * the other way round ({@link SetAllowTurnDuringRootMotion}), and locking the look here during
     * an attack would additionally freeze the <i>camera</i>, which is a different and much more
     * noticeable thing.
     */
    @NodeAttribute(name = "es_set_input_lock", group = EsControllerNodes.GROUP,
            graphTypes = EsScriptGraph.class)
    public static class SetInputLock extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        /** Take a lock on the camera, or give one back. */
        @InputPort
        public boolean look;

        /** Take a lock on walking, or give one back. */
        @InputPort
        public boolean move;

        /** On to take the locks, off to release one of each. */
        @InputPort
        public boolean locked = true;

        /** Whether anything is holding the camera now. */
        @OutputPort
        public boolean lookLocked;

        /** Whether anything is holding the walk now. */
        @OutputPort
        public boolean moveLocked;

        /**
         * ⚠️⚠️⚠️ <b>Which side a lock lands on is decided by whether a player owns the body.</b> A
         * player's request is produced on their own machine, so a lock set anywhere else gates a
         * path nothing walks; an AI's is produced wherever the AI runs, so a client call for one
         * would go down a connection that does not exist. Unreal draws the line in the same place,
         * by putting {@code ClientIgnoreMoveInput} on {@code APlayerController} and
         * {@code SetIgnoreMoveInput} on {@code AController}.
         *
         * <p>⚠️ No client-side gate, unlike {@code queueInstant}: an instant effect has to ride a
         * channel that replays or the two ends disagree, and a lock is not simulation state at all.
         */
        @Override
        public void execute(ExecContext ctx) {
            Entity target = victim(ctx);
            ControllerComponent controller =
                    EsControllerNodes.controllerFor(target, "Set Input Lock");
            if (controller != null) {
                boolean on = ctx.getInput("locked", Boolean.class, true);
                boolean owned = ESEntityRuntime.owningPlayer(target) != null;
                if (ctx.getInput("look", Boolean.class, false)) {
                    if (owned) {
                        controller.clientIgnoreLookInput(on);
                    } else {
                        controller.setIgnoreLookInput(on);
                    }
                }
                if (ctx.getInput("move", Boolean.class, false)) {
                    if (owned) {
                        controller.clientIgnoreMoveInput(on);
                    } else {
                        controller.setIgnoreMoveInput(on);
                    }
                }
            }
            ctx.setOutput("lookLocked", controller != null && controller.isLookInputIgnored());
            ctx.setOutput("moveLocked", controller != null && controller.isMoveInputIgnored());
            ctx.flow("next");
        }
    }

    /**
     * <b>Releases every input lock at once</b> — Unreal's {@code ResetIgnoreInputFlags}, and the
     * way out of a lock that was taken more times than it was given back.
     *
     * <p>⚠️ It releases locks <b>somebody else took</b> as well, which is why it is a separate node
     * rather than a mode of the one above: a script that unlocks by resetting would silently free a
     * player another script had deliberately frozen. Reach for it at the end of a sequence that
     * owns the whole screen, not in the middle of one that shares it.
     */
    @NodeAttribute(name = "es_release_input_locks", group = EsControllerNodes.GROUP,
            graphTypes = EsScriptGraph.class)
    public static class ReleaseInputLocks extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        @Override
        public void execute(ExecContext ctx) {
            Entity target = victim(ctx);
            ControllerComponent controller =
                    EsControllerNodes.controllerFor(target, "Release Input Locks");
            if (controller != null) {
                if (ESEntityRuntime.owningPlayer(target) != null) {
                    controller.clientResetIgnoreInputFlags();
                } else {
                    controller.resetIgnoreInputFlags();
                }
            }
            ctx.flow("next");
        }
    }

    /**
     * <b>Whether this body may keep being turned while an animation carries it</b> — Unreal's
     * {@code bAllowPhysicsRotationDuringAnimRootMotion}, which is {@code BlueprintReadWrite} there
     * and is set from a graph exactly like this.
     *
     * <h2>⭐ How you make one montage steerable and not another</h2>
     *
     * <p>There is no per-montage switch, in Unreal either — {@code PlayMoverMontage} takes a play
     * rate, a starting position and a section, and nothing about rotation. The way it is expressed
     * is around the play:
     *
     * <pre>{@code
     * On Attack       -> Set Allow Turn During Root Motion (true)  -> Play Montage
     * On Montage End  -> Set Allow Turn During Root Motion (false)
     * }</pre>
     *
     * <p>⚠️⚠️ <b>Put the release on the end event, not after the Play node.</b> A montage can be
     * interrupted — by another montage, by a hit reaction, by the prefab going away — and a graph
     * that turns it off on the line below Play turns it off immediately, while a graph that never
     * turns it off leaves the body steerable through every attack afterwards. The montage's own end
     * callback is the only thing that fires in all of those cases.
     *
     * <h2>⚠️⚠️⚠️ Which side this runs on is not a detail</h2>
     *
     * <p>The setting is <b>authored data, not simulation state</b>: it is not replicated and it is
     * not rolled back, because both ends load it from the same prefab. Flipping it somewhere that
     * runs on one end only — an input handler, which runs on the machine with the keyboard — makes
     * the two ends simulate different turns from the same keys, and the symptom is a character
     * yanked backwards under load, pointing at the network.
     *
     * <p>Safe places are the ones that happen on both ends: a montage's begin and end events, an
     * rpc's handler, {@code Tick}, {@code Begin Play}. That is the same contract every other writer
     * of simulation-visible state here is held to.
     */
    @NodeAttribute(name = "es_set_allow_turn_during_root_motion", group = GROUP,
            graphTypes = EsScriptGraph.class)
    public static class SetAllowTurnDuringRootMotion extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        /** On lets the camera keep steering the body; off gives the clip the facing outright. */
        @InputPort
        public boolean allow;

        @Override
        public void execute(ExecContext ctx) {
            Entity entity = victim(ctx);
            MovementComponent mover = entity == null ? null : DrivenEntities.drivingMover(entity);
            if (mover != null && mover.settings().characterMovement() != null) {
                mover.settings().characterMovement().allowTurnDuringRootMotion =
                        ctx.getInput("allow", Boolean.class, false);
            } else if (entity != null) {
                WarnOnce.warn("movement-node-nomover:Set Allow Turn During Root Motion",
                        "[es] Set Allow Turn During Root Motion was aimed at a body with no mover "
                                + "driving it, so there is no turning to allow.");
            }
            ctx.flow("next");
        }
    }

}
