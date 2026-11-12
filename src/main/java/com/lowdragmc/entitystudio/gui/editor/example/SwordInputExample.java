package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DAMAGE_WINDOW;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.ARMED;
import static com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.COMBO_WINDOW;
import static com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.DODGE_B;
import static com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.DODGE_F;
import static com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.FINISHER_SECTION;
import static com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.HEAVY_SECTION;
import static com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.WARP_TARGET;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addBlock;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addEvent;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addMovementInput;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.port;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setFilter;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.warp.DistanceCondition;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.core.warp.SwitchOffEffect;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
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
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.EsAnimVariableNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpings;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterEqualNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.LessThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.ParseNumberNode;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.ToIntNode;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.ToStringNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SequenceNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.flow.SelectNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.AndNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.NotNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.OrNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MaxNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.SubtractNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoBlocks;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.NearestEntityNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>What the keys mean on a character with a sword</b> — {@link InputExample}'s shape, with the
 * one bit of state a blade adds.
 *
 * <h2>The keys</h2>
 * <pre>
 * R            draw the blade, or sheathe it
 * left mouse   light attack; pressed again while the body holds {@code state.combo_window}, the next
 *              stage — and a press up to 0.2 s EARLY is remembered until the window opens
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
 *        no  ─► Branch(Armed?) ─yes─► [aim] ─► Play Montage(Light, section 1) ─► RPC "light"{key, section:"1", jump:false}
 *                              ─no──► (draw, as above)
 *
 * [aim] = Sequence ─1─► Remove Warp Target("target")
 *                  ─2─► Branch(Nearest Entity(me, 4 blocks).found)
 *                        ─yes─► Add Or Update Warp Target From Entity("target", follow, 1.2 short of it)
 *                               ─► Add Switch Off Condition("target", Distance &gt; 6 → cancel warping)
 *                  ─3─► (the play)
 *         the light stages' Motion Warping windows lunge onto "target" and turn the body to face it
 *        yes ─► Branch(Light playing AND Has Tag(state.combo_window) AND stage &lt; last)
 *               ─yes─► [advance the chain]
 *               ─no──► attackBuffer = 0.2      (the press was too early, or something else is playing)
 *
 * [advance the chain] = RPC "light"{section: stage + 1, jump:true} ─► Montage Jump To Section(Light, stage + 1)
 *                       (asked first: stage + 1 is worked out again for the jump, and after it would
 *                       be one further; the jump leaves the tag window; nothing has to clear anything)
 *
 * [RMB].Started ─► the same, with Heavy; inside the first light stage's window, Play Montage(Heavy, "Finisher");
 *                  inside the HEAVY's own window, Montage Set Next Section(Heavy → Finisher) ─► RPC "heavy_next"
 * [V].Started   ─► the same, with Dodge and the section picked by whether Move is held: "F" or "B"
 *
 * Server RPC "draw"/"sheathe" ─► Play Montage(…, predictionKey = key) ─► Set Anim Variable(Armed)
 * Server RPC "light"{jump?}   ─► jump ? Montage Jump To Section : [aim] ─► Play Montage(section, key)
 * Server RPC "heavy"/"dodge"  ─► Play Montage(section, key)
 * Server RPC "heavy_next"     ─► Montage Set Next Section(Heavy → section)   (no key: nothing was started)
 *
 * On Tag Changed(state.combo_window) ─► Branch(held)
 *        └─yes─► Branch(Is Locally Controlled) ─yes─► Branch(attackBuffer &gt; 0 AND Light playing AND stage &lt; last)
 *                                                    ─yes─► attackBuffer = 0 ─► [advance the chain]
 * On Tag Changed(state.cancelable) ─► Branch(held) ─yes─► the same, starting the chain instead
 * On Hit("DamageWindow") ─► Switch Has Authority ─authority─► Apply Damage
 * Tick ─► attackBuffer = max(0, attackBuffer − dt)
 * </pre>
 *
 * <p><b>The windows are tags</b> ({@code Tag Window} notifies on the montages, held on the body's
 * ability system component): the script reads them with {@code Has Tag} and hears them with
 * {@code On Tag Changed}, and keeps no variable of its own for either — a tag window is dropped by
 * the notify runtime whichever way the montage leaves it. The variable this replaced had to be
 * cleared on the window's End, on a section change and on the montage's end, and a right click
 * after a light stage's leftover window would have queued a finisher onto a heavy that was not
 * playing (doc 32 §8.5, doc 33 §4.8).
 *
 * <p><b>The stage is the montage's section, not a counter.</b> The next stage's name is the
 * current section's number plus one ({@code Montage Get Current Section → Parse Number → + 1 → To Int →
 * To String}), so the script keeps nothing that could drift from what is actually playing, and a
 * proxy or the server, which never run the key handlers, know the stage the same way.
 *
 * <p><b>Armed lives in the animation blueprint</b> ({@code Set Anim Variable}) — see
 * {@link SwordCharacterExample} for why: it is replicated with the blueprint's component, arrives
 * whole for a late joiner, and is what the pose graph switches on. The owning client writes it as
 * it predicts the montage; the server writes it as it serves the request.
 */
public final class SwordInputExample {

    private SwordInputExample() {}

    /**
     * The montages the script plays, from {@link SwordCharacterExample#install}.
     *
     * <p>⚠️ No {@code lightName}: there was one, for a montage entry node's filter to compare
     * against, and the filter now takes the <b>reference</b> ({@code light}) — which is what tells
     * two montages of the same name apart, and was the bug that made this combo's window never fire.
     *
     * @param finisherWindow seconds into the first light stage from which the finisher may start
     */
    public record Montages(
            String draw,
            String sheathe,
            String light,
            int lightStages,
            @Nullable String heavy,
            boolean finisher,
            float finisherWindow,
            String dodge) {}

    /**
     * What {@link #build} produced.
     *
     * @param contextRef       movement, the camera, and everything that is true however you are
     *                         looking
     * @param combatContextRef the mouse buttons and the combat keys, live in third person only —
     *                         see {@link #combat}
     */
    public record Built(
            String contextRef,
            String combatContextRef,
            String scriptRef,
            String drawActionRef,
            String attackActionRef,
            @Nullable String heavyActionRef,
            String dodgeActionRef) {}

    /**
     * Seconds the knock-up arc lasts.
     *
     * <p>⚠️⚠️ <b>This is the number that decides how it feels, and it is not a smoothing setting.</b>
     * A knock-up of this height takes the same path however long it is given; what changes is how
     * fast the body travels it. At 0.9 the peak is about 1.1 blocks per tick, and a simulation that
     * advances twenty times a second draws that as roughly three frames per tick with a third of a
     * block between them — which reads as coarse no matter how good the interpolation is. At 1.8 it
     * is half that and the same arc reads as floaty.
     *
     * <p>⚠️ So a report of "the knock-up is not smooth" has two quite different possible answers,
     * and they get confused constantly: the drawing being wrong (a bug), or the body simply moving
     * fast (this number). {@code es_launch} uses <b>four</b> seconds because it is a measurement
     * fixture, which is why the pig there looks far smoother than anything in combat does — it is
     * four times slower, not better drawn.
     */
    public static final float KNOCK_UP_SECONDS = 1.8f;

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
    /**
     * How long a cancelled montage takes to go away — the blend-out a <b>cut</b> uses, not the
     * montage's own.
     *
     * <p>Its own value rather than the asset's, as Unreal does it: {@code Montage_Stop} takes the
     * blend-out as an argument.
     *
     * <p>⚠️⚠️⚠️ <b>It used to be 0.08 s, which was a workaround for a bug and not a judgement about
     * feel.</b> A cut montage went on carrying the body for the whole blend-out — pose and
     * <i>root motion</i> alike — so any blend long enough to look like one made walking out of a
     * recovery look like the recovery still happening. Making the blend almost instant hid that and
     * cost the transition: cancelling read as a hard cut to the walk. A cut montage now stops
     * carrying the body at the cut ({@code AnimationBlueprintComponent.onMontageBlendingOut}), so
     * the blend can be a blend again.
     */
    public static final float CANCEL_BLEND_OUT = 0.15f;
    /** Move's magnitude above which a dodge is forward rather than a back-flip. */
    static final float MOVING_THRESHOLD = 0.1f;

