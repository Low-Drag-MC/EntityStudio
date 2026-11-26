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
import com.lowdragmc.entitystudio.client.input.ESInputRuntime.BindingStatus;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.KeyKind;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.MappingContexts;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * An input context component's section: whether the context it names is pushed at all, and what each of its bindings
 * does now — feeds its action, is masked by a higher context, names an action that is not there, or waits for a key
 * held through the change to come up.
 *
 * <p>The per-mapping half of Unreal's {@code showdebug EnhancedInput}
 * ({@code IEnhancedInputSubsystemInterface::ShowMappingContextDebugInfo}): {@code OVERRIDDEN BY ctx:action} for a key a
 * higher context owns, then what the mapping's triggers say. Unreal works the masking out again while it draws; ours
 * is the answer the runtime's last rebuild ran on ({@code ESInputRuntime.bindingsForDebug}).
 *
 * <p>Most of what can go wrong with one is that it does nothing, silently. Only components on this client's own player
 * are pushed ({@code ESClientInput.reconcileContexts}); one switched off is not pushed (unless something else claims
 * the same context), one naming a context this client cannot find logs a warning once and binds nothing, and an
 * unresolved binding still takes its key from every context below it. Each of those is a line here.
 *
 * <p>Client only: a context is pushed on the machine with the keyboard. On any body whose input is made elsewhere
 * ({@link InputMadeOn}) — another player's, or a mob's, where nothing pushes it at all — the window says where, in the
 * words the player input section uses, and stops, and {@code F3 + E} says nothing: this client's stack is not theirs.
 */
public final class InputContextDebugger implements ComponentDebugger<InputContextComponent> {

    public static final InputContextDebugger INSTANCE = new InputContextDebugger();

