package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.degrees;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.fixed;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.lower;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.number;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot.Block;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot.Field;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot.Vec;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.MoverReading;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Every mover's section</b> — the drawing half of Unreal's {@code FGameplayDebuggerCategory_Mover};
 * the server's half is {@link MoverReading}, and {@link MoverDebugSnapshot} is what crosses.
 *
 * <p>The reading is the server's. One line is this machine's own: how its copy of <b>this same mover</b>
 * is run here and how often the server has had to correct it — a correction being the one visible
 * symptom of the two simulations disagreeing. (The old category found "the body's mover" again on the
 * client, which could be a different one from the one the server had read.)
 */
public final class MoverDebugger implements ComponentDebugger<MovementComponent> {

    public static final MoverDebugger INSTANCE = new MoverDebugger();

    /**
     * How many fields of a state block go on one line — two, because three with a vector among them
     * ran past the overlay's width and wrapped in the middle of a field.
     */
    private static final int FIELDS_PER_LINE = 2;

    private MoverDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.mover";
    }

    /** A mover says more than fits under an ability card, so it has the right-hand side to itself. */
    @Override
    public Side overlaySide() {
        return Side.RIGHT;
    }

    @Override
    public void describe(DebugContext<MovementComponent> context, List<DebugLine> into) {
        lines(context.reading(MoverReading.INSTANCE), context.local(), into);
    }

    /**
     * The lines, from a reading and this client's copy — what {@link #describe} says, callable without a
     * context.
     */
    public static void lines(
            @Nullable MoverDebugSnapshot reading, @Nullable MovementComponent own, List<DebugLine> into) {
        if (reading == null) {
            return;
        }
        header(reading.header(), own, into);
        mode(reading.mode(), into);
        motion(reading.motion(), into);
        block("World", reading.world(), WHITE, into);
        input(reading.input(), into);
        layered(reading.layered(), into);
        modifiers(reading.modifiers(), into);
        if (!reading.tags().isEmpty()) {
            into.add(new DebugLine("Tags", HEADING));
            into.add(new DebugLine("  " + String.join(", ", reading.tags()), WHITE));
        }
        if (!reading.state().isEmpty()) {
            into.add(new DebugLine("State", HEADING));
            for (Block block : reading.state()) {
                into.add(new DebugLine("  " + block.id(), WHITE));
                fieldLines("    ", block.fields(), into);
            }
        }
    }

    private static void header(
            MoverDebugSnapshot.Header header, @Nullable MovementComponent own, List<DebugLine> into) {
        if (!header.driving()) {
            into.add(new DebugLine("  [observing]", DebugLine.BAD));
        }
        String server = "  server: " + header.role() + ", " + header.driver();
        if (header.backlog() > 0) {
            server += ", " + header.backlog() + " queued";
        }
        into.add(new DebugLine(server, DIM));
        if (own != null) {
            // ⚠️ This machine's own copy, not the server's: how it is run here, and how often the
            // server has had to put it back — the one symptom two simulations disagreeing has.
            String client = "  this client: " + lower(own.role());
            if (own.role() == MovementRole.AUTONOMOUS) {
                // and where the reason is: MoveDebug logs each correction with what the two sides
                // disagreed about first
                client += own.correctionsApplied() == 0
                        ? ", never corrected"
                        : ", corrected " + own.correctionsApplied() + "× (" + fixed(own.correctionDistance())
                                + " blocks) — /es movelog true says why";
                if (own.scheduledReplays() > 0) {
                    // a shove the server put on a frame this client had already run, replayed into place: not a
                    // disagreement, but the same smoothing over the same kind of jump
                    client += "; " + own.scheduledReplays() + " late shove(s) replayed ("
                            + fixed(own.scheduledReplayDistance()) + " blocks)";
                }
            }
            into.add(new DebugLine(client, own.correctionsApplied() == 0 ? DIM : MODIFIED));
        }
    }

    private static void mode(MoverDebugSnapshot.Mode mode, List<DebugLine> into) {
        into.add(new DebugLine("Mode  " + mode.current(), HEADING));
        StringBuilder since = new StringBuilder();
        if (!mode.previous().isEmpty()) {
            since.append("from ").append(mode.previous());
            if (mode.ticksIn() >= 0) {
                since.append(", ")
                        .append(mode.ticksIn())
                        .append(mode.ticksIn() == 1 ? " tick" : " ticks")
                        .append(" ago");
            }
        }
        if (mode.requested()) {
            since.append(since.isEmpty() ? "" : "  ").append("[requested]");
        }
        if (!since.isEmpty()) {
            into.add(new DebugLine("  " + since, mode.requested() ? MODIFIED : WHITE));
        }
        if (mode.table().size() > 1) {
            into.add(new DebugLine("  modes: " + String.join(", ", mode.table()), DIM));
        }
        if (!mode.transitions().isEmpty()) {
            into.add(new DebugLine("  leaves by: " + String.join(", ", mode.transitions()), DIM));
        }
    }

    private static void motion(MoverDebugSnapshot.Motion motion, List<DebugLine> into) {
        into.add(new DebugLine("Motion", HEADING));
        // ⚠️ Faster than the mode says it goes is worth a colour: a layered move, a modifier or an
        // outside push is carrying the body, and which one is further down this panel.
        boolean over = motion.speed() > motion.maxSpeed() + 0.01f;
        into.add(new DebugLine(
                "  speed " + fixed(motion.speed()) + "  max " + fixed(motion.maxSpeed()) + "  vertical "
                        + fixed(motion.verticalSpeed()),
                over ? MODIFIED : WHITE));
        into.add(new DebugLine("  velocity " + vec(motion.velocity()), WHITE));
        into.add(new DebugLine(
                "  intent " + vec(motion.intent()), motion.intent().isZero() ? DIM : WHITE));
        into.add(new DebugLine(
                "  facing " + degrees(motion.orientation().x()) + "  pitch "
                        + degrees(motion.orientation().y()) + "  roll "
                        + degrees(motion.orientation().z()),
                WHITE));
        if (!motion.turnRate().isZero()) {
            into.add(new DebugLine(
                    "  turning " + degrees(motion.turnRate().x()) + ", "
                            + degrees(motion.turnRate().y()) + ", "
                            + degrees(motion.turnRate().z()) + " °/s",
                    WHITE));
        }
    }

    private static void input(MoverDebugSnapshot.Input input, List<DebugLine> into) {
        into.add(new DebugLine("Input  #" + input.tick(), HEADING));
        if (input.isEmpty()) {
            into.add(new DebugLine("  nothing asked", DIM));
            return;
        }
        into.add(new DebugLine(
                "  move " + vec(input.intent()) + "  " + input.type(),
                input.intent().isZero() ? DIM : WHITE));
        if (input.flags() != 0) {
            into.add(new DebugLine("  held: " + flags(input.flags()), WHITE));
        }
        if (!input.suggestedMode().isEmpty()) {
            into.add(new DebugLine("  suggested mode: " + input.suggestedMode(), MODIFIED));
        }
        if (!input.orientation().isZero()) {
            into.add(new DebugLine("  face " + vec(input.orientation()), WHITE));
        }
        for (Block block : input.blocks()) {
            into.add(new DebugLine("  " + block.id(), WHITE));
            fieldLines("    ", block.fields(), into);
        }
    }

    private static void layered(List<MoverDebugSnapshot.Move> moves, List<DebugLine> into) {
        if (moves.isEmpty()) {
            return;
        }
        into.add(new DebugLine("Layered moves", HEADING));
        for (MoverDebugSnapshot.Move move : moves) {
            StringBuilder text = new StringBuilder(
                    "  " + move.type() + "  " + move.mix() + "  " + clock(move.elapsed(), move.duration()));
            if (move.priority() != 0) {
                text.append("  p").append(move.priority());
            }
            if (!move.finish().equals("maintain")) {
                text.append("  then ").append(move.finish());
            }
            if (!move.tags().isEmpty()) {
                text.append("  [").append(String.join(", ", move.tags())).append(']');
            }
            into.add(new DebugLine(text.toString(), MODIFIED));
        }
    }

    private static void modifiers(List<MoverDebugSnapshot.Modifier> modifiers, List<DebugLine> into) {
        if (modifiers.isEmpty()) {
            return;
        }
        into.add(new DebugLine("Modifiers", HEADING));
        for (MoverDebugSnapshot.Modifier modifier : modifiers) {
            StringBuilder text = new StringBuilder("  " + modifier.type() + " #" + modifier.handle() + "  "
                    + clock(modifier.elapsed(), modifier.duration()));
            if (modifier.queued()) {
                text.append("  [queued]");
            }
            if (!modifier.tags().isEmpty()) {
                text.append("  [").append(String.join(", ", modifier.tags())).append(']');
            }
            into.add(new DebugLine(text.toString(), modifier.queued() ? DIM : MODIFIED));
        }
    }

    /** A block of already-written values under a heading, one name and value to a line. */
    private static void block(String heading, Block block, int colour, List<DebugLine> into) {
        into.add(new DebugLine(heading, HEADING));
        for (Field field : block.fields()) {
            into.add(new DebugLine("  " + field.name() + "  " + field.value(), colour));
        }
    }

    /** A block's fields as {@code name=value}, a few to a line. */
    private static void fieldLines(String indent, List<Field> fields, List<DebugLine> into) {
        StringBuilder line = new StringBuilder();
        int onLine = 0;
        for (Field field : fields) {
            if (onLine == FIELDS_PER_LINE) {
                into.add(new DebugLine(indent + line, DIM));
                line.setLength(0);
                onLine = 0;
            }
            line.append(onLine == 0 ? "" : "  ")
                    .append(field.name())
                    .append('=')
                    .append(field.value());
            onLine++;
        }
        if (onLine > 0) {
            into.add(new DebugLine(indent + line, DIM));
        }
    }

    // ---------------------------------------------------------------------------------- formatting

    /** The buttons, by the names the input fields give them. */
    private static String flags(int flags) {
        List<String> held = new ArrayList<>();
        for (int bit = 0; bit < Integer.SIZE; bit++) {
            int flag = 1 << bit;
            if ((flags & flag) != 0) {
                held.add(flagName(flag));
            }
        }
        return String.join(", ", held);
    }

    private static String flagName(int flag) {
        return switch (flag) {
            case MoveFlags.JUMP -> "jump";
            case MoveFlags.SNEAK -> "crouch";
            case MoveFlags.SPRINT -> "sprint";
            case MoveFlags.DESCEND -> "descend";
            case MoveFlags.PRONE -> "prone";
            case MoveFlags.LOOK -> "look";
            case MoveFlags.TOGGLE_FLY -> "toggle flight";
            case MoveFlags.TAPPED -> "tapped";
            default -> "bit " + Integer.numberOfTrailingZeros(flag);
        };
    }

    /** {@code elapsed / duration s}, and "until cancelled" for a duration that never runs out. */
    private static String clock(float elapsed, float duration) {
        return number(elapsed) + (duration < 0f ? "s, until cancelled" : " / " + number(duration) + "s");
    }

    static String vec(Vec vector) {
        return fixed(vector.x()) + ", " + fixed(vector.y()) + ", " + fixed(vector.z());
    }
}
