package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldTrigger;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputCodecs;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.script.EsMontageNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.nbt.NbtCreateNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.nbt.NbtGetNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.nbt.NbtSetNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.nbt.NbtValueType;
import org.jetbrains.annotations.Nullable;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.triggers.ChordTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector2f;

/**
 * <b>The controls, authored the way an author would author them.</b>
 *
 * <p>{@link CharacterExample}'s counterpart for the other half of a character. Same principle:
 * everything it produces is a document you can open, read, edit and break, and nothing it expresses
 * is beyond what a mouse can.
 *
 * <p><b>It is now mostly <i>not</i> authoring anything</b>, which is the point. Move, Jump, Sneak,
 * Sprint and the context binding them to the player's own keys are {@linkplain BuiltinInputs
 * built in} — every character has them, so no project should have to invent them, and a project that
 * did would have its own incompatible "Jump". What is left here is the part that is genuinely this
 * example's own:
 *
 * <pre>
 * Prone      an action of its own — C, held for a third of a second
 * Controls   the built-in bindings, PLUS that one key, PLUS the mouse
 * Script     six event nodes, wired to what each one means
 * </pre>
 *
 * <h2>The script is events, and nothing runs when nothing is pressed</h2>
 *
 * <pre>
 * [Move]   Triggered ─▶ Set Move Input(value)
 * [Jump]   Triggered ─▶ Set Flag(JUMP)
 * [Sprint] Triggered ─▶ Set Flag(SPRINT)
 * [Sneak]  Triggered ─▶ Set Flag(SNEAK) ─▶ Set Flag(DESCEND)
 * [Prone]  Triggered ─▶ Set Custom Flag(es:prone)
 * [Look]   Triggered ─▶ Add Control Rotation(value)
 * </pre>
 *
 * <p>⚠️ <b>There is no release handler and there does not need to be one.</b> The request is rebuilt
 * from nothing every tick, so a flag nobody set this tick is unset and a move nobody asked for is
 * zero. Letting go of a key stops the character because the event stops firing — not because
 * something wrote a zero.
 *
 * <p>⚠️ <b>Nothing here states the frame {@code forward} is measured in, and that is deliberate.</b>
 * {@code PlayerInputComponent} says it every tick from the host's own angles, along with the fact
 * that there is a controller at all ({@code MoveFlags.LOOK}). It was a node once, and a graph that
 * forgot to wire it produced a character that walked relative to itself — so it stopped being a
 * decision an author can forget. {@code Set Move Reference} is still there for the case where
 * forward genuinely should not mean "where I am looking" (a vehicle, a fixed camera), and this
 * example is not that case.
 */
public final class InputExample {

    private InputExample() {
    }

    /**
     * What {@link #build} produced — the two references a prefab points at, and the attack action
     * when the character was given one (null for the controls alone).
     */
    public record Built(String contextRef, String scriptRef, @Nullable String attackActionRef) {
    }

    /** The key the attack is on. Left mouse, as Unreal's third-person template binds it. */
    public static final String ATTACK_KEY = "key.mouse.left";

    /** How long C is held before the body goes down. Long enough not to fire on a stray tap. */
    private static final float PRONE_HOLD_SECONDS = 0.3f;

    /**
     * Writes the one action this example adds, the context, and the script.
     *
     * <p>Public and callable on its own, because a test fixture wants the controls without the
     * character: {@code EsFixtures.createPlayerPrefab} builds a body with no mesh and no animation
     * so that a movement assertion cannot be blamed on a rig, and it still needs keys.
     *
     * @param name the asset name prefix, matching {@link CharacterExample#install}'s
     */
    public static Built build(String name) {
        return build(name, null);
    }

    /**
     * The same, with an attack (doc 24 §7) when {@code attackMontageRef} names a montage: an
     * action on {@link #ATTACK_KEY}, and the script that predicts the montage locally, asks the
     * server, is served or refused, and hears the damage window on whichever side it is on.
     */
    public static Built build(String name, @Nullable String attackMontageRef) {
        return build(name, attackMontageRef, null, new float[4]);
    }