    /** How far a light attack looks for something to lunge at, in blocks — see {@link #aim}. */
    public static final double LUNGE_REACH = 4.0;
    /**
     * Where a lunge stops: this far from the target, on the line from the target back to the body,
     * in blocks — the warp target's offset, in Unreal's {@code VectorFromTargetToOwner} direction.
     * A blade's reach and a body's half-width; the swing lands, the bodies do not overlap.
     */
    public static final float LUNGE_STOP_SHORT = 1.2f;
    /**
     * A target that gets further than this, flat, is let go of <b>mid-lunge</b> — a switch-off
     * condition on the target: it was knocked away or teleported, and a lunge that still chased it
     * would drag the body across the room. Cancel Warping drops the target, so the rest of the
     * stage travels as animated.
     */
    public static final float LUNGE_GIVE_UP = 6f;

    public static Built build(String name, Montages montages) {
        String draw = action(name + "Draw");
        String attack = action(name + "Attack");
        String heavy = montages.heavy() == null ? null : action(name + "Heavy");
        String dodge = action(name + "Dodge");
        String context = writeAsset(InputContextResource.INSTANCE, name + "Controls", controls());
        String combat = writeAsset(InputContextResource.INSTANCE, name + "Combat", combat(draw, attack, heavy, dodge));
        String script =
                writeAsset(ScriptResource.INSTANCE, name + "Input", buildScript(draw, attack, heavy, dodge, montages));
        return new Built(context, combat, script, draw, attack, heavy, dodge);
    }

    private static String action(String name) {
        return writeAsset(InputActionResource.INSTANCE, name, new InputActionDef().valueType(InputValueType.BOOL));
    }

    /**
     * The built-in bindings plus the mouse — everything that is true however the player is looking.
     *
     * <p>See {@link InputExample#controls}. The combat keys are <b>not</b> here: they are a second
     * context, because they are only meaningful in one perspective — {@link #combat}.
     */
    private static InputContextDef controls() {
        InputContextDef context = InputCodecs.readContext(
                InputCodecs.writeContext(BuiltinInputs.context(BuiltinInputs.DEFAULT_CONTROLS)));
        context.bind(new InputBinding(KeySpec.axis(KeyCatalogue.MOUSE_X), new InputMappingDef(BuiltinInputs.LOOK)));
        context.bind(new InputBinding(
                KeySpec.axis(KeyCatalogue.MOUSE_Y),
                new InputMappingDef(BuiltinInputs.LOOK).modifier(InputExample.swizzleForLook())));
        return context;
    }

    /**
     * <b>The combat keys, live behind the shoulder only, with vanilla's mouse turned off while they
     * are.</b>
     *
     * <p>Two contexts rather than one, and this is what the split is for. A character whose light
     * attack is the left mouse button is in a fight with vanilla over that button: press it and the
     * prefab swings <i>and</i> the block in front of the player breaks. So this context says both
     * halves of the answer in one place — the keys it binds and the vanilla interactions it takes away
     * while it is live — and a perspective decides whether it is live at all.
     *
     * <p>⚠️ <b>{@code THIRD_PERSON}, and that is not decoration.</b> In first person Minecraft draws no
     * player and {@code ESFrameDriver} does not advance the driver's own tree at all, so a sword
     * character cannot be played from inside its own head — and the honest consequence is that the
     * mouse goes back to being vanilla's there: the player mines and hits exactly as they always did.
     * Press F5 and the character takes it over again, with no reload and nothing to configure.
     *
     * <p>⚠️ <b>Movement is deliberately in the other context</b>, which is live in both. Walking works
     * in first person; only the fighting needs a camera that can see the character.
     *
     * <p>⚠️⚠️ <b>What it costs, stated because an example should state it:</b> both mouse buttons belong
     * to the character behind the shoulder, so mining, placing, opening a chest, eating, drinking,
     * throwing, mounting and leashing are all off while this context is live. That is the whole point —
     * a light attack cannot share the left button with breaking a block — but it is the first thing a
     * player runs into, so the command that installs this says it too ({@code ClientCommands}). A
     * character that wants the world back keeps fewer of these, or leaves the empty swing alone.
     */
    private static InputContextDef combat(String draw, String attack, @Nullable String heavy, String dodge) {
        InputContextDef context = new InputContextDef()
                .perspective(PerspectiveFilter.THIRD_PERSON)
                // the left button is the light attack, the right one the heavy: everything vanilla
                // would do with either has to go, including the empty swing and the arm with it
                .suppressing(
                        VanillaInteraction.BREAK_BLOCK,
                        VanillaInteraction.ATTACK_ENTITY,
                        VanillaInteraction.SWING_AT_NOTHING,
                        VanillaInteraction.USE_BLOCK,
                        VanillaInteraction.INTERACT_ENTITY,
                        VanillaInteraction.USE_ITEM);
        // plain presses: the graph listens to Started, which a key raises once per press
        context.bind(new InputBinding(KeySpec.raw(DRAW_KEY), new InputMappingDef(draw)));
        context.bind(new InputBinding(KeySpec.raw(ATTACK_KEY), new InputMappingDef(attack)));
        if (heavy != null) {
            context.bind(new InputBinding(KeySpec.raw(HEAVY_KEY), new InputMappingDef(heavy)));
        }
        // V alone: unlike InputExample's roll, a standing dodge is a move of its own here
        context.bind(new InputBinding(KeySpec.raw(DODGE_KEY), new InputMappingDef(dodge)));
        return context;
    }

    // ---- the script ----

    /** The pure readers the combat blocks share: is a light stage playing, where the playhead is, and which stage. */
    private record LightState(NodeModel playing, NodeModel position, NodeModel stage) {}

