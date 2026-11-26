package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.client.debug.DebugNames.nameOr;
import static com.lowdragmc.entitystudio.client.debug.DebugNames.say;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.lower;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.shortId;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.client.input.ESInputRuntime;
import com.lowdragmc.entitystudio.gui.editor.resource.RegisteredAssetDialog;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.ActionInstance;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * A player input component's section: whether this client is the one making its input, whether anything listens for
 * it, and the Enhanced Input state of this client — the contexts pushed, in priority order, and every action being
 * evaluated with what it did this frame.
 *
 * <p>The second half is Unreal's {@code showdebug EnhancedInput}
 * ({@code IEnhancedInputSubsystemInterface::ShowDebugInfo} and its per-context table,
 * {@code ShowMappingContextDebugInfo}): a context a line with its priority and how many times it is registered, and
 * each action as {@code <name> - <event> - <seconds> (<value>)} — the triggered time while it is triggered, the
 * elapsed time otherwise — followed by what its triggers say. Which binding of a context feeds
 * which action, and which of them a higher context masks, is the input context's own section
 * ({@link InputContextDebugger}).
 *
 * <p>Client only, and only on the client that makes the input ({@link InputMadeOn}): a key is read on the machine
 * with the keyboard, and the request it becomes is what the server is sent; what the server ran on is the mover's
 * {@code Input #tick}. On any other client the window says where the input is made and stops, and {@code F3 + E}
 * says nothing; this client's keys are not the other player's.
 *
 * <p>The silent failure it is here for: with no {@code Input Action} entry listening and nothing written to the body
 * from outside, the component asks for nothing ({@code PlayerInputComponent.onProduceInput}) and the mover stands
 * still with nothing anywhere saying why.
 */
public final class PlayerInputDebugger implements ComponentDebugger<PlayerInputComponent> {

    public static final PlayerInputDebugger INSTANCE = new PlayerInputDebugger();

    // Unreal's event colours (ColorFromTriggerEvent): orange, yellow, red, green.
    // An action doing nothing is dim here where Unreal leaves it white: every other section dims what is quiet.
    private static final int STARTED_COLOUR = 0xFFFFA040;
    private static final int ONGOING_COLOUR = 0xFFFFE066;
    private static final int TRIGGERED_COLOUR = 0xFF7CFC7C;

    private PlayerInputDebugger() {}

    /** This client's own player, with no mover here predicting it — a fault, so said on both surfaces. */
    private static DebugLine notSteered() {
        return new DebugLine("  " + say("es.debugger.player_input.not_steered"), BAD);
    }

    @Override
    public String titleKey() {
        return "es.debugger.section.player_input";
    }

    /**
     * How the component stands — read off it.
     *
     * @param listeners what listens for its input — each script once, however many entries it has, and any code
     * @param entries   of those, the scripts' {@code Input Action} entries, counted one by one
     */
    public record Steering(
            int listeners,
            int entries,
            int lastProducedTick,
            boolean interrupted,
            boolean orientToMovement,
            boolean finishTurns,
            boolean baseRelative) {}

    /**
     * One pushed context.
     *
     * @param pushed         how many times it is pushed in all
     * @param fromComponents of those, by input context components on this client's player
     * @param fromGraphs     and by graphs ({@code Add Mapping Context}); what is left was pushed by code
     */
    public record ContextRow(
            String ref,
            int priority,
            int pushed,
            int fromComponents,
            int fromGraphs,
            PerspectiveFilter perspective,
            boolean live) {}

    /**
     * One action being evaluated.
     *
     * @param seconds  the triggered time while it is triggered, the elapsed time otherwise — Unreal's choice
     * @param value    written as Unreal writes it ({@link #value})
     * @param triggers what its own triggers say, or empty
     */
    public record ActionRow(String id, TriggerEvent event, float seconds, String value, String triggers) {}

    /** This client's Enhanced Input state — one keyboard, so one of these, whatever body is asked about. */
    public record Stack(
            ViewPerspective perspective,
            boolean mouseTaken,
            Set<VanillaInteraction> suppressed,
            List<ContextRow> contexts,
            List<ActionRow> actions) {}

    @Override
    public void describe(DebugContext<PlayerInputComponent> context, List<DebugLine> into) {
        PlayerInputComponent input = context.local();
        if (input == null) {
            return;
        }
        Entity body = context.entity();
        InputMadeOn madeOn = InputMadeOn.of(body);
        // nothing of this client's stack is read for a body it does not steer: it is not that body's
        lines(
                madeOn,
                DebugNames.entity(body),
                steering(input, body),
                madeOn == InputMadeOn.THIS_CLIENT ? stack(body) : null,
                into);
    }

    /** Steering and the actions doing something — the contexts and the quiet actions are the window's. */
    @Override
    public void describeBrief(DebugContext<PlayerInputComponent> context, List<DebugLine> into) {
        PlayerInputComponent input = context.local();
        if (input == null) {
            return;
        }
        Entity body = context.entity();
        InputMadeOn madeOn = InputMadeOn.of(body);
        // One keyboard, so one set of actions — this client's, not this component's. A body wearing two prefabs
        // with a player input each would list them twice; they go under the one the runtime ranks first.
        boolean actionsHere =
                madeOn == InputMadeOn.THIS_CLIENT && ESEntityRuntime.find(body, PlayerInputComponent.class) == input;
        brief(madeOn, steering(input, body), actionsHere ? busyActions() : List.of(), into);
    }

    private static Steering steering(PlayerInputComponent input, Entity body) {
        return new Steering(
                input.inputListenerCount(),
                entriesListening(input, body),
                input.lastProducedTick(),
                input.steeringInterrupted(),
                // the flag in force for this client's perspective, which is what the body is doing
                input.orientsToMovementNow(),
                input.maintainLastInputOrientation(),
                input.useBaseRelativeMovement());
    }

    /**
     * The {@code Input Action} entries of the body's scripts that listen to {@code input}: the component's own count
     * is its listeners, one per script however many entries it has.
     */
    private static int entriesListening(PlayerInputComponent input, Entity body) {
        int entries = 0;
        for (ScriptComponent script : ESEntityRuntime.findAll(body, ScriptComponent.class, new ArrayList<>())) {
            entries += script.entriesListening(PlayerInputComponent.ON_INPUT_ACTION, input);
        }
        return entries;
    }

    /** What this client's input runtime holds now, for the window. */
    private static Stack stack(Entity body) {
        ESInputRuntime runtime = ESInputRuntime.get();
        // where each push came from: a walk of this body's trees, while the window shows this section
        Map<String, Integer> components = InputContextDebugger.componentClaims(body);
        Map<String, Integer> graphs = InputContextDebugger.graphClaims();
        List<ContextRow> contexts = new ArrayList<>();
        for (ESInputRuntime.ContextView view : runtime.contextsForDebug()) {
            contexts.add(new ContextRow(
                    view.ref(),
                    view.priority(),
                    runtime.pushCount(view.ref()),
                    components.getOrDefault(view.ref(), 0),
                    graphs.getOrDefault(view.ref(), 0),
                    view.perspective(),
                    view.live()));
        }
        List<ActionRow> actions = new ArrayList<>();
        for (String id : runtime.actionsForDebug()) {
            actions.add(action(runtime, id, runtime.state(id)));
        }
        return new Stack(
                runtime.perspective(), runtime.consumesMouse(), runtime.suppressedForDebug(), contexts, actions);
    }

    /**
     * The actions doing something, for {@code F3 + E}: asked for their event first and written out only then, since
     * most of a stack is quiet most frames and this runs every frame.
     */
    private static List<ActionRow> busyActions() {
        ESInputRuntime runtime = ESInputRuntime.get();
        List<ActionRow> actions = new ArrayList<>();
        for (String id : runtime.actionsForDebug()) {
            ActionInstance state = runtime.state(id);
            if (state.event() != TriggerEvent.NONE) {
                actions.add(action(runtime, id, state));
            }
        }
        return actions;
    }

    private static ActionRow action(ESInputRuntime runtime, String id, ActionInstance state) {
        TriggerEvent event = state.event();
        return new ActionRow(
                id,
                event,
                event == TriggerEvent.TRIGGERED ? state.triggeredSeconds() : state.elapsedSeconds(),
                value(state.value()),
                runtime.actionTriggerDebugState(id));
    }

    /**
     * The window's lines, from plain data — what {@link #describe} says, callable without a context. On a body whose
     * input is made elsewhere, one line saying where and nothing after it: a debugger here would show this machine's
     * keys as if they were the other player's.
     *
     * @param owner the body's name, for "made on X's client"
     * @param stack this client's input stack — null where the input is not made here, and then not read
     */
    public static void lines(
            InputMadeOn madeOn, String owner, Steering steering, @Nullable Stack stack, List<DebugLine> into) {
        switch (madeOn) {
            case THIS_CLIENT -> {}
            case NOT_STEERED -> {
                into.add(notSteered());
                return;
            }
            case THEIR_CLIENT, SERVER -> {
                into.add(madeOn.elsewhere(owner));
                return;
            }
        }
        into.add(new DebugLine(say("es.debugger.player_input.steering"), HEADING));
        if (steering.listeners() == 0) {
            into.add(new DebugLine("  " + say("es.debugger.player_input.no_listener"), BAD));
        } else if (steering.entries() == 0) {
            into.add(new DebugLine(
                    "  " + say("es.debugger.player_input.listened_by_code", steering.listeners()), WHITE));
        } else {
            into.add(new DebugLine(
                    "  "
                            + (steering.entries() == 1
                                    ? say("es.debugger.player_input.entry_listens")
                                    : say("es.debugger.player_input.entries_listen", steering.entries())),
                    WHITE));
        }
        if (steering.lastProducedTick() == Integer.MIN_VALUE) {
            into.add(new DebugLine("  " + say("es.debugger.player_input.no_request"), DIM));
        } else if (steering.interrupted()) {
            into.add(new DebugLine(
                    "  " + say("es.debugger.player_input.interrupted", steering.lastProducedTick()), MODIFIED));
        } else {
            into.add(new DebugLine(
                    "  " + say("es.debugger.player_input.last_request", steering.lastProducedTick()), DIM));
        }
        into.add(new DebugLine(
                "  "
                        + say(
                                steering.orientToMovement()
                                        ? "es.debugger.player_input.faces_travel"
                                        : "es.debugger.player_input.faces_view")
                        + (steering.finishTurns() ? say("es.debugger.player_input.finishes_turns") : "")
                        + (steering.baseRelative() ? say("es.debugger.player_input.base_relative") : ""),
                DIM));
        if (stack == null) {
            return;
        }
        thisClient(stack, into);
        contexts(stack.contexts(), into);
        actions(stack.actions(), into);
    }

    /**
     * {@code F3 + E}'s lines, from plain data — what {@link #describeBrief} says: one line of steering and the actions
     * doing something, no headings. Nothing at all on a body whose input is made elsewhere (the window says where);
     * the fault on this client's own body, alone.
     *
     * @param actions the actions to list — only those doing something are; empty under every player input on the
     *                body but the one the actions are said under
     */
    public static void brief(InputMadeOn madeOn, Steering steering, List<ActionRow> actions, List<DebugLine> into) {
        switch (madeOn) {
            case THIS_CLIENT -> {}
            case NOT_STEERED -> {
                into.add(notSteered());
                return;
            }
            case THEIR_CLIENT, SERVER -> {
                return;
            }
        }
        into.add(summary(steering));
        for (ActionRow action : actions) {
            if (action.event() != TriggerEvent.NONE) {
                into.add(action(action));
            }
        }
    }

    /** The steering in one line, for the overlay. */
    private static DebugLine summary(Steering steering) {
        if (steering.listeners() == 0) {
            return new DebugLine("  " + say("es.debugger.player_input.brief_no_listener"), BAD);
        }
        String listening = "  " + say("es.debugger.player_input.brief_listening", steering.listeners());
        if (steering.lastProducedTick() == Integer.MIN_VALUE) {
            return new DebugLine(listening + say("es.debugger.player_input.brief_no_request"), DIM);
        }
        if (steering.interrupted()) {
            return new DebugLine(
                    listening + say("es.debugger.player_input.brief_interrupted", steering.lastProducedTick()),
                    MODIFIED);
        }
        return new DebugLine(
                listening + say("es.debugger.player_input.brief_last_request", steering.lastProducedTick()), WHITE);
    }

    /** This client's own side of input: the perspective, the mouse, what vanilla is not doing. */
    private static void thisClient(Stack stack, List<DebugLine> into) {
        into.add(new DebugLine(say("es.debugger.player_input.this_client"), HEADING));
        StringBuilder line = new StringBuilder("  ").append(named(stack.perspective()));
        if (stack.mouseTaken()) {
            // a context binds a mouse axis: vanilla no longer turns the player, the script does
            line.append(say("es.debugger.player_input.mouse_taken"));
        }
        into.add(new DebugLine(line.toString(), WHITE));
        if (!stack.suppressed().isEmpty()) {
            List<String> names = new ArrayList<>();
            for (VanillaInteraction interaction : stack.suppressed()) {
                names.add(
                        nameOr("es.input.suppress." + interaction.name().toLowerCase(Locale.ROOT), lower(interaction)));
            }
            into.add(new DebugLine(
                    "  " + say("es.debugger.player_input.vanilla_off", String.join(", ", names)), MODIFIED));
        }
    }

    private static void contexts(List<ContextRow> contexts, List<DebugLine> into) {
        into.add(new DebugLine(say("es.debugger.player_input.contexts"), HEADING));
        if (contexts.isEmpty()) {
            // Unreal: "No enhanced player input action mappings have been applied to this input."
            into.add(new DebugLine("  " + say("es.debugger.player_input.no_contexts"), BAD));
            return;
        }
        for (ContextRow context : contexts) {
            StringBuilder line = new StringBuilder("  ")
                    .append(assetName(context.ref()))
                    .append("  p=")
                    .append(context.priority())
                    .append("  ×")
                    .append(context.pushed());
            List<String> from = new ArrayList<>(3);
            if (context.fromComponents() > 0) {
                from.add(
                        context.fromComponents() == 1
                                ? say("es.debugger.player_input.from_component")
                                : say("es.debugger.player_input.from_components", context.fromComponents()));
            }
            if (context.fromGraphs() > 0) {
                from.add(
                        context.fromGraphs() == 1
                                ? say("es.debugger.player_input.from_graph")
                                : say("es.debugger.player_input.from_graphs", context.fromGraphs()));
            }
            int byCode = context.pushed() - context.fromComponents() - context.fromGraphs();
            if (byCode > 0) {
                from.add(say("es.debugger.player_input.from_code", byCode));
            }
            if (!from.isEmpty()) {
                line.append("  ").append(String.join(", ", from));
            }
            if (!context.live()) {
                line.append(say("es.debugger.player_input.off_in_perspective", named(context.perspective())));
            }
            into.add(new DebugLine(line.toString(), context.live() ? WHITE : DIM));
        }
    }

    private static void actions(List<ActionRow> actions, List<DebugLine> into) {
        into.add(new DebugLine(say("es.debugger.player_input.actions"), HEADING));
        if (actions.isEmpty()) {
            into.add(new DebugLine("  " + say("es.debugger.player_input.no_actions"), DIM));
            return;
        }
        for (ActionRow action : actions) {
            into.add(action(action));
        }
    }

    /** {@code Jump  Triggered  0.250s  (true)  Triggers: …} — Unreal's action line. */
    private static DebugLine action(ActionRow action) {
        StringBuilder line = new StringBuilder("  ")
                .append(assetName(action.id()))
                .append("  ")
                .append(nameOr("kg.pin." + action.event().name().toLowerCase(Locale.ROOT), lower(action.event())))
                .append("  ")
                .append(String.format(Locale.ROOT, "%.3fs", action.seconds()))
                .append("  (")
                .append(action.value())
                .append(')');
        if (!action.triggers().isEmpty()) {
            line.append(say("es.debugger.player_input.triggers", action.triggers()));
        }
        return new DebugLine(line.toString(), colour(action.event()));
    }

    /** A registered action or context by its name; a file one by its short id, as before. */
    private static String assetName(String ref) {
        return nameOr(RegisteredAssetDialog.nameKey(ref), shortId(ref));
    }

    /** An enum by the name its dropdown shows it by, or as the debugger writes one where it has none. */
    private static String named(Enum<?> value) {
        return nameOr(value.getDeclaringClass().getName() + "." + value.name(), lower(value));
    }

    /** Unreal's {@code ColorFromTriggerEvent}, in {@code ShowMappingContextDebugInfo}. */
    static int colour(TriggerEvent event) {
        return switch (event) {
            case STARTED -> STARTED_COLOUR;
            case ONGOING -> ONGOING_COLOUR;
            case CANCELED -> BAD;
            case TRIGGERED -> TRIGGERED_COLOUR;
            case COMPLETED -> WHITE;
            case NONE -> DIM;
        };
    }

    /** A value as Unreal writes one, {@code FInputActionValue::ToString}. */
    public static String value(InputValue value) {
        return switch (value.type()) {
            case BOOL -> value.isNonZero() ? "true" : "false";
            case AXIS1 -> String.format(Locale.ROOT, "%3.3f", value.x());
            case AXIS2 -> String.format(Locale.ROOT, "X=%3.3f Y=%3.3f", value.x(), value.y());
            case AXIS3 -> String.format(Locale.ROOT, "X=%3.3f Y=%3.3f Z=%3.3f", value.x(), value.y(), value.z());
        };
    }
}
