package com.lowdragmc.entitystudio.client.debug.builtin;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemReading;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.SERVER_ONLY;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.number;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.shortId;

/**
 * <b>Every ability system's section</b> — the server's ability cheats when any is on, attributes with what is acting on
 * them, the effects with what they grant and their modifiers, the abilities it has been granted with their runs and
 * tasks, the tags it holds and the tags nothing may start with. The shape Unreal's {@code showdebug abilitysystem} and
 * its Gameplay Debugger's {@code Abilities} page have, merged: see {@link AbilityDebugSnapshot} for why the reading is
 * the server's ({@link AbilitySystemReading}) and what a client alone could not say.
 *
 * <p>⚠️ An ability's state is said in Unreal's order — running, then its input blocked, then why it may not start
 * ({@code AbilitySystemComponent.cpp:3004-3029}) — with one difference: why it may not start is the gate's first reason,
 * which asks the cooldown and cost before the tags, where Unreal puts a tag that blocks it first. And its cooldown is
 * shown whatever its state, where Unreal shows it only beside why it may not start.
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
        cheats(into, reading.cheats());
        if (!reading.hasAnything()) {
            into.add(new DebugLine("  an ability system with nothing on it", DIM));
            return;
        }
        attributes(into, reading);
        effects(into, reading);
        abilities(into, reading);
        tags(into, reading);
        blockedAbilityTags(into, reading);
    }

    /** The server's ability cheats, when any is on — first, as they change what everything below means. */
    private static void cheats(List<DebugLine> lines, AbilityDebugSnapshot.Cheats cheats) {
        if (!cheats.anyOn()) {
            return;
        }
        StringBuilder text = new StringBuilder("Cheats on the server:");
        if (cheats.ignoreCooldowns()) {
            text.append("  cooldowns ignored");
        }
        if (cheats.ignoreCosts()) {
            text.append("  costs ignored");
        }
        if (cheats.globalAbilityScale() != 1f) {
            text.append("  ability scale ×").append(number(cheats.globalAbilityScale()));
        }
        lines.add(new DebugLine(text.toString(), BAD));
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
                text.append("  ").append(number(effect.remaining())).append("s left of ")
                        .append(number(effect.duration())).append('s');
            } else {
                text.append("  forever");
            }
            if (effect.period() > 0f) {
                text.append("  tick in ").append(number(effect.untilNextTick())).append('s');
            }
            if (effect.level() != 1) {
                text.append("  level ").append(effect.level());
            }
            if (effect.inhibited()) {
                text.append("  [dormant]");
            }
            lines.add(new DebugLine(text.toString(), effect.inhibited() ? DIM : WHITE));
            // under it, as Unreal's lists them: what it grants and each modifier's worth
            if (!effect.grantedTags().isEmpty()) {
                lines.add(new DebugLine("      grants " + String.join(", ", effect.grantedTags()), DIM));
            }
            for (AbilityDebugSnapshot.EffectMod mod : effect.mods()) {
                lines.add(new DebugLine("      " + mod.attribute() + "  " + mod.op().name().toLowerCase(Locale.ROOT)
                        + " " + number(mod.magnitude()), DIM));
            }
        }
    }

    /**
     * Each ability as Unreal's {@code showdebug abilitysystem} has it: running, its input blocked, or why it may not
     * start — with its cooldown, its input and what granted it; under a running one each run and its tasks.
     */
    private static void abilities(List<DebugLine> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.abilities().isEmpty()) {
            return;
        }
        lines.add(new DebugLine("Abilities  [server only]", HEADING));
        for (AbilityDebugSnapshot.Ability ability : snapshot.abilities()) {
            StringBuilder text = new StringBuilder("  " + shortId(ability.id()));
            if (ability.level() != 1) {
                text.append("  level ").append(ability.level());
            }
            int colour = WHITE;
            if (ability.active()) {
                text.append("  ▶ running");
                if (ability.activeCount() > 1) {
                    text.append(" ×").append(ability.activeCount());
                }
                colour = MODIFIED;
            } else if (ability.inputBlocked()) {
                text.append("  — its input is blocked");
                colour = BAD;
            } else if (!ability.blockedBy().isEmpty()) {
                text.append("  — ").append(ability.blockedBy());
                colour = DIM;
            }
            if (ability.cooldownRemaining() > 0f) {
                text.append("  cooldown ").append(number(ability.cooldownRemaining())).append('/')
                        .append(number(ability.cooldownDuration())).append('s');
            } else if (ability.cooldownRemaining() < 0f) {
                text.append("  cooldown forever");
            }
            if (ability.inputId() >= 0) {
                text.append("  [input ").append(ability.inputId()).append(ability.inputPressed() ? ", held]" : "]");
            }
            if (ability.grantingEffect() != 0) {
                AbilityDebugSnapshot.Effect from = snapshot.effectOf(ability.grantingEffect());
                text.append("  ← ").append(from == null ? "an effect no longer on" : shortId(from.id()));
            }
            lines.add(new DebugLine(text.toString(), colour));
            for (AbilityDebugSnapshot.Run run : ability.runs()) {
                lines.add(new DebugLine("      run  " + run.mode().toLowerCase(Locale.ROOT).replace('_', ' '), DIM));
                for (String task : run.tasks()) {
                    lines.add(new DebugLine("        " + task, WHITE));
                }
            }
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

    /** What may not start, and how many are saying so — Unreal's {@code BlockedAbilityTags} line. */
    private static void blockedAbilityTags(List<DebugLine> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.blockedAbilityTags().isEmpty()) {
            return;
        }
        lines.add(new DebugLine("Blocked ability tags  [server only]", HEADING));
        for (AbilityDebugSnapshot.BlockedTag tag : snapshot.blockedAbilityTags()) {
            String text = "  " + tag.name();
            if (tag.count() > 1) {
                text += " ×" + tag.count();
            }
            text += tag.byEffect() ? "  by an effect" : "  by an ability running";
            lines.add(new DebugLine(text, BAD));
        }
    }
}