    private static CompoundTag buildScript(
            String draw, String attack, @Nullable String heavy, String dodge, Montages montages) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        // the built-in controls, wired as InputExample wires them
        NodeModel move = InputExample.event(model, BuiltinInputs.MOVE, 0);
        NodeModel setMove = addMovementInput(model, new Vector2f(880, 0), CharacterIntentBlock.MOVE);
        wire(model, move, "value", setMove, InputExample.pin(CharacterIntentBlock.MOVE));
        // ⚠️⚠️ Walking out of a recovery: inside a CancelWindow, asking to move stops what is playing.
        // This is the other half of "the recovery is too long" — the light attack cuts in through
        // attackBlock's gate, and a direction cuts in here. Both read the same window and neither
        // needs the montage's permission for anything else.
        NodeModel cancelable = cancelable(model, 320, 260);
        NodeModel recovering = branch(model, move, "triggered", cancelable, MemberNodes.RESULT, 560, 0);
        NodeModel cut = InputExample.montageFunction(model, "montageStop", "", 560, 120);
        // ⚠️⚠️ An explicit, SHORT blend-out — not the montage's own (−1). A cancel that fades over the
        // dodge's authored 0.15 s keeps playing the dodge, root motion included, for three ticks after
        // the player asked to walk out of it: "it still plays a bit of the montage at the end". The
        // montage's own time is right for a montage ending; a cancel is not an ending.
        setInputConstant(cut, "inBlendOutTime", CANCEL_BLEND_OUT);
        wire(model, recovering, "trueExec", cut, "trigger");
        // both ways lead to the same statement: a request to move is made either way, and the cut is
        // only about what was playing while it was made
        wire(model, cut, "next", setMove, "trigger");
        wire(model, recovering, "falseExec", setMove, "trigger");
        InputExample.inputEvent(model, BuiltinInputs.JUMP, 180, CharacterIntentBlock.JUMP);
        InputExample.inputEvent(model, BuiltinInputs.SPRINT, 360, CharacterIntentBlock.SPRINT);
        InputExample.inputEvent(
                model, BuiltinInputs.SNEAK, 540, CharacterIntentBlock.CROUCH, CharacterIntentBlock.DESCEND);
        NodeModel look = InputExample.event(model, BuiltinInputs.LOOK, 720);
        NodeModel turn = addFunction(model, ControllerComponent.class, "addControlRotation", new Vector2f(320, 720));
        wire(model, look, "triggered", turn, "trigger");
        wire(model, look, "value", turn, "look");

        var buffer = (VariableDeclarationModelBase)
                model.createVariable(ATTACK_BUFFER_VAR, Float.class, 0f, VariableKind.LOCAL);

        // ⚠️ Before any block that calls one — see declareRpcs
        Map<String, NodeModel> rpcs = declareRpcs(model, montages);

        NodeModel anyPlaying = InputExample.montageFunction(model, "montageIsPlaying", "", -320, 1000);
        NodeModel armed = animVar(model, -320, 1080);
        LightState light = lightState(model, montages, -320, 1160);

        float y = 1100;
        drawBlock(model, draw, montages, anyPlaying, armed, y);
        y += 700;
        attackBlock(model, attack, montages, anyPlaying, armed, light, buffer, y);
        y += 1200;
        if (heavy != null) {
            heavyBlock(model, heavy, montages, anyPlaying, armed, light, y);
            y += 1200;
        }
        dodgeBlock(model, dodge, montages, anyPlaying, armed, y);
        y += 700;
        serverBlock(model, rpcs, montages, y);
        y += 1400;
        // ⚠️ The knock-up is an ASSET the script names, not a node's pins: it is KnockUpExample's
        // drawing, shortened to the beat a combo needs — long enough to be one, short enough that
        // the victim is staggered rather than removed.
        String knockUp = CharacterExample.writeAsset(
                MoveGraphResource.INSTANCE,
                "SwordKnockUp",
                MoveGraphResource.INSTANCE.serializeGraphResource(
                        KnockUpExample.graph().duration(KNOCK_UP_SECONDS).graph()));
        notifyBlock(model, montages, light, buffer, knockUp, y);
        y += 1400;
        bufferBlock(model, buffer, y);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the four keys ----

    private static void drawBlock(
            CustomGraphModelImpl model,
            String action,
            Montages montages,
            NodeModel anyPlaying,
            NodeModel armed,
            float y) {
        NodeModel pressed = InputExample.event(model, action, y);
        // R sheathes out of a recovery too — see blockedGate
        NodeModel busy = branch(model, pressed, "started", blockedGate(model, anyPlaying, 0, y + 220), "out", 320, y);
        NodeModel isArmed = branch(model, busy, "falseExec", armed, "value", 560, y);
        sheatheChain(model, isArmed, "trueExec", montages, 820, y);
        drawChain(model, isArmed, "falseExec", montages, 820, y + 260);
    }

    private static void attackBlock(
            CustomGraphModelImpl model,
            String action,
            Montages montages,
            NodeModel anyPlaying,
            NodeModel armed,
            LightState light,
            VariableDeclarationModelBase buffer,
            float y) {
        NodeModel pressed = InputExample.event(model, action, y);
        // ⚠️⚠️ "Busy" is not "something is playing" any more: it is "something is playing that is not
        // willing to be cut short". A heavy past its swing, or a dodge past its travel, opens a
        // CancelWindow and a light attack goes straight in over it — which is what makes a long
        // recovery something a player can play out of instead of waiting through.
        //
        // ⚠️ The light chain's stages deliberately have no such window (SwordCharacterExample), so a
        // press inside a stage still falls through to the combo path below rather than restarting the
        // chain — that distinction is the whole reason the window is named rather than a flag.
        NodeModel busy = branch(model, pressed, "started", blockedGate(model, anyPlaying, 0, y + 220), "out", 320, y);
        // nothing in the way: the first stage — aimed at whatever is near — or the draw
        NodeModel isArmed = branch(model, busy, "falseExec", armed, "value", 560, y);
        NodeModel aimed = aim(model, isArmed, "trueExec", 820, y);
        NodeModel first = InputExample.playMontage(model, montages.light(), 2040, y);
        setInputConstant(first, "startingSection", "1");
        wire(model, aimed, PortIds.out(3), first, "trigger");
        NodeModel askFirst = callServer(model, first, "next", RPC_LIGHT, 2580, y);
        key(model, askFirst, first);
        setInputConstant(askFirst, EventParams.portId(1), "1");
        setInputConstant(askFirst, EventParams.portId(2), false);
        drawChain(model, isArmed, "falseExec", montages, 820, y + 520);

        // something playing: the next stage, when this is a light stage inside its window — the
        // target the chain was aimed at stays, so the later stages lunge onto the same thing
        float cy = y + 780;
        NodeModel chainable = addNode(model, AndNode.class, new Vector2f(0, cy + 80));
        wire(model, light.playing(), MemberNodes.RESULT, chainable, "in1");
        wire(model, comboWindowOpen(model, -320, cy + 80), MemberNodes.RESULT, chainable, "in2");
        NodeModel notLast = addNode(model, LessThanNode.class, new Vector2f(0, cy + 180));
        wire(model, light.stage(), "out", notLast, "a");
        setInputConstant(notLast, "b", (float) montages.lightStages());
        NodeModel canAdvance = addNode(model, AndNode.class, new Vector2f(240, cy + 80));
        wire(model, chainable, "out", canAdvance, "in1");
        wire(model, notLast, "out", canAdvance, "in2");
        NodeModel advance = branch(model, busy, "trueExec", canAdvance, "out", 560, cy);

        advanceLightChain(model, montages, light, advance, "trueExec", 820, cy);

        // ⚠️ And a press that could NOT be used is remembered rather than dropped: too early for the
        // window, or during the dodge that led into this. The window's own Begin spends it — see
        // notifyBlock. This is the whole of the input buffer (doc 24 §4.17).
        setBuffer(model, advance, "falseExec", ATTACK_BUFFER_SECONDS, 820, cy + 500);
    }

