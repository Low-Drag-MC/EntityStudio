package com.lowdragmc.entitystudio.client.debug.builtin;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemReading;
import com.lowdragmc.entitystudio.runtime.debug.DebugLine;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.SERVER_ONLY;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.number;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.shortId;

/**
 * <b>Every ability system's section</b> — attributes with what is acting on them, the effects, the
 * abilities it has been granted and the tags it holds. The shape Unreal's
 * {@code showdebug abilitysystem} and its Gameplay Debugger's {@code Abilities} page have, merged: see
 * {@link AbilityDebugSnapshot} for why the reading is the server's ({@link AbilitySystemReading}) and
 * what a client alone could not say.
 */
public final class AbilitySystemDebugger implements ComponentDebugger<AbilitySystemComponent> {

    public static final AbilitySystemDebugger INSTANCE = new AbilitySystemDebugger();

    private AbilitySystemDebugger() {
    }

    @Override
    public String titleKey() {
        return "es.debugger.section.ability_system";
    }

    @Override
    public void describe(DebugContext<AbilitySystemComponent> context, List<DebugLine> into) {
        lines(context.reading(AbilitySystemReading.INSTANCE), into);
    }

    /** The lines, from a reading — callable without a context. */
    public static void lines(@Nullable AbilityDebugSnapshot reading, List<DebugLine> into) {
        if (reading == null) {
            return;
        }
        if (!reading.hasAnything()) {
            into.add(new DebugLine("  an ability system with nothing on it", DIM));
            return;
        }
        attributes(into, reading);
        effects(into, reading);
        abilities(into, reading);
        tags(into, reading);
    }

    private static void attributes(List<DebugLine> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.attributes().isEmpty()) {
            return;
        }
        lines.add(new DebugLine("Attributes", HEADING));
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
            lines.add(new DebugLine(text, colour));
            for (AbilityDebugSnapshot.Modifier modifier : attribute.modifiers()) {
                AbilityDebugSnapshot.Effect from = snapshot.effectOf(modifier);
                lines.add(new DebugLine("      " + modifier.op().name().toLowerCase(Locale.ROOT) + " "
                        + number(modifier.magnitude())
                        + "  ← " + (from == null ? "(no active effect)" : shortId(from.id())),
                        from == null ? BAD : DIM));
            }
        }
    }

    private static void effects(List<DebugLine> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.effects().isEmpty()) {
            return;
        }
        lines.add(new DebugLine("Effects  [server only]", HEADING));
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
            lines.add(new DebugLine(text.toString(), effect.inhibited() ? DIM : WHITE));
        }
    }

    private static void abilities(List<DebugLine> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.abilities().isEmpty()) {
            return;
        }
        lines.add(new DebugLine("Abilities  [server only]", HEADING));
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
            lines.add(new DebugLine(text, colour));
        }
    }

    private static void tags(List<DebugLine> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.tags().isEmpty()) {
            return;
        }
        lines.add(new DebugLine("Tags", HEADING));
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
            lines.add(new DebugLine(text, tag.replicated() ? WHITE : SERVER_ONLY));
        }
    }
}