    /**
     * And with a dodge when {@code dodgeMontageRef} names the four-section montage
     * {@link CharacterExample#writeDodgeMontage} writes: one action on {@link #DODGE_KEY}, a
     * <b>tap of V while moving</b> — the roll of an action game, in whichever direction the
     * player is already going — and {@code dodgeStarts} the montage's section starts, of which the
     * script plays the first: this character's body turns to face its movement on its own
     * ({@code bodyLookLeash}), so "forward" is always the way it is going. The other three sections
     * are for a strafe-locked character, whose body does not turn.
     */
    public static Built build(String name, @Nullable String attackMontageRef,
                              @Nullable String dodgeMontageRef, float[] dodgeStarts) {
        String prone = CharacterExample.writeAsset(InputActionResource.INSTANCE, name + "Prone",
                new InputActionDef().valueType(InputValueType.BOOL));
        String attack = attackMontageRef == null ? null
                : CharacterExample.writeAsset(InputActionResource.INSTANCE, name + "Attack",
                        new InputActionDef().valueType(InputValueType.BOOL));
        String dodge = dodgeMontageRef == null ? null
                : CharacterExample.writeAsset(InputActionResource.INSTANCE, name + "Dodge",
                        new InputActionDef().valueType(InputValueType.BOOL));
        String context = CharacterExample.writeAsset(InputContextResource.INSTANCE,
                name + "Controls", controls(prone, attack, dodge));
        String script = CharacterExample.writeAsset(ScriptResource.INSTANCE, name + "Input",
                buildScript(prone, attack, attackMontageRef, dodge, dodgeMontageRef, dodgeStarts));
        return new Built(context, script, attack);
    }

    /**
     * The key the dodge is on: V, tapped while a direction is held. A raw key like the prone's C
     * — the roll is this example's own verb, not one of the game's — and not shift, which is the
     * built-in sneak: a tap on shift crouched for a tick and a hold went on sneaking, and a roll
     * that also ducks is two things on one key.
     */
    public static final String DODGE_KEY = "key.keyboard.v";

    /**
     * The built-in bindings, plus this example's own key, plus the mouse.
     *
     * <p>⚠️ <b>Copied rather than layered</b>, and the alternative is worth stating: two contexts
     * could be pushed at once — the built-in one plus a small one holding only Prone — and that is a
     * perfectly good arrangement for a mod adding a key to somebody else's character. It is not the
     * right one <i>here</i>, because this is the example an author reads to learn what a context is,
     * and "your character's controls are one document you can see all of" is the thing to teach
     * first. The stack is for overlays that come and go.
     *
     * <p>⚠️ <b>Prone is bound raw, and that is a real limitation rather than an oversight.</b> A
     * {@code KeyMapping} is registered at mod initialisation and an asset is read long afterwards,
     * so an authored action cannot make one: C cannot be rebound in the options screen and will
     * happily fire alongside anything else on that key. Every <i>built-in</i> binding is a
     * {@code vanilla:} mapping and has none of that problem — see {@link KeySpec}.
     */
    private static InputContextDef controls(String prone, @Nullable String attack, @Nullable String dodge) {
        // a copy, because a built-in is shared and read-only — see BuiltinInputs
        InputContextDef context = InputCodecs.readContext(InputCodecs.writeContext(
                BuiltinInputs.context(BuiltinInputs.DEFAULT_CONTROLS)));

        HoldTrigger hold = new HoldTrigger();
        hold.holdSeconds = PRONE_HOLD_SECONDS;
        context.bind(new InputBinding(KeySpec.raw("key.keyboard.c"),
                new InputMappingDef(prone).trigger(hold)));
        if (attack != null) {
            context.bind(new InputBinding(KeySpec.raw(ATTACK_KEY), new InputMappingDef(attack)));
        }
        if (dodge != null) {
            // A tap of V while moving: V PRESSED, chorded on the built-in Move — Unreal's Chord
            // Action trigger next to a Pressed one. The chord is implicit (V alone does nothing to
            // this action) and the press is the explicit trigger that makes the key matter at all:
            // an implicit on its own is satisfied by the chord alone, and this runtime evaluates
            // every mapping every frame, so walking by itself would dodge.
            ChordTrigger whileMoving = new ChordTrigger();
            whileMoving.chordAction = BuiltinInputs.MOVE;
            context.bind(new InputBinding(KeySpec.raw(DODGE_KEY),
                    new InputMappingDef(dodge).trigger(new PressedTrigger()).trigger(whileMoving)));
        }

        // ⚠️ The mouse — the one binding the built-in controls deliberately leave out, because
        // adding it is a decision. `mouse.x` is what the mouse ASKED FOR, before anything turned
        // anybody; binding it is what makes this prefab the thing that decides where the camera
        // goes, and it is also what stops the game turning the player as well.
        //
        // The alternative is `view.turned_yaw`, which is how far the camera ALREADY turned. That is
        // a fine thing to read — a lean, a flick-to-dodge — and a terrible thing to feed back into
        // Add Control Rotation, which is what the built-in context used to invite.
        context.bind(new InputBinding(KeySpec.axis(KeyCatalogue.MOUSE_X),
                new InputMappingDef(BuiltinInputs.LOOK)));
        context.bind(new InputBinding(KeySpec.axis(KeyCatalogue.MOUSE_Y),
                new InputMappingDef(BuiltinInputs.LOOK).modifier(swizzleForLook())));
        return context;
    }

