package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.lower;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.shortId;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.client.input.ESInputRuntime;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.ActionInstance;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A player input component's section</b> — whether this client is the one making its input, whether anything
 * listens for it, and the Enhanced Input state of this client: the contexts pushed, in priority order, and every
 * action being evaluated with what it did this frame.
 *
 * <p>The second half is Unreal's {@code showdebug EnhancedInput}
 * ({@code EnhancedInputSubsystemInterfaceDebug.cpp:415-452}, the per-context table at {@code :133-412}): a context
 * a line with its priority and how many times it is registered, and each action as
 * {@code <name> - <event> - <seconds> (<value>)} — the triggered time while it is triggered, the elapsed time
 * otherwise ({@code :394}) — followed by what its triggers say ({@code :395}). Which binding of a context feeds
 * which action, and which of them a higher context masks, is the input context's own section
 * ({@link InputContextDebugger}).
 *
 * <p>Client only, and only on the client that makes the input ({@link InputMadeOn}): a key is read on the machine
 * with the keyboard, and the request it becomes is what the server is sent — what the server ran on is the mover's
 * {@code Input #tick}. On any other client the window says where the input is made and stops, and {@code F3 + E}
 * says nothing; this client's keys are not the other player's.
 *
 * <p>⚠️ The silent failure it is here for: with no {@code Input Action} entry listening and nothing written to the
 * body from outside, the component asks for nothing ({@code PlayerInputComponent.onProduceInput}) and the mover
 * stands still with nothing anywhere saying why.
 */
public final class PlayerInputDebugger implements ComponentDebugger<PlayerInputComponent> {

    public static final PlayerInputDebugger INSTANCE = new PlayerInputDebugger();

    // Unreal's event colours (EnhancedInputSubsystemInterfaceDebug.cpp:120-131) — orange, yellow, red, green.
    // ⚠️ An action doing nothing is dim here where Unreal leaves it white: every other section dims what is quiet.
    private static final int STARTED_COLOUR = 0xFFFFA040;
    private static final int ONGOING_COLOUR = 0xFFFFE066;
    private static final int TRIGGERED_COLOUR = 0xFF7CFC7C;

    /** This client's own player, with no mover here predicting it — a fault, so said on both surfaces. */
    private static final DebugLine NOT_STEERED = new DebugLine(
            "  not steered from this client — no mover drives " + "this body here, so no key reaches it", BAD);

    private PlayerInputDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.player_input";
    }

    /** How the component stands — read off it. */
    public record Steering(
            int listeners,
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
                steering(input),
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
        // ⚠️ One keyboard, so one set of actions — this client's, not this component's. A body wearing two prefabs
        // with a player input each would list them twice; they go under the one the runtime ranks first.
        boolean actionsHere =
                madeOn == InputMadeOn.THIS_CLIENT && ESEntityRuntime.find(body, PlayerInputComponent.class) == input;
        brief(madeOn, steering(input), actionsHere ? busyActions() : List.of(), into);
    }

    private static Steering steering(PlayerInputComponent input) {
        return new Steering(
                input.inputListenerCount(),
                input.lastProducedTick(),
                input.steeringInterrupted(),
                input.orientRotationToMovement(),
                input.maintainLastInputOrientation(),
                input.useBaseRelativeMovement());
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
     * The actions doing something, for {@code F3 + E} — ⚠️ asked for their event first and written out only then:
     * most of a stack is quiet most frames, and this runs every frame.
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
                into.add(NOT_STEERED);
                return;
            }
            case THEIR_CLIENT, SERVER -> {
                into.add(madeOn.elsewhere(owner));
                return;
            }
        }
        into.add(new DebugLine("Steering", HEADING));
        if (steering.listeners() == 0) {
            into.add(new DebugLine(
                    "  steered from this client, but no Input Action entry listens — no request "
                            + "is made unless another object's script writes to it",
                    BAD));
        } else {
            into.add(new DebugLine(
                    "  steered from this client · " + steering.listeners() + " Input Action "
                            + (steering.listeners() == 1 ? "entry listens" : "entries listen"),
                    WHITE));
        }
        if (steering.lastProducedTick() == Integer.MIN_VALUE) {
            into.add(new DebugLine("  no request made yet", DIM));
        } else if (steering.interrupted()) {
            into.add(new DebugLine("  steering interrupted after #" + steering.lastProducedTick(), MODIFIED));
        } else {
            into.add(new DebugLine(
                    "  last request #" + steering.lastProducedTick() + " — what the server ran on is the mover's Input",
                    DIM));
        }
        into.add(new DebugLine(
                "  faces " + (steering.orientToMovement() ? "where it moves" : "where it looks")
                        + (steering.finishTurns() ? " · finishes turns" : "")
                        + (steering.baseRelative() ? " · relative to what it stands on" : ""),
                DIM));
        if (stack == null) {
            return;
        }
        enhancedInput(stack, into);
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
                into.add(NOT_STEERED);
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
            return new DebugLine("  no Input Action entry listens — no request is made", BAD);
        }
        String listening = "  " + steering.listeners() + " listening";
        if (steering.lastProducedTick() == Integer.MIN_VALUE) {
            return new DebugLine(listening + " · no request yet", DIM);
        }
        if (steering.interrupted()) {
            return new DebugLine(listening + " · steering interrupted after #" + steering.lastProducedTick(), MODIFIED);
        }
        return new DebugLine(listening + " · last request #" + steering.lastProducedTick(), WHITE);
    }

    private static void enhancedInput(Stack stack, List<DebugLine> into) {
        into.add(new DebugLine("Enhanced Input", HEADING));
        StringBuilder line = new StringBuilder("  ").append(lower(stack.perspective()));
        if (stack.mouseTaken()) {
            // a context binds a mouse axis: vanilla no longer turns the player, the script does
            line.append(" · mouse taken");
        }
        into.add(new DebugLine(line.toString(), WHITE));
        if (!stack.suppressed().isEmpty()) {
            List<String> names = new ArrayList<>();
            for (VanillaInteraction interaction : stack.suppressed()) {
                names.add(lower(interaction));
            }
            into.add(new DebugLine("  vanilla off: " + String.join(", ", names), MODIFIED));
        }
    }

    private static void contexts(List<ContextRow> contexts, List<DebugLine> into) {
        into.add(new DebugLine("Contexts", HEADING));
        if (contexts.isEmpty()) {
            // Unreal: "No enhanced player input action mappings have been applied to this input."
            into.add(new DebugLine("  none pushed — no key means anything to a script", BAD));
            return;
        }
        for (ContextRow context : contexts) {
            StringBuilder line = new StringBuilder("  ")
                    .append(shortId(context.ref()))
                    .append("  p=")
                    .append(context.priority())
                    .append("  ×")
                    .append(context.pushed());
            List<String> from = new ArrayList<>(3);
            if (context.fromComponents() > 0) {
                from.add(context.fromComponents() == 1 ? "component" : context.fromComponents() + " components");
            }
            if (context.fromGraphs() > 0) {
                from.add(context.fromGraphs() == 1 ? "graph" : context.fromGraphs() + " graphs");
            }
            int byCode = context.pushed() - context.fromComponents() - context.fromGraphs();
            if (byCode > 0) {
                from.add("code ×" + byCode);
            }
            if (!from.isEmpty()) {
                line.append("  ").append(String.join(", ", from));
            }
            if (!context.live()) {
                line.append("  — off in this perspective (")
                        .append(lower(context.perspective()))
                        .append(" only)");
            }
            into.add(new DebugLine(line.toString(), context.live() ? WHITE : DIM));
        }
    }

    private static void actions(List<ActionRow> actions, List<DebugLine> into) {
        into.add(new DebugLine("Actions", HEADING));
        if (actions.isEmpty()) {
            into.add(new DebugLine("  none evaluated — no live binding feeds one", DIM));
            return;
        }
        for (ActionRow action : actions) {
            into.add(action(action));
        }
    }

    /** {@code es_jump  triggered  0.250s  (true)  Triggers: …} — Unreal's action line. */
    private static DebugLine action(ActionRow action) {
        StringBuilder line = new StringBuilder("  ")
                .append(shortId(action.id()))
                .append("  ")
                .append(lower(action.event()))
                .append("  ")
                .append(String.format(Locale.ROOT, "%.3fs", action.seconds()))
                .append("  (")
                .append(action.value())
                .append(')');
        if (!action.triggers().isEmpty()) {
            line.append("  Triggers: ").append(action.triggers());
        }
        return new DebugLine(line.toString(), colour(action.event()));
    }

    /** Unreal's {@code ColorFromTriggerEvent} ({@code EnhancedInputSubsystemInterfaceDebug.cpp:120-131}). */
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

    /** A value as Unreal writes one — {@code FInputActionValue::ToString} ({@code InputActionValue.h:177-189}). */
    public static String value(InputValue value) {
        return switch (value.type()) {
            case BOOL -> value.isNonZero() ? "true" : "false";
            case AXIS1 -> String.format(Locale.ROOT, "%3.3f", value.x());
            case AXIS2 -> String.format(Locale.ROOT, "X=%3.3f Y=%3.3f", value.x(), value.y());
            case AXIS3 -> String.format(Locale.ROOT, "X=%3.3f Y=%3.3f Z=%3.3f", value.x(), value.y(), value.z());
        };
    }
}
