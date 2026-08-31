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
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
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
 * [Move]   Triggered ─▶ Set Move Input(value)                       tick
 * [Jump]   Triggered ─▶ Set Flag(JUMP)                              tick
 * [Sprint] Triggered ─▶ Set Flag(SPRINT)                            tick
 * [Sneak]  Triggered ─▶ Set Flag(SNEAK) ─▶ Set Flag(DESCEND)        tick
 * [Prone]  Triggered ─▶ Set Custom Flag(es:prone)                   tick
 * [Look]   Triggered ─▶ Add Control Rotation(value)                 FRAME
 * </pre>
 *
 * <p>⚠️ <b>There is no release handler and there does not need to be one.</b> The request is rebuilt
 * from nothing every tick, so a flag nobody set this tick is unset and a move nobody asked for is
 * zero. Letting go of a key stops the character because the event stops firing — not because
 * something wrote a zero.
 *
 * <p>⚠️ <b>Look is the one handler on the frame clock, and everything else must not be.</b> Where
 * the camera points answers the display; the other five fill a request, which is a per-tick thing
 * and is not even open on the frame clock. See {@code ScriptClock}.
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

    /** What {@link #build} produced — the two references a prefab points at. */
    public record Built(String contextRef, String scriptRef) {
    }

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
        String prone = CharacterExample.writeAsset(InputActionResource.INSTANCE, name + "Prone",
                new InputActionDef().valueType(InputValueType.BOOL));

        String context = CharacterExample.writeAsset(InputContextResource.INSTANCE,
                name + "Controls", controls(prone));
        String script = CharacterExample.writeAsset(ScriptResource.INSTANCE, name + "Input",
                buildScript(prone));

        return new Built(context, script);
    }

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
    private static InputContextDef controls(String prone) {
        // a copy, because a built-in is shared and read-only — see BuiltinInputs
        InputContextDef context = InputCodecs.readContext(InputCodecs.writeContext(
                BuiltinInputs.context(BuiltinInputs.DEFAULT_CONTROLS)));

        HoldTrigger hold = new HoldTrigger();
        hold.holdSeconds = PRONE_HOLD_SECONDS;
        context.bind(new InputBinding(KeySpec.raw("key.keyboard.c"),
                new InputMappingDef(prone).trigger(hold)));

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
    private static CompoundTag buildScript(String prone) {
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

        // ⚠️ The ONE handler on the frame clock, and the only one that should be. Where the camera
        // points answers the display, not the simulation: on the tick clock it would turn twenty
        // times a second however fast the game is drawing. Everything above fills the request, which
        // is a per-tick thing, so everything above stays on the tick clock.
        NodeModel look = event(model, BuiltinInputs.LOOK, 900);
        GraphAuthoring.setOption(look, "clock",
                com.lowdragmc.entitystudio.runtime.script.ScriptClock.FRAME);
        NodeModel turn = GraphAuthoring.addNode(model, EsInputNodes.AddControlRotation.class,
                new Vector2f(320, 900));
        GraphAuthoring.wire(model, look, "triggered", turn, "trigger");
        // one wire: the action is Axis2D and the node takes one vector, so no break node between
        GraphAuthoring.wire(model, look, "value", turn, "look");

        return model.serializeNBT(Platform.getFrozenRegistry());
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