    /** One event node per action, each wired to what that action means. */
    private static CompoundTag buildScript(String prone, @Nullable String attack,
                                           @Nullable String attackMontage, @Nullable String dodge,
                                           @Nullable String dodgeMontage, float[] dodgeStarts) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel move = event(model, BuiltinInputs.MOVE, 0);
        NodeModel setMove = GraphAuthoring.addNode(model, EsInputNodes.SetMoveInput.class,
                new Vector2f(320, 0));
        GraphAuthoring.wire(model, move, "triggered", setMove, "trigger");
        // one wire, because the action is declared Axis2D and the event's value pin is typed from
        // the asset — X is forward and Y is strafe, which is the convention the swizzles set up
        GraphAuthoring.wire(model, move, "value", setMove, "move");

        flagEvent(model, BuiltinInputs.JUMP, "JUMP", 180);
        flagEvent(model, BuiltinInputs.SPRINT, "SPRINT", 360);

        // ⚠️ ONE event, TWO flags. One key, two requests, and which one a mode reads is the mode's
        // business: shift is SNEAK to a body on the ground and DESCEND to one that is flying or
        // swimming. The first version of this script set only SNEAK, so a creative player holding
        // shift stopped sinking — which no unit test could see, and es_push caught by measuring the
        // descent rate against free fall.
        NodeModel sneak = event(model, BuiltinInputs.SNEAK, 540);
        NodeModel setSneak = flagNode(model, "SNEAK", 320, 540);
        NodeModel setDescend = flagNode(model, "DESCEND", 500, 540);
        GraphAuthoring.wire(model, sneak, "triggered", setSneak, "trigger");
        GraphAuthoring.wire(model, setSneak, "next", setDescend, "trigger");

        // The one that is not built in at either end: an authored action, and a flag claimed by name
        // from MoveFlags. Nothing between here and WalkingMode knows what "prone" is.
        NodeModel proneEvent = event(model, prone, 720);
        NodeModel setProne = GraphAuthoring.addNode(model, EsInputNodes.SetCustomFlag.class,
                new Vector2f(320, 720));
        GraphAuthoring.setOption(setProne, "flag", MoveFlags.PRONE_ID);
        GraphAuthoring.wire(model, proneEvent, "triggered", setProne, "trigger");

