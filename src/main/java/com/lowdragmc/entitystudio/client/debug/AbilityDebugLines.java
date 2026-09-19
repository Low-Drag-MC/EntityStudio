package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * <b>A reading, as lines of text</b> — the one place that decides what the debugger says.
 *
 * <p>⚠️⚠️ <b>Shared on purpose.</b> The {@code F3 + E} overlay and the debugger window show the same
 * thing in two places, and this project has been bitten three times by a picture drawn twice:
 * {@code ColliderGizmo} against {@code ColliderOutlines} came to disagree about how many segments a
 * circle has, and {@code FootPlacementOutline} carries a note saying the editor and the world
 * version "have to draw the <i>same</i> picture or the debug view is lying". Two debuggers
 * disagreeing about a number would be worse than either of them.
 */
public final class AbilityDebugLines {

    public static final int WHITE = 0xFFFFFFFF;
    public static final int DIM = 0xFF9A9A9A;
    /** A number that is not its base — the one glance that says "something is acting on this". */
    public static final int MODIFIED = 0xFF6FD3FF;
    public static final int HEADING = 0xFFFFD75F;
    /** Something the client would never have been told — the honesty marker. */
    public static final int SERVER_ONLY = 0xFFC792EA;
    public static final int BAD = 0xFFFF7A7A;

    /** One drawn line. Indentation is in the text, because every surface draws it the same way. */
    public record Line(String text, int colour) {
    }

    private AbilityDebugLines() {
    }

    /**
     * Everything there is to say about one body.
     *
     * @param role   what to call it — "You", "Looking at", the entity's own name in a list
     * @param reading the newest reading, or null while the first one is still on its way
     */
    public static List<Line> describe(String role, @Nullable AbilityDebugSnapshot reading,
                                      String entityName) {
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(role.isEmpty() ? entityName : role + ": " + entityName, HEADING));
        if (reading == null) {
            // ⚠️ "Waiting" and "nothing to show" are different answers, and one blank for both is
            // how a tool that is working looks broken. The first frame after switching on is always
            // this one.
            lines.add(new Line("  waiting for the server's reading…", DIM));
            return lines;
        }
        if (!reading.hasAnything()) {
            lines.add(new Line("  no ability system on this body", DIM));
            return lines;
        }
        attributes(lines, reading);
        effects(lines, reading);
        abilities(lines, reading);
        tags(lines, reading);
        return lines;
    }

    private static void attributes(List<Line> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.attributes().isEmpty()) {
            return;
        }
        lines.add(new Line("Attributes", HEADING));
        for (AbilityDebugSnapshot.Attribute attribute : snapshot.attributes()) {
            // ⚠️ A meta attribute is shown only when it is NOT zero. It is a scratchpad inside one
            // execution, so zero is the whole of its normal life and a permanent row of zeroes would
            // push the numbers somebody came for off the panel. Non-zero between executions is a bug
            // and is exactly what should catch the eye.
            if (attribute.meta() && attribute.base() == 0f && attribute.current() == 0f) {
                continue;
            }
            String text = "  " + attribute.id() + "  " + number(attribute.current());
            int colour = WHITE;
            if (attribute.isModified()) {
                text += "  (base " + number(attribute.base()) + ")";
                colour = MODIFIED;
            }
            if (attribute.meta()) {
                text += "  [meta]";
                colour = BAD;
            } else if (!attribute.replicated()) {
                text += "  [server only]";
                colour = SERVER_ONLY;
            }
            lines.add(new Line(text, colour));
            for (AbilityDebugSnapshot.Modifier modifier : attribute.modifiers()) {
                AbilityDebugSnapshot.Effect from = snapshot.effectOf(modifier);
                lines.add(new Line("      " + modifier.op().name().toLowerCase(Locale.ROOT) + " "
                        + number(modifier.magnitude())
                        + "  ← " + (from == null ? "(no active effect)" : shortId(from.id())),
                        from == null ? BAD : DIM));
            }
        }
    }

    private static void effects(List<Line> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.effects().isEmpty()) {
            return;
        }
        lines.add(new Line("Effects  [server only]", HEADING));
        for (AbilityDebugSnapshot.Effect effect : snapshot.effects()) {
            StringBuilder text = new StringBuilder("  " + shortId(effect.id()));
            if (effect.stacks() > 1) {
                text.append(" ×").append(effect.stacks());
            }
            if (effect.remaining() >= 0f) {
                text.append("  ").append(number(effect.remaining())).append("s left");
            } else {
                text.append("  forever");
            }
            if (effect.period() > 0f) {
                text.append("  tick in ").append(number(effect.untilNextTick())).append('s');
            }
            if (effect.inhibited()) {
                text.append("  [dormant]");
            }
            lines.add(new Line(text.toString(), effect.inhibited() ? DIM : WHITE));
        }
    }

    private static void abilities(List<Line> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.abilities().isEmpty()) {
            return;
        }
        lines.add(new Line("Abilities  [server only]", HEADING));
        for (AbilityDebugSnapshot.Ability ability : snapshot.abilities()) {
            String text = "  " + shortId(ability.id());
            int colour = WHITE;
            if (ability.active()) {
                text += "  ▶ running";
                colour = MODIFIED;
            } else if (!ability.blockedBy().isEmpty()) {
                text += "  — " + ability.blockedBy();
                colour = DIM;
            }
            lines.add(new Line(text, colour));
        }
    }

    private static void tags(List<Line> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.tags().isEmpty()) {
            return;
        }
        lines.add(new Line("Tags", HEADING));
        for (AbilityDebugSnapshot.Tag tag : snapshot.tags()) {
            String text = "  " + tag.name();
            if (tag.count() > 1) {
                text += " ×" + tag.count();
            }
            // ⚠️ The local layer is where effects grant, and it does not replicate — so this marker
            // is on the tags a player's own client has never heard of. Without it the panel reads as
            // "the client knows all this", which is the opposite of true.
            if (!tag.replicated()) {
                text += "  [server only]";
            }
            lines.add(new Line(text, tag.replicated() ? WHITE : SERVER_ONLY));
        }
    }

    /**
     * An asset reference, short enough to read.
     *
     * <p>⚠️ Shortened <b>here</b> and not in the reading. A library reference can be a whole file
     * path — {@code file(./ldlib2/assets/…/debugdemoswing.es_ability.nbt)} — which is 70 characters
     * of panel for a name of eleven, and the first screenshot of this overlay was mostly that. But
     * the full reference is what an author would paste into a field, so the snapshot keeps it and
     * only the drawing is abbreviated.
     */
    public static String shortId(String id) {
        String text = id;
        int open = text.indexOf('(');
        int close = text.lastIndexOf(')');
        if (open >= 0 && close > open) {
            text = text.substring(open + 1, close);
        }
        int slash = Math.max(text.lastIndexOf('/'), text.lastIndexOf('\\'));
        if (slash >= 0) {
            text = text.substring(slash + 1);
        }
        int dot = text.indexOf('.');
        return dot > 0 ? text.substring(0, dot) : text;
    }

    /** Short, and without a trailing {@code .0} on a number that has not got one. */
    public static String number(float value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e7f) {
            return String.valueOf((long) value);
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
