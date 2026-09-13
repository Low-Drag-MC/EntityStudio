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
import com.lowdragmc.entitystudio.runtime.script.EsAnimVariableNodes;
import com.lowdragmc.entitystudio.runtime.script.EsMontageNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterEqualNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.LessThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.ParseNumberNode;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.ToIntNode;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.ToStringNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.PrintNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.flow.SelectNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.AndNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.NotNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MaxNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.SubtractNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.nbt.NbtCreateNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.nbt.NbtGetNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.nbt.NbtSetNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.nbt.NbtValueType;
import com.lowdragmc.kilagraph.blueprint.nodes.string.TrimNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DAMAGE_WINDOW;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.ARMED;
import static com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.COMBO_WINDOW;
import static com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.DODGE_B;
import static com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.DODGE_F;
import static com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.FINISHER_SECTION;
import static com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.HEAVY_SECTION;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.port;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>What the keys mean on a character with a sword</b> — {@link InputExample}'s shape, with the
 * one bit of state a blade adds.
 *
 * <h2>The keys</h2>
 * <pre>
 * R            draw the blade, or sheathe it
 * left mouse   light attack; pressed again inside a stage's {@code ComboWindow}, the next stage —
 *              and a press up to 0.2 s EARLY is remembered until the window opens
 * right mouse  heavy attack; inside the first light stage's window, the finisher; inside the
 *              HEAVY's own window, the finisher is QUEUED so the heavy plays its recovery out
 * V            dodge — forward while moving, a back-flip standing still
 * everything else: the built-in controls (WASD, space, shift, ctrl, the mouse)
 * </pre>
 *
 * <h2>The two ways a chain continues, both on purpose</h2>
 *
 * <p>The light chain <b>cancels</b>: {@code Montage Jump To Section} inside the window cuts the
 * stage's recovery and the next one starts at once — responsive, and what an action game's light
 * attacks feel like. The heavy <b>queues</b>: {@code Montage Set Next Section} inside its window
 * leaves the heavy to play out and the finisher picks up at the section boundary, where the author
 * matched the two poses — committed, and Unreal's own documented idiom
 * ({@code AnimInstance.h:669-677}, "relink next section"). Queueing also cancels the automatic
 * blend-out, because the montage re-reads the link every sub-step (doc 24 §4.16).
 *
 * <p><b>Sheathed, every combat key draws the blade first.</b> The attack and dodge clips are all
 * authored with the sword in hand; played over a sheathed body the blade would appear in the hand
 * from nowhere. So a combat key on a sheathed body does what a player would do first, and the next
 * press attacks. Nothing interrupts a montage that is playing except a combo continuation.
 *
 * <h2>The graph, in the same shape as {@link InputExample}</h2>
 * <pre>
 * [R].Started ─► Branch(any montage playing?) ─no─► Branch(Armed?)
 *        yes ─► Play Montage(Sheathe) ─► Set Anim Variable(Armed = false) ─► Call Server RPC "sheathe"{key}
 *        no  ─► Play Montage(Draw)    ─► Set Anim Variable(Armed = true)  ─► Call Server RPC "draw"{key}
 *
 * [LMB].Started ─► Branch(any montage playing?)
 *        no  ─► Branch(Armed?) ─yes─► Play Montage(Light, section 1) ─► RPC "light"{key, section:"1", jump:false}
 *                              ─no──► (draw, as above)
 *        yes ─► Branch(Light playing AND ComboWindow AND stage &lt; last)
 *               ─yes─► [advance the chain]
 *               ─no──► attackBuffer = 0.2      (the press was too early, or something else is playing)
 *
 * [advance the chain] = Montage Jump To Section(Light, stage + 1) ─► ComboWindow = false
 *                       ─► RPC "light"{section, jump:true}
 *
 * [RMB].Started ─► the same, with Heavy; inside the first light stage's window, Play Montage(Heavy, "Finisher");
 *                  inside the HEAVY's own window, Montage Set Next Section(Heavy → Finisher) ─► RPC "heavy_next"
 * [V].Started   ─► the same, with Dodge and the section picked by whether Move is held: "F" or "B"
 *
 * Server RPC "draw"/"sheathe" ─► Play Montage(…, predictionKey = key) ─► Set Anim Variable(Armed)
 * Server RPC "light"{jump?}   ─► jump ? Montage Jump To Section : Play Montage(section, key)
 * Server RPC "heavy"/"dodge"  ─► Play Montage(section, key)
 * Server RPC "heavy_next"     ─► Montage Set Next Section(Heavy → section)   (no key: nothing was started)
 *
 * On Montage Notify Begin("ComboWindow") ─► ComboWindow = true
 *        └─► Branch(Is Locally Controlled) ─yes─► Branch(attackBuffer &gt; 0 AND Light playing AND stage &lt; last)
 *                                                 ─yes─► attackBuffer = 0 ─► [advance the chain]
 * On Montage Notify End("ComboWindow") ─► ComboWindow = false
 * On Montage Section Changed(Light), On Montage Ended ─► ComboWindow = false
 * On Montage Notify Begin("DamageWindow") ─► Switch Has Authority ─authority─► Print
 * Tick ─► attackBuffer = max(0, attackBuffer − dt)
 * </pre>
 *
 * <p><b>The stage is the montage's section, not a counter.</b> The next stage's name is the
 * current section's number plus one ({@code Get Montage Position → Parse Number → + 1 → To Int →
 * To String}), so the script keeps nothing that could drift from what is actually playing, and a
 * proxy or the server, which never run the key handlers, know the stage the same way.
 *
 * <p><b>Armed lives in the animation blueprint</b> ({@code Set Anim Variable}) — see
 * {@link SwordCharacterExample} for why: it is replicated with the blueprint's component, arrives
 * whole for a late joiner, and is what the pose graph switches on. The owning client writes it as
 * it predicts the montage; the server writes it as it serves the request.
 */
