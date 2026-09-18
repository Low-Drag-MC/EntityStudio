package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ExprEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.VectorEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraphDocument;
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveReadingEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveResultEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.joml.Vector2f;

/**
 * <b>A knock-up that hangs at the top, drawn</b> — the worked example for a movement graph.
 *
 * <p>Built in code for the reason every example here is: a recipe over the nodes is something a
 * person can <i>read</i>, and it is checked by the compiler rather than by a binary nobody can
 * open. Install it and the graph is in the library, exactly as if it had been drawn.
 *
 * <h2>The arc, and why it hangs</h2>
 *
 * <p>The vertical velocity is a <b>cubic in normalised time</b>:
 *
 * <pre>{@code   n  = (elapsed + dt/2) / duration  0 at the start, 1 at the end
 *   s  = 1 - 2n                      +1 going up, 0 at the top, −1 coming down
 *   vy = peak * s³                   }</pre>
 *
 * <p>The hang is not a special case and nothing suspends gravity: a cubic is <b>flat near its
 * root</b>, so the body's vertical speed stays close to zero around {@code n = 0.5} and it lingers
 * there. A plain parabola — {@code vy = peak * s} — passes through the top at full acceleration and
 * feels like a hop. That difference is the whole example.
 *
 * <p>The height it reaches falls out of the integral, {@code ∫₀^{T/2} peak·s³ dt = peak·T/8}, so
 * {@code peak = 8·height/duration} makes the {@code height} parameter mean blocks.
 *
 * <p>⚠️ The horizontal velocity is <b>read and put back</b> rather than left alone, because the mix
 * mode is {@code OVERRIDE_VELOCITY} — which replaces all three components. Take the body's own X and
 * Z through a Break and a Make and a knocked-up body keeps drifting the way it was going.
 */
public final class KnockUpExample {

    /** How high it goes, in blocks. Exposed, so a caller may knock a boss up further than a pig. */
    public static final String HEIGHT = "height";
    /** Seconds. Long enough that the flat middle reads as hang rather than as a slow jump. */
    public static final float DURATION = 1.2f;

    private KnockUpExample() {
    }

    /** Writes the graph into the open project and hands back the reference to queue it under. */
    public static String install(String name) {
        return CharacterExample.writeAsset(MoveGraphResource.INSTANCE, name,
                MoveGraphResource.INSTANCE.serializeGraphResource(graph().graph()));
    }

    public static MoveGraphDocument graph() {
        return graph(true);
    }