        // The camera, wired exactly like everything above it — same kind of entry node, same
        // Triggered pin, one line. It turns the view every frame and the five above fill a request
        // that is assembled once a tick, and an author needs to know neither of those things.
        NodeModel look = event(model, BuiltinInputs.LOOK, 900);
        NodeModel turn = GraphAuthoring.addNode(model, EsInputNodes.AddControlRotation.class,
                new Vector2f(320, 900));
        GraphAuthoring.wire(model, look, "triggered", turn, "trigger");
        // one wire: the action is Axis2D and the node takes one vector, so no break node between
        GraphAuthoring.wire(model, look, "value", turn, "look");
        if (attack != null && attackMontage != null) {
            attackGraph(model, attack, attackMontage);
        }
        if (dodge != null && dodgeMontage != null) {
            dodgeGraph(model, dodge, dodgeMontage, dodgeStarts);
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the attack (doc 24 §7) ----

    /** The script variables the attack graph writes, so a test — or a Details pane — can read them. */
    public static final String VAR_MONTAGE_STARTED = "MontageStarted";
    public static final String VAR_DODGE_SERVED = "DodgeServed";
    public static final String VAR_DODGE_REJECTED = "DodgeRejected";
    public static final String RPC_DODGE = "dodge";
    public static final String RPC_DODGE_REJECTED = "dodge_rejected";
    private static final String START = "start";
    public static final String VAR_ATTACK_SERVED = "AttackServed";
    public static final String VAR_ATTACK_REJECTED = "AttackRejected";
    public static final String VAR_DAMAGE_WINDOW = "DamageWindow";
    public static final String VAR_WINDOW_FX = "WindowFx";
    /** The RPC names, as the graph declares them. */
    public static final String RPC_ATTACK = "attack";
    public static final String RPC_ATTACK_REJECTED = "attack_rejected";
    private static final String KEY = "key";

    /**
     * Doc 24 §7, as nodes:
     * <pre>
     * Input Action(attack).Started ─► Play Montage(attack)            // predicted: the client's own key
     *                              └► Call Server RPC "attack"{key}
     * Server RPC "attack"{key} ─► Branch(Montage Is Playing?)
     *        no  ─► Play Montage(attack, predictionKey = key)          // the server's instance carries the key
     *        yes ─► Call Client RPC "attack_rejected"{key}
     * Client RPC "attack_rejected" ─► Stop Montage(attack)
     * On Montage Notify Begin ─► Switch Has Authority
     *        authority ─► DamageWindow := name                          // where a hit is judged
     *        remote    ─► WindowFx := name                              // where it is only shown
     * </pre>
     *
     * <p>Two things §7 draws that are not here. The input side has no {@code Switch Has Authority}:
     * an input event only ever fires on a client's tree, so its authority exit could never run —
     * a single-player host is a client tree talking to its integrated server's tree like any other.
     * And the rule the server applies is a real one rather than the constant §7 allowed a first
     * version: <i>one attack at a time</i>, judged by the server's own montage player — which is
     * also what makes the refusal reachable by a test that occupies the server's copy.
     */
    private static void attackGraph(CustomGraphModelImpl model, String attack, String montage) {
        // 1. the press: predict locally, ask the server with the key
        NodeModel pressed = event(model, attack, 1100);
        NodeModel predict = montageNode(model, EsMontageNodes.PlayMontage.class, montage, 320, 1100);
        GraphAuthoring.wire(model, pressed, "started", predict, "trigger");
        NodeModel keyTag = keyTag(model, predict, "key", 320, 1260);
        NodeModel ask = GraphAuthoring.addNode(model, EsScriptNodes.CallServerRpc.class,
                new Vector2f(760, 1100));
        GraphAuthoring.setOption(ask, "name", RPC_ATTACK);
        GraphAuthoring.wire(model, predict, "next", ask, "trigger");
        GraphAuthoring.wire(model, keyTag, "out", ask, "args");
        // 2. the server: one attack at a time, served under the client's key or refused
        NodeModel request = GraphAuthoring.addNode(model, EsScriptNodes.ServerRpc.class,
                new Vector2f(0, 1450));
        GraphAuthoring.setOption(request, "name", RPC_ATTACK);
        NodeModel key = readKey(model, request, 240, 1600);
        NodeModel busy = montageNode(model, EsMontageNodes.MontageIsPlaying.class, montage, 240, 1700);
        NodeModel gate = GraphAuthoring.addNode(model, BranchNode.class, new Vector2f(320, 1450));
        GraphAuthoring.wire(model, request, "next", gate, "in");
        GraphAuthoring.wire(model, busy, "playing", gate, "cond");
        NodeModel serve = montageNode(model, EsMontageNodes.PlayMontage.class, montage, 620, 1450);
        GraphAuthoring.wire(model, gate, "falseExec", serve, "trigger");
        GraphAuthoring.wire(model, key, "out", serve, "predictionKey");
        NodeModel served = setVar(model, VAR_ATTACK_SERVED, serve, "instanceId", 940, 1450);
        GraphAuthoring.wire(model, serve, "next", served, "trigger");
        NodeModel refuse = GraphAuthoring.addNode(model, EsScriptNodes.CallClientRpc.class,
                new Vector2f(620, 1620));
        GraphAuthoring.setOption(refuse, "name", RPC_ATTACK_REJECTED);
        GraphAuthoring.wire(model, gate, "trueExec", refuse, "trigger");
        GraphAuthoring.wire(model, request, "args", refuse, "args");
        NodeModel refused = setVar(model, VAR_ATTACK_REJECTED, key, "out", 940, 1620);
        GraphAuthoring.wire(model, refuse, "next", refused, "trigger");
        // 3. the refusal, back on the client: take the prediction back
        NodeModel rejection = GraphAuthoring.addNode(model, EsScriptNodes.ClientRpc.class,
                new Vector2f(0, 1850));
        GraphAuthoring.setOption(rejection, "name", RPC_ATTACK_REJECTED);
        NodeModel stop = montageNode(model, EsMontageNodes.StopMontage.class, montage, 320, 1850);
        GraphAuthoring.wire(model, rejection, "next", stop, "trigger");
        NodeModel rejectedKey = readKey(model, rejection, 320, 2000);
        NodeModel rejected = setVar(model, VAR_ATTACK_REJECTED, rejectedKey, "out", 620, 1850);
        GraphAuthoring.wire(model, stop, "next", rejected, "trigger");
        // 4. what every copy hears: the start, and the window — judged on one side, shown on the other
        NodeModel started = GraphAuthoring.addNode(model, EsMontageNodes.OnMontageStarted.class,
                new Vector2f(0, 2200));
        NodeModel noteStart = setVar(model, VAR_MONTAGE_STARTED, started, "montage", 320, 2200);
        GraphAuthoring.wire(model, started, "next", noteStart, "trigger");
        NodeModel window = GraphAuthoring.addNode(model, EsMontageNodes.OnMontageNotifyBegin.class,
                new Vector2f(0, 2400));
        NodeModel side = GraphAuthoring.addNode(model, EsScriptNodes.SwitchHasAuthority.class,
                new Vector2f(320, 2400));
        GraphAuthoring.wire(model, window, "next", side, "trigger");
        NodeModel judged = setVar(model, VAR_DAMAGE_WINDOW, window, "name", 620, 2400);
        GraphAuthoring.wire(model, side, "authority", judged, "trigger");
        NodeModel shown = setVar(model, VAR_WINDOW_FX, window, "name", 620, 2560);
        GraphAuthoring.wire(model, side, "remote", shown, "trigger");
    }

    /**
     * The dodge: the attack's shape again, with the section carried as <b>where the montage is
     * started</b>. This script always starts it at the first section — the roll forward, which for
     * a body that turns to face its movement is a roll the way the player is going — and sends the
     * start up with the key, so a strafe-locked variant of this graph only has to choose another.
     * <pre>
     * Input Action(dodge).Triggered ─► Play Montage(dodge, startAt = starts[0])   // predicted
     *                               └► Call Server RPC "dodge"{key, start}
     * Server RPC "dodge"{key, start} ─► Branch(Montage Is Playing(dodge)?)
     *        no  ─► Play Montage(dodge, startAt = start, predictionKey = key)
     *        yes ─► Call Client RPC "dodge_rejected"{key}
     * Client RPC "dodge_rejected" ─► Stop Montage(dodge)
     * </pre>
     */
    private static void dodgeGraph(CustomGraphModelImpl model, String dodge, String montage, float[] starts) {
        float y = 2800;
        NodeModel pressed = event(model, dodge, y);
        NodeModel predict = montageNode(model, EsMontageNodes.PlayMontage.class, montage, 320, y);
        GraphAuthoring.setInputConstant(predict, "startAt", starts[0]);
        // ⚠️ Triggered, not Started. Started means "this action began being evaluated", and for a
        // chorded action that is the moment the chord is met: the player starts walking, the Dodge
        // action goes None → Ongoing, and Started fires — so the first version of this graph rolled
        // on W and did nothing on the tap, whose transition is Ongoing → Triggered. The attack above
        // can listen to Started because it has no chord: its None → Triggered raises both.
        GraphAuthoring.wire(model, pressed, "triggered", predict, "trigger");
        NodeModel keyTag = keyTag(model, predict, "key", 320, y + 160);
        NodeModel startTag = GraphAuthoring.addNode(model, NbtSetNode.class, new Vector2f(720, y + 160));
        GraphAuthoring.setOption(startTag, "valueType", NbtValueType.FLOAT);
        GraphAuthoring.setInputConstant(startTag, "key", START);
        GraphAuthoring.setInputConstant(startTag, "value", starts[0]);
        GraphAuthoring.wire(model, keyTag, "out", startTag, "tag");
        NodeModel ask = GraphAuthoring.addNode(model, EsScriptNodes.CallServerRpc.class,
                new Vector2f(960, y));
        GraphAuthoring.setOption(ask, "name", RPC_DODGE);
        GraphAuthoring.wire(model, predict, "next", ask, "trigger");
        GraphAuthoring.wire(model, startTag, "out", ask, "args");
        y += 300;
        // the server: one dodge at a time, from the section the client asked for
        NodeModel request = GraphAuthoring.addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, y));
        GraphAuthoring.setOption(request, "name", RPC_DODGE);
        NodeModel key = readKey(model, request, 240, y + 150);
        NodeModel start = GraphAuthoring.addNode(model, NbtGetNode.class, new Vector2f(240, y + 250));
        GraphAuthoring.setOption(start, "valueType", NbtValueType.FLOAT);
        GraphAuthoring.setInputConstant(start, "key", START);
        GraphAuthoring.wire(model, request, "args", start, "tag");
        NodeModel busy = montageNode(model, EsMontageNodes.MontageIsPlaying.class, montage, 240, y + 350);
        NodeModel gate = GraphAuthoring.addNode(model, BranchNode.class, new Vector2f(320, y));
        GraphAuthoring.wire(model, request, "next", gate, "in");
        GraphAuthoring.wire(model, busy, "playing", gate, "cond");
        NodeModel serve = montageNode(model, EsMontageNodes.PlayMontage.class, montage, 620, y);
        GraphAuthoring.wire(model, gate, "falseExec", serve, "trigger");
        GraphAuthoring.wire(model, key, "out", serve, "predictionKey");
        GraphAuthoring.wire(model, start, "out", serve, "startAt");
        NodeModel served = setVar(model, VAR_DODGE_SERVED, serve, "instanceId", 940, y);
        GraphAuthoring.wire(model, serve, "next", served, "trigger");
        NodeModel refuse = GraphAuthoring.addNode(model, EsScriptNodes.CallClientRpc.class, new Vector2f(620, y + 170));
        GraphAuthoring.setOption(refuse, "name", RPC_DODGE_REJECTED);
        GraphAuthoring.wire(model, gate, "trueExec", refuse, "trigger");
        GraphAuthoring.wire(model, request, "args", refuse, "args");
        NodeModel refused = setVar(model, VAR_DODGE_REJECTED, key, "out", 940, y + 170);
        GraphAuthoring.wire(model, refuse, "next", refused, "trigger");
        // the refusal, on the client
        y += 450;
        NodeModel rejection = GraphAuthoring.addNode(model, EsScriptNodes.ClientRpc.class, new Vector2f(0, y));
        GraphAuthoring.setOption(rejection, "name", RPC_DODGE_REJECTED);
        NodeModel stop = montageNode(model, EsMontageNodes.StopMontage.class, montage, 320, y);
        GraphAuthoring.wire(model, rejection, "next", stop, "trigger");
        NodeModel rejectedKey = readKey(model, rejection, 320, y + 150);
        NodeModel rejected = setVar(model, VAR_DODGE_REJECTED, rejectedKey, "out", 620, y);
        GraphAuthoring.wire(model, stop, "next", rejected, "trigger");
    }

    private static NodeModel montageNode(CustomGraphModelImpl model,
                                         Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node> type,
                                         String montage, float x, float y) {
        NodeModel node = GraphAuthoring.addNode(model, type, new Vector2f(x, y));
        GraphAuthoring.setOption(node, "montage", montage);
        return node;
    }

    /** {@code {key: <from.port>}} — the one argument the attack RPCs carry. */
    private static NodeModel keyTag(CustomGraphModelImpl model, NodeModel from, String port, float x, float y) {
        NodeModel create = GraphAuthoring.addNode(model, NbtCreateNode.class, new Vector2f(x, y));
        NodeModel put = GraphAuthoring.addNode(model, NbtSetNode.class, new Vector2f(x + 200, y));
        // ⚠️ the enum constant, not its name — a String here leaves the option at its default
        GraphAuthoring.setOption(put, "valueType", NbtValueType.INT);
        GraphAuthoring.setInputConstant(put, "key", KEY);
        GraphAuthoring.wire(model, create, "out", put, "tag");
        GraphAuthoring.wire(model, from, port, put, "value");
        return put;
    }

    /** The key out of an RPC's arguments. */
    private static NodeModel readKey(CustomGraphModelImpl model, NodeModel rpc, float x, float y) {
        NodeModel get = GraphAuthoring.addNode(model, NbtGetNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(get, "valueType", NbtValueType.INT);
        GraphAuthoring.setInputConstant(get, "key", KEY);
        GraphAuthoring.wire(model, rpc, "args", get, "tag");
        return get;
    }

    private static NodeModel setVar(CustomGraphModelImpl model, String var, NodeModel from, String port,
                                    float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    /**
     * Puts the mouse's Y on the action's second component — one action carries both axes, and a
     * swizzle is how the second one gets there. The same shape the four movement keys use to feed
     * one 2D Move.
     */
    private static com.lowdragmc.entitystudio.runtime.input.modifiers.SwizzleModifier
            swizzleForLook() {
        var swizzle = new com.lowdragmc.entitystudio.runtime.input.modifiers.SwizzleModifier();
        swizzle.order = com.lowdragmc.entitystudio.runtime.input.modifiers.SwizzleModifier.Order.YXZ;
        return swizzle;
    }

    private static NodeModel event(CustomGraphModelImpl model, String action, float y) {
        NodeModel node = GraphAuthoring.addNode(model, EsInputNodes.InputActionEvent.class,
                new Vector2f(0, y));
        GraphAuthoring.setOption(node, EsInputNodes.ACTION_OPTION, action);
        return node;
    }

    private static NodeModel flagNode(CustomGraphModelImpl model, String flag, float x, float y) {
        NodeModel node = GraphAuthoring.addNode(model, EsInputNodes.SetFlag.class,
                new Vector2f(x, y));
        GraphAuthoring.setOption(node, "flag", flag);
        return node;
    }

    /** "While this action is triggering, this flag is set." The whole of three of the five. */
    private static void flagEvent(CustomGraphModelImpl model, String action, String flag, float y) {
        NodeModel node = event(model, action, y);
        GraphAuthoring.wire(model, node, "triggered", flagNode(model, flag, 320, y), "trigger");
    }
}