    /**
     * <b>Aim the lunge</b>: the nearest living thing but the body itself, within {@link #LUNGE_REACH}
     * blocks, becomes the warp target the light stages' Motion Warping windows bend their travel
     * onto — followed while it moves, the lunge stopping {@link #LUNGE_STOP_SHORT} short of it on the
     * line back to the body, the body turned to face it (the window's own setting) — and is let go of
     * mid-lunge if it gets more than {@link #LUNGE_GIVE_UP} blocks away. With nothing near, the target
     * is dropped and the stage travels as animated. Unreal's own idiom: the ability sets the target
     * before {@code Montage_Play}, and the windows on the montage do the rest.
     *
     * <p>Run on <b>both</b> sides, each picking its own — see the server's light handler for why.
     *
     * <p>Laid out as a {@code Sequence}: 1 drops the last swing's target (conditions and all), 2
     * branches on whether anything was found and adds the target and its switch-off condition, 3 is
     * the play. A sequence rather than the branch leading into the play, because an exec pin takes
     * one wire — the branch's two outcomes could not both lead into the same play — and because
     * "do these, then that" is what Unreal's Sequence node is for.
     *
     * <p>The query is pure: {@code Get Host Entity → Entity Info.Position} is where the body stands,
     * {@code Nearest Entity} the one thing near it, pulled by the branch and by the add as they
     * need them.
     *
     * @return the sequence; the play goes on its third pin ({@code PortIds.out(3)})
     */
    private static NodeModel aim(CustomGraphModelImpl model, NodeModel from, String port, float x, float y) {
        NodeModel sequence = addNode(model, SequenceNode.class, new Vector2f(x, y));
        setOption(sequence, "outputs", 3);
        wire(model, from, port, sequence, "in");

        // the query: my position, and the nearest living thing but me within reach
        NodeModel me = addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(x - 60, y + 300));
        NodeModel world = addFunction(model, ScriptContext.class, "getLevel", new Vector2f(x - 60, y + 400));
        NodeModel about = addNode(model, EntityInfoNode.class, new Vector2f(x + 180, y + 300));
        wire(model, me, MemberNodes.RESULT, about, "target");
        NodeModel where = addBlock(model, about, EntityInfoBlocks.Position.class);
        NodeModel nearest = addNode(model, NearestEntityNode.class, new Vector2f(x + 460, y + 300));
        wire(model, world, MemberNodes.RESULT, nearest, "level");
        wire(model, where, "value", nearest, "center");
        wire(model, me, MemberNodes.RESULT, nearest, "exclude");
        setInputConstant(nearest, "radius", LUNGE_REACH);
        setInputConstant(nearest, "livingOnly", true);

        // 1: whatever the last swing was aimed at is let go of, its conditions with it
        NodeModel drop = addFunction(model, MotionWarpingComponent.class, "removeWarpTarget", new Vector2f(x + 260, y));
        setInputConstant(drop, "name", WARP_TARGET);
        wire(model, sequence, PortIds.out(1), drop, "trigger");

