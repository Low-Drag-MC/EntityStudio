package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ExprEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraphDocument;
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveResultEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;

/**
 * The leash, drawn instead of written: the worked example for a
 * {@link com.lowdragmc.entitystudio.core.movement.turn.GraphTurnGenerator}.
 *
 * <p>It reproduces {@code LeashedTurnGenerator} out of nodes, with the same two exposed variables, so the pair answers
 * "can a turning rule really be authored, or is Java the only way". Unreal ships the same pair of routes for the same
 * reason: {@code ULinearTurnGenerator} is C++ and {@code UBlueprintableTurnGenerator} is "Base class for
 * blueprint-implemented turn generators" ({@code ModularMovement.h}).
 *
 * <p>The rule, in one block:
 *
 * <pre>{@code   diff    = wrap(target_yaw - yaw)          the shortest arc to where we want to face
 *   step    = heading_rate * delta_seconds   as far as the rate may carry us this tick
 *   turn    = clamp(diff, -step, +step)      the ordinary rate-limited turn
 *   after   = wrap(yaw + turn)               where that leaves us
 *   slack   = wrap(control_yaw - after)      how far the camera would then be ahead
 *   extra   = slack - clamp(slack, -leash, +leash)
 *   ANGULAR_YAW = (turn + extra) / delta_seconds}</pre>
 *
 * <p>{@code extra} is the whole leash and needs no branch: inside the leash the clamp returns {@code slack} itself and
 * the difference is zero; outside, the clamp stops at the edge and the difference is the overshoot. A comparison and a
 * {@code Select} would be three more nodes for the same numbers: the clamp is the condition.
 *
 * <p>Two differences from the Java one, both deliberate:
 *
 * <ul>
 *   <li>No {@code LOOK} check. {@code LeashedTurnGenerator} skips the leash when nothing is steering the body, because
 *       the request's yaw is then the body's own facing standing in for a controller's. A movement graph has
 *       {@code flags} as a number and no node that tests a bit in it, so this drawing cannot ask. On a player's
 *       prefab that changes nothing (a steered body always carries {@code LOOK}); on a mob the drawing leashes the
 *       body to where it was before its own turn, which slows a big turn down. The honest limit of the graph route
 *       today, said here rather than shipped quietly.</li>
 *   <li>Pitch and roll are left alone rather than snapped. A graph that says nothing about them proposes zero, which
 *       is "do not turn"; the class snaps them, which is Unreal's default. Nothing in this repository tips or banks,
 *       so the two agree in practice.</li>
 * </ul>
 */
public final class LeashTurnExample {

    /** How far the body may lag behind the camera, degrees. 50 is vanilla. */
    public static final String LEASH = "leash";
    /** Degrees per second toward the target, before the leash. */
    public static final String HEADING_RATE = "heading_rate";

    private LeashTurnExample() {}

    /** Writes the graph into the open project and hands back the reference to point a mode at. */
    public static String install(String name) {
        return CharacterExample.writeAsset(
                MoveGraphResource.INSTANCE, name, MoveGraphResource.INSTANCE.serializeGraphResource(graph().graph()));
    }

    public static MoveGraphDocument graph() {
        return graph(50f, 500f);
    }

