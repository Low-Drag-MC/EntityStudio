package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveInputField;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PlayMontageAndWaitTask;
import com.lowdragmc.entitystudio.runtime.animation.MontageEvents;
import com.lowdragmc.entitystudio.runtime.animation.PlayMontageTask;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ItemUseLibrary;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputCodecs;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputContexts;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.modifiers.SwizzleModifier;
import com.lowdragmc.entitystudio.runtime.input.triggers.ChordTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.PrintNode;
import com.lowdragmc.kilagraph.blueprint.nodes.flow.SelectNode;
import com.lowdragmc.kilagraph.blueprint.nodes.string.TrimNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The controls, authored the way an author would: {@link CharacterExample}'s counterpart for the other half of a
 * character, every product a document you can open, read, edit and break.
 *
 * <p>It is now mostly not authoring anything, which is the point. Move, Jump, Sneak, Sprint and the context binding
 * them to the player's own keys are {@linkplain BuiltinInputs built in}: every character has them, and a project that
 * invented its own would have its own incompatible "Jump". What is left is this example's own:
 *
 * <pre>
 * Prone      an action of its own: C, held for a third of a second
 * Controls   the built-in bindings, plus that one key, plus the mouse
 * Script     seven event nodes, wired to what each one means
 * </pre>
 *
 * <p>The script is events, and nothing runs when nothing is pressed:
 *
 * <pre>
 * [Move]       Triggered ─▶ Set Character Input (Move ← value)
 * [Jump]       Triggered ─▶ Set Character Input (Jump)
 * [Sprint]     Triggered ─▶ Set Character Input (Sprint)
 * [Toggle Fly] Triggered ─▶ Set Character Input (Toggle Flight)
 * [Sneak]      Triggered ─▶ Set Character Input (Crouch, Descend)
 * [Prone]      Triggered ─▶ Set Character Input (Prone)
 * [Look]       Triggered ─▶ Add Control Rotation(value)
 * </pre>
 *
 * <p>Every write is one {@code Set Movement Input} with the character block's fields ticked, picked from the block's
 * declared fields, never typed in ({@link CharacterIntentBlock}).
 *
 * <p>There is no release handler, and none is needed: the request is rebuilt from nothing every tick, so a button
 * nobody pressed this tick is unset and a move nobody asked for is zero. Letting go stops the character because the
 * event stops firing, not because something wrote a zero.
 *
 * <p>Nothing here states the frame {@code forward} is measured in, deliberately: {@code PlayerInputComponent} says it
 * every tick from the host's own angles, along with the fact that there is a controller at all
 * ({@code MoveFlags.LOOK}). It was a node once, and a graph that forgot to wire it walked relative to itself, so it
 * stopped being a decision an author can forget. The character block's {@code Control Rotation} field is still there
 * for when forward should not mean "where I am looking" (a vehicle, a fixed camera).
 */
public final class InputExample {

    private InputExample() {}

    /**
     * What {@link #build} produced: the two references a prefab points at, and the attack action when the character
     * was given one (null for the controls alone).
     */
    public record Built(String contextRef, String scriptRef, @Nullable String attackActionRef) {}

    /** The key the attack is on. Left mouse, as Unreal's third-person template binds it. */
    public static final String ATTACK_KEY = "key.mouse.left";

    /** How long C is held before the body goes down. Long enough not to fire on a stray tap. */
    private static final float PRONE_HOLD_SECONDS = 0.3f;

    /** How much of the move is kept while an item is in use: Minecraft's {@code 0.2F} ({@code LocalPlayer.aiStep}). */
    static final float ITEM_USE_SPEED = 0.2f;

    /**
     * Writes the one action this example adds, the context, and the script.
     *
     * <p>Public and callable on its own, because a test fixture wants the controls without the character:
     * {@code EsFixtures.createPlayerPrefab} builds a body with no mesh and no animation so a movement assertion cannot
     * be blamed on a rig, and it still needs keys.
     *
     * @param name the asset name prefix, matching {@link CharacterExample#install}'s
     */
    public static Built build(String name) {
        return build(name, null);
    }