public final class SwordInputExample {

    private SwordInputExample() {
    }

    /**
     * The montages the script plays, from {@link SwordCharacterExample#install}.
     *
     * @param lightName      the light chain's montage <b>name</b> — what a montage entry node's
     *                       filter compares against; the refs above are what the play nodes take
     * @param finisherWindow seconds into the first light stage from which the finisher may start
     */
    public record Montages(String draw, String sheathe, String light, String lightName, int lightStages,
                           @Nullable String heavy, boolean finisher, float finisherWindow, String dodge) {
    }

    /** What {@link #build} produced. */
    public record Built(String contextRef, String scriptRef, String drawActionRef, String attackActionRef,
                        @Nullable String heavyActionRef, String dodgeActionRef) {
    }

    public static final String DRAW_KEY = "key.keyboard.r";
    public static final String ATTACK_KEY = "key.mouse.left";
    public static final String HEAVY_KEY = "key.mouse.right";
    public static final String DODGE_KEY = "key.keyboard.v";

    public static final String RPC_DRAW = "draw";
    public static final String RPC_SHEATHE = "sheathe";
    public static final String RPC_LIGHT = "light";
    public static final String RPC_HEAVY = "heavy";
    /** The heavy's finisher <b>queued</b> on the montage already playing, rather than played anew. */
    public static final String RPC_HEAVY_NEXT = "heavy_next";
    public static final String RPC_DODGE = "dodge";
    static final String KEY = "key";
    static final String SECTION = "section";
    static final String JUMP = "jump";

    /**
     * Whether the montage that is playing is inside a {@code ComboWindow} — the light chain's stages
     * and the heavy both have one, and both read and write this one variable.
     *
     * <p>⚠️ One variable for both is only sound because <b>every</b> way a montage can stop closes
     * it: the window's own End, a section change, and {@code On Montage Ended} with no filter at all.
     * Give that last entry a filter and a light stage's leftover window would let the next right
     * click queue the finisher onto a heavy that is not playing.
     */
    public static final String COMBO_WINDOW_VAR = "comboWindow";
    /**
     * <b>How long a press that could not be used is remembered</b> — seconds counted down on Tick.
     *
     * <p>⚠️ A player presses <i>before</i> the window opens: they are watching the swing, not the
     * notify. Without this the press is simply dropped and the chain stops, which reads as "the game
     * missed my input" — the single most common complaint about a combo that has no buffer.
     *
     * <p>⚠️ There is nothing to reuse here: Unreal's Enhanced Input has <b>no</b> buffer of any kind
     * (its triggers all judge the current frame's shape), and GAS's only equivalent is one bit with
     * no timestamp. A buffer is the game's to write, and this is the game — so it lives in the
     * script, not in the input layer (doc 24 §4.17).
     */
    public static final String ATTACK_BUFFER_VAR = "attackBuffer";
    public static final float ATTACK_BUFFER_SECONDS = 0.2f;
    /** Move's magnitude above which a dodge is forward rather than a back-flip. */
    static final float MOVING_THRESHOLD = 0.1f;

    public static Built build(String name, Montages montages) {
        String draw = action(name + "Draw");
        String attack = action(name + "Attack");
        String heavy = montages.heavy() == null ? null : action(name + "Heavy");
        String dodge = action(name + "Dodge");
        String context = writeAsset(InputContextResource.INSTANCE, name + "Controls",
                controls(draw, attack, heavy, dodge));
        String script = writeAsset(ScriptResource.INSTANCE, name + "Input",
                buildScript(draw, attack, heavy, dodge, montages));
        return new Built(context, script, draw, attack, heavy, dodge);
    }

    private static String action(String name) {
        return writeAsset(InputActionResource.INSTANCE, name, new InputActionDef().valueType(InputValueType.BOOL));
    }

    /** The built-in bindings, plus the four combat keys, plus the mouse — see {@link InputExample#controls}. */
    private static InputContextDef controls(String draw, String attack, @Nullable String heavy, String dodge) {
        InputContextDef context = InputCodecs.readContext(InputCodecs.writeContext(
                BuiltinInputs.context(BuiltinInputs.DEFAULT_CONTROLS)));
        // plain presses: the graph listens to Started, which a key raises once per press
        context.bind(new InputBinding(KeySpec.raw(DRAW_KEY), new InputMappingDef(draw)));
        context.bind(new InputBinding(KeySpec.raw(ATTACK_KEY), new InputMappingDef(attack)));
        if (heavy != null) {
            context.bind(new InputBinding(KeySpec.raw(HEAVY_KEY), new InputMappingDef(heavy)));
        }
        // V alone: unlike InputExample's roll, a standing dodge is a move of its own here
        context.bind(new InputBinding(KeySpec.raw(DODGE_KEY), new InputMappingDef(dodge)));
        context.bind(new InputBinding(KeySpec.axis(KeyCatalogue.MOUSE_X), new InputMappingDef(BuiltinInputs.LOOK)));
        context.bind(new InputBinding(KeySpec.axis(KeyCatalogue.MOUSE_Y),
                new InputMappingDef(BuiltinInputs.LOOK).modifier(InputExample.swizzleForLook())));
        return context;
    }