    /**
     * @param leash       the authored default for {@link #LEASH}; an author overrides it on the generator's own row,
     *                    which is what {@code TurnGeneratorRows} draws
     * @param headingRate the authored default for {@link #HEADING_RATE}
     */
    public static MoveGraphDocument graph(float leash, float headingRate) {
        // The mix mode, priority, duration and finish velocity on the Proposed node are ignored here: a turn
        // generator reads the angular thirds of the result and nothing else (GraphTurnGenerator). They are on that
        // node because a movement graph is normally an authored layered move; this is the same graph type doing a
        // second job.
        MoveGraphDocument document = new MoveGraphDocument()
                .declare(MoveGraphDocument.Var.of(LEASH, VarType.FLOAT, leash))
                .declare(MoveGraphDocument.Var.of(HEADING_RATE, VarType.FLOAT, headingRate));

        CustomGraphModelImpl model = document.graph().graphModel;

        NodeModel yaw = reading(model, "yaw", -1180, -120);
        NodeModel targetYaw = reading(model, "target_yaw", -1180, -220);
        NodeModel controlYaw = reading(model, "control_yaw", -1180, 260);
        NodeModel dt = reading(model, "delta_seconds", -1180, 60);

        // ---- diff = wrap(target_yaw - yaw) ----
        NodeModel toTarget = add(model, ExprEditorNodes.Sub.class, -980, -180);
        GraphAuthoring.wire(model, targetYaw, "out", toTarget, "a");
        GraphAuthoring.wire(model, yaw, "out", toTarget, "b");
        NodeModel diff = add(model, ExprEditorNodes.WrapDegrees.class, -820, -180);
        GraphAuthoring.wire(model, toTarget, "out", diff, "in");

        // ---- step = heading_rate * dt, and its negation for the lower bound ----
        NodeModel rate = add(model, GetVariableEditorNodes.GetFloat.class, -980, 40);
        GraphAuthoring.setOption(rate, "var", HEADING_RATE);
        NodeModel step = add(model, ExprEditorNodes.Mul.class, -820, 40);
        GraphAuthoring.wire(model, rate, "out", step, "a");
        GraphAuthoring.wire(model, dt, "out", step, "b");
        NodeModel negStep = add(model, ExprEditorNodes.Mul.class, -660, 120);
        GraphAuthoring.wire(model, step, "out", negStep, "a");
        GraphAuthoring.setInputConstant(negStep, "b", -1f);

        // ---- turn = clamp(diff, -step, step): the ordinary rate-limited turn ----
        NodeModel turn = add(model, ExprEditorNodes.Clamp.class, -480, -60);
        GraphAuthoring.wire(model, diff, "out", turn, "value");
        GraphAuthoring.wire(model, negStep, "out", turn, "min");
        GraphAuthoring.wire(model, step, "out", turn, "max");

        // ---- slack = wrap(control_yaw - wrap(yaw + turn)) ----
        NodeModel after = add(model, ExprEditorNodes.Add.class, -320, 100);
        GraphAuthoring.wire(model, yaw, "out", after, "a");
        GraphAuthoring.wire(model, turn, "out", after, "b");
        NodeModel afterWrapped = add(model, ExprEditorNodes.WrapDegrees.class, -180, 100);
        GraphAuthoring.wire(model, after, "out", afterWrapped, "in");
        NodeModel ahead = add(model, ExprEditorNodes.Sub.class, -20, 200);
        GraphAuthoring.wire(model, controlYaw, "out", ahead, "a");
        GraphAuthoring.wire(model, afterWrapped, "out", ahead, "b");
        NodeModel slack = add(model, ExprEditorNodes.WrapDegrees.class, 140, 200);
        GraphAuthoring.wire(model, ahead, "out", slack, "in");

        // ---- extra = slack - clamp(slack, -leash, leash): zero inside the leash, the overshoot outside it; the
        // clamp is the condition
        NodeModel leashVar = add(model, GetVariableEditorNodes.GetFloat.class, -20, 360);
        GraphAuthoring.setOption(leashVar, "var", LEASH);
        NodeModel negLeash = add(model, ExprEditorNodes.Mul.class, 140, 420);
        GraphAuthoring.wire(model, leashVar, "out", negLeash, "a");
        GraphAuthoring.setInputConstant(negLeash, "b", -1f);
        NodeModel held = add(model, ExprEditorNodes.Clamp.class, 300, 320);
        GraphAuthoring.wire(model, slack, "out", held, "value");
        GraphAuthoring.wire(model, negLeash, "out", held, "min");
        GraphAuthoring.wire(model, leashVar, "out", held, "max");
        NodeModel extra = add(model, ExprEditorNodes.Sub.class, 460, 240);
        GraphAuthoring.wire(model, slack, "out", extra, "a");
        GraphAuthoring.wire(model, held, "out", extra, "b");

        // ---- ANGULAR_YAW = (turn + extra) / dt ----
        //
        // A rate, not an angle: every proposal is per second and the solver multiplies by the slice, so a drawing
        // that handed over the angle would turn the body by a twentieth of it, a leash that barely pulls.
        NodeModel total = add(model, ExprEditorNodes.Add.class, 620, 80);
        GraphAuthoring.wire(model, turn, "out", total, "a");
        GraphAuthoring.wire(model, extra, "out", total, "b");
        NodeModel perSecond = add(model, ExprEditorNodes.Div.class, 780, 80);
        GraphAuthoring.wire(model, total, "out", perSecond, "a");
        GraphAuthoring.wire(model, dt, "out", perSecond, "b");

        NodeModel proposal = GraphAuthoring.require(model, MoveResultEditorNodes.Proposed.class);
        GraphAuthoring.wire(model, perSecond, "out", proposal, "yaw");
        return document;
    }

    private static NodeModel reading(CustomGraphModelImpl model, String reading, float x, float y) {
        return MoveGraphExamples.reading(model, reading, x, y);
    }

    private static NodeModel add(CustomGraphModelImpl model, Class<?> type, float x, float y) {
        return MoveGraphExamples.node(model, type, x, y);
    }
}