    /**
     * The same, with an attack (doc 24 §7) when {@code attackMontageRef} names a montage: an action on
     * {@link #ATTACK_KEY}, and the script that predicts the montage locally, asks the server to play it, and hears the
     * damage window on whichever side it is on.
     */
    public static Built build(String name, @Nullable String attackMontageRef) {
        return build(name, attackMontageRef, null, new float[4]);
    }

    /**
     * And with a dodge when {@code dodgeMontageRef} names the four-section montage
     * {@link CharacterExample#writeDodgeMontage} writes: one action on {@link #DODGE_KEY}, a tap of V while moving
     * (the roll of an action game, in whichever direction the player is already going), and {@code dodgeStarts} the
     * montage's section starts, of which the script plays the first: this character's body turns to face its movement
     * ({@code orientToMovement}), so "forward" is always the way it is going. The other three sections are for a
     * strafe-locked character, whose body does not turn.
     */
    public static Built build(
            String name, @Nullable String attackMontageRef, @Nullable String dodgeMontageRef, float[] dodgeStarts) {
        return build(name, attackMontageRef, dodgeMontageRef, dodgeStarts, false);
    }

    /**
     * And, with {@code itemUseSlows}, Minecraft's rule for a player using an item (eating, drawing a bow, blocking):
     * walking at a fifth of the speed ({@code LocalPlayer.aiStep}). In the script, where Minecraft has it — the input
     * end, before anything moves — from nodes any script has: Is Using Item, Select and Scale on the move. The mover
     * does nothing to the speed for an item; that no sprint starts while one is in use is its own rule, as
     * Minecraft's is.
     */
    public static Built build(
            String name,
            @Nullable String attackMontageRef,
            @Nullable String dodgeMontageRef,
            float[] dodgeStarts,
            boolean itemUseSlows) {
        String prone = CharacterExample.writeAsset(
                InputActionResource.INSTANCE, name + "Prone", new InputActionDef().valueType(InputValueType.BOOL));
        String attack = attackMontageRef == null
                ? null
                : CharacterExample.writeAsset(
                        InputActionResource.INSTANCE,
                        name + "Attack",
                        new InputActionDef().valueType(InputValueType.BOOL));
        String dodge = dodgeMontageRef == null
                ? null
                : CharacterExample.writeAsset(
                        InputActionResource.INSTANCE,
                        name + "Dodge",
                        new InputActionDef().valueType(InputValueType.BOOL));
        String context = CharacterExample.writeAsset(
                InputContextResource.INSTANCE, name + "Controls", controls(prone, attack, dodge));
        String script = CharacterExample.writeAsset(
                ScriptResource.INSTANCE,
                name + "Input",
                buildScript(prone, attack, attackMontageRef, dodge, dodgeMontageRef, dodgeStarts, itemUseSlows));
        return new Built(context, script, attack);
    }

    /**
     * The key the dodge is on: V, tapped while a direction is held. A raw key like the prone's C (the roll is this
     * example's own verb, not one of the game's), and not shift, the built-in sneak: a tap on shift crouched for a tick
     * and a hold went on sneaking, and a roll that also ducks is two things on one key.
     */
    public static final String DODGE_KEY = "key.keyboard.v";