    // ---- the script ----

    /** The pure readers the combat blocks share: is a light stage playing, where the playhead is, and which stage. */
    private record LightState(NodeModel playing, NodeModel position, NodeModel stage) {
    }

    private static CompoundTag buildScript(String draw, String attack, @Nullable String heavy, String dodge,
                                           Montages montages) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        // the built-in controls, wired as InputExample wires them
        NodeModel move = InputExample.event(model, BuiltinInputs.MOVE, 0);
        NodeModel setMove = addNode(model, EsInputNodes.SetMoveInput.class, new Vector2f(320, 0));
        wire(model, move, "triggered", setMove, "trigger");
        wire(model, move, "value", setMove, "move");
        InputExample.flagEvent(model, BuiltinInputs.JUMP, "JUMP", 180);
        InputExample.flagEvent(model, BuiltinInputs.SPRINT, "SPRINT", 360);
        NodeModel sneak = InputExample.event(model, BuiltinInputs.SNEAK, 540);
        NodeModel setSneak = InputExample.flagNode(model, "SNEAK", 320, 540);
        NodeModel setDescend = InputExample.flagNode(model, "DESCEND", 500, 540);
        wire(model, sneak, "triggered", setSneak, "trigger");
        wire(model, setSneak, "next", setDescend, "trigger");
        NodeModel look = InputExample.event(model, BuiltinInputs.LOOK, 720);
        NodeModel turn = addNode(model, EsInputNodes.AddControlRotation.class, new Vector2f(320, 720));
        wire(model, look, "triggered", turn, "trigger");
        wire(model, look, "value", turn, "look");

        var window = (VariableDeclarationModelBase) model.createVariable(COMBO_WINDOW_VAR, Boolean.class, false,
                VariableKind.LOCAL);
        var buffer = (VariableDeclarationModelBase) model.createVariable(ATTACK_BUFFER_VAR, Float.class, 0f,
                VariableKind.LOCAL);

        NodeModel anyPlaying = InputExample.montageNode(model, EsMontageNodes.MontageIsPlaying.class, "", -320, 1000);
        NodeModel armed = animVar(model, -320, 1080);
        LightState light = lightState(model, montages, -320, 1160);

        float y = 1100;
        drawBlock(model, draw, montages, anyPlaying, armed, y);
        y += 700;
        attackBlock(model, attack, montages, anyPlaying, armed, light, window, buffer, y);
        y += 1200;
        if (heavy != null) {
            heavyBlock(model, heavy, montages, anyPlaying, armed, light, window, y);
            y += 1200;
        }
        dodgeBlock(model, dodge, montages, anyPlaying, armed, y);
        y += 700;
        serverBlock(model, montages, y);
        y += 1400;
        notifyBlock(model, montages, light, window, buffer, y);
        y += 1400;
        bufferBlock(model, buffer, y);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the four keys ----

    private static void drawBlock(CustomGraphModelImpl model, String action, Montages montages,
                                  NodeModel anyPlaying, NodeModel armed, float y) {
        NodeModel pressed = InputExample.event(model, action, y);
        NodeModel busy = branch(model, pressed, "started", anyPlaying, "playing", 320, y);
        NodeModel isArmed = branch(model, busy, "falseExec", armed, "value", 560, y);
        sheatheChain(model, isArmed, "trueExec", montages, 820, y);
        drawChain(model, isArmed, "falseExec", montages, 820, y + 260);
    }

    private static void attackBlock(CustomGraphModelImpl model, String action, Montages montages,
                                    NodeModel anyPlaying, NodeModel armed, LightState light,
                                    VariableDeclarationModelBase window,
                                    VariableDeclarationModelBase buffer, float y) {
        NodeModel pressed = InputExample.event(model, action, y);
        NodeModel busy = branch(model, pressed, "started", anyPlaying, "playing", 320, y);
        // nothing playing: the first stage, or the draw
        NodeModel isArmed = branch(model, busy, "falseExec", armed, "value", 560, y);
        NodeModel first = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montages.light(), 820, y);
        setInputConstant(first, "startingSection", "1");
        wire(model, isArmed, "trueExec", first, "trigger");
        NodeModel args = lightArgs(model, first, null, "1", false, 820, y + 180);
        callServer(model, first, "next", RPC_LIGHT, args, 1360, y);
        drawChain(model, isArmed, "falseExec", montages, 820, y + 380);

        // something playing: the next stage, when this is a light stage inside its window
        float cy = y + 640;
        var inWindow = model.createVariableNode(window, new Vector2f(-320, cy + 80), null, null);
        NodeModel chainable = addNode(model, AndNode.class, new Vector2f(0, cy + 80));
        wire(model, light.playing(), "playing", chainable, "in1");
        model.createWire(port(chainable, "in2", true), inWindow.getOutputPort());
        NodeModel notLast = addNode(model, LessThanNode.class, new Vector2f(0, cy + 180));
        wire(model, light.stage(), "out", notLast, "a");
        setInputConstant(notLast, "b", (float) montages.lightStages());
        NodeModel canAdvance = addNode(model, AndNode.class, new Vector2f(240, cy + 80));
        wire(model, chainable, "out", canAdvance, "in1");
        wire(model, notLast, "out", canAdvance, "in2");
        NodeModel advance = branch(model, busy, "trueExec", canAdvance, "out", 560, cy);

