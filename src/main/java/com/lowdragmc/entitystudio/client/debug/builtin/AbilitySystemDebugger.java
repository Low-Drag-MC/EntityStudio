package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.SERVER_ONLY;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.number;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.shortId;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.ability.EffectReplicationMode;
import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemReading;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/**
 * Every ability system's section: the server's ability cheats when any is on, attributes with what is acting on them,
 * the effects with what they grant and their modifiers, the granted abilities with their runs and tasks, the tags it
 * holds and the tags nothing may start with. Unreal's {@code showdebug abilitysystem} and its Gameplay Debugger's
 * {@code Abilities} page, merged: see {@link AbilityDebugSnapshot} for why the reading is the server's
 * ({@link AbilitySystemReading}) and what a client alone could not say.
 *
 * <p>An ability's state is said in Unreal's {@code showdebug} order — running, then its input blocked, then why it may
 * not start — with two differences: why it may not start is the gate's first reason, which asks the cooldown and cost
 * before the tags, where Unreal puts a blocking tag first; and the cooldown is shown whatever the state, where Unreal
 * shows it only beside why it may not start.
 */
public final class AbilitySystemDebugger implements ComponentDebugger<AbilitySystemComponent> {

    public static final AbilitySystemDebugger INSTANCE = new AbilitySystemDebugger();

    private AbilitySystemDebugger() {}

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
            // a meta attribute is shown only when non-zero: it is a scratchpad inside one execution,
            // so non-zero between executions is a bug worth catching the eye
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
                lines.add(new DebugLine(
                        "      " + modifier.op().name().toLowerCase(Locale.ROOT) + " "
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
        // who holds a copy of the list, by the body's replication mode
        lines.add(new DebugLine(
                switch (snapshot.replication()) {
                    case FULL -> "Effects";
                    case MIXED -> "Effects  [server and owner]";
                    case MINIMAL -> "Effects  [server only]";
                },
                HEADING));
        for (AbilityDebugSnapshot.Effect effect : snapshot.effects()) {
            StringBuilder text = new StringBuilder("  " + shortId(effect.id()));
            if (effect.stacks() > 1) {
                text.append(" ×").append(effect.stacks());
            }
            if (effect.remaining() >= 0f) {
                text.append("  ")
                        .append(number(effect.remaining()))
                        .append("s left of ")
                        .append(number(effect.duration()))
                        .append('s');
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
                lines.add(new DebugLine(
                        "      " + mod.attribute() + "  " + mod.op().name().toLowerCase(Locale.ROOT) + " "
                                + number(mod.magnitude()),
                        DIM));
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
                text.append("  cooldown ")
                        .append(number(ability.cooldownRemaining()))
                        .append('/')
                        .append(number(ability.cooldownDuration()))
                        .append('s');
            } else if (ability.cooldownRemaining() < 0f) {
                text.append("  cooldown forever");
            }
            if (ability.inputId() >= 0) {
                text.append("  [input ").append(ability.inputId()).append(ability.inputPressed() ? ", held]" : "]");
            }
            for (String inputTag : ability.inputTags()) {
                text.append("  [").append(inputTag).append(']');
            }
            if (ability.grantingEffect() != 0) {
                AbilityDebugSnapshot.Effect from = snapshot.effectOf(ability.grantingEffect());
                text.append("  ← ").append(from == null ? "an effect no longer on" : shortId(from.id()));
            }
            lines.add(new DebugLine(text.toString(), colour));
            List<AbilityDebugSnapshot.Run> runs = ability.runs();
            for (int i = 0; i < runs.size(); i++) {
                AbilityDebugSnapshot.Run run = runs.get(i);
                // the reading is the server's, where a run is the authority: its mode is said only when it is not,
                // and a line of its own only when there is something to tell it from the others by
                String header = runs.size() > 1 ? "      run " + (i + 1) : "";
                if (!"AUTHORITY".equals(run.mode())) {
                    header = (header.isEmpty() ? "      run" : header) + "  "
                            + run.mode().toLowerCase(Locale.ROOT).replace('_', ' ');
                }
                if (!header.isEmpty()) {
                    lines.add(new DebugLine(header, DIM));
                }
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
            // the local layer, where effects grant, does not replicate; under Full every client holds the effects and
            // works their tags out itself, so only a tag no effect grants is the server's alone
            boolean derived = !tag.replicated()
                    && snapshot.replication() == EffectReplicationMode.FULL
                    && grantedByAnEffect(snapshot, tag.name());
            if (derived) {
                text += "  (from effects)";
            } else if (!tag.replicated()) {
                text += "  [server only]";
            }
            lines.add(new DebugLine(text, tag.replicated() || derived ? WHITE : SERVER_ONLY));
        }
    }

    private static boolean grantedByAnEffect(AbilityDebugSnapshot snapshot, String tag) {
        for (AbilityDebugSnapshot.Effect effect : snapshot.effects()) {
            if (effect.grantedTags().contains(tag)) {
                return true;
            }
        }
        return false;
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