    /**
     * The built-in bindings, plus this example's own key, plus the mouse.
     *
     * <p>Copied rather than layered. Two contexts could be pushed at once (the built-in one plus a small one holding
     * only Prone), a good arrangement for a mod adding a key to somebody else's character, but not here: this is the
     * example an author reads to learn what a context is, and "your character's controls are one document you can see
     * all of" is the thing to teach first. The stack is for overlays that come and go.
     *
     * <p>Prone is bound raw, a real limitation rather than an oversight: a {@code KeyMapping} is registered at mod
     * initialisation and an asset is read long afterwards, so an authored action cannot make one; C cannot be rebound
     * in the options screen and will fire alongside anything else on that key. Every built-in binding is a
     * {@code vanilla:} mapping and has none of that problem ({@link KeySpec}).
     */
    private static InputContextDef controls(String prone, @Nullable String attack, @Nullable String dodge) {
        // a copy, because a built-in is shared and read-only (see BuiltinInputs)
        InputContextDef context =
                InputCodecs.readContext(InputCodecs.writeContext(InputContexts.get(BuiltinInputs.DEFAULT_CONTROLS)));

        HoldTrigger hold = new HoldTrigger();
        hold.holdSeconds = PRONE_HOLD_SECONDS;
        context.bind(new InputBinding(KeySpec.raw("key.keyboard.c"), new InputMappingDef(prone).trigger(hold)));
        if (attack != null) {
            context.bind(new InputBinding(KeySpec.raw(ATTACK_KEY), new InputMappingDef(attack)));
        }
        if (dodge != null) {
            // A tap of V while moving: V Pressed, chorded on the built-in Move (Unreal's Chord Action trigger next to
            // a Pressed one). The chord is implicit and the press is the explicit trigger that makes the key matter:
            // an implicit alone is satisfied by the chord alone, and every mapping is evaluated every frame, so
            // walking by itself would dodge.
            ChordTrigger whileMoving = new ChordTrigger();
            whileMoving.chordAction = BuiltinInputs.MOVE;
            context.bind(new InputBinding(
                    KeySpec.raw(DODGE_KEY),
                    new InputMappingDef(dodge).trigger(new PressedTrigger()).trigger(whileMoving)));
        }

        // The mouse, the one binding the built-in controls deliberately leave out, because adding it is a decision.
        // `mouse.x` is what the mouse asked for, before anything turned anybody; binding it makes this prefab what
        // decides where the camera goes, and stops the game turning the player as well.
        //
        // The alternative, `view.turned_yaw`, is how far the camera already turned: fine to read (a lean, a
        // flick-to-dodge), terrible to feed back into Add Control Rotation, which the built-in context used to
        // invite.
        context.bind(new InputBinding(KeySpec.axis(KeyCatalogue.MOUSE_X), new InputMappingDef(BuiltinInputs.LOOK)));
        context.bind(new InputBinding(
                KeySpec.axis(KeyCatalogue.MOUSE_Y),
                new InputMappingDef(BuiltinInputs.LOOK).modifier(swizzleForLook())));
        return context;
    }

    /** One event node per action, each wired to what that action means. */
    private static CompoundTag buildScript(
            String prone,
            @Nullable String attack,
            @Nullable String attackMontage,
            @Nullable String dodge,
            @Nullable String dodgeMontage,
            float[] dodgeStarts,
            boolean itemUseSlows) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel move = event(model, BuiltinInputs.MOVE, 0);
        NodeModel setMove = GraphAuthoring.addMovementInput(model, new Vector2f(320, 0), CharacterIntentBlock.MOVE);
        GraphAuthoring.wire(model, move, "triggered", setMove, "trigger");
        // one wire, because the action is declared Axis2D and the event's value pin is typed from the asset; X is
        // forward and Y is strafe, the convention the swizzles set up
        if (itemUseSlows) {
            // Minecraft's 0.2 on both impulses while an item is in use (LocalPlayer.aiStep), on the move as asked for
            NodeModel using =
                    GraphAuthoring.addFunction(model, ItemUseLibrary.class, "isUsingItem", new Vector2f(-60, -120));
            NodeModel factor = GraphAuthoring.addNode(model, SelectNode.class, new Vector2f(100, -120));
            GraphAuthoring.setOption(factor, "type", TypeHandles.FLOAT.getIdentification());
            GraphAuthoring.wire(model, using, MemberNodes.RESULT, factor, "cond");
            GraphAuthoring.setInputConstant(factor, "ifTrue", ITEM_USE_SPEED);
            GraphAuthoring.setInputConstant(factor, "ifFalse", 1f);
            NodeModel slowed = GraphAuthoring.addNode(model, VectorNodes.Scale.class, new Vector2f(220, -60));
            GraphAuthoring.wire(model, move, "value", slowed, "in");
            GraphAuthoring.wire(model, factor, "out", slowed, "scale");
            GraphAuthoring.wire(model, slowed, "out", setMove, pin(CharacterIntentBlock.MOVE));
        } else {
            GraphAuthoring.wire(model, move, "value", setMove, pin(CharacterIntentBlock.MOVE));
        }

