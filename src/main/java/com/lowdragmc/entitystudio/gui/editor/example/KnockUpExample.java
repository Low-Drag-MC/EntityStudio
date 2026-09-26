package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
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
 * <p>The vertical velocity is a <b>blend of two shapes in normalised time</b>:
 *
 * <pre>{@code   n     = (elapsed + dt/2) / duration  0 at the start, 1 at the end
 *   s     = 1 - 2n                      +1 going up, 0 at the top, −1 coming down
 *   shape = s + hang * (s³ - s)         a straight ramp at hang=0, a cubic at hang=1
 *   vy    = peak * shape                }</pre>
 *
 * <p>The hang is not a special case and nothing suspends gravity: a cubic is <b>flat near its
 * root</b>, so the body's vertical speed stays close to zero around {@code n = 0.5} and it lingers
 * there. A plain ramp — {@code vy = peak * s} — is ordinary ballistics, the velocity curve a thrown
 * object already has, and it passes through the top at full acceleration: a hop.
 *
 * <h2>⚠️⚠️⚠️ Hang is not free, and {@code hang = 1} was too expensive</h2>
 *
 * <p>An arc of a given height in a given time contains a fixed amount of travel. Flattening the
 * middle does not remove that travel, it <b>moves it to the ends</b> — and the ends are where a
 * body is already fastest. Measured on the authority, one tick at a time, at {@code hang = 1} with
 * {@code height = 3} over {@code 0.9s}:
 *
 * <pre>{@code   per-tick descent: 0 · 0 · 0.006 · 0.029 · 0.078 · 0.167 · 0.304 · 0.502 · 0.772 · 1.12 }</pre>
 *
 * <p>A hundred and eighty fold between the slowest tick of that fall and the fastest, and a final
 * tick of more than a block. Twenty ticks a second cannot draw that as anything but a body
 * appearing on the ground, and it is what a player reported as "it teleports down" — <b>not</b> a
 * dropped tick, a network stall or a smoothing defect, all of which were looked for first and none
 * of which were there. The integral says it exactly: {@code ∫s dt = T/4} against
 * {@code ∫s³ dt = T/8}, so a cubic needs <b>twice the peak speed</b> for the same height in the
 * same time, and a landing at twice the speed is where that doubling is spent.
 *
 * <p>So it is a dial rather than a switch, defaulting to {@link #HANG_DEFAULT} — enough flattening
 * to read as hang, not enough to pay for it with a landing nobody can see. The general form of the
 * integral, {@code ∫(s + k(s³-s)) dt = T(2-k)/8}, gives the coefficient that keeps {@code height}
 * meaning blocks at every setting:
 *
 * <pre>{@code   peak = 8·height / (duration · (2 - hang)) }</pre>
 *
 * <p>⚠️ The horizontal velocity is <b>read and put back</b> rather than left alone, because the mix
 * mode is {@code OVERRIDE_VELOCITY} — which replaces all three components. Take the body's own X and
 * Z through a Break and a Make and a knocked-up body keeps drifting the way it was going.
 */
public final class KnockUpExample {

    /** How high it goes, in blocks. Exposed, so a caller may knock a boss up further than a pig. */
    public static final String HEIGHT = "height";
    /**
     * How much the arc lingers at the top: {@code 0} is plain ballistics, {@code 1} is the full
     * cubic. Exposed for the same reason {@link #HEIGHT} is — it is the feel of the move, and the
     * whole point of authoring one is that feel is not a constant somebody has to recompile.
     */
    public static final String HANG = "hang";
    /**
     * ⚠️ The dial's rest position, and it is deliberately not 1. See the class comment: hang is
     * bought with landing speed, and the last tick of a full cubic covers more than a block.
     */
    public static final float HANG_DEFAULT = 0.35f;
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
        return graph(HANG_DEFAULT);
    }

    /**
     * @param hang where the dial rests in the drawing, {@code 0} to {@code 1}. It is a declared
     *             parameter either way, so a caller may still override it per activation; this is
     *             the authored default. {@code 0} is the useful <b>control</b>: the same drawing
     *             reduced to ordinary ballistics, which is what isolates the cube's contribution
     *             from everything else in the arc.
     */
    public static MoveGraphDocument graph(float hang) {
        MoveGraphDocument document = new MoveGraphDocument()
                // ⚠️ OVERRIDE_VELOCITY, not ADDITIVE: a knock-up has to beat whatever the walking
                // mode proposes, or a body that is holding a direction walks out of its own arc.
                .mixMode(MoveMixMode.OVERRIDE_VELOCITY)
                .duration(DURATION)
                .priority(10)
                .declare(MoveGraphDocument.Var.of(HEIGHT, VarType.FLOAT, 2.5f))
                .declare(MoveGraphDocument.Var.of(HANG, VarType.FLOAT, hang));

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
        NodeModel s2 = add(model, ExprEditorNodes.Mul.class, -260, -100);
        GraphAuthoring.wire(model, s, "out", s2, "a");
        GraphAuthoring.wire(model, s, "out", s2, "b");
        NodeModel s3 = add(model, ExprEditorNodes.Mul.class, -120, -100);
        GraphAuthoring.wire(model, s2, "out", s3, "a");
        GraphAuthoring.wire(model, s, "out", s3, "b");

        // ---- shape = s + hang * (s³ - s): the dial, drawn as a lerp between the two curves ----
        NodeModel hangVar = add(model, GetVariableEditorNodes.GetFloat.class, -400, 80);
        GraphAuthoring.setOption(hangVar, "var", HANG);
        NodeModel bend = add(model, ExprEditorNodes.Sub.class, 20, -60);
        GraphAuthoring.wire(model, s3, "out", bend, "a");
        GraphAuthoring.wire(model, s, "out", bend, "b");
        NodeModel weighted = add(model, ExprEditorNodes.Mul.class, 160, -20);
        GraphAuthoring.wire(model, bend, "out", weighted, "a");
        GraphAuthoring.wire(model, hangVar, "out", weighted, "b");
        NodeModel shape = add(model, ExprEditorNodes.Add.class, 300, 20);
        GraphAuthoring.wire(model, s, "out", shape, "a");
        GraphAuthoring.wire(model, weighted, "out", shape, "b");

        // ---- peak = 8 * height / (duration * (2 - hang)), so `height` means blocks at any dial
        // setting. ⚠️ Getting this wrong does not look like a bug: the arc still runs, it just no
        // longer reaches the height the caller asked for, and the parameter quietly becomes a
        // number with no unit.
        NodeModel height = add(model, GetVariableEditorNodes.GetFloat.class, -700, 180);
        GraphAuthoring.setOption(height, "var", HEIGHT);
        NodeModel scaled = add(model, ExprEditorNodes.Mul.class, -540, 180);
        GraphAuthoring.wire(model, height, "out", scaled, "a");
        GraphAuthoring.setInputConstant(scaled, "b", 8f);
        NodeModel spread = add(model, ExprEditorNodes.Sub.class, -540, 300);
        GraphAuthoring.setInputConstant(spread, "a", 2f);
        GraphAuthoring.wire(model, hangVar, "out", spread, "b");
        NodeModel denominator = add(model, ExprEditorNodes.Mul.class, -400, 300);
        GraphAuthoring.wire(model, duration, "out", denominator, "a");
        GraphAuthoring.wire(model, spread, "out", denominator, "b");
        NodeModel peak = add(model, ExprEditorNodes.Div.class, -260, 220);
        GraphAuthoring.wire(model, scaled, "out", peak, "a");
        GraphAuthoring.wire(model, denominator, "out", peak, "b");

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
        // ---- into the air as it starts, as Unreal's JumpTo does (BasicLayeredMoves.cpp:299):
        // walking puts a body that rose less than its floor sweep back on the floor after every
        // move, so an arc that begins on the ground would never leave it. Unreal's asks for the
        // mover's configured air mode; a graph names one, and falling is the stock air mode ----
        GraphAuthoring.setOption(proposal, "mode", MovementModes.FALLING);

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