    private InputContextDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.input_context";
    }

    /** Where the component stands with this client's input stack. */
    public enum Standing {
        /** On another player's body — pushed on their client, if anywhere; nothing of it is here. */
        THEIR_CLIENT,
        /** On a body that is not a player: its input is made on the server, and nothing pushes it on any machine. */
        INERT,
        /** On this client's player, and its reference is empty: it pushes nothing. */
        NAMES_NOTHING,
        /** On this client's player, switched off: it does not push — though something else may push the same. */
        SWITCHED_OFF,
        /** On this client's player and on, and the stack does not have it (yet). */
        NOT_PUSHED,
        /** In this client's stack. */
        PUSHED
    }

    /**
     * The component and its context.
     *
     * @param resolved       whether this client's library has the context
     * @param owner          the body's name
     * @param pushed         how many times the context is pushed in all
     * @param fromComponents of those, by input context components on this client's player (this one among them)
     * @param fromGraphs     and by graphs; what is left was pushed by code
     * @param liveNow        whether it is live in the perspective the player looks through now
     */
    public record Header(
            String ref,
            Standing standing,
            boolean resolved,
            String owner,
            int pushed,
            int fromComponents,
            int fromGraphs,
            int priority,
            PerspectiveFilter perspective,
            boolean liveNow) {}

    /**
     * One binding.
     *
     * @param status   what the runtime's last rebuild made of it; null while the context is not pushed — the row
     *                 is then only what it would bind
     * @param triggers what its instanced triggers say, or empty
     */
    public record BindingRow(
            String key,
            String action,
            @Nullable BindingStatus status,
            String maskedByContext,
            String maskedByAction,
            boolean heldOver,
            String triggers) {}

    @Override
    public void describe(DebugContext<InputContextComponent> context, List<DebugLine> into) {
        InputContextComponent component = context.local();
        if (component == null) {
            return;
        }
        Entity body = context.entity();
        String ref = component.contextRef();
        ESInputRuntime runtime = ESInputRuntime.get();
        InputMadeOn madeOn = InputMadeOn.of(body);
        int pushed = pushCount(runtime, ref, madeOn);
        Standing standing = standing(component, madeOn, pushed);
        InputContextDef def = onThisClientsStack(standing) ? find(ref) : null;
        int fromComponents = standing == Standing.PUSHED ? componentClaims(body).getOrDefault(ref, 0) : 0;
        int fromGraphs = standing == Standing.PUSHED ? graphClaims().getOrDefault(ref, 0) : 0;

        List<BindingRow> rows = new ArrayList<>();
        if (pushed > 0) {
            // in the stack — this component's claim or another's: what the runtime made of each binding
            for (ESInputRuntime.BindingView view : runtime.bindingsForDebug()) {
                if (view.contextRef().equals(ref)) {
                    rows.add(new BindingRow(
                            key(view.key()),
                            view.actionId(),
                            view.status(),
                            view.maskedByContext(),
                            view.maskedByAction(),
                            view.heldOver(),
                            view.triggerDebugState()));
                }
            }
        } else if (def != null) {
            for (InputBinding binding : def.bindings()) {
                rows.add(new BindingRow(key(binding.key()), binding.actionId(), null, "", "", false, ""));
            }
        }
        lines(
                header(ref, standing, def, DebugNames.entity(body), pushed, fromComponents, fromGraphs, runtime),
                rows,
                into);
    }

    /** One line: a body can carry several, and {@code F3 + E} would be all contexts. */
    @Override
    public void describeBrief(DebugContext<InputContextComponent> context, List<DebugLine> into) {
        InputContextComponent component = context.local();
        if (component == null) {
            return;
        }
        InputMadeOn madeOn = InputMadeOn.of(context.entity());
        if (!madeOn.onThisClient()) {
            // nothing at all — the window says where the input is made
            return;
        }
        String ref = component.contextRef();
        ESInputRuntime runtime = ESInputRuntime.get();
        int pushed = pushCount(runtime, ref, madeOn);
        Standing standing = standing(component, madeOn, pushed);
        // Every frame: the asset is looked up only where the line says something it decides — missing or not,
        // the priority, live in this perspective — and a binding is only its status, never its key's translation.
        InputContextDef def = standing == Standing.NOT_PUSHED || standing == Standing.PUSHED ? find(ref) : null;
        List<BindingStatus> statuses = new ArrayList<>();
        if (standing == Standing.PUSHED) {
            for (ESInputRuntime.BindingView view : runtime.bindingsForDebug()) {
                if (view.contextRef().equals(ref)) {
                    statuses.add(view.status());
                }
            }
        }
        brief(header(ref, standing, def, "", pushed, 0, 0, runtime), statuses, into);
    }

    /** How many times the context is pushed — not asked for a body whose stack is not this client's. */
    private static int pushCount(ESInputRuntime runtime, String ref, InputMadeOn madeOn) {
        return ref.isEmpty() || !madeOn.onThisClient() ? 0 : runtime.pushCount(ref);
    }

    /**
     * Where the component stands. Switched off is decided before "pushed", and does not mean "not pushed": two
     * components naming one context are two claims, and the other one's keeps it in the stack.
     */
    private static Standing standing(InputContextComponent component, InputMadeOn madeOn, int pushed) {
        if (!madeOn.onThisClient()) {
            return madeOn == InputMadeOn.THEIR_CLIENT ? Standing.THEIR_CLIENT : Standing.INERT;
        }
        if (component.contextRef().isEmpty()) {
            return Standing.NAMES_NOTHING;
        }
        if (!component.isActive()) {
            return Standing.SWITCHED_OFF;
        }
        return pushed > 0 ? Standing.PUSHED : Standing.NOT_PUSHED;
    }

    /** Whether the component names a context on this client's stack — what the window reads its asset for. */
    private static boolean onThisClientsStack(Standing standing) {
        return switch (standing) {
            case THEIR_CLIENT, INERT, NAMES_NOTHING -> false;
            case SWITCHED_OFF, NOT_PUSHED, PUSHED -> true;
        };
    }

    @Nullable
    private static InputContextDef find(String ref) {
        return ESAssets.client().get(ESAssetKinds.INPUT_CONTEXT, ref);
    }

    private static Header header(
            String ref,
            Standing standing,
            @Nullable InputContextDef def,
            String owner,
            int pushed,
            int fromComponents,
            int fromGraphs,
            ESInputRuntime runtime) {
        return new Header(
                ref,
                standing,
                def != null,
                owner,
                pushed,
                fromComponents,
                fromGraphs,
                def == null ? 0 : def.priority(),
                def == null ? PerspectiveFilter.ANY : def.perspective(),
                def != null && def.liveIn(runtime.perspective()));
    }

    /** Whether the context is in the stack — pushed by this component, or switched off and pushed by others. */
    private static boolean inStack(Header header) {
        return header.standing() == Standing.PUSHED
                || header.standing() == Standing.SWITCHED_OFF && header.pushed() > 0;
    }

    /** The window's lines, from plain data — what {@link #describe} says, callable without a context. */
    public static void lines(Header header, List<BindingRow> bindings, List<DebugLine> into) {
        switch (header.standing()) {
            case THEIR_CLIENT -> {
                into.add(InputMadeOn.THEIR_CLIENT.elsewhere(header.owner()));
                return;
            }
            case INERT -> {
                into.add(InputMadeOn.SERVER.elsewhere(header.owner()));
                return;
            }
            case NAMES_NOTHING -> {
                into.add(new DebugLine("  names no context — pushes nothing", BAD));
                return;
            }
            default -> {}
        }
        into.add(new DebugLine(shortId(header.ref()), HEADING));
        if (!header.resolved()) {
            into.add(new DebugLine("  missing — this client cannot find it; nothing it binds will fire", BAD));
        }
        switch (header.standing()) {
            // switching this one off did not take the context away: another claim holds it, its bindings live
            case SWITCHED_OFF ->
                into.add(
                        header.pushed() > 0
                                ? new DebugLine("  switched off — pushed ×" + header.pushed() + " by others", MODIFIED)
                                : new DebugLine("  switched off — not pushed", DIM));
            case NOT_PUSHED -> {
                if (header.resolved()) {
                    // for a tick after it is put on, normally; for good when it was missing as it was asked
                    // for — ESClientInput.reconcileContexts asks again only when this body's contexts change
                    into.add(new DebugLine(
                            "  not pushed — one missing when it was asked for is not asked for "
                                    + "again until this body's contexts change",
                            MODIFIED));
                }
            }
            case PUSHED -> into.add(pushedLine(header));
            default -> {}
        }
        boolean inStack = inStack(header);
        if (header.resolved()) {
            String filter = header.perspective() == PerspectiveFilter.ANY
                    ? "any perspective"
                    : lower(header.perspective()) + " only";
            // only said of a context in the stack — one that is not there binds nothing in any perspective
            boolean off = inStack && !header.liveNow();
            into.add(new DebugLine(
                    "  priority " + header.priority() + " · " + filter
                            + (off ? " · off in this perspective — binds nothing, masks nothing" : ""),
                    off ? MODIFIED : WHITE));
        }
        if (bindings.isEmpty()) {
            if (header.resolved()) {
                into.add(new DebugLine("  no bindings", DIM));
            }
            return;
        }
        into.add(new DebugLine(inStack ? "Bindings" : "Bindings  (not pushed)", HEADING));
        for (BindingRow row : bindings) {
            into.add(binding(row));
        }
    }

    private static DebugLine pushedLine(Header header) {
        StringBuilder line = new StringBuilder("  pushed ×").append(header.pushed());
        List<String> from = new ArrayList<>(3);
        if (header.fromComponents() > 0) {
            from.add(header.fromComponents() == 1 ? "this component" : header.fromComponents() + " components");
        }
        if (header.fromGraphs() > 0) {
            from.add(header.fromGraphs() == 1 ? "a graph" : header.fromGraphs() + " graphs");
        }
        int byCode = header.pushed() - header.fromComponents() - header.fromGraphs();
        if (byCode > 0) {
            from.add("code ×" + byCode);
        }
        if (!from.isEmpty()) {
            line.append(" — by ").append(String.join(", ", from));
        }
        // More than one claim is one context, counted: the same bindings, masking nothing more — but taking this
        // component off no longer takes the context away, which is what someone asking about this one may expect
        return new DebugLine(line.toString(), header.pushed() > 1 ? MODIFIED : WHITE);
    }

    private static DebugLine binding(BindingRow row) {
        StringBuilder line = new StringBuilder("  ")
                .append(row.key())
                .append(" → ")
                .append(row.action().isEmpty() ? "(no action)" : shortId(row.action()));
        if (row.status() == null) {
            return new DebugLine(line.toString(), DIM);
        }
        int colour;
        switch (row.status()) {
            case LIVE -> {
                line.append("  live");
                colour = WHITE;
                if (row.heldOver()) {
                    // Unreal's bShouldBeIgnored: it went live with its key down, and waits for it to come up
                    line.append(" · held over — deaf until the key is let go");
                    colour = MODIFIED;
                }
            }
            case MASKED -> {
                // Unreal's "OVERRIDDEN BY ctx:action" (ShowMappingContextDebugInfo)
                line.append("  masked by ").append(shortId(row.maskedByContext()));
                if (!row.maskedByAction().isEmpty()) {
                    line.append(':').append(shortId(row.maskedByAction()));
                }
                colour = DIM;
            }
            case UNRESOLVED_ACTION -> {
                line.append("  action not found — and the key is still taken from every context below");
                colour = BAD;
            }
            case NO_ACTION -> {
                line.append("  swallowed — taken from every context below, and does nothing");
                colour = DIM;
            }
            case CONTEXT_OFF -> {
                line.append("  off in this perspective");
                colour = DIM;
            }
            default -> throw new IllegalStateException("unknown binding status " + row.status());
        }
        if (!row.triggers().isEmpty()) {
            line.append("  Triggers: ").append(row.triggers());
        }
        return new DebugLine(line.toString(), colour);
    }

    /**
     * {@code F3 + E}'s line, from plain data — what {@link #describeBrief} says: nothing for a context on a body whose
     * input is made elsewhere, else one line.
     *
     * @param header   its {@code resolved} is not read for a switched-off context, whose line says only that it
     *                 is off (and whether others push it) — the asset is not looked up for it
     * @param bindings the statuses of the context's bindings, while it is pushed
     */
    public static void brief(Header header, List<BindingStatus> bindings, List<DebugLine> into) {
        String name = "  " + shortId(header.ref());
        switch (header.standing()) {
            case THEIR_CLIENT, INERT -> {}
            case NAMES_NOTHING -> into.add(new DebugLine("  names no context", BAD));
            case SWITCHED_OFF ->
                into.add(
                        header.pushed() > 0
                                ? new DebugLine(
                                        name + "  switched off — pushed ×" + header.pushed() + " by others", MODIFIED)
                                : new DebugLine(name + "  switched off", DIM));
            case NOT_PUSHED ->
                into.add(
                        header.resolved()
                                ? new DebugLine(name + "  not pushed yet", MODIFIED)
                                : new DebugLine(name + "  missing", BAD));
            case PUSHED -> into.add(pushedBrief(name, header, bindings));
        }
    }

    private static DebugLine pushedBrief(String name, Header header, List<BindingStatus> bindings) {
        if (!header.resolved()) {
            return new DebugLine(name + "  missing", BAD);
        }
        if (!header.liveNow()) {
            return new DebugLine(name + "  p=" + header.priority() + "  off in this perspective", DIM);
        }
        int live = 0;
        boolean unresolved = false;
        for (BindingStatus status : bindings) {
            live += status == BindingStatus.LIVE ? 1 : 0;
            unresolved |= status == BindingStatus.UNRESOLVED_ACTION;
        }
        return new DebugLine(
                name + "  p=" + header.priority() + "  " + live + "/" + bindings.size() + " bindings live"
                        + (unresolved ? "  (an action is missing)" : ""),
                unresolved ? BAD : live < bindings.size() ? MODIFIED : WHITE);
    }

    // ---------------------------------------------------------------------------------- for both input debuggers

    /** A key as the controls screen names it — {@code key.jump} is "Jump", {@code key.keyboard.c} is "C". */
    static String key(KeySpec key) {
        if (key.isEmpty()) {
            return "(no key)";
        }
        // an axis is named by this package, and has no translation
        return key.kind() != KeyKind.AXIS && I18n.exists(key.id()) ? I18n.get(key.id()) : key.id();
    }

    /**
     * How many input context components on {@code player} name each context — what {@code ESClientInput} pushes
     * for them. A walk of the body's trees: for a section that is showing, not for anything per tick.
     */
    static Map<String, Integer> componentClaims(Entity player) {
        List<InputContextComponent> found =
                ESEntityRuntime.findAll(player, InputContextComponent.class, new ArrayList<>());
        Map<String, Integer> claims = new HashMap<>();
        for (InputContextComponent component : found) {
            if (!component.contextRef().isEmpty()) {
                claims.merge(component.contextRef(), 1, Integer::sum);
            }
        }
        return claims;
    }

    /** How many times graphs have added each context ({@code Add Mapping Context}). */
    static Map<String, Integer> graphClaims() {
        Map<String, Integer> claims = new HashMap<>();
        MappingContexts.forEach(claims::put);
        return claims;
    }
}