        advanceLightChain(model, montages, light, window, advance, "trueExec", 820, cy);

        // ⚠️ And a press that could NOT be used is remembered rather than dropped: too early for the
        // window, or during the dodge that led into this. The window's own Begin spends it — see
        // notifyBlock. This is the whole of the input buffer (doc 24 §4.17).
        setBuffer(model, advance, "falseExec", ATTACK_BUFFER_SECONDS, 820, cy + 500);
    }

    /**
     * <b>Into the next light stage, now</b> — {@code Montage Jump To Section} inside the window, the
     * stage's recovery cut short, then the same request to the server.
     *
     * <p>Shared by the two ways a chain continues: the press that lands inside the window, and the
     * window that opens on a press already buffered. One subgraph, so the two cannot drift — the
     * second one is the whole reason a press slightly too early still reads as a combo.
     */
    private static void advanceLightChain(CustomGraphModelImpl model, Montages montages, LightState light,
                                          VariableDeclarationModelBase window, NodeModel from, String port,
                                          float x, float y) {
        // the next stage's name: the current section's number, plus one
        NodeModel plusOne = addNode(model, AddNode.class, new Vector2f(x - 580, y + 280));
        wire(model, light.stage(), "out", plusOne, "in1");
        setInputConstant(plusOne, "in2", 1f);
        NodeModel whole = addNode(model, ToIntNode.class, new Vector2f(x - 380, y + 280));
        wire(model, plusOne, "out", whole, "in");
        NodeModel nextName = addNode(model, ToStringNode.class, new Vector2f(x - 180, y + 280));
        wire(model, whole, "out", nextName, "in");

        NodeModel jump = InputExample.montageNode(model, EsMontageNodes.MontageJumpToSection.class,
                montages.light(), x, y);
        wire(model, nextName, "out", jump, "section");
        wire(model, from, port, jump, "trigger");
        NodeModel closed = setWindow(model, jump, "next", window, false, x + 280, y);
        NodeModel jumpArgs = lightArgs(model, null, nextName, null, true, x + 280, y + 180);
        callServer(model, closed, "next", RPC_LIGHT, jumpArgs, x + 780, y);
    }

    /**
     * {@code attackBuffer = seconds}, appended to the chain.
     *
     * <p>⚠️ Through an {@code Add} of the number and zero: a {@code Set Variable}'s value port is
     * defined from the variable's own type and carries <b>no inline constant</b>, which is the same
     * reason {@link #setWindow} feeds it a {@code Not} of the opposite boolean.
     */
    private static NodeModel setBuffer(CustomGraphModelImpl model, NodeModel from, String port, float seconds,
                                       float x, float y) {
        NodeModel literal = addNode(model, AddNode.class, new Vector2f(x, y + 120));
        setInputConstant(literal, "in1", seconds);
        setInputConstant(literal, "in2", 0f);
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(x, y));
        setOption(set, "varName", ATTACK_BUFFER_VAR);
        wire(model, literal, "out", set, "value");
        wire(model, from, port, set, "trigger");
        return set;
    }

    /**
     * <b>The buffer runs down on its own</b>: {@code attackBuffer = max(0, attackBuffer − dt)} every
     * tick, which is the whole of its bookkeeping.
     *
     * <p>Counted down rather than compared against a clock: a script has the tick's own delta and no
     * notion of "now", and a countdown cannot go wrong when the transport is paused in the editor.
     */
    private static void bufferBlock(CustomGraphModelImpl model, VariableDeclarationModelBase buffer, float y) {
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, y));
        var left = model.createVariableNode(buffer, new Vector2f(0, y + 200), null, null);
        NodeModel spent = addNode(model, SubtractNode.class, new Vector2f(320, y + 200));
        model.createWire(port(spent, "a", true), left.getOutputPort());
        wire(model, tick, "deltaSeconds", spent, "b");
        NodeModel floored = addNode(model, MaxNode.class, new Vector2f(560, y + 200));
        wire(model, spent, "out", floored, "in1");
        setInputConstant(floored, "in2", 0f);
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(820, y));
        setOption(set, "varName", ATTACK_BUFFER_VAR);
        wire(model, floored, "out", set, "value");
        wire(model, tick, "next", set, "trigger");
    }

    private static void heavyBlock(CustomGraphModelImpl model, String action, Montages montages,
                                   NodeModel anyPlaying, NodeModel armed, LightState light,
                                   VariableDeclarationModelBase window, float y) {
        NodeModel pressed = InputExample.event(model, action, y);
        NodeModel busy = branch(model, pressed, "started", anyPlaying, "playing", 320, y);
        NodeModel isArmed = branch(model, busy, "falseExec", armed, "value", 560, y);
        NodeModel play = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montages.heavy(), 820, y);
        setInputConstant(play, "startingSection", HEAVY_SECTION);
        wire(model, isArmed, "trueExec", play, "trigger");
        callServer(model, play, "next", RPC_HEAVY, sectionArgs(model, play, null, HEAVY_SECTION, 820, y + 180), 1360, y);
        drawChain(model, isArmed, "falseExec", montages, 820, y + 380);
        if (!montages.finisher()) {
            return;
        }
        // the finisher: out of the first light stage, inside its window
        float cy = y + 640;
        var inWindow = model.createVariableNode(window, new Vector2f(-320, cy + 80), null, null);
        NodeModel chainable = addNode(model, AndNode.class, new Vector2f(0, cy + 80));
        wire(model, light.playing(), "playing", chainable, "in1");
        model.createWire(port(chainable, "in2", true), inWindow.getOutputPort());
        NodeModel firstStage = addNode(model, LessThanNode.class, new Vector2f(0, cy + 180));
        wire(model, light.stage(), "out", firstStage, "a");
        setInputConstant(firstStage, "b", 1.5f);
        // and far enough into it: the finisher's first frame matches the first stage later than
        // the next light stage's does, so the shared window is not enough on its own
        NodeModel farEnough = addNode(model, GreaterEqualNode.class, new Vector2f(0, cy + 280));
        wire(model, light.position(), "position", farEnough, "a");
        setInputConstant(farEnough, "b", montages.finisherWindow());
        NodeModel inFirst = addNode(model, AndNode.class, new Vector2f(240, cy + 180));
        wire(model, firstStage, "out", inFirst, "in1");
        wire(model, farEnough, "out", inFirst, "in2");
        NodeModel canFinish = addNode(model, AndNode.class, new Vector2f(240, cy + 80));
        wire(model, chainable, "out", canFinish, "in1");
        wire(model, inFirst, "out", canFinish, "in2");
        NodeModel finish = branch(model, busy, "trueExec", canFinish, "out", 560, cy);
        // a new play, which ends the light chain — Play Montage stops the group's other montages
        NodeModel finisher = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montages.heavy(), 820, cy);
        setInputConstant(finisher, "startingSection", FINISHER_SECTION);
        wire(model, finish, "trueExec", finisher, "trigger");
        NodeModel closed = setWindow(model, finisher, "next", window, false, 1100, cy);
        callServer(model, closed, "next", RPC_HEAVY,
                sectionArgs(model, finisher, null, FINISHER_SECTION, 1100, cy + 180), 1600, cy);

        // ---- and out of the HEAVY itself, by queueing the link rather than jumping (doc 24 §4.16)
        //
        // ⚠️ The other half of the light chain's idiom, deliberately shown beside it: the heavy
        // plays its recovery out and the finisher picks up at the section boundary, where the author
        // matched the two poses. Queueing also cancels the automatic blend-out — the montage re-reads
        // the link every sub-step — so the heavy that would have ended simply carries on.
        float qy = cy + 500;
        NodeModel heavyPlaying = InputExample.montageNode(model, EsMontageNodes.MontageIsPlaying.class,
                montages.heavy(), -320, qy + 80);
        var heavyWindow = model.createVariableNode(window, new Vector2f(-320, qy + 200), null, null);
        NodeModel canQueue = addNode(model, AndNode.class, new Vector2f(0, qy + 80));
        wire(model, heavyPlaying, "playing", canQueue, "in1");
        model.createWire(port(canQueue, "in2", true), heavyWindow.getOutputPort());
        NodeModel queue = branch(model, finish, "falseExec", canQueue, "out", 560, qy);
        NodeModel link = InputExample.montageNode(model, EsMontageNodes.MontageSetNextSection.class,
                montages.heavy(), 820, qy);
        setInputConstant(link, "from", HEAVY_SECTION);
        setInputConstant(link, "to", FINISHER_SECTION);
        wire(model, queue, "trueExec", link, "trigger");
        NodeModel shut = setWindow(model, link, "next", window, false, 1100, qy);
        callServer(model, shut, "next", RPC_HEAVY_NEXT,
                sectionArgs(model, null, null, FINISHER_SECTION, 1100, qy + 180), 1600, qy);
    }

    private static void dodgeBlock(CustomGraphModelImpl model, String action, Montages montages,
                                   NodeModel anyPlaying, NodeModel armed, float y) {
        NodeModel pressed = InputExample.event(model, action, y);
        NodeModel busy = branch(model, pressed, "started", anyPlaying, "playing", 320, y);
        NodeModel isArmed = branch(model, busy, "falseExec", armed, "value", 560, y);
        // forward while a direction is held, the back-flip standing still
        NodeModel moveValue = addNode(model, EsInputNodes.GetActionValue.class, new Vector2f(320, y + 200));
        setOption(moveValue, EsInputNodes.ACTION_OPTION, BuiltinInputs.MOVE);
        NodeModel moving = addNode(model, GreaterThanNode.class, new Vector2f(560, y + 200));
        wire(model, moveValue, "magnitude", moving, "a");
        setInputConstant(moving, "b", MOVING_THRESHOLD);
        NodeModel section = addNode(model, SelectNode.class, new Vector2f(560, y + 300));
        setOption(section, "type", TypeHandles.STRING.getIdentification());
        wire(model, moving, "out", section, "cond");
        setInputConstant(section, "ifTrue", DODGE_F);
        setInputConstant(section, "ifFalse", DODGE_B);
        NodeModel play = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montages.dodge(), 820, y);
        wire(model, section, "out", play, "startingSection");
        wire(model, isArmed, "trueExec", play, "trigger");
        callServer(model, play, "next", RPC_DODGE, sectionArgs(model, play, section, null, 820, y + 180), 1360, y);
        drawChain(model, isArmed, "falseExec", montages, 820, y + 400);
    }

    // ---- the server ----

    private static void serverBlock(CustomGraphModelImpl model, Montages montages, float y) {
        // draw / sheathe: play under the client's key, and record the state the client predicted
        NodeModel drawRequest = serverRpc(model, RPC_DRAW, 0, y);
        NodeModel drawKey = InputExample.readKey(model, drawRequest, 240, y + 150);
        NodeModel serveDraw = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montages.draw(), 620, y);
        wire(model, drawRequest, "next", serveDraw, "trigger");
        wire(model, drawKey, "out", serveDraw, "predictionKey");
        setArmed(model, whenPlayed(model, serveDraw, 920, y), "trueExec", true, 1160, y);

        y += 360;
        NodeModel sheatheRequest = serverRpc(model, RPC_SHEATHE, 0, y);
        NodeModel sheatheKey = InputExample.readKey(model, sheatheRequest, 240, y + 150);
        NodeModel serveSheathe = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montages.sheathe(), 620, y);
        wire(model, sheatheRequest, "next", serveSheathe, "trigger");
        wire(model, sheatheKey, "out", serveSheathe, "predictionKey");
        setArmed(model, whenPlayed(model, serveSheathe, 920, y), "trueExec", false, 1160, y);

        // light: a jump on the playing chain, or a fresh play from the named stage
        y += 300;
        NodeModel lightRequest = serverRpc(model, RPC_LIGHT, 0, y);
        NodeModel lightKey = InputExample.readKey(model, lightRequest, 240, y + 150);
        NodeModel lightSection = readArg(model, lightRequest, SECTION, NbtValueType.STRING, 240, y + 250);
        NodeModel lightJump = readArg(model, lightRequest, JUMP, NbtValueType.BOOL, 240, y + 350);
        NodeModel which = addNode(model, BranchNode.class, new Vector2f(500, y));
        wire(model, lightRequest, "next", which, "in");
        wire(model, lightJump, "out", which, "cond");
        NodeModel jump = InputExample.montageNode(model, EsMontageNodes.MontageJumpToSection.class, montages.light(), 760, y);
        wire(model, lightSection, "out", jump, "section");
        wire(model, which, "trueExec", jump, "trigger");
        NodeModel serveLight = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montages.light(), 760, y + 200);
        wire(model, lightSection, "out", serveLight, "startingSection");
        wire(model, lightKey, "out", serveLight, "predictionKey");
        wire(model, which, "falseExec", serveLight, "trigger");

        if (montages.heavy() != null) {
            y += 500;
            NodeModel heavyRequest = serverRpc(model, RPC_HEAVY, 0, y);
            NodeModel heavyKey = InputExample.readKey(model, heavyRequest, 240, y + 150);
            NodeModel heavySection = readArg(model, heavyRequest, SECTION, NbtValueType.STRING, 240, y + 250);
            NodeModel serveHeavy = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montages.heavy(), 620, y);
            wire(model, heavyRequest, "next", serveHeavy, "trigger");
            wire(model, heavyKey, "out", serveHeavy, "predictionKey");
            wire(model, heavySection, "out", serveHeavy, "startingSection");
            if (montages.finisher()) {
                // ⚠️ A queued link is not a play: the server relinks its own copy of the montage
                // that is already running, and the copy carries on into the finisher by itself —
                // there is no prediction key here because nothing new was started.
                y += 300;
                NodeModel nextRequest = serverRpc(model, RPC_HEAVY_NEXT, 0, y);
                NodeModel nextSection = readArg(model, nextRequest, SECTION, NbtValueType.STRING, 240, y + 250);
                NodeModel serveLink = InputExample.montageNode(model,
                        EsMontageNodes.MontageSetNextSection.class, montages.heavy(), 620, y);
                setInputConstant(serveLink, "from", HEAVY_SECTION);
                wire(model, nextSection, "out", serveLink, "to");
                wire(model, nextRequest, "next", serveLink, "trigger");
            }
        }

        y += 400;
        NodeModel dodgeRequest = serverRpc(model, RPC_DODGE, 0, y);
        NodeModel dodgeKey = InputExample.readKey(model, dodgeRequest, 240, y + 150);
        NodeModel dodgeSection = readArg(model, dodgeRequest, SECTION, NbtValueType.STRING, 240, y + 250);
        NodeModel serveDodge = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montages.dodge(), 620, y);
        wire(model, dodgeRequest, "next", serveDodge, "trigger");
        wire(model, dodgeKey, "out", serveDodge, "predictionKey");
        wire(model, dodgeSection, "out", serveDodge, "startingSection");
    }

    // ---- what the montages say back, on every copy ----

    private static void notifyBlock(CustomGraphModelImpl model, Montages montages, LightState light,
                                    VariableDeclarationModelBase window,
                                    VariableDeclarationModelBase buffer, float y) {
        NodeModel opened = addNode(model, EsMontageNodes.OnMontageNotifyBegin.class, new Vector2f(0, y));
        setOption(opened, "filter", COMBO_WINDOW);
        NodeModel isOpen = setWindow(model, opened, "next", window, true, 320, y);
        spendBuffer(model, montages, light, window, buffer, isOpen, y - 500);

        NodeModel closed = addNode(model, EsMontageNodes.OnMontageNotifyEnd.class, new Vector2f(0, y + 200));
        setOption(closed, "filter", COMBO_WINDOW);
        setWindow(model, closed, "next", window, false, 320, y + 200);

        // a jump leaves the window it was made in; the next stage opens its own.
        // The filter is the montage's asset reference — the identity replication and the Play
        // Montage pin already use. It used to have to be the montage's NAME, and putting the
        // reference here made the chain never run; MontageFilter reads both now, and this is the
        // one that cannot be broken by renaming the montage or by a second one called the same.
        NodeModel changed = addNode(model, EsMontageNodes.OnMontageSectionChanged.class, new Vector2f(0, y + 400));
        setOption(changed, "filter", montages.light());
        setWindow(model, changed, "next", window, false, 320, y + 400);

        NodeModel ended = addNode(model, EsMontageNodes.OnMontageEnded.class, new Vector2f(0, y + 600));
        setWindow(model, ended, "next", window, false, 320, y + 600);

        // the damage window: every copy hears it; the server is where a hit would be judged
        NodeModel damage = addNode(model, EsMontageNodes.OnMontageNotifyBegin.class, new Vector2f(0, y + 800));
        setOption(damage, "filter", DAMAGE_WINDOW);
        NodeModel side = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(320, y + 800));
        wire(model, damage, "next", side, "trigger");
        NodeModel judge = addNode(model, PrintNode.class, new Vector2f(620, y + 800));
        NodeModel text = addNode(model, TrimNode.class, new Vector2f(320, y + 960));
        setInputConstant(text, "in", "DamageWindow is open on the server: judge the hit here");
        wire(model, text, "out", judge, "value");
        wire(model, side, "authority", judge, "trigger");
    }

    // ---- pieces ----

    /** A branch entered from {@code from.port}, deciding on {@code cond.condPort}. */
    private static NodeModel branch(CustomGraphModelImpl model, NodeModel from, String port,
                                    NodeModel cond, String condPort, float x, float y) {
        NodeModel node = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, from, port, node, "in");
        wire(model, cond, condPort, node, "cond");
        return node;
    }

    /** {@code Get Anim Variable(Armed)} — a bool, read from the owner's blueprint. */
    private static NodeModel animVar(CustomGraphModelImpl model, float x, float y) {
        NodeModel node = addNode(model, EsAnimVariableNodes.GetAnimVariable.class, new Vector2f(x, y));
        setOption(node, EsAnimVariableNodes.VAR_OPTION, ARMED);
        setOption(node, EsAnimVariableNodes.TYPE_OPTION, EsAnimVariableNodes.VarKind.BOOL);
        return node;
    }

    /** {@code Set Anim Variable(Armed = value)}, appended to the chain. */
    private static NodeModel setArmed(CustomGraphModelImpl model, NodeModel from, String port, boolean value,
                                      float x, float y) {
        NodeModel node = addNode(model, EsAnimVariableNodes.SetAnimVariable.class, new Vector2f(x, y));
        setOption(node, EsAnimVariableNodes.VAR_OPTION, ARMED);
        setOption(node, EsAnimVariableNodes.TYPE_OPTION, EsAnimVariableNodes.VarKind.BOOL);
        setInputConstant(node, "value", value);
        wire(model, from, port, node, "trigger");
        return node;
    }

    /** Is the light chain playing, and which stage — {@code Parse Number} of the section's name. */
    private static LightState lightState(CustomGraphModelImpl model, Montages montages, float x, float y) {
        NodeModel playing = InputExample.montageNode(model, EsMontageNodes.MontageIsPlaying.class, montages.light(), x, y);
        NodeModel position = InputExample.montageNode(model, EsMontageNodes.GetMontagePosition.class, montages.light(), x, y + 80);
        NodeModel stage = addNode(model, ParseNumberNode.class, new Vector2f(x + 240, y + 80));
        wire(model, position, "section", stage, "in");
        return new LightState(playing, position, stage);
    }

    /**
     * {@code from.next} continued only when the play actually happened — {@code Play Montage}'s
     * {@code next} runs whether or not anything played, and a state flipped for a montage that was
     * not there would swap the locomotion set with nothing covering it.
     */
    private static NodeModel whenPlayed(CustomGraphModelImpl model, NodeModel play, float x, float y) {
        NodeModel played = addNode(model, GreaterThanNode.class, new Vector2f(x, y + 140));
        wire(model, play, "instanceId", played, "a");
        setInputConstant(played, "b", 0f);
        return branch(model, play, "next", played, "out", x, y);
    }

    /** Play the draw, note the state, tell the server — from a sheathed body. */
    private static void drawChain(CustomGraphModelImpl model, NodeModel from, String port, Montages montages,
                                  float x, float y) {
        NodeModel play = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montages.draw(), x, y);
        wire(model, from, port, play, "trigger");
        NodeModel played = whenPlayed(model, play, x + 300, y);
        NodeModel noted = setArmed(model, played, "trueExec", true, x + 540, y);
        callServer(model, noted, "next", RPC_DRAW, InputExample.keyTag(model, play, "key", x, y + 300), x + 800, y);
    }

    private static void sheatheChain(CustomGraphModelImpl model, NodeModel from, String port, Montages montages,
                                     float x, float y) {
        NodeModel play = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montages.sheathe(), x, y);
        wire(model, from, port, play, "trigger");
        NodeModel played = whenPlayed(model, play, x + 300, y);
        NodeModel noted = setArmed(model, played, "trueExec", false, x + 540, y);
        callServer(model, noted, "next", RPC_SHEATHE, InputExample.keyTag(model, play, "key", x, y + 300), x + 800, y);
    }

    private static NodeModel callServer(CustomGraphModelImpl model, NodeModel from, String port, String rpc,
                                        NodeModel args, float x, float y) {
        NodeModel ask = addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(x, y));
        setOption(ask, "name", rpc);
        wire(model, from, port, ask, "trigger");
        wire(model, args, "out", ask, "args");
        return ask;
    }

    private static NodeModel serverRpc(CustomGraphModelImpl model, String rpc, float x, float y) {
        NodeModel request = addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(x, y));
        setOption(request, "name", rpc);
        return request;
    }

    private static NodeModel readArg(CustomGraphModelImpl model, NodeModel rpc, String key, NbtValueType type,
                                     float x, float y) {
        NodeModel get = addNode(model, NbtGetNode.class, new Vector2f(x, y));
        setOption(get, "valueType", type);
        setInputConstant(get, "key", key);
        wire(model, rpc, "args", get, "tag");
        return get;
    }

    /** {@code {key, section}}: the key from the play (0 when there is none), the section from a wire or a constant. */
    private static NodeModel sectionArgs(CustomGraphModelImpl model, @Nullable NodeModel keyFrom,
                                         @Nullable NodeModel sectionFrom, @Nullable String section,
                                         float x, float y) {
        NodeModel create = addNode(model, NbtCreateNode.class, new Vector2f(x, y));
        NodeModel key = addNode(model, NbtSetNode.class, new Vector2f(x + 200, y));
        setOption(key, "valueType", NbtValueType.INT);
        setInputConstant(key, "key", KEY);
        wire(model, create, "out", key, "tag");
        if (keyFrom != null) {
            wire(model, keyFrom, "key", key, "value");
        } else {
            setInputConstant(key, "value", 0);
        }
        NodeModel put = addNode(model, NbtSetNode.class, new Vector2f(x + 400, y));
        setOption(put, "valueType", NbtValueType.STRING);
        setInputConstant(put, "key", SECTION);
        wire(model, key, "out", put, "tag");
        if (sectionFrom != null) {
            wire(model, sectionFrom, "out", put, "value");
        } else {
            setInputConstant(put, "value", section == null ? "" : section);
        }
        return put;
    }

    /** {@link #sectionArgs} plus {@code jump}: whether the server should jump the playing chain rather than start one. */
    private static NodeModel lightArgs(CustomGraphModelImpl model, @Nullable NodeModel keyFrom,
                                       @Nullable NodeModel sectionFrom, @Nullable String section, boolean jump,
                                       float x, float y) {
        NodeModel withSection = sectionArgs(model, keyFrom, sectionFrom, section, x, y);
        NodeModel put = addNode(model, NbtSetNode.class, new Vector2f(x + 600, y));
        setOption(put, "valueType", NbtValueType.BOOL);
        setInputConstant(put, "key", JUMP);
        setInputConstant(put, "value", jump);
        wire(model, withSection, "out", put, "tag");
        return put;
    }

    /**
     * <b>A window opening on a press already made</b>: if the buffer still has time on it and this
     * is a light stage with another one after it, the chain continues at once and the buffer is
     * spent. That is what makes a press a tenth of a second early still a combo (doc 24 §4.17).
     *
     * <p>⚠️ <b>Only on the copy that is driving</b>. A notify fires on every copy — the server's and
     * every client's — while a chain is continued the way a key press continues it: predicted here,
     * requested of the server, replayed by the server for everyone. Without the gate the server
     * would continue the chain <i>itself</i> as well, and a spectator's copy would jump a stage the
     * authority never sent.
     */
    private static void spendBuffer(CustomGraphModelImpl model, Montages montages, LightState light,
                                    VariableDeclarationModelBase window,
                                    VariableDeclarationModelBase buffer, NodeModel from, float y) {
        NodeModel local = addNode(model, EsScriptNodes.IsLocallyControlled.class, new Vector2f(320, y + 200));
        NodeModel mine = branch(model, from, "next", local, "out", 560, y);
        var left = model.createVariableNode(buffer, new Vector2f(320, y + 320), null, null);
        NodeModel pressed = addNode(model, GreaterThanNode.class, new Vector2f(560, y + 320));
        model.createWire(port(pressed, "a", true), left.getOutputPort());
        setInputConstant(pressed, "b", 0f);
        NodeModel chainable = addNode(model, AndNode.class, new Vector2f(800, y + 320));
        wire(model, pressed, "out", chainable, "in1");
        wire(model, light.playing(), "playing", chainable, "in2");
        NodeModel notLast = addNode(model, LessThanNode.class, new Vector2f(800, y + 440));
        wire(model, light.stage(), "out", notLast, "a");
        setInputConstant(notLast, "b", (float) montages.lightStages());
        NodeModel canAdvance = addNode(model, AndNode.class, new Vector2f(1040, y + 320));
        wire(model, chainable, "out", canAdvance, "in1");
        wire(model, notLast, "out", canAdvance, "in2");
        NodeModel advance = branch(model, mine, "trueExec", canAdvance, "out", 1280, y);
        // spent before the jump: the section change closes the window and clears it either way, and
        // a buffer left standing would spend itself again on the next stage's window
        NodeModel spent = setBuffer(model, advance, "trueExec", 0f, 1520, y);
        advanceLightChain(model, montages, light, window, spent, "next", 2100, y);
    }

    /** {@code comboWindow = value}, appended to the chain. A Not of the opposite constant is the bool literal KilaGraph has. */
    private static NodeModel setWindow(CustomGraphModelImpl model, NodeModel from, String port,
                                       VariableDeclarationModelBase window, boolean value, float x, float y) {
        NodeModel literal = addNode(model, NotNode.class, new Vector2f(x, y + 120));
        setInputConstant(literal, "in", !value);
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(x, y));
        setOption(set, "varName", COMBO_WINDOW_VAR);
        wire(model, literal, "out", set, "value");
        wire(model, from, port, set, "trigger");
        return set;
    }
}
