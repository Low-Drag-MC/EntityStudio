package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputCodecs;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.script.EsMontageNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterEqualNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.flow.SelectNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AbsNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector2f;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DODGE_B;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DODGE_F;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DODGE_L;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DODGE_R;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>WASD, space and shift, and nothing else.</b>
 *
 * <pre>
 * W A S D      move, relative to the camera — and, inside a CancelWindow, cut short whatever
 *              montage is playing, which is how a dodge is walked out of
 * mouse        turn the camera — and with it the body, because the leash is 0
 * space        jump. A flag and no animation: this character has no take-off clip, so the
 *              locomotion blend space keeps playing while it is in the air
 * shift        dodge, in whichever of the four directions is being held; standing still, backwards
 * </pre>
 *
 * <h2>⚠️ Shift, and there is no fight with vanilla over it</h2>
 *
 * <p>{@link InputExample} explicitly chose V over shift for its roll, because "a tap on shift
 * crouched for a tick and a hold went on sneaking, and a roll that also ducks is two things on one
 * key". That is a fact about a context that <b>binds {@link BuiltinInputs#SNEAK}</b>, and this one
 * does not: the built-in bindings are copied and everything that is not {@link BuiltinInputs#MOVE}
 * is dropped. Nothing sets the sneak flag, so the mover's stance is never {@code CROUCHING}, and
 * {@code LocalPlayerMixin} makes {@code isShiftKeyDown()} the <b>mover's</b> answer rather than the
 * key's — so vanilla does not crouch either. The key is genuinely free, with nothing suppressed to
 * free it.
 *
 * <p>Which is also why there is no jump, no sprint and no creative-flight toggle: they are bindings
 * that were not copied, rather than behaviour that was turned off. A character has the verbs its
 * context names.
 *
 * <h2>⚠️ Third person only</h2>
 *
 * <p>{@link PerspectiveFilter#THIRD_PERSON}, the whole context — movement included, which is
 * <b>not</b> what {@link SwordInputExample} does (it keeps movement live in both and filters only
 * the combat keys). The reason to do it here is that in first person Minecraft draws no local
 * player, so {@code ESMountRenderer} never calls {@code noteDrawn()} for the driver's own tree and
 * the default {@code FrameVisibility.WHEN_DRAWN} leaves its pose alone: a four-way blend space and
 * four dodge animations are, from inside the character's own head, invisible. A context that is
 * live only where its character can be seen says that in one field.
 *
 * <p>⚠️ <b>The cost, stated because an example should state it:</b> in first person this prefab
 * contributes no movement at all, and the body stands still while vanilla's own keys do nothing
 * either — the mover owns the body whether or not anything is steering it. Press F5.
 *
 * <h2>The graph</h2>
 *
 * <pre>
 * [Move].Triggered  ─► Branch(Montage In Window "CancelWindow"?)
 *        yes ─► Stop Montage(blendOut 0.08) ─┐
 *        no  ─────────────────────────────────┴─► Set Move Input(value)
 * [Jump].Triggered  ─► Set Flag(JUMP)
 * [Look].Triggered  ─► Add Control Rotation(value)
 * [Dodge].Started   ─► Branch(any montage playing?)
 *        no ─► Play Montage(Dodge, startingSection = pick) ─► Call Server RPC "dodge"{key, section}
 *
 * pick = moving ? (|forward| &gt;= |strafe| ? (forward &gt; 0 ? "F" : "B")
 *                                        : (strafe  &gt; 0 ? "L" : "R"))
 *               : "B"
 *
 * Server RPC "dodge"{key, section} ─► Play Montage(Dodge, section, predictionKey = key)
 * </pre>
 *
 * <p><b>The section is chosen from the Move action's own value</b>, not from the body's velocity:
 * the player's intent is what a dodge should follow, and it exists on the frame the key goes down
 * while the velocity is still whatever the last tick left. {@code X} is forward and {@code Y} is
 * strafe ({@code Set Move Input}'s own convention), and {@code +Y} is <b>left</b> — the four
 * movement keys are bound so that A swizzles a positive X onto Y and D negates first, which is
 * {@code Orientation}'s "+X is left" arriving on the strafe axis.
 */
public final class WitheredInputExample {

    private WitheredInputExample() {
    }

    /** What {@link #build} produced. */
    public record Built(String contextRef, String scriptRef, String dodgeActionRef) {
    }

    /**
     * The dodge key: vanilla's own sneak mapping rather than a raw {@code key.keyboard.left.shift},
     * so a player who rebound sneak in the options screen dodges with the key they chose. Reading it
     * costs nothing here precisely because nothing else in this context wants it.
     */
    public static final String DODGE_KEY = "key.sneak";

    public static final String RPC_DODGE = "dodge";
    static final String KEY = "key";
    static final String SECTION = "section";

    /**
     * How far the stick has to be pushed for the dodge to follow it rather than going backwards.
     *
     * <p>The same number {@link SwordInputExample} uses, and for the same reason: a key that was
     * released in the same frame leaves a value near zero, and a dodge that picked a direction out
     * of that noise would roll sideways for no visible reason.
     */
    static final float MOVING_THRESHOLD = 0.1f;

    /**
     * How long a <b>cancelled</b> montage takes to go away — not the montage's authored blend-out.
     *
     * <p>⚠️ Short on purpose, and it is half the answer to the pause at the end of a dodge: a
     * montage's own blend-out is what it wears when it <i>finishes</i>, and it is still playing
     * throughout — pose, root motion and all. Cancelling with it makes walking out of a dodge look
     * like the dodge still happening for another three ticks. Unreal draws the same line:
     * {@code Montage_Stop} takes the blend-out as an argument rather than reading the asset's.
     */
    static final float CANCEL_BLEND_OUT = 0.08f;

    public static Built build(String name, String dodgeMontageRef) {
        String dodge = writeAsset(InputActionResource.INSTANCE, name + "Dodge",
                new InputActionDef().valueType(InputValueType.BOOL));
        String context = writeAsset(InputContextResource.INSTANCE, name + "Controls", controls(dodge));
        String script = writeAsset(ScriptResource.INSTANCE, name + "Input",
                buildScript(dodge, dodgeMontageRef));
        return new Built(context, script, dodge);
    }

    /**
     * The built-in movement keys, the mouse, and shift.
     *
     * <p>⚠️ <b>Subtractive rather than written from scratch</b>, and that is the point: the four
     * movement bindings carry modifier chains whose <i>order</i> matters (negate before swizzle, or D
     * comes out identical to A — {@code BuiltinInputs.defaultControls}), and re-deriving them here
     * would be copying a trap. Taking the built-in set and dropping the verbs this character does not
     * have leaves one line that says exactly what the difference is.
     */
    private static InputContextDef controls(String dodge) {
        // a copy, because a built-in is shared and read-only — see BuiltinInputs
        InputContextDef context = InputCodecs.readContext(InputCodecs.writeContext(
                BuiltinInputs.context(BuiltinInputs.DEFAULT_CONTROLS)));
        // ⚠️ MOVE and JUMP, and deliberately not TOGGLE_FLY — which the built-in set also binds to
        // the space bar, so keeping "everything on key.jump" would give this character creative
        // flight on a double tap that nobody asked for.
        context.bindings().removeIf(binding -> !BuiltinInputs.MOVE.equals(binding.actionId())
                && !BuiltinInputs.JUMP.equals(binding.actionId()));
        context.perspective(PerspectiveFilter.THIRD_PERSON);

        // the mouse: what it ASKED FOR, before anything turned anybody — see InputExample.controls
        // for why this and not view.turned_yaw
        context.bind(new InputBinding(KeySpec.axis(KeyCatalogue.MOUSE_X),
                new InputMappingDef(BuiltinInputs.LOOK)));
        context.bind(new InputBinding(KeySpec.axis(KeyCatalogue.MOUSE_Y),
                new InputMappingDef(BuiltinInputs.LOOK).modifier(InputExample.swizzleForLook())));
        // ⚠️ No chord on the dodge, unlike InputExample's roll: a dodge standing still is a move of
        // its own here (the back-hop), so the key has to mean something on its own.
        context.bind(new InputBinding(KeySpec.vanilla(DODGE_KEY), new InputMappingDef(dodge)));
        return context;
    }

    private static CompoundTag buildScript(String dodge, String dodgeMontage) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel move = InputExample.event(model, BuiltinInputs.MOVE, 0);
        NodeModel setMove = addNode(model, EsInputNodes.SetMoveInput.class, new Vector2f(880, 0));
        // one wire: the action is Axis2D and the pin takes the pair — X forward, Y strafe
        wire(model, move, "value", setMove, "move");

        // ⚠️⚠️ <b>Asking to move inside a CancelWindow stops what is playing.</b> This is the whole
        // of "the dodge has a pause at the end before I can move again": a dodge is travel and then
        // the body standing back up, and without this the standing up has to finish and then fade
        // before a held direction does anything. The montage says which part of itself it is willing
        // to be cut out of (WitheredExample.writeDodgeMontage); this says what does the cutting.
        NodeModel cancelable = addNode(model, EsMontageNodes.MontageInWindow.class,
                new Vector2f(320, 260));
        setOption(cancelable, "window", CharacterExample.CANCEL_WINDOW);
        NodeModel recovering = addNode(model, BranchNode.class, new Vector2f(560, 0));
        wire(model, move, "triggered", recovering, "in");
        wire(model, cancelable, "open", recovering, "cond");
        NodeModel cut = InputExample.montageNode(model, EsMontageNodes.StopMontage.class, "", 560, 120);
        // ⚠️ An explicit SHORT blend-out, not the montage's own (−1). Fading over the dodge's
        // authored 0.15 s keeps playing the dodge — pose and root motion — for three more ticks
        // after the player asked to walk out of it, which is the same pause wearing a different hat.
        setInputConstant(cut, "blendOut", CANCEL_BLEND_OUT);
        wire(model, recovering, "trueExec", cut, "trigger");
        // both ways reach the same statement: the request to move is made either way, and the cut is
        // only about what happened to be playing while it was made
        wire(model, cut, "next", setMove, "trigger");
        wire(model, recovering, "falseExec", setMove, "trigger");

        // Jump: a flag, and nothing else. This character has no jump clip and wants none — the
        // locomotion blend space keeps playing while it is in the air, which is honest and is what
        // a body with no take-off animation should look like.
        InputExample.flagEvent(model, BuiltinInputs.JUMP, "JUMP", 420);

        NodeModel look = InputExample.event(model, BuiltinInputs.LOOK, 600);
        NodeModel turn = addNode(model, EsInputNodes.AddControlRotation.class, new Vector2f(320, 600));
        wire(model, look, "triggered", turn, "trigger");
        wire(model, look, "value", turn, "look");

        dodgeBlock(model, dodge, dodgeMontage, 820);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static void dodgeBlock(CustomGraphModelImpl model, String action, String montage, float y) {
        NodeModel pressed = InputExample.event(model, action, y);
        // "not while something is playing" — any montage, asked where the press happens. There is
        // only one montage on this character today; the gate is here because the rule belongs to the
        // press rather than to the montage, and the second one will want the same answer.
        NodeModel busy = InputExample.montageNode(model, EsMontageNodes.MontageIsPlaying.class, "",
                160, y + 180);
        NodeModel gate = addNode(model, BranchNode.class, new Vector2f(560, y));
        wire(model, pressed, "started", gate, "in");
        wire(model, busy, "playing", gate, "cond");

        NodeModel section = pickSection(model, y + 320);
        NodeModel predict = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montage,
                820, y);
        wire(model, section, "out", predict, "startingSection");
        wire(model, gate, "falseExec", predict, "trigger");

        // the server. Declared before it is called: a call node mirrors the entry's pins, so the
        // entry has to exist first (see SwordInputExample.declareRpcs).
        NodeModel request = addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, y + 900));
        setOption(request, "name", RPC_DODGE);
        InputExample.declare(request,
                new EventParams.Param(KEY, TypeHandles.INT),
                new EventParams.Param(SECTION, TypeHandles.STRING));
        NodeModel ask = addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(1360, y));
        setOption(ask, "name", RPC_DODGE);
        wire(model, predict, "next", ask, "trigger");
        // the key the client predicted under: the replication layer confirms the prediction by it,
        // which is what stops the server's own copy playing the dodge a second time
        wire(model, predict, "key", ask, EventParams.portId(0));
        wire(model, section, "out", ask, EventParams.portId(1));

        NodeModel serve = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montage,
                620, y + 900);
        wire(model, request, "next", serve, "trigger");
        wire(model, request, EventParams.portId(0), serve, "predictionKey");
        wire(model, request, EventParams.portId(1), serve, "startingSection");
    }

    /**
     * <b>Which of the four dodges the held direction means</b>, as four {@code Select}s over the Move
     * action's own value.
     *
     * <p>⚠️ {@code Select} is pure data — <i>both</i> branches are evaluated whatever the condition
     * — which is exactly right for choosing a string and would be wrong for choosing an action. The
     * comparisons below are the whole of the decision, and the last one is the standing case: with
     * nothing held the dodge goes backwards, which is the one direction a player who pressed dodge
     * without pressing anything else can be assumed to want.
     */
    private static NodeModel pickSection(CustomGraphModelImpl model, float y) {
        NodeModel value = addNode(model, EsInputNodes.GetActionValue.class, new Vector2f(-360, y));
        setOption(value, EsInputNodes.ACTION_OPTION, BuiltinInputs.MOVE);
        NodeModel split = addNode(model, VectorNodes.Break.class, new Vector2f(-140, y + 80));
        wire(model, value, "value", split, "in");

        NodeModel moving = addNode(model, GreaterThanNode.class, new Vector2f(-140, y - 60));
        wire(model, value, "magnitude", moving, "a");
        setInputConstant(moving, "b", MOVING_THRESHOLD);

        // |forward| vs |strafe|: whichever axis is being pushed harder decides which pair to pick
        // from. Greater-or-equal so that a perfect diagonal resolves forward/back rather than
        // depending on a float comparison nobody can see.
        NodeModel absForward = addNode(model, AbsNode.class, new Vector2f(80, y + 40));
        wire(model, split, "x", absForward, "in");
        NodeModel absStrafe = addNode(model, AbsNode.class, new Vector2f(80, y + 120));
        wire(model, split, "y", absStrafe, "in");
        NodeModel frontBack = addNode(model, GreaterEqualNode.class, new Vector2f(280, y + 80));
        wire(model, absForward, "out", frontBack, "a");
        wire(model, absStrafe, "out", frontBack, "b");

        NodeModel forward = addNode(model, GreaterThanNode.class, new Vector2f(280, y + 200));
        wire(model, split, "x", forward, "a");
        setInputConstant(forward, "b", 0f);
        NodeModel left = addNode(model, GreaterThanNode.class, new Vector2f(280, y + 300));
        wire(model, split, "y", left, "a");
        setInputConstant(left, "b", 0f);

        NodeModel axis = stringSelect(model, forward, DODGE_F, DODGE_B, 520, y + 200);
        NodeModel side = stringSelect(model, left, DODGE_L, DODGE_R, 520, y + 300);
        NodeModel held = stringSelect(model, frontBack, null, null, 700, y + 80);
        wire(model, axis, "out", held, "ifTrue");
        wire(model, side, "out", held, "ifFalse");
        NodeModel chosen = stringSelect(model, moving, null, DODGE_B, 880, y);
        wire(model, held, "out", chosen, "ifTrue");
        return chosen;
    }

    /**
     * A {@code Select} over strings, with either branch given as a constant or left for a wire.
     *
     * <p>⚠️ The {@code type} option is set before anything touches {@code ifTrue} / {@code ifFalse}:
     * those two pins and the output are <b>defined from it</b>, so a constant written first would go
     * onto a pin of the wrong type — or onto no pin at all.
     */
    private static NodeModel stringSelect(CustomGraphModelImpl model, NodeModel cond,
                                          String ifTrue, String ifFalse, float x, float y) {
        NodeModel node = addNode(model, SelectNode.class, new Vector2f(x, y));
        setOption(node, "type", TypeHandles.STRING.getIdentification());
        wire(model, cond, "out", node, "cond");
        if (ifTrue != null) {
            setInputConstant(node, "ifTrue", ifTrue);
        }
        if (ifFalse != null) {
            setInputConstant(node, "ifFalse", ifFalse);
        }
        return node;
    }
}