        inputEvent(model, BuiltinInputs.JUMP, 180, CharacterIntentBlock.JUMP);
        // no gate on the sprint for an item: the mover already starts none while one is in use, and lets one already
        // running go on, both as Minecraft does (CharacterMoveBlock)
        inputEvent(model, BuiltinInputs.SPRINT, 360, CharacterIntentBlock.SPRINT);

        // Creative flight is here, in the character's own script, and nowhere else. Vanilla's double tap is switched
        // off for a driven player, so a prefab that does not wire this line has no creative flight at all, which is
        // the point: a dragon's mover says nothing about flying by not saying it. The request is an edge (the button
        // flips a replicated state bit), so a Triggered pin is right and a Held one would flicker.
        inputEvent(model, BuiltinInputs.TOGGLE_FLY, 270, CharacterIntentBlock.TOGGLE_FLIGHT);

        // One event, two fields: which request a mode reads is the mode's business, Crouch for a body on the ground,
        // Descend for one flying or swimming. Setting only the crouch left a creative player holding shift unable to
        // sink, which no unit test could see (a scenario caught it by measuring the descent rate against free fall).
        inputEvent(model, BuiltinInputs.SNEAK, 540, CharacterIntentBlock.CROUCH, CharacterIntentBlock.DESCEND);

        // the one not built in at the input end: an authored action, bound raw to C, writing the character block's
        // Prone
        inputEvent(model, prone, 720, CharacterIntentBlock.PRONE);

        // The camera, wired like everything above it: same entry node, same Triggered pin, one line. It turns the
        // view every frame while the ones above fill a request assembled once a tick, and an author needs to know
        // neither.
        NodeModel look = event(model, BuiltinInputs.LOOK, 900);
        NodeModel turn = GraphAuthoring.addFunction(
                model, ControllerComponent.class, "addControlRotation", new Vector2f(320, 900));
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

    // ---- the attack and the roll (doc 24 §7) ----

    /** The RPC names, as the graph declares them. */
    public static final String RPC_ATTACK = "attack";

    public static final String RPC_DODGE = "dodge";
    private static final String KEY = "key";
    private static final String START = "start";