    /**
     * @param hangs cubes {@code s} when true. False is the <b>control</b>: the same drawing without
     *              the two multiplies, which is a plain parabola through the same height in the same
     *              time — a hop. Comparing the two isolates exactly the cube, which is what makes
     *              the hang; the peak coefficient differs because the integral does
     *              ({@code ∫s dt = T/4} against {@code ∫s³ dt = T/8}).
     */
    public static MoveGraphDocument graph(boolean hangs) {
        MoveGraphDocument document = new MoveGraphDocument()
                // ⚠️ OVERRIDE_VELOCITY, not ADDITIVE: a knock-up has to beat whatever the walking
                // mode proposes, or a body that is holding a direction walks out of its own arc.
                .mixMode(MoveMixMode.OVERRIDE_VELOCITY)
                .duration(DURATION)
                .priority(10)
                .declare(MoveGraphDocument.Var.of(HEIGHT, VarType.FLOAT, 2.5f));

        CustomGraphModelImpl model = document.graph().graphModel;

        // ---- n = (elapsed + dt/2) / duration ----
        //
        // ⚠️⚠️ The MIDDLE of the slice, not its start, and this is the one subtle thing in the
        // drawing. A graph proposes a velocity and the solver INTEGRATES it — one velocity held for
        // the whole slice — so sampling at the start of a slice over a falling curve overshoots
        // every step and they add up: the same arc reached 2.93 blocks for a height of 2.5 before
        // this, which is a parameter that does not mean what it says. Sampling the midpoint is the
        // midpoint rule, and it is exact for the parabola this cubic is the integral of.
        //
        // ⭐ It is also why Unreal's FLayeredMove_JumpTo is a PATH rather than a force: a move that
        // sets where the body is has no integration to get wrong. A velocity graph has to.
        NodeModel elapsed = reading(model, MoveReadingEditorNodes.Value.class, "elapsed", -1180, -60);
        NodeModel dt = reading(model, MoveReadingEditorNodes.Value.class, "delta_seconds", -1180, 40);
        NodeModel duration = reading(model, MoveReadingEditorNodes.Value.class, "duration", -880, 60);
        NodeModel half = add(model, ExprEditorNodes.Mul.class, -1020, 40);
        GraphAuthoring.wire(model, dt, "out", half, "a");
        GraphAuthoring.setInputConstant(half, "b", 0.5f);
        NodeModel middle = add(model, ExprEditorNodes.Add.class, -880, -40);
        GraphAuthoring.wire(model, elapsed, "out", middle, "a");
        GraphAuthoring.wire(model, half, "out", middle, "b");
        NodeModel n = add(model, ExprEditorNodes.Div.class, -700, 0);
        GraphAuthoring.wire(model, middle, "out", n, "a");
        GraphAuthoring.wire(model, duration, "out", n, "b");

        // ---- s = 1 - 2n, and s³ ----
        NodeModel twoN = add(model, ExprEditorNodes.Mul.class, -540, 0);
        GraphAuthoring.wire(model, n, "out", twoN, "a");
        GraphAuthoring.setInputConstant(twoN, "b", 2f);
        NodeModel s = add(model, ExprEditorNodes.Sub.class, -400, 0);
        GraphAuthoring.setInputConstant(s, "a", 1f);
        GraphAuthoring.wire(model, twoN, "out", s, "b");
        NodeModel shape = s;
        if (hangs) {
            NodeModel s2 = add(model, ExprEditorNodes.Mul.class, -260, -40);
            GraphAuthoring.wire(model, s, "out", s2, "a");
            GraphAuthoring.wire(model, s, "out", s2, "b");
            NodeModel s3 = add(model, ExprEditorNodes.Mul.class, -120, 0);
            GraphAuthoring.wire(model, s2, "out", s3, "a");
            GraphAuthoring.wire(model, s, "out", s3, "b");
            shape = s3;
        }

        // ---- peak = (8 or 4) * height / duration, so `height` means blocks either way ----
        NodeModel height = add(model, GetVariableEditorNodes.GetFloat.class, -700, 180);
        GraphAuthoring.setOption(height, "var", HEIGHT);
        NodeModel scaled = add(model, ExprEditorNodes.Mul.class, -540, 180);
        GraphAuthoring.wire(model, height, "out", scaled, "a");
        GraphAuthoring.setInputConstant(scaled, "b", hangs ? 8f : 4f);
        NodeModel peak = add(model, ExprEditorNodes.Div.class, -400, 180);
        GraphAuthoring.wire(model, scaled, "out", peak, "a");
        GraphAuthoring.wire(model, duration, "out", peak, "b");

        NodeModel vy = add(model, ExprEditorNodes.Mul.class, -120, 180);
        GraphAuthoring.wire(model, peak, "out", vy, "a");
        GraphAuthoring.wire(model, shape, "out", vy, "b");

        // ---- keep the horizontal, replace the vertical ----
        NodeModel velocity = reading(model, MoveReadingEditorNodes.Vector.class, "velocity", -700, 320);
        NodeModel split = add(model, VectorEditorNodes.Break.class, -540, 320);
        GraphAuthoring.wire(model, velocity, "out", split, "in");
        NodeModel together = add(model, VectorEditorNodes.Make.class, 60, 160);
        GraphAuthoring.wire(model, split, "x", together, "x");
        GraphAuthoring.wire(model, vy, "out", together, "y");
        GraphAuthoring.wire(model, split, "z", together, "z");

        NodeModel proposal = GraphAuthoring.require(model, MoveResultEditorNodes.Proposed.class);
        GraphAuthoring.wire(model, together, "out", proposal, "velocity");

        // ---- and nothing at all when the height is zero ----
        //
        // ⚠️⚠️ Not an optimisation. Under OVERRIDE_VELOCITY a height of zero proposes a velocity of
        // zero, which is not "no arc" — it is <b>hold this body perfectly still for the duration</b>,
        // and a victim frozen in mid-stride looks far more broken than one that was not thrown.
        // Callers rely on it: the sword example reads its height off a notify payload, so every
        // stage of the chain queues this move and the ones that do not launch carry a zero.
        NodeModel launches = add(model, ExprEditorNodes.Gt.class, -120, 320);
        GraphAuthoring.wire(model, height, "out", launches, "a");
        GraphAuthoring.setInputConstant(launches, "b", 0f);
        GraphAuthoring.wire(model, launches, "out", proposal, "contributed");
        return document;
    }

    private static NodeModel reading(CustomGraphModelImpl model, Class<?> type, String reading,
                                     float x, float y) {
        NodeModel node = add(model, type, x, y);
        GraphAuthoring.setOption(node, "reading", reading);
        return node;
    }

    private static NodeModel add(CustomGraphModelImpl model, Class<?> type, float x, float y) {
        @SuppressWarnings("unchecked")
        var node = (Class<? extends Node>) type;
        return GraphAuthoring.addNode(model, node, new Vector2f(x, y));
    }
}