        // 2: something is near — it is the target, followed, the lunge stopping short of it; and
        // let go of if it gets away
        NodeModel near = branch(model, sequence, PortIds.out(2), nearest, "found", x + 260, y + 130);
        NodeModel add = addFunction(
                model, MotionWarpingComponent.class, "addOrUpdateWarpTargetFromEntity", new Vector2f(x + 520, y + 130));
        setInputConstant(add, "name", WARP_TARGET);
        setInputConstant(add, "follow", true);
        setInputConstant(add, "direction", OffsetDirection.TARGET_TO_OWNER);
        setInputConstant(add, "offset", new Vector3f(LUNGE_STOP_SHORT, 0f, 0f));
        wire(model, nearest, "out", add, "entity");
        wire(model, near, "trueExec", add, "trigger");
        NodeModel tooFar = addFunction(
                model, MotionWarpings.class, "createSwitchOffDistanceCondition", new Vector2f(x + 520, y + 420));
        setInputConstant(tooFar, "effect", SwitchOffEffect.CANCEL_WARPING);
        setInputConstant(tooFar, "operator", DistanceCondition.Op.GREATER_THAN);
        setInputConstant(tooFar, "axes", DistanceCondition.Axes.IGNORE_VERTICAL);
        setInputConstant(tooFar, "distance", LUNGE_GIVE_UP);
        NodeModel giveUp = addFunction(
                model, MotionWarpingComponent.class, "addSwitchOffCondition", new Vector2f(x + 860, y + 130));
        setInputConstant(giveUp, "targetName", WARP_TARGET);
        wire(model, tooFar, MemberNodes.RESULT, giveUp, "condition");
        wire(model, add, "next", giveUp, "trigger");
        return sequence;
    }

    /**
     * <b>Into the next light stage, now</b> — {@code Montage Jump To Section} inside the window, the
     * stage's recovery cut short, then the same request to the server.
     *
     * <p>Shared by the two ways a chain continues: the press that lands inside the window, and the
     * window that opens on a press already buffered. One subgraph, so the two cannot drift — the
     * second one is the whole reason a press slightly too early still reads as a combo.
     */
    private static void advanceLightChain(
            CustomGraphModelImpl model,
            Montages montages,
            LightState light,
            NodeModel from,
            String port,
            float x,
            float y) {
        // the next stage's name: the current section's number, plus one
        NodeModel plusOne = addNode(model, AddNode.class, new Vector2f(x - 580, y + 280));
        wire(model, light.stage(), "out", plusOne, "in1");
        setInputConstant(plusOne, "in2", 1f);
        NodeModel whole = addNode(model, ToIntNode.class, new Vector2f(x - 380, y + 280));
        wire(model, plusOne, "out", whole, "in");
        NodeModel nextName = addNode(model, ToStringNode.class, new Vector2f(x - 180, y + 280));
        wire(model, whole, "out", nextName, "in");

        // ⚠️ The server is asked BEFORE the jump here, and that order is the whole of it: the name is
        // worked out from the stage playing now, and a pure chain is worked out again for each node that
        // reads it — asked after the jump, it would name the stage after the next one.
        NodeModel askJump = callServer(model, from, port, RPC_LIGHT, x, y);
        // no key: nothing was predicted here, the chain it jumps is already playing
        key(model, askJump, null);
        wire(model, nextName, "out", askJump, EventParams.portId(1));
        setInputConstant(askJump, EventParams.portId(2), true);
        NodeModel jump = InputExample.montageFunction(model, "montageJumpToSection", montages.light(), x + 780, y);
        wire(model, nextName, "out", jump, "sectionName");
        // the jump leaves the stage's tag window, so the tag is let go of by the notify runtime
        wire(model, askJump, "next", jump, "trigger");
    }

    /**
     * {@code attackBuffer = seconds}, appended to the chain.
     *
     * <p>⚠️ Through an {@code Add} of the number and zero: a {@code Set Variable}'s value port is
     * defined from the variable's own type and carries <b>no inline constant</b>.
     */
    private static NodeModel setBuffer(
            CustomGraphModelImpl model, NodeModel from, String port, float seconds, float x, float y) {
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

    private static void heavyBlock(
            CustomGraphModelImpl model,
            String action,
            Montages montages,
            NodeModel anyPlaying,
            NodeModel armed,
            LightState light,
            float y) {
        NodeModel pressed = InputExample.event(model, action, y);
        // ⚠️⚠️ The heavy's gate is the shared one with ONE exception, and the exception has to be exactly
        // as narrow as the path it protects: while the HEAVY ITSELF is playing AND its combo window is
        // open, a second right click must go down the queue-the-finisher path below rather than start a
        // new heavy. Any wider and the heavy key goes dead where the finisher cannot be queued anyway.
        //
        //   blocked = playing AND (NOT cancelable OR (the heavy is playing AND its window is open))
        //
        // ⚠️⚠️⚠️ It WAS just "the heavy is playing" for one round, and that left a dead band: the heavy's
        // cancel window runs to the end of the montage while its combo window closes a blend-out plus a
        // queue guard earlier (SwordCharacterExample), so for the last quarter-second of every heavy the
        // press was blocked, could not queue, and did nothing at all — while the light, the dodge and the
        // draw all cut in there. A set with no finisher had no queue path at all, so its heavy key was
        // inert for the whole window. Found in review, not in play, because "nothing happened" is what a
        // recovery looks like anyway.
        NodeModel heavyRecovering =
                InputExample.montageFunction(model, "montageIsPlaying", montages.heavy(), 0, y + 320);
        NodeModel notCancelable = addNode(model, NotNode.class, new Vector2f(160, y + 240));
        wire(model, cancelable(model, 0, y + 240), MemberNodes.RESULT, notCancelable, "in");
        NodeModel blocked = addNode(model, AndNode.class, new Vector2f(480, y + 220));
        wire(model, anyPlaying, MemberNodes.RESULT, blocked, "in1");
        if (montages.finisher()) {
            // the queue path exists, so the press is kept for it — but only while it is REACHABLE,
            // which is the heavy playing and its combo window still open
            NodeModel queueable = addNode(model, AndNode.class, new Vector2f(160, y + 360));
            wire(model, heavyRecovering, MemberNodes.RESULT, queueable, "in1");
            wire(model, comboWindowOpen(model, 0, y + 400), MemberNodes.RESULT, queueable, "in2");
            NodeModel mineOrLocked = addNode(model, OrNode.class, new Vector2f(320, y + 280));
            wire(model, notCancelable, "out", mineOrLocked, "in1");
            wire(model, queueable, "out", mineOrLocked, "in2");
            wire(model, mineOrLocked, "out", blocked, "in2");
        } else {
            // no finisher, so there is nothing to keep the press for: the heavy cuts into its own
            // recovery exactly as every other key does, and the queue half below is never built
            wire(model, notCancelable, "out", blocked, "in2");
        }
        NodeModel busy = branch(model, pressed, "started", blocked, "out", 320, y);
        NodeModel isArmed = branch(model, busy, "falseExec", armed, "value", 560, y);
        NodeModel play = InputExample.playMontage(model, montages.heavy(), 820, y);
        setInputConstant(play, "startingSection", HEAVY_SECTION);
        wire(model, isArmed, "trueExec", play, "trigger");
        NodeModel askHeavy = callServer(model, play, "next", RPC_HEAVY, 1360, y);
        key(model, askHeavy, play);
        setInputConstant(askHeavy, EventParams.portId(1), HEAVY_SECTION);
        drawChain(model, isArmed, "falseExec", montages, 820, y + 380);
        if (!montages.finisher()) {
            return;
        }
        // the finisher: out of the first light stage, inside its window
        float cy = y + 640;
        NodeModel chainable = addNode(model, AndNode.class, new Vector2f(0, cy + 80));
        wire(model, light.playing(), MemberNodes.RESULT, chainable, "in1");
        wire(model, comboWindowOpen(model, -320, cy + 80), MemberNodes.RESULT, chainable, "in2");
        NodeModel firstStage = addNode(model, LessThanNode.class, new Vector2f(0, cy + 180));
        wire(model, light.stage(), "out", firstStage, "a");
        setInputConstant(firstStage, "b", 1.5f);
        // and far enough into it: the finisher's first frame matches the first stage later than
        // the next light stage's does, so the shared window is not enough on its own
        NodeModel farEnough = addNode(model, GreaterEqualNode.class, new Vector2f(0, cy + 280));
        wire(model, light.position(), MemberNodes.RESULT, farEnough, "a");
        setInputConstant(farEnough, "b", montages.finisherWindow());
        NodeModel inFirst = addNode(model, AndNode.class, new Vector2f(240, cy + 180));
        wire(model, firstStage, "out", inFirst, "in1");
        wire(model, farEnough, "out", inFirst, "in2");
        NodeModel canFinish = addNode(model, AndNode.class, new Vector2f(240, cy + 80));
        wire(model, chainable, "out", canFinish, "in1");
        wire(model, inFirst, "out", canFinish, "in2");
        NodeModel finish = branch(model, busy, "trueExec", canFinish, "out", 560, cy);
        // a new play, which ends the light chain — Play Montage stops the group's other montages
        NodeModel finisher = InputExample.playMontage(model, montages.heavy(), 820, cy);
        setInputConstant(finisher, "startingSection", FINISHER_SECTION);
        wire(model, finish, "trueExec", finisher, "trigger");
        // a new play ends the light chain, and with it the stage's tag window
        NodeModel askFinisher = callServer(model, finisher, "next", RPC_HEAVY, 1600, cy);
        key(model, askFinisher, finisher);
        setInputConstant(askFinisher, EventParams.portId(1), FINISHER_SECTION);

        // ---- and out of the HEAVY itself, by queueing the link rather than jumping (doc 24 §4.16)
        //
        // ⚠️ The other half of the light chain's idiom, deliberately shown beside it: the heavy
        // plays its recovery out and the finisher picks up at the section boundary, where the author
        // matched the two poses. Queueing also cancels the automatic blend-out — the montage re-reads
        // the link every sub-step — so the heavy that would have ended simply carries on.
        float qy = cy + 500;
        NodeModel heavyPlaying =
                InputExample.montageFunction(model, "montageIsPlaying", montages.heavy(), -320, qy + 80);
        NodeModel canQueue = addNode(model, AndNode.class, new Vector2f(0, qy + 80));
        wire(model, heavyPlaying, MemberNodes.RESULT, canQueue, "in1");
        wire(model, comboWindowOpen(model, -320, qy + 200), MemberNodes.RESULT, canQueue, "in2");
        NodeModel queue = branch(model, finish, "falseExec", canQueue, "out", 560, qy);
        NodeModel link = InputExample.montageFunction(model, "montageSetNextSection", montages.heavy(), 820, qy);
        setInputConstant(link, "sectionNameToChange", HEAVY_SECTION);
        setInputConstant(link, "nextSection", FINISHER_SECTION);
        wire(model, queue, "trueExec", link, "trigger");
        // ⚠️ The heavy's window stays open after the link is queued — the heavy is still playing it —
        // so a second press inside it queues the same link again, which Set Next Section makes a
        // no-op. With a script variable this was a Set to false; a tag window is the montage's.
        // no key: this relinks a montage that is already running, so nothing new was predicted —
        // which is why this entry declares the section and nothing else
        NodeModel askLink = callServer(model, link, "next", RPC_HEAVY_NEXT, 1600, qy);
        setInputConstant(askLink, EventParams.portId(0), FINISHER_SECTION);
    }

    private static void dodgeBlock(
            CustomGraphModelImpl model,
            String action,
            Montages montages,
            NodeModel anyPlaying,
            NodeModel armed,
            float y) {
        NodeModel pressed = InputExample.event(model, action, y);
        // and V rolls out of one, which is what a dodge is for — see blockedGate
        NodeModel busy = branch(model, pressed, "started", blockedGate(model, anyPlaying, 0, y + 220), "out", 320, y);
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
        NodeModel play = InputExample.playMontage(model, montages.dodge(), 820, y);
        wire(model, section, "out", play, "startingSection");
        wire(model, isArmed, "trueExec", play, "trigger");
        NodeModel askDodge = callServer(model, play, "next", RPC_DODGE, 1360, y);
        key(model, askDodge, play);
        wire(model, section, "out", askDodge, EventParams.portId(1));
        drawChain(model, isArmed, "falseExec", montages, 820, y + 400);
    }

    // ---- the server ----

    private static void serverBlock(
            CustomGraphModelImpl model, Map<String, NodeModel> entries, Montages montages, float y) {
        // ⚠️ The entries were made by declareRpcs, before anything called them; this lays them out
        // and reads their declared pins — p0 the key, p1 the section, p2 (light only) the jump flag.
        // draw / sheathe: play under the client's key, and record the state the client predicted
        NodeModel drawRequest = place(entries.get(RPC_DRAW), 0, y);
        NodeModel serveDraw = InputExample.playMontage(model, montages.draw(), 620, y);
        wire(model, drawRequest, "next", serveDraw, "trigger");
        wire(model, drawRequest, EventParams.portId(0), serveDraw, "predictionKey");
        setArmed(model, whenPlayed(model, serveDraw, 920, y), "trueExec", true, 1160, y);

        y += 360;
        NodeModel sheatheRequest = place(entries.get(RPC_SHEATHE), 0, y);
        NodeModel serveSheathe = InputExample.playMontage(model, montages.sheathe(), 620, y);
        wire(model, sheatheRequest, "next", serveSheathe, "trigger");
        wire(model, sheatheRequest, EventParams.portId(0), serveSheathe, "predictionKey");
        setArmed(model, whenPlayed(model, serveSheathe, 920, y), "trueExec", false, 1160, y);

        // light: a jump on the playing chain, or a fresh play from the named stage
        y += 300;
        NodeModel lightRequest = place(entries.get(RPC_LIGHT), 0, y);
        NodeModel which = addNode(model, BranchNode.class, new Vector2f(500, y));
        wire(model, lightRequest, "next", which, "in");
        wire(model, lightRequest, EventParams.portId(2), which, "cond");
        NodeModel jump = InputExample.montageFunction(model, "montageJumpToSection", montages.light(), 760, y);
        wire(model, lightRequest, EventParams.portId(1), jump, "sectionName");
        wire(model, which, "trueExec", jump, "trigger");
        // ⚠️ Aimed here too, by the server's own search: what the client's pick, riding its requests, is held to
        // (MotionWarpingIntentBlock.hold) — the same thing goes the client's way, one too far from the server's goes
        // the
        // server's, and one the server did not find is taken only on a body the server has where the client says.
        // The snow sword's moves look on the steering client alone instead (ComboGraphs.aimFunction, doc 54 §10).
        NodeModel aimed = aim(model, which, "falseExec", 760, y + 200);
        NodeModel serveLight = InputExample.playMontage(model, montages.light(), 1980, y + 200);
        wire(model, lightRequest, EventParams.portId(1), serveLight, "startingSection");
        wire(model, lightRequest, EventParams.portId(0), serveLight, "predictionKey");
        wire(model, aimed, PortIds.out(3), serveLight, "trigger");

        if (montages.heavy() != null) {
            y += 800;
            NodeModel heavyRequest = place(entries.get(RPC_HEAVY), 0, y);
            NodeModel serveHeavy = InputExample.playMontage(model, montages.heavy(), 620, y);
            wire(model, heavyRequest, "next", serveHeavy, "trigger");
            wire(model, heavyRequest, EventParams.portId(0), serveHeavy, "predictionKey");
            wire(model, heavyRequest, EventParams.portId(1), serveHeavy, "startingSection");
            if (montages.finisher()) {
                // ⚠️ A queued link is not a play: the server relinks its own copy of the montage
                // that is already running, and the copy carries on into the finisher by itself —
                // there is no prediction key here because nothing new was started, which is why
                // this entry declares the section alone.
                y += 300;
                NodeModel nextRequest = place(entries.get(RPC_HEAVY_NEXT), 0, y);
                NodeModel serveLink =
                        InputExample.montageFunction(model, "montageSetNextSection", montages.heavy(), 620, y);
                setInputConstant(serveLink, "sectionNameToChange", HEAVY_SECTION);
                wire(model, nextRequest, EventParams.portId(0), serveLink, "nextSection");
                wire(model, nextRequest, "next", serveLink, "trigger");
            }
        }

        y += 400;
        NodeModel dodgeRequest = place(entries.get(RPC_DODGE), 0, y);
        NodeModel serveDodge = InputExample.playMontage(model, montages.dodge(), 620, y);
        wire(model, dodgeRequest, "next", serveDodge, "trigger");
        wire(model, dodgeRequest, EventParams.portId(0), serveDodge, "predictionKey");
        wire(model, dodgeRequest, EventParams.portId(1), serveDodge, "startingSection");
    }

    private static NodeModel place(NodeModel node, float x, float y) {
        node.setPosition(new Vector2f(x, y));
        return node;
    }

    // ---- what the montages say back, on every copy ----

    private static void notifyBlock(
            CustomGraphModelImpl model,
            Montages montages,
            LightState light,
            VariableDeclarationModelBase buffer,
            String knockUp,
            float y) {
        // ---- the combo window opening spends a press that was too early ----
        //
        // On Tag Changed fires on the open AND the close (with `held` telling them apart), and on
        // every copy: the gate on the driving copy is inside spendBuffer.
        NodeModel opened = addEvent(model, AbilitySystemComponent.ON_TAG_CHANGED, new Vector2f(0, y));
        setFilter(opened, "tag", COMBO_WINDOW.name());
        NodeModel isOpen = branch(model, opened, "next", opened, "held", 320, y);
        spendBuffer(model, montages, light, buffer, isOpen, "trueExec", y - 500);

        // ---- the cancel window opening spends a press that was too early ----
        //
        // ⚠️⚠️ Without this the interrupt only works for a press made INSIDE the window, and a player
        // does not watch for windows — they press while they are still watching the swing. The press
        // was remembered (attackBuffer) and then expired, so the heavy or the dodge played its whole
        // recovery and the attack arrived after it: "it still plays a bit of the montage first", which
        // is exactly what a buffer exists to prevent and what the combo chain already does with its own
        // window. Same shape as spendBuffer, one step shorter: this starts the chain rather than
        // advancing it.
        NodeModel cancelChanged = addEvent(model, AbilitySystemComponent.ON_TAG_CHANGED, new Vector2f(-320, y + 1200));
        setFilter(cancelChanged, "tag", SwordCharacterExample.CANCEL_WINDOW.name());
        NodeModel cancelOpened = branch(model, cancelChanged, "next", cancelChanged, "held", 0, y + 1200);
        // only on the driving copy: a notify fires on every copy, and the server replays what the
        // request below asks for — see spendBuffer's note
        NodeModel driving = addFunction(model, ScriptContext.class, "isLocallyControlled", new Vector2f(320, y + 1400));
        NodeModel mine = branch(model, cancelOpened, "trueExec", driving, MemberNodes.RESULT, 560, y + 1200);
        var buffered = model.createVariableNode(buffer, new Vector2f(560, y + 1400), null, null);
        NodeModel waiting = addNode(model, GreaterThanNode.class, new Vector2f(800, y + 1400));
        model.createWire(port(waiting, "a", true), buffered.getOutputPort());
        setInputConstant(waiting, "b", 0f);
        NodeModel cutIn = branch(model, mine, "trueExec", waiting, "out", 1040, y + 1200);
        NodeModel spent = setBuffer(model, cutIn, "trueExec", 0f, 1280, y + 1200);
        NodeModel firstStage = InputExample.playMontage(model, montages.light(), 1560, y + 1200);
        setInputConstant(firstStage, "startingSection", "1");
        wire(model, spent, "next", firstStage, "trigger");
        // the same request the first stage makes when a key starts it — the key it was predicted
        // under, section 1, and no jump, because this STARTS the chain rather than advancing it
        NodeModel askCut = callServer(model, firstStage, "next", RPC_LIGHT, 2100, y + 1200);
        key(model, askCut, firstStage);
        setInputConstant(askCut, EventParams.portId(1), "1");
        setInputConstant(askCut, EventParams.portId(2), false);

        // ---- the hit's DAMAGE (doc 32 / doc 33 §21): NOT HERE ANY MORE
        //
        // ⚠️⚠️⚠️ This used to be a payload read and an Apply Damage, and the amount was typed twice,
        // once into the window's payload and once into the node. The window names an effect now
        // (SwordCharacterExample.swingDamage), so the hit IS the gameplay effect: the shipped
        // formula reads the attacker's es:attack_power and the victim's es:armor, the window's Set
        // By Caller rows arrive in its spec, and the authority check, the invulnerability bypass
        // and the knockback all come with it. The On Hit below is the knock-up's, not the damage's.
        //
        // ⚠️ Two things that were wrong here and are gone with it:
        //   * the knockback was DOUBLE. LivingEntity.hurt applies 0.4 of its own to every hit
        //     (LivingEntity:1252), and this added another 0.4 on top — the node's own comment said
        //     "vanilla's own swing is about 0.4", believing hurt() applied none.
        //   * the damage was a number, so it could not read armour, could not bring an effect along
        //     and could not be changed by a buff.
        //
        // The Apply Damage node still exists and is still the right tool for a hit that is not a
        // gameplay effect — a trap, a falling rock. It is Unreal's UGameplayStatics::ApplyDamage.

        // ---- the knock-up, off the same window's Set By Caller
        //
        // ⚠️⚠️ Still wired by hand, and NOT because the damage above it failed to move: a knock-up
        // is a LAYERED MOVE, and no effect component queues one. The effect carries everything an
        // effect can carry — the numbers, the tags, the conditional effects — and this carries the
        // one thing it cannot. Both arrive off the same hit without either knowing about the other:
        // this On Hit through the attacking body's delegate, and the ability system as the window's
        // action (AbilitySystemComponent.onHit), which HitEvents runs after every listener — so the
        // knock-up is queued before the effect's own hurt() and knockback land (doc 41 §6.3).
        //
        // ⚠️⚠️ NO branch on WHICH stage, and that is the point of reading the height off the notify:
        // every stage of the chain runs these nodes, and the ones that do not launch carry a zero.
        // Which swing throws a body into the air is then an edit on the montage beside its animation
        // (SwordCharacterExample.FINISHER_LAUNCH), exactly as its damage is, rather than a shape in
        // this graph that has to be found and understood before it can be changed.
        //
        // ⚠️ The server's alone, with no branch for it: Queue Layered Move is authority-only here (stricter than
        // Unreal's, which any end may call), since a layered move a client started on its own is one the next
        // correction removes — a client hearing its own copy of the hit skips it, and the victim does not twitch.
        NodeModel hit =
                addEvent(model, com.lowdragmc.entitystudio.runtime.collision.Body.ON_HIT, new Vector2f(0, y + 800));
        setFilter(hit, "window", DAMAGE_WINDOW);
        NodeModel height =
                addFunction(model, CombatLibrary.class, "getHitSetByCallerMagnitude", new Vector2f(320, y + 1000));
        setInputConstant(height, "dataTag", CharacterExample.LAUNCH_TAG.name());
        // ⚠️⚠️ And nothing is queued at all on a stage that carries no height. Letting the move run
        // and stay silent is NOT the same: a queued move drives the body for its duration, so every
        // mob a light swing touched would be taken away from vanilla — no knockback, no AI — for a
        // second, with nothing on screen to say why.
        NodeModel launches = addNode(
                model,
                com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode.class,
                new Vector2f(500, y + 1000));
        wire(model, height, MemberNodes.RESULT, launches, "a");
        setInputConstant(launches, "b", 0f);
        NodeModel lifts = branch(model, hit, "next", launches, "out", 700, y + 800);
        NodeModel throwUp =
                addFunction(model, MovementComponent.class, "queueLayeredMove", new Vector2f(1000, y + 800));
        // ⚠️ The move first: naming it is what gives this node its height pin.
        setOption(throwUp, "move", knockUp);
        wire(model, lifts, "trueExec", throwUp, "trigger");
        wire(model, hit, "target", throwUp, "body");
        wire(model, height, MemberNodes.RESULT, throwUp, PinExpansions.pinId("move", KnockUpExample.HEIGHT));
    }

    // ---- pieces ----

    /** A branch entered from {@code from.port}, deciding on {@code cond.condPort}. */
    private static NodeModel branch(
            CustomGraphModelImpl model,
            NodeModel from,
            String port,
            NodeModel cond,
            String condPort,
            float x,
            float y) {
        NodeModel node = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, from, port, node, "in");
        wire(model, cond, condPort, node, "cond");
        return node;
    }

    /**
     * <b>{@code Has Tag(state.cancelable)}</b> — whether whatever is playing has reached the part of
     * itself it is willing to be cut short in: the tag a {@code Tag Window} on the montage holds.
     *
     * <p>Two readers, and they are two <i>nodes</i> rather than one shared one on purpose: a pure node
     * is pulled by whoever reads it, so the movement handler and the attack handler each get the answer
     * for their own frame. Sharing one would be the same answer read twice, which is fine — and
     * indistinguishable on screen from a wire drawn across the whole graph, which is not.
     */
    private static NodeModel cancelable(CustomGraphModelImpl model, float x, float y) {
        return hasTag(model, SwordCharacterExample.CANCEL_WINDOW, x, y);
    }

    /** {@code Has Tag(state.combo_window)} — a light stage, or the heavy, is inside its combo window. */
    private static NodeModel comboWindowOpen(CustomGraphModelImpl model, float x, float y) {
        return hasTag(model, COMBO_WINDOW, x, y);
    }

    /** {@code Has Matching Gameplay Tag(tag)} on the owner — the target pin unwired. */
    private static NodeModel hasTag(CustomGraphModelImpl model, GameplayTag tag, float x, float y) {
        NodeModel node = addFunction(model, AbilitySystemComponent.class, "hasMatchingGameplayTag", new Vector2f(x, y));
        setInputConstant(node, "tagToCheck", tag.name());
        return node;
    }

    /**
     * <b>"Something is playing that is not willing to be cut short"</b> — the gate <i>every</i> combat
     * key asks, on the {@code out} pin.
     *
     * <p>⚠️⚠️ This is the difference between "the light attack may interrupt a recovery" and "anything
     * may". The first version only taught the attack key about the window, which left R and V and the
     * heavy still refusing to start until the montage was completely over — so a recovery was
     * interruptible by exactly one of the four things a player might press, which is not a rule anybody
     * could guess. A window that says "cut me" says it to everyone; <i>what</i> may cut in is still the
     * graph's to decide, and the graph's answer here is "whatever the player pressed".
     */
    private static NodeModel blockedGate(CustomGraphModelImpl model, NodeModel anyPlaying, float x, float y) {
        NodeModel cancelable = cancelable(model, x, y + 200);
        NodeModel free = addNode(model, NotNode.class, new Vector2f(x + 160, y + 200));
        wire(model, cancelable, MemberNodes.RESULT, free, "in");
        NodeModel blocked = addNode(model, AndNode.class, new Vector2f(x + 160, y + 100));
        wire(model, anyPlaying, MemberNodes.RESULT, blocked, "in1");
        wire(model, free, "out", blocked, "in2");
        return blocked;
    }

    /** {@code Get Anim Variable(Armed)} — a bool, read from the owner's blueprint. */
    private static NodeModel animVar(CustomGraphModelImpl model, float x, float y) {
        NodeModel node = addNode(model, EsAnimVariableNodes.GetAnimVariable.class, new Vector2f(x, y));
        setInputConstant(node, EsAnimVariableNodes.VAR_PIN, ARMED);
        setOption(node, EsAnimVariableNodes.TYPE_OPTION, EsAnimVariableNodes.VarKind.BOOL);
        return node;
    }

    /** {@code Set Anim Variable(Armed = value)}, appended to the chain. */
    private static NodeModel setArmed(
            CustomGraphModelImpl model, NodeModel from, String port, boolean value, float x, float y) {
        NodeModel node = addNode(model, EsAnimVariableNodes.SetAnimVariable.class, new Vector2f(x, y));
        setInputConstant(node, EsAnimVariableNodes.VAR_PIN, ARMED);
        setOption(node, EsAnimVariableNodes.TYPE_OPTION, EsAnimVariableNodes.VarKind.BOOL);
        setInputConstant(node, "value", value);
        wire(model, from, port, node, "trigger");
        return node;
    }

    /** Is the light chain playing, and which stage — {@code Parse Number} of the section's name. */
    private static LightState lightState(CustomGraphModelImpl model, Montages montages, float x, float y) {
        NodeModel playing = InputExample.montageFunction(model, "montageIsPlaying", montages.light(), x, y);
        NodeModel position = InputExample.montageFunction(model, "montageGetPosition", montages.light(), x, y + 80);
        NodeModel section =
                InputExample.montageFunction(model, "montageGetCurrentSection", montages.light(), x, y + 160);
        NodeModel stage = addNode(model, ParseNumberNode.class, new Vector2f(x + 240, y + 80));
        wire(model, section, MemberNodes.RESULT, stage, "in");
        return new LightState(playing, position, stage);
    }

    /**
     * {@code from.next} continued only when the play actually happened — {@code Play Montage}'s
     * {@code next} runs whether or not anything played, and a state flipped for a montage that was
     * not there would swap the locomotion set with nothing covering it.
     */
    private static NodeModel whenPlayed(CustomGraphModelImpl model, NodeModel play, float x, float y) {
        NodeModel played = addNode(model, GreaterThanNode.class, new Vector2f(x, y + 140));
        wire(model, InputExample.played(model, play, "instanceId"), MemberNodes.VALUE, played, "a");
        setInputConstant(played, "b", 0f);
        return branch(model, play, "next", played, "out", x, y);
    }

    /** Play the draw, note the state, tell the server — from a sheathed body. */
    private static void drawChain(
            CustomGraphModelImpl model, NodeModel from, String port, Montages montages, float x, float y) {
        NodeModel play = InputExample.playMontage(model, montages.draw(), x, y);
        wire(model, from, port, play, "trigger");
        NodeModel played = whenPlayed(model, play, x + 300, y);
        NodeModel noted = setArmed(model, played, "trueExec", true, x + 540, y);
        key(model, callServer(model, noted, "next", RPC_DRAW, x + 800, y), play);
    }

    private static void sheatheChain(
            CustomGraphModelImpl model, NodeModel from, String port, Montages montages, float x, float y) {
        NodeModel play = InputExample.playMontage(model, montages.sheathe(), x, y);
        wire(model, from, port, play, "trigger");
        NodeModel played = whenPlayed(model, play, x + 300, y);
        NodeModel noted = setArmed(model, played, "trueExec", false, x + 540, y);
        key(model, callServer(model, noted, "next", RPC_SHEATHE, x + 800, y), play);
    }

    /**
     * A call to one of the entries {@link #declareRpcs} made. Its argument pins are the entry's
     * declaration, mirrored, so the caller fills them in by position — {@link #key} for the
     * prediction key, a constant or a wire for the rest.
     */
    private static NodeModel callServer(
            CustomGraphModelImpl model, NodeModel from, String port, String rpc, float x, float y) {
        NodeModel ask = addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(x, y));
        setOption(ask, "name", rpc);
        wire(model, from, port, ask, "trigger");
        return ask;
    }

    /** The prediction key: from the play that made it, or zero when nothing was predicted here. */
    private static void key(CustomGraphModelImpl model, NodeModel ask, @Nullable NodeModel keyFrom) {
        if (keyFrom != null) {
            wire(model, InputExample.played(model, keyFrom, "key"), MemberNodes.VALUE, ask, EventParams.portId(0));
        } else {
            setInputConstant(ask, EventParams.portId(0), 0);
        }
    }

    /**
     * <b>Every rpc this script has, declared before anything calls one.</b>
     *
     * <p>⚠️ Up front, and that is not tidiness: a call node's argument pins <i>are</i> the entry's
     * declaration ({@code EsScriptNodes.defineRpcInputs} reads it out of the graph), so an entry
     * built after its callers would leave them with no pins to wire. {@link #serverBlock} takes
     * these same nodes and lays them out where the server side reads.
     *
     * <p>What each one carries is what it used to pack into a compound with the {@code mc/nbt}
     * nodes: the key the client predicted under, which section it asked for, and — for the light
     * chain — whether the server should jump the montage that is already playing.
     */
    private static Map<String, NodeModel> declareRpcs(CustomGraphModelImpl model, Montages montages) {
        Map<String, NodeModel> entries = new LinkedHashMap<>();
        entries.put(RPC_DRAW, entry(model, RPC_DRAW, key()));
        entries.put(RPC_SHEATHE, entry(model, RPC_SHEATHE, key()));
        entries.put(
                RPC_LIGHT, entry(model, RPC_LIGHT, key(), section(), new EventParams.Param(JUMP, TypeHandles.BOOL)));
        // ⚠️ Under the same conditions serverBlock lays them out under. Declared unconditionally,
        // the two heavy entries were left at (0,0) on a character with no heavy montage — stacked on
        // top of whatever is there, invisible, and still in the rpc table.
        if (montages.heavy() != null) {
            entries.put(RPC_HEAVY, entry(model, RPC_HEAVY, key(), section()));
            if (montages.finisher()) {
                entries.put(RPC_HEAVY_NEXT, entry(model, RPC_HEAVY_NEXT, section()));
            }
        }
        entries.put(RPC_DODGE, entry(model, RPC_DODGE, key(), section()));
        return entries;
    }

    private static EventParams.Param key() {
        return new EventParams.Param(KEY, TypeHandles.INT);
    }

    private static EventParams.Param section() {
        return new EventParams.Param(SECTION, TypeHandles.STRING);
    }

    private static NodeModel entry(CustomGraphModelImpl model, String rpc, EventParams.Param... params) {
        NodeModel request = addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 0));
        setOption(request, "name", rpc);
        InputExample.declare(request, params);
        return request;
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
    private static void spendBuffer(
            CustomGraphModelImpl model,
            Montages montages,
            LightState light,
            VariableDeclarationModelBase buffer,
            NodeModel from,
            String port,
            float y) {
        NodeModel local = addFunction(model, ScriptContext.class, "isLocallyControlled", new Vector2f(320, y + 200));
        NodeModel mine = branch(model, from, port, local, MemberNodes.RESULT, 560, y);
        var left = model.createVariableNode(buffer, new Vector2f(320, y + 320), null, null);
        NodeModel pressed = addNode(model, GreaterThanNode.class, new Vector2f(560, y + 320));
        model.createWire(port(pressed, "a", true), left.getOutputPort());
        setInputConstant(pressed, "b", 0f);
        NodeModel chainable = addNode(model, AndNode.class, new Vector2f(800, y + 320));
        wire(model, pressed, "out", chainable, "in1");
        wire(model, light.playing(), MemberNodes.RESULT, chainable, "in2");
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
        advanceLightChain(model, montages, light, spent, "next", 2100, y);
    }
}