    /**
     * Doc 24 §7, as nodes:
     * <pre>
     * Input Action(attack).Started ─► Branch(Montage Is Playing?)
     *        no  ─► Play Montage(attack)                                 // predicted: the client's own key
     *               └► Call Server RPC "attack"{key}
     * Server RPC "attack"{key} ─► Play Montage(attack, predictionKey = key)   // the server's instance carries the key
     * On Montage Notify Begin ─► Switch Has Authority
     *        authority ─► Print("DamageWindow …")                        // where a hit is judged: put it here
     * </pre>
     *
     * <p>One gate, on the client, and the server mirrors what the client decided. "Not while a montage is playing"
     * (any montage, so an attack does not cut a roll short and a roll does not cut an attack) is asked where the press
     * happens. Unreal's montage has no "uninterruptible" flag either: {@code Montage_Play} always replaces what is on
     * the slot, and whether it may is the caller's rule. The server plays what it is told under the client's key, as a
     * plain {@code ACharacter} with a Server RPC does; the replication layer confirms the client's prediction by that
     * key and never takes an unconfirmed one back on its own ({@code MontageReplication}).
     *
     * <p>A second gate on the server, with an {@code attack_rejected} Client RPC that stopped the client's prediction,
     * was removed: it could only fire when the two copies disagreed (the server's copy still in the tail of the
     * previous montage, or a server-only montage the client was never told about), and then it yanked a legitimate
     * press back a round trip later. That is GAS's rollback, which GAS needs because an ability can be refused for
     * reasons the client cannot see; this example has none. A server-authoritative interruption (a stun) is its own
     * montage, replicated down, and {@code Stop All Montages} ends the attack on every copy.
     *
     * <p>Two things §7 draws that are not here. The input side has no {@code Switch Has Authority}: an input event
     * only fires on a client's tree, so its authority exit could never run (a single-player host is a client tree
     * talking to its integrated server's tree like any other). And the damage window's authority exit prints rather
     * than judges: the window is a plain notify window, not an Attack Window, so no hit reaches this script. The sword
     * example judges hits (an Attack Window and On Hit).
     */
    private static void attackGraph(CustomGraphModelImpl model, String attack, String montage) {
        // 1. the press: unless something is already playing, predict locally and ask the server
        NodeModel pressed = event(model, attack, 1100);
        NodeModel busyHere = montageFunction(model, "montageIsPlaying", "", 160, 1260);
        NodeModel gateHere = GraphAuthoring.addNode(model, BranchNode.class, new Vector2f(320, 1100));
        GraphAuthoring.wire(model, pressed, "started", gateHere, "in");
        GraphAuthoring.wire(model, busyHere, MemberNodes.RESULT, gateHere, "cond");
        NodeModel predict = playMontage(model, montage, 560, 1100);
        GraphAuthoring.wire(model, gateHere, "falseExec", predict, "trigger");
        // 2. the server serves it under the client's key (the client owns the decision, see the javadoc). Declared
        // first: a call node's pins are the entry's, so the entry has to exist to mirror.
        NodeModel request = GraphAuthoring.addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 1450));
        GraphAuthoring.setOption(request, "name", RPC_ATTACK);
        declare(request, new EventParams.Param(KEY, TypeHandles.INT));
        NodeModel ask = GraphAuthoring.addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(1000, 1100));
        GraphAuthoring.setOption(ask, "name", RPC_ATTACK);
        GraphAuthoring.wire(model, predict, "next", ask, "trigger");
        GraphAuthoring.wire(model, played(model, predict, "key"), MemberNodes.VALUE, ask, EventParams.portId(0));
        NodeModel serve = playMontage(model, montage, 620, 1450);
        GraphAuthoring.wire(model, request, "next", serve, "trigger");
        GraphAuthoring.wire(model, request, EventParams.portId(0), serve, "predictionKey");
        // 3. the window: every copy hears it; the server is where a hit would be judged
        NodeModel window = GraphAuthoring.addEvent(model, MontageEvents.NOTIFY_BEGIN, new Vector2f(0, 2200));
        NodeModel side = GraphAuthoring.addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(320, 2200));
        GraphAuthoring.wire(model, window, "next", side, "trigger");
        NodeModel judge = GraphAuthoring.addNode(model, PrintNode.class, new Vector2f(620, 2200));
        // Print's value pin is dynamic and carries no constant of its own, so the text arrives on a wire: a Trim
        // with a constant input is the string literal KilaGraph has
        NodeModel text = GraphAuthoring.addNode(model, TrimNode.class, new Vector2f(320, 2360));
        GraphAuthoring.setInputConstant(text, "in", "DamageWindow is open on the server: judge the hit here");
        GraphAuthoring.wire(model, text, "out", judge, "value");
        GraphAuthoring.wire(model, side, "authority", judge, "trigger");
    }

    /**
     * The roll: the attack's shape again, with the section carried as where the montage is started. This script
     * always starts it at the first section (the roll forward, which for a body that turns to face its movement is a
     * roll the way the player is going) and sends the start up with the key, so a strafe-locked variant of this graph
     * only has to choose another.
     * <pre>
     * Input Action(dodge).Triggered ─► Branch(Montage Is Playing?)
     *        no  ─► Play Montage(dodge, startAt = starts[0])   // predicted
     *               └► Call Server RPC "dodge"{key, start}
     * Server RPC "dodge"{key, start} ─► Play Montage(dodge, startAt = start, predictionKey = key)
     * </pre>
     */
    private static void dodgeGraph(CustomGraphModelImpl model, String dodge, String montage, float[] starts) {
        float y = 2600;
        NodeModel pressed = event(model, dodge, y);
        NodeModel busyHere = montageFunction(model, "montageIsPlaying", "", 160, y + 160);
        NodeModel gateHere = GraphAuthoring.addNode(model, BranchNode.class, new Vector2f(320, y));
        // Triggered, not Started. Started means "this action began being evaluated", which for a chorded action is
        // the moment the chord is met: walking takes Dodge None → Ongoing and fires Started, so listening to it rolled
        // on W and did nothing on the tap (Ongoing → Triggered). The attack above can listen to Started because it
        // has no chord: its None → Triggered raises both.
        GraphAuthoring.wire(model, pressed, "triggered", gateHere, "in");
        GraphAuthoring.wire(model, busyHere, MemberNodes.RESULT, gateHere, "cond");
        NodeModel predict = playMontage(model, montage, 560, y);
        GraphAuthoring.setInputConstant(predict, "startingPosition", starts[0]);
        GraphAuthoring.wire(model, gateHere, "falseExec", predict, "trigger");
        // the server serves it under the client's key, from the section the client asked for: two declared
        // parameters, the key it was predicted under and where it started
        NodeModel request = GraphAuthoring.addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, y + 350));
        GraphAuthoring.setOption(request, "name", RPC_DODGE);
        declare(request, new EventParams.Param(KEY, TypeHandles.INT), new EventParams.Param(START, TypeHandles.FLOAT));
        NodeModel ask = GraphAuthoring.addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(1200, y));
        GraphAuthoring.setOption(ask, "name", RPC_DODGE);
        GraphAuthoring.wire(model, predict, "next", ask, "trigger");
        GraphAuthoring.wire(model, played(model, predict, "key"), MemberNodes.VALUE, ask, EventParams.portId(0));
        GraphAuthoring.setInputConstant(ask, EventParams.portId(1), starts[0]);
        y += 350;
        NodeModel serve = playMontage(model, montage, 620, y);
        GraphAuthoring.wire(model, request, "next", serve, "trigger");
        GraphAuthoring.wire(model, request, EventParams.portId(0), serve, "predictionKey");
        GraphAuthoring.wire(model, request, EventParams.portId(1), serve, "startingPosition");
    }

    /** Declares an rpc entry's parameters, the way the list on the node writes them. */
    static void declare(NodeModel entry, EventParams.Param... params) {
        GraphAuthoring.setOption(entry, EventParams.OPTION, EventParams.write(List.of(params)));
    }

    /** A script's {@code Play Montage} with its montage set, on the script's own body. */
    static NodeModel playMontage(CustomGraphModelImpl model, String montage, float x, float y) {
        NodeModel node = GraphAuthoring.addFunction(model, PlayMontageTask.class, "playMontage", new Vector2f(x, y));
        GraphAuthoring.setInputConstant(node, MONTAGE_TO_PLAY, montage);
        return node;
    }

    /** An ability's {@code Play Montage And Wait} with its montage set, on the ability's own body. */
    static NodeModel playMontageAndWait(CustomGraphModelImpl model, String montage, float x, float y) {
        NodeModel node = GraphAuthoring.addFunction(
                model, PlayMontageAndWaitTask.class, "playMontageAndWait", new Vector2f(x, y));
        GraphAuthoring.setInputConstant(node, MONTAGE_TO_PLAY, montage);
        return node;
    }

    /** The montage pin of both montage tasks: their {@code montageToPlay} parameter, Unreal's {@code MontageToPlay}. */
    static final String MONTAGE_TO_PLAY = "montageToPlay";

    /**
     * What a montage task's play was filed under ({@code key}, {@code instanceId}, {@code length}), read off its
     * {@code Async Task}, as Unreal's proxy's own properties are.
     */
    static NodeModel played(CustomGraphModelImpl model, NodeModel task, String property) {
        Vector2f at = new Vector2f(task.getPosition()).add(0, 260);
        NodeModel get = GraphAuthoring.addGetter(model, PlayMontageTask.class, property, at);
        GraphAuthoring.wire(model, task, MemberNodes.RESULT, get, ScriptTargets.PORT);
        return get;
    }

    /**
     * One of the animation blueprint's {@code Montage_*} functions ({@code montageIsPlaying}, {@code montageStop})
     * with its montage pin set; the target unwired, which is the script's own blueprint.
     */
    static NodeModel montageFunction(CustomGraphModelImpl model, String function, String montage, float x, float y) {
        NodeModel node =
                GraphAuthoring.addFunction(model, AnimationBlueprintComponent.class, function, new Vector2f(x, y));
        GraphAuthoring.setInputConstant(node, "montage", montage);
        return node;
    }

    /**
     * Puts the mouse's Y on the action's second component: one action carries both axes, and a swizzle is how the
     * second one gets there, as the four movement keys feed one 2D Move.
     */
    static SwizzleModifier swizzleForLook() {
        var swizzle = new SwizzleModifier();
        swizzle.order = SwizzleModifier.Order.YXZ;
        return swizzle;
    }

    static NodeModel event(CustomGraphModelImpl model, String action, float y) {
        NodeModel node = GraphAuthoring.addNode(model, EsInputNodes.InputActionEvent.class, new Vector2f(0, y));
        GraphAuthoring.setOption(node, EsInputNodes.ACTION_OPTION, action);
        return node;
    }

    /**
     * "While this action is triggering, these fields are set": one {@code Set Movement Input} with them ticked. The
     * whole of five of the seven.
     */
    static NodeModel inputEvent(CustomGraphModelImpl model, String action, float y, MoveInputField... fields) {
        NodeModel node = event(model, action, y);
        NodeModel set = GraphAuthoring.addMovementInput(model, new Vector2f(320, y), fields);
        GraphAuthoring.wire(model, node, "triggered", set, "trigger");
        return set;
    }

    /** The pin a one-pin field is written through. */
    static String pin(MoveInputField field) {
        return EsInputNodes.SetMovementInput.pinId(field);
    }

    /**
     * Faces where it runs while it sprints, the camera otherwise (the user's request, 11-08), for a body whose walk
     * has a four-way blend and whose run only a forward clip: walking, it faces the camera, so the angle to its travel
     * picks the strafe; sprinting a diagonal, it would otherwise face the camera and slide sideways. Unreal has no flag
     * for this either; a game's character script switches {@code bOrientRotationToMovement} with its gait, as here.
     *
     * <pre>
     * Tick ─► Set Orient To Movement(Is Sprinting)
     * </pre>
     *
     * <p>Whether the mover sprints, not whether the key is down: a held key that the sprint's rules turned down
     * (crouching, using an item) leaves the body on the camera.
     */
    static void faceTravelWhileSprinting(CustomGraphModelImpl model, float y) {
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, y));
        NodeModel sprinting = GraphAuthoring.addFunction(
                model, CharacterMovementComponent.class, "isSprinting", new Vector2f(0, y + 140));
        NodeModel face =
                GraphAuthoring.addSetter(model, PlayerInputComponent.class, "orientToMovement", new Vector2f(320, y));
        GraphAuthoring.wire(model, tick, "next", face, "trigger");
        GraphAuthoring.wire(model, sprinting, MemberNodes.RESULT, face, MemberNodes.VALUE);
    }
}
