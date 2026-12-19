package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphExamples.sendEvent;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputCodecs;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputContexts;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.TapTrigger;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector2f;

/**
 * The snow-parting blade's keys: which press is which row of the combo table.
 *
 * <pre>
 *   left mouse         light — tapped, or held past {@value #HOLD_SECONDS} s for the light charge
 *   R                  heavy, or the frost night slash where it is ready
 *   back side button   war art — tapped, or held past {@value #HOLD_SECONDS} s for the special
 *   right mouse        block, for as long as it is held — and up again after anything that cut it
 *   WASD, space, ctrl  walk four ways (the body faces the camera), jump, run
 * </pre>
 *
 * <p>A row of the table is an input action — a key with a Tap or a Hold trigger — carrying the input tag it presses
 * ({@link SnowSwordMoves#LIGHT} …): the framework tells the body each press, and the combo ability, which answers to
 * those tags, takes it. Which move that is is the abilities' business ({@link SnowSwordMoves}). The block's action
 * carries the block's tag, so the block hears the key go up as well.
 *
 * <p>Tap and Hold share their threshold, so every press of a two-meaning key is exactly one of them: let go before it
 * and it was a tap, hold to it and it is a hold. A tap therefore fires as the key comes up. R means one thing and
 * fires as it goes down.
 *
 * <p>The back side button is {@code key.mouse.4}, the fourth button GLFW reports, which most mice put on the side
 * nearer the wrist.
 */
public final class SnowSwordInput {

    private SnowSwordInput() {}

    public static final String LIGHT_KEY = "key.mouse.left";
    public static final String HEAVY_KEY = "key.keyboard.r";
    public static final String SKILL_KEY = "key.mouse.4";
    public static final String BLOCK_KEY = "key.mouse.right";

    /** Where a tap ends and a hold begins — the queen's. */
    public static final float HOLD_SECONDS = AresWitherQueenInput.HOLD_SECONDS;

    /** What {@link #build} wrote: the context, the script, and an action per input tag — and the block's. */
    public record Built(String contextRef, String scriptRef, Map<String, String> actions, String blockAction) {}

    /** Writes the actions, the context and the script into {@code folder}. */
    public static Built build(String prefix, String folder) {
        Map<String, String> actions = new LinkedHashMap<>();
        actions.put(SnowSwordMoves.LIGHT, action(folder, prefix + "Light", SnowSwordMoves.LIGHT));
        actions.put(SnowSwordMoves.CHARGE, action(folder, prefix + "Charge", SnowSwordMoves.CHARGE));
        actions.put(SnowSwordMoves.HEAVY, action(folder, prefix + "Heavy", SnowSwordMoves.HEAVY));
        actions.put(SnowSwordMoves.SKILL, action(folder, prefix + "Skill", SnowSwordMoves.SKILL));
        actions.put(SnowSwordMoves.SPECIAL, action(folder, prefix + "Special", SnowSwordMoves.SPECIAL));
        String block = action(folder, prefix + "Block", SnowSwordMoves.BLOCK_INPUT);
        String contextRef = ComboGraphExamples.write(
                InputContextResource.INSTANCE, folder, prefix + "Controls", controls(actions, block));
        String scriptRef = ComboGraphExamples.write(ScriptResource.INSTANCE, folder, prefix + "Input", script(block));
        return new Built(contextRef, scriptRef, actions, block);
    }

    private static String action(String folder, String name, String inputTag) {
        return ComboGraphExamples.write(
                InputActionResource.INSTANCE,
                folder,
                name,
                new InputActionDef().valueType(InputValueType.BOOL).inputTags(GameplayTag.of(inputTag)));
    }

    // ---- the context ----

