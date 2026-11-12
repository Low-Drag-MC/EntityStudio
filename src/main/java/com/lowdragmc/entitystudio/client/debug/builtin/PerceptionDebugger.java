package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.SERVER_ONLY;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.debug.PerceptionDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionReading;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>An AI perception's section</b> (doc 50 §6) — Unreal's gameplay debugger "Perception" category: each sense and its
 * dials, then each body it knows — hostile or friendly — and the last stimulus of each sense that perceived it: whether
 * it is perceived now, how long ago, how strongly. All of it the server's, the only side that perceives; the cone, the
 * hearing ring and the stimuli are drawn in the world by {@code PerceptionDebugRenderer} while this is open.
 */
public final class PerceptionDebugger implements ComponentDebugger<AIPerceptionComponent> {

    public static final PerceptionDebugger INSTANCE = new PerceptionDebugger();

    private PerceptionDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.ai_perception";
    }

    @Override
    public void describe(DebugContext<AIPerceptionComponent> context, List<DebugLine> into) {
        lines(context.reading(PerceptionReading.INSTANCE), false, into);
    }

    @Override
    public void describeBrief(DebugContext<AIPerceptionComponent> context, List<DebugLine> into) {
        lines(context.reading(PerceptionReading.INSTANCE), true, into);
    }

    /** The lines, from plain data — every sense; then, brief, how many it perceives and knows, else each of them. */
    public static void lines(@Nullable PerceptionDebugSnapshot server, boolean brief, List<DebugLine> into) {
        if (server == null) {
            into.add(new DebugLine("  waiting for the server — perception is the server's alone", SERVER_ONLY));
            return;
        }
        StringBuilder senses = new StringBuilder("  senses:");
        for (PerceptionDebugSnapshot.Sense sense : server.senses()) {
            senses.append(' ')
                    .append(Component.translatable(AISenses.displayKey(sense.id()))
                            .getString());
            if (sense.loseRadius() > 0f) {
                senses.append(String.format(
                        Locale.ROOT, " %.0f/%.0f %.0f°", sense.radius(), sense.loseRadius(), sense.halfAngle()));
            } else if (sense.radius() > 0f) {
                senses.append(String.format(Locale.ROOT, " %.0f", sense.radius()));
            }
            if (!sense.enabled()) {
                senses.append(" (off)");
            }
            senses.append(';');
        }
        into.add(new DebugLine(senses.toString(), WHITE));
        int now = 0;
        for (PerceptionDebugSnapshot.Known known : server.known()) {
            if (known.stimuli().stream().anyMatch(s -> s.sensed() && !s.expired())) {
                now++;
            }
        }
        if (brief) {
            into.add(new DebugLine(
                    "  perceives " + now + " now, knows " + server.known().size(), DIM));
            return;
        }
        // Unreal's PerceptionSystem category: the level's, whichever body it is read off
        into.add(new DebugLine(
                String.format(
                        Locale.ROOT,
                        "  this level's perception: %d listening, %.0f µs a tick on" + " the server thread",
                        server.levelListeners(),
                        server.levelTickNanos() / 1000.0),
                DIM));
        for (String sense : server.levelSenses()) {
            into.add(new DebugLine("    " + sense, DIM));
        }
        into.add(new DebugLine("  knows " + server.known().size() + ", perceives " + now + " now", HEADING));
        for (PerceptionDebugSnapshot.Known known : server.known()) {
            StringBuilder line =
                    new StringBuilder("  ").append(known.name()).append('#').append(known.entityId());
            line.append(known.hostile() ? " hostile" : known.friendly() ? " friendly" : " neutral")
                    .append(':');
            for (PerceptionDebugSnapshot.Stimulus stimulus : known.stimuli()) {
                line.append(' ')
                        .append(stimulus.sense())
                        .append(stimulus.sensed() ? " ✓" : stimulus.expired() ? " expired" : " lost")
                        .append(String.format(Locale.ROOT, " %.1fs ×%.1f", stimulus.age(), stimulus.strength()));
            }
            into.add(new DebugLine(line.toString(), WHITE));
        }
    }
}
