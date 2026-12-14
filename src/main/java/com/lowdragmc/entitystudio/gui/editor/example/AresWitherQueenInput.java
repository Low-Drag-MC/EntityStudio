package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputCodecs;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputContexts;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.entitystudio.runtime.input.triggers.ChordBlockerTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.ChordTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.TapTrigger;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterEqualNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.LessThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AbsNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The Wither Queen's keys: which press is which row of the combo table, and the script for what is more than a press.
 *
 * <pre>
 *   left mouse    attack — tapped, or held past {@value #HOLD_SECONDS} s
 *   G             skill  — the same
 *   left ctrl     sprint, and the modifier that picks the sprint row
 *   left shift    the modifier that picks the crouch row — she never crouches
 *   left alt      dodge, whichever way the move keys point (back with none held)
 *   right mouse   block, for as long as it is held — and up again after anything that cut it;
 *                 pressed with left or right held, a parry to that side
 * </pre>
 *
 * <p>A row of the table is an input action: ten of them, each a key with a Tap or a Hold trigger, the modifier rows
 * Chorded on a modifier action — Unreal's Enhanced Input, where "hold sprint and tap attack" is decided in that engine
 * too. Each carries the input tag of its row ({@link AresMoves#ATTACK_TAP} …), which the framework presses on her
 * body; which ability that starts is the abilities' business ({@link AresMoves}). So the server never needs to know
 * which modifiers were held: the tag already says which row.
 *
 * <p>What the script still does is what is more than a press: the dodge and the parry carry which way in their event,
 * and the block key is a parry with a side held, a block without — so it presses the block's tag itself.
 *
 * <p>The modifiers are the physical keys, not the built-in Sprint and Sneak, which read vanilla's {@code key.sprint}
 * and {@code key.sneak}: with vanilla's Sprint or Sneak set to Toggle those say "held" from one press to the next, and
 * every tap after one press of ctrl would have been the dash. Sprinting itself still goes through the built-in action,
 * so the player's toggle still toggles it.
 *
 * <p>Tap and Hold share their threshold ({@value #HOLD_SECONDS} s), so every press is exactly one of them: let go
 * before it and it was a tap, hold to it and it is a hold. A tap therefore fires as the key comes up, not as it goes
 * down — the cost of one key meaning two moves, and Unreal's too.
 *
 * <p>The chord blockers are written here by {@link #bindKey}, in Unreal's order, where Unreal injects them itself
 * ({@code IEnhancedInputSubsystemInterface::InjectChordBlockers}: every mapping on the same key after a chorded one is
 * blocked by it); this runtime does not. One difference, kept on purpose: Unreal's blocker watches the chorded action,
 * this one the modifier. A tap fires for one frame and a chord here reads the other action's state from the frame
 * before, so a blocker watching a tap would miss it, where the held modifier is there for every frame of the press.
 * Holding sprint therefore silences the plain row for as long as it is held, which is what the table asks for anyway.
 *
 * <p>G, not F: F is vanilla's swap-hands, and nothing here can stop vanilla hearing it.
 */
public final class AresWitherQueenInput {

    private AresWitherQueenInput() {}

    public static final String ATTACK_KEY = "key.mouse.left";
    public static final String SKILL_KEY = "key.keyboard.g";
    public static final String DODGE_KEY = "key.keyboard.left.alt";
    public static final String BLOCK_KEY = "key.mouse.right";
    /** The sprint row's modifier — vanilla's default sprint key, read as the key itself. */
    public static final String SPRINT_MODIFIER_KEY = "key.keyboard.left.control";
    /** The crouch row's — vanilla's default sneak key, likewise. */
    public static final String CROUCH_MODIFIER_KEY = "key.keyboard.left.shift";

    /** Where a tap ends and a hold begins. */
    public static final float HOLD_SECONDS = 0.3f;

    /**
     * What {@link #build} wrote.
     *
     * @param targetingRef the context an aimed move adds while it aims — the two mouse buttons confirm and cancel
     */
    public record Built(
            String contextRef,
            String scriptRef,
            Map<String, String> actions,
            String sprintModifier,
            String crouchModifier,
            String dodgeAction,
            String blockAction,
            String targetingRef,
            String confirmAction,
            String cancelAction) {}

    /** One mapping on a key: an action, its trigger, and the modifier it is chorded on, if any. */
    private record Mapping(String action, InputTrigger trigger, @Nullable String chord) {}

    /** Writes her actions, context and script into {@code folder} — see {@code AresWitherQueenExample.install}. */
    public static Built build(String prefix, String folder) {
        // the rows, by the input tag each presses — the action is named after it
        Map<String, String> actions = new LinkedHashMap<>();
        // the ultimate's key sends its event instead (AresMoves.startsByEvent): the script below
        Map<String, String> byEvent = new LinkedHashMap<>();
        for (String input : AresMoves.inputs()) {
            boolean event = AresMoves.startsByEvent(input);
            String action = action(folder, prefix + actionName(input), event ? null : input);
            actions.put(input, action);
            if (event) {
                byEvent.put(input, action);
            }
        }
        String sprinting = action(folder, prefix + "SprintModifier", null);
        String crouching = action(folder, prefix + "CrouchModifier", null);
        String dodge = action(folder, prefix + "Dodge", null);
        String block = action(folder, prefix + "Block", null);
        // the keys that mean confirm and cancel while an aimed move aims — the move adds them and takes them away.
        // The standard confirm and cancel: whatever waits on her confirm hears the press
        String confirm = action(folder, prefix + "ConfirmTarget", EsGameplayTags.INPUT_CONFIRM.name());
        String cancel = action(folder, prefix + "CancelTarget", EsGameplayTags.INPUT_CANCEL.name());
        String targetingRef = ComboGraphExamples.write(
                InputContextResource.INSTANCE,
                folder,
                prefix + "Targeting",
                GroundReticle.targetingContext(confirm, cancel));

        InputContextDef context = controls(actions, sprinting, crouching, dodge, block);
        String contextRef =
                ComboGraphExamples.write(InputContextResource.INSTANCE, folder, prefix + "Controls", context);
        String scriptRef = ComboGraphExamples.write(
                ScriptResource.INSTANCE, folder, prefix + "Input", script(byEvent, dodge, block));
        return new Built(
                contextRef, scriptRef, actions, sprinting, crouching, dodge, block, targetingRef, confirm, cancel);
    }

    /** {@code input.attack.sprint_tap} → {@code AttackSprintTap}; {@code event.ares.skill_hold} → {@code SkillHold}. */
    static String actionName(String input) {
        String bare = input.startsWith("event.ares.")
                ? input.substring("event.ares.".length())
                : input.substring(input.indexOf('.') + 1);
        String[] parts = bare.split("[._]");
        StringBuilder name = new StringBuilder();
        for (String part : parts) {
            name.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return name.toString();
    }

    /** A button — pressing {@code inputTag} on her body, or nothing but what the script makes of it. */
    private static String action(String folder, String name, @Nullable String inputTag) {
        InputActionDef action = new InputActionDef().valueType(InputValueType.BOOL);
        if (inputTag != null) {
            action.inputTags(GameplayTag.of(inputTag));
        }
        return ComboGraphExamples.write(InputActionResource.INSTANCE, folder, name, action);
    }

    // ---- the context ----

    private static InputContextDef controls(
            Map<String, String> actions, String sprinting, String crouching, String dodge, String block) {
        // a copy of the built-in controls, keeping the walk, the jump, the sprint, creative flight's
        // double tap and the sneak — the sneak only to sink while she flies: she has no crouch to play,
        // and the crouch row's modifier is its own action on the key itself (see the class javadoc)
        InputContextDef context =
                InputCodecs.readContext(InputCodecs.writeContext(InputContexts.get(BuiltinInputs.DEFAULT_CONTROLS)));
        context.bindings()
                .removeIf(binding -> !BuiltinInputs.MOVE.equals(binding.actionId())
                        && !BuiltinInputs.JUMP.equals(binding.actionId())
                        && !BuiltinInputs.SPRINT.equals(binding.actionId())
                        && !BuiltinInputs.TOGGLE_FLY.equals(binding.actionId())
                        && !BuiltinInputs.SNEAK.equals(binding.actionId()));
        context.perspective(PerspectiveFilter.THIRD_PERSON);
        context.bind(new InputBinding(KeySpec.axis(KeyCatalogue.MOUSE_X), new InputMappingDef(BuiltinInputs.LOOK)));
        context.bind(new InputBinding(
                KeySpec.axis(KeyCatalogue.MOUSE_Y),
                new InputMappingDef(BuiltinInputs.LOOK).modifier(InputExample.swizzleForLook())));
        context.bind(new InputBinding(KeySpec.raw(SPRINT_MODIFIER_KEY), new InputMappingDef(sprinting)));
        context.bind(new InputBinding(KeySpec.raw(CROUCH_MODIFIER_KEY), new InputMappingDef(crouching)));

        bindKey(
                context,
                ATTACK_KEY,
                List.of(
                        new Mapping(actions.get(AresMoves.SPRINT_ATTACK_TAP), tap(), sprinting),
                        new Mapping(actions.get(AresMoves.SPRINT_ATTACK_HOLD), hold(), sprinting),
                        new Mapping(actions.get(AresMoves.CROUCH_ATTACK_TAP), tap(), crouching),
                        new Mapping(actions.get(AresMoves.CROUCH_ATTACK_HOLD), hold(), crouching),
                        new Mapping(actions.get(AresMoves.ATTACK_TAP), tap(), null),
                        new Mapping(actions.get(AresMoves.ATTACK_HOLD), hold(), null)));
        bindKey(
                context,
                SKILL_KEY,
                List.of(
                        new Mapping(actions.get(AresMoves.SPRINT_SKILL_TAP), tap(), sprinting),
                        new Mapping(actions.get(AresMoves.CROUCH_SKILL_TAP), tap(), crouching),
                        new Mapping(actions.get(AresMoves.SKILL_TAP), tap(), null),
                        new Mapping(actions.get(AresMoves.SKILL_HOLD), hold(), null)));
        context.bind(
                new InputBinding(KeySpec.raw(DODGE_KEY), new InputMappingDef(dodge).trigger(new PressedTrigger())));
        // no trigger: down is triggered, up is completed — the block's whole life
        context.bind(new InputBinding(KeySpec.raw(BLOCK_KEY), new InputMappingDef(block)));

        // both mouse buttons are hers: every vanilla click is taken. Third person only, so F5 gives the world back
        context.suppressing(
                VanillaInteraction.BREAK_BLOCK,
                VanillaInteraction.ATTACK_ENTITY,
                VanillaInteraction.SWING_AT_NOTHING,
                VanillaInteraction.USE_BLOCK,
                VanillaInteraction.INTERACT_ENTITY,
                VanillaInteraction.USE_ITEM,
                VanillaInteraction.PICK_BLOCK);
        return context;
    }

    /**
     * The mappings of one key, in order: a chorded one carries its chord, and every one after it is
     * blocked while that chord is held — Unreal's injection rule, spelled out (see the class javadoc).
     */
    private static void bindKey(InputContextDef context, String key, List<Mapping> mappings) {
        List<String> earlierChords = new ArrayList<>();
        for (Mapping mapping : mappings) {
            InputMappingDef def = new InputMappingDef(mapping.action()).trigger(mapping.trigger());
            for (String chord : earlierChords) {
                if (!chord.equals(mapping.chord())) {
                    ChordBlockerTrigger blocker = new ChordBlockerTrigger();
                    blocker.chordAction = AssetRef.of(chord);
                    def.trigger(blocker);
                }
            }
            if (mapping.chord() != null) {
                ChordTrigger chord = new ChordTrigger();
                chord.chordAction = AssetRef.of(mapping.chord());
                def.trigger(chord);
                if (!earlierChords.contains(mapping.chord())) {
                    earlierChords.add(mapping.chord());
                }
            }
            context.bind(new InputBinding(KeySpec.raw(key), def));
        }
    }

    private static TapTrigger tap() {
        TapTrigger tap = new TapTrigger();
        tap.releaseSeconds = HOLD_SECONDS;
        return tap;
    }

    private static HoldTrigger hold() {
        HoldTrigger hold = new HoldTrigger();
        hold.holdSeconds = HOLD_SECONDS;
        // once, as the threshold is reached: a held key is one heavy, not one a frame
        hold.oneShot = true;
        return hold;
    }

    // ---- the script ----

    /**
     * <pre>
     * [Move] Triggered   ─► Set Movement Input(Move)                     (a move's Input Lock Window walks out of it)
     * [Jump] Triggered   ─► Set Movement Input(Jump)
     * [Sprint] Triggered ─► Set Movement Input(Sprint)
     * [Look] Triggered   ─► Add Control Rotation
     * [Ultimate] Triggered ─► Send Gameplay Event(event.ares.skill_hold)    the one row an event starts — see below
     * [Dodge] Triggered  ─► Send Gameplay Event(event.ares.dodge, magnitude = which way)
     * [Block] Started    ─► Branch(a side held) ─yes─► Send Gameplay Event(event.ares.parry, magnitude = side)
     *                                          ─no──► Press Input Tag(input.block)
     *         Completed  ─► Release Input Tag(input.block)
     *         Triggered  ─► Branch(Has Matching Gameplay Tag(acting)) ─no─► Press Input Tag(input.block)
     * </pre>
     *
     * <p>No montage in it, no RPC, no state: everything a move does is its ability's. Nor the rows, nor confirm and
     * cancel while she aims: their actions carry their input tags, and the framework presses them. But the ultimate's,
     * whose key sends the event its trigger waits for ({@link AresMoves#startsByEvent}).
     *
     * <p>The block comes back up by itself while the key stays down. A swing or a dodge made out of it cuts it, as it
     * should; when that is over and nothing is acting, the held key raises a new block — Triggered fires every frame
     * the key is held, and gated on {@link AresMoves#ACTING} it presses at most once per gap.
     */
    private static CompoundTag script(Map<String, String> byEvent, String dodge, String block) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel move = InputExample.event(model, BuiltinInputs.MOVE, 0);
        NodeModel setMove = GraphAuthoring.addMovementInput(model, new Vector2f(320, 0), CharacterIntentBlock.MOVE);
        wire(model, move, "triggered", setMove, "trigger");
        wire(model, move, "value", setMove, InputExample.pin(CharacterIntentBlock.MOVE));
        // nothing here tells a move in its recovery that she walks: its montage's Input Lock Window ends it on the walk
        // itself (ComboGraphExamples.lockWindow), whoever asks the body to move

        InputExample.inputEvent(model, BuiltinInputs.JUMP, 200, CharacterIntentBlock.JUMP);
        InputExample.inputEvent(model, BuiltinInputs.SPRINT, 320, CharacterIntentBlock.SPRINT);
        // creative flight: jump tapped twice flips it (a survival player's mover refuses — MoveEnv.mayFly), and her
        // walk and run play in the air as on the ground; shift sinks her while she flies, and asks nothing on foot
        InputExample.inputEvent(model, BuiltinInputs.TOGGLE_FLY, -280, CharacterIntentBlock.TOGGLE_FLIGHT);
        InputExample.inputEvent(model, BuiltinInputs.SNEAK, -140, CharacterIntentBlock.DESCEND);
        NodeModel look = InputExample.event(model, BuiltinInputs.LOOK, 440);
        NodeModel turn = addFunction(model, ControllerComponent.class, "addControlRotation", new Vector2f(320, 440));
        wire(model, look, "triggered", turn, "trigger");
        wire(model, look, "value", turn, "look");

        float y = 600;
        for (Map.Entry<String, String> row : byEvent.entrySet()) {
            NodeModel pressed = InputExample.event(model, row.getValue(), y);
            wire(model, pressed, "triggered", ComboGraphExamples.sendEvent(model, row.getKey(), 320, y), "trigger");
            y += 140;
        }
        NodeModel dodged = InputExample.event(model, dodge, y);
        NodeModel toss = ComboGraphExamples.sendEvent(
                model, AresMoves.DODGE, dodgeDirection(model, 320, y + 60), "out", 1100, y);
        wire(model, dodged, "triggered", toss, "trigger");
        y += 600;

        NodeModel held = InputExample.event(model, block, y);
        // with a side held it is a parry that way, which the event carries to the server as the dodge's does
        NodeModel side = sideOf(model, 320, y + 620);
        NodeModel sideways = addNode(model, GreaterThanNode.class, new Vector2f(900, y + 620));
        wire(model, side, "out", sideways, "a");
        setInputConstant(sideways, "b", 0.5f);
        NodeModel which = addNode(model, BranchNode.class, new Vector2f(160, y));
        wire(model, held, "started", which, "in");
        wire(model, sideways, "out", which, "cond");
        NodeModel parry = ComboGraphExamples.sendEvent(model, AresMoves.PARRY_EVENT, side, "out", 1100, y - 140);
        wire(model, which, "trueExec", parry, "trigger");
        NodeModel raise = addFunction(model, AbilitySystemComponent.class, "pressInputTag", new Vector2f(320, y));
        setInputConstant(raise, "inputTag", AresMoves.BLOCK_INPUT);
        wire(model, which, "falseExec", raise, "trigger");
        NodeModel lower =
                addFunction(model, AbilitySystemComponent.class, "releaseInputTag", new Vector2f(320, y + 140));
        setInputConstant(lower, "inputTag", AresMoves.BLOCK_INPUT);
        wire(model, held, "completed", lower, "trigger");
        NodeModel busy =
                addFunction(model, AbilitySystemComponent.class, "hasMatchingGameplayTag", new Vector2f(320, y + 420));
        setInputConstant(busy, "tagToCheck", AresMoves.ACTING);
        NodeModel free = addNode(model, BranchNode.class, new Vector2f(560, y + 280));
        wire(model, held, "triggered", free, "in");
        wire(model, busy, MemberNodes.RESULT, free, "cond");
        NodeModel again = addFunction(model, AbilitySystemComponent.class, "pressInputTag", new Vector2f(800, y + 280));
        setInputConstant(again, "inputTag", AresMoves.BLOCK_INPUT);
        wire(model, free, "falseExec", again, "trigger");
        y += 800;

        // her walk is four-way and her run forward only: running, she faces where she goes
        InputExample.faceTravelWhileSprinting(model, y);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * Which way the move keys point, as the dodge's section number — 0 forward, 1 back, 2 left, 3 right
     * ({@link AresMoves#DODGE_SECTIONS}): the harder-pushed axis picks the pair, its sign the one of the pair; with
     * nothing held it is back, the one way a player who pressed dodge alone can be taken to mean. A number, not a name,
     * because a number is what an event's magnitude carries to the server.
     */
    private static NodeModel dodgeDirection(CustomGraphModelImpl model, float x, float y) {
        NodeModel value = addNode(model, EsInputNodes.GetActionValue.class, new Vector2f(x, y));
        setOption(value, EsInputNodes.ACTION_OPTION, BuiltinInputs.MOVE);
        NodeModel split = addNode(model, VectorNodes.Break.class, new Vector2f(x + 200, y + 80));
        wire(model, value, "value", split, "in");
        NodeModel moving = addNode(model, GreaterThanNode.class, new Vector2f(x + 200, y - 60));
        wire(model, value, "magnitude", moving, "a");
        setInputConstant(moving, "b", AresWitherQueenExample.STEERING_THRESHOLD);

        NodeModel absForward = addNode(model, AbsNode.class, new Vector2f(x + 400, y + 40));
        wire(model, split, "x", absForward, "in");
        NodeModel absStrafe = addNode(model, AbsNode.class, new Vector2f(x + 400, y + 120));
        wire(model, split, "y", absStrafe, "in");
        NodeModel frontBack = addNode(model, GreaterEqualNode.class, new Vector2f(x + 600, y + 80));
        wire(model, absForward, "out", frontBack, "a");
        wire(model, absStrafe, "out", frontBack, "b");
        NodeModel forward = addNode(model, GreaterThanNode.class, new Vector2f(x + 600, y + 200));
        wire(model, split, "x", forward, "a");
        setInputConstant(forward, "b", 0f);
        NodeModel left = addNode(model, GreaterThanNode.class, new Vector2f(x + 600, y + 300));
        wire(model, split, "y", left, "a");
        setInputConstant(left, "b", 0f);

        NodeModel axis = numberSelect(model, forward, 0f, 1f, x + 800, y + 200);
        NodeModel side = numberSelect(model, left, 2f, 3f, x + 800, y + 300);
        NodeModel pushed = numberSelect(model, frontBack, null, null, x + 1000, y + 80);
        wire(model, axis, "out", pushed, "ifTrue");
        wire(model, side, "out", pushed, "ifFalse");
        NodeModel chosen = numberSelect(model, moving, null, 1f, x + 1200, y);
        wire(model, pushed, "out", chosen, "ifTrue");
        return chosen;
    }

    /**
     * Which side the move keys point, for the parry: 2 left, 3 right — the dodge's numbers — or 0 with neither held.
     * Forward and back do not count: pressed with them it is the block.
     */
    private static NodeModel sideOf(CustomGraphModelImpl model, float x, float y) {
        NodeModel value = addNode(model, EsInputNodes.GetActionValue.class, new Vector2f(x, y));
        setOption(value, EsInputNodes.ACTION_OPTION, BuiltinInputs.MOVE);
        NodeModel split = addNode(model, VectorNodes.Break.class, new Vector2f(x + 200, y));
        wire(model, value, "value", split, "in");
        NodeModel left = addNode(model, GreaterThanNode.class, new Vector2f(x + 400, y - 60));
        wire(model, split, "y", left, "a");
        setInputConstant(left, "b", AresWitherQueenExample.STEERING_THRESHOLD);
        NodeModel right = addNode(model, LessThanNode.class, new Vector2f(x + 400, y + 60));
        wire(model, split, "y", right, "a");
        setInputConstant(right, "b", -AresWitherQueenExample.STEERING_THRESHOLD);
        NodeModel rightOrNone = numberSelect(model, right, 3f, 0f, x + 600, y + 60);
        NodeModel side = numberSelect(model, left, 2f, null, x + 800, y);
        wire(model, rightOrNone, "out", side, "ifFalse");
        return side;
    }

    /** {@link ComboGraphExamples#numberSelect} on a comparison's answer. */
    private static NodeModel numberSelect(
            CustomGraphModelImpl model,
            NodeModel cond,
            @Nullable Float ifTrue,
            @Nullable Float ifFalse,
            float x,
            float y) {
        return ComboGraphExamples.numberSelect(model, cond, "out", ifTrue, ifFalse, x, y);
    }
}