    private static InputContextDef controls(Map<String, String> actions, String block) {
        // a copy of the built-in controls, keeping the walk, the jump, the sprint, creative flight's double tap and
        // the sneak — the sneak only to sink while flying, as the queen's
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

        context.bind(new InputBinding(
                KeySpec.raw(LIGHT_KEY), new InputMappingDef(actions.get(SnowSwordMoves.LIGHT)).trigger(tap())));
        context.bind(new InputBinding(
                KeySpec.raw(LIGHT_KEY), new InputMappingDef(actions.get(SnowSwordMoves.CHARGE)).trigger(hold())));
        context.bind(new InputBinding(
                KeySpec.raw(HEAVY_KEY),
                new InputMappingDef(actions.get(SnowSwordMoves.HEAVY)).trigger(new PressedTrigger())));
        context.bind(new InputBinding(
                KeySpec.raw(SKILL_KEY), new InputMappingDef(actions.get(SnowSwordMoves.SKILL)).trigger(tap())));
        context.bind(new InputBinding(
                KeySpec.raw(SKILL_KEY), new InputMappingDef(actions.get(SnowSwordMoves.SPECIAL)).trigger(hold())));
        // no trigger: down is triggered, up is completed — the block's whole life
        context.bind(new InputBinding(KeySpec.raw(BLOCK_KEY), new InputMappingDef(block)));

        // both mouse buttons are the blade's: every vanilla click is taken. Third person only, so F5 gives the
        // world back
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

    private static TapTrigger tap() {
        TapTrigger tap = new TapTrigger();
        tap.releaseSeconds = HOLD_SECONDS;
        return tap;
    }

    private static HoldTrigger hold() {
        HoldTrigger hold = new HoldTrigger();
        hold.holdSeconds = HOLD_SECONDS;
        // once, as the threshold is reached: a held key is one charge, not one a frame
        hold.oneShot = true;
        return hold;
    }

    // ---- the script ----

    /**
     * <pre>
     * [Move] Triggered   ─► Set Movement Input(Move) ─► Send Gameplay Event(event.snow.move)
     * [Jump] / [Sprint] / [Toggle Fly] / [Sneak] Triggered ─► Set Movement Input
     * [Look] Triggered   ─► Add Control Rotation
     * [Block] Completed  ─► Release Input Tag(input.block.held)
     *         Triggered  ─► Branch(Has Matching Gameplay Tag(acting)) ─no─► Branch(Triggered Seconds > 0.1)
     *                       ─yes─► Press Input Tag(input.block.held)
     * </pre>
     *
     * <p>No montage in it, no RPC, no state: everything a move does is its ability's. Nor any press of a move: each
     * row's action carries its tag, and the framework presses it.
     *
     * <p>The block comes back up by itself while the key stays down: a move made out of it cuts it, and when that is
     * over — or a parry's deflection, or a knock back's slide, which hold nothing a held key waits for — the held key
     * raises it again. On an input tag of its own ({@link SnowSwordMoves#BLOCK_HELD_INPUT}), pressed here rather than
     * by the action, whose block goes straight into the loop: the opening is the parry, and a parry is "a blow within a
     * quarter second of pressing", not of a block coming back.
     *
     * <p>⚠️ Not on the frame the key goes down. A frame's handlers run before its presses reach the abilities (the
     * dash reads the push this frame's keys made), so on that frame the press's own block has not started and nothing
     * is acting yet: raised here too, the held block went up first and the pressed one queued behind it. A tenth of a
     * second is past any frame's length and well short of any move a held key waits out.
     */
    private static CompoundTag script(String block) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel move = InputExample.event(model, BuiltinInputs.MOVE, 0);
        NodeModel setMove = GraphAuthoring.addMovementInput(model, new Vector2f(320, 0), CharacterIntentBlock.MOVE);
        wire(model, move, "triggered", setMove, "trigger");
        wire(model, move, "value", setMove, InputExample.pin(CharacterIntentBlock.MOVE));
        // every frame the keys are held: the block, lowering, hears it and ends (a move's recovery is walked out of by
        // its montage's Input Lock Window)
        wire(model, setMove, "next", sendEvent(model, SnowSwordMoves.MOVE, 640, 0), "trigger");

        InputExample.inputEvent(model, BuiltinInputs.JUMP, 200, CharacterIntentBlock.JUMP);
        InputExample.inputEvent(model, BuiltinInputs.SPRINT, 320, CharacterIntentBlock.SPRINT);
        InputExample.inputEvent(model, BuiltinInputs.TOGGLE_FLY, -280, CharacterIntentBlock.TOGGLE_FLIGHT);
        InputExample.inputEvent(model, BuiltinInputs.SNEAK, -140, CharacterIntentBlock.DESCEND);
        NodeModel look = InputExample.event(model, BuiltinInputs.LOOK, 440);
        NodeModel turn = addFunction(model, ControllerComponent.class, "addControlRotation", new Vector2f(320, 440));
        wire(model, look, "triggered", turn, "trigger");
        wire(model, look, "value", turn, "look");

        float y = 600;
        NodeModel held = InputExample.event(model, block, y);
        NodeModel lowerHeld =
                addFunction(model, AbilitySystemComponent.class, "releaseInputTag", new Vector2f(320, y + 140));
        setInputConstant(lowerHeld, "inputTag", SnowSwordMoves.BLOCK_HELD_INPUT);
        wire(model, held, "completed", lowerHeld, "trigger");
        NodeModel busy =
                addFunction(model, AbilitySystemComponent.class, "hasMatchingGameplayTag", new Vector2f(320, y + 420));
        setInputConstant(busy, "tagToCheck", SnowSwordMoves.ACTING);
        NodeModel free = GraphAuthoring.addNode(model, BranchNode.class, new Vector2f(560, y + 280));
        wire(model, held, "triggered", free, "in");
        wire(model, busy, MemberNodes.RESULT, free, "cond");
        NodeModel heldOn = GraphAuthoring.addNode(model, GreaterThanNode.class, new Vector2f(560, y + 560));
        wire(model, held, "triggeredSeconds", heldOn, "a");
        setInputConstant(heldOn, "b", 0.1f);
        NodeModel notThePress = GraphAuthoring.addNode(model, BranchNode.class, new Vector2f(800, y + 280));
        wire(model, free, "falseExec", notThePress, "in");
        wire(model, heldOn, "out", notThePress, "cond");
        NodeModel again =
                addFunction(model, AbilitySystemComponent.class, "pressInputTag", new Vector2f(1040, y + 280));
        setInputConstant(again, "inputTag", SnowSwordMoves.BLOCK_HELD_INPUT);
        wire(model, notThePress, "trueExec", again, "trigger");

        // the walk is four-way and the run forward only: running, the body faces where it goes
        InputExample.faceTravelWhileSprinting(model, y + 600);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
