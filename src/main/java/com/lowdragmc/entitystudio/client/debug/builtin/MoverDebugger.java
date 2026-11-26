package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.client.debug.DebugNames.nameOr;
import static com.lowdragmc.entitystudio.client.debug.DebugNames.say;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.degrees;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.fixed;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.lower;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.number;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot.Block;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot.Field;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot.Vec;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.MoverReading;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Every mover's section: the drawing half of Unreal's {@code FGameplayDebuggerCategory_Mover}; the server's half is
 * {@link MoverReading}, and {@link MoverDebugSnapshot} is what crosses.
 *
 * <p>The reading is the server's. One line is this machine's own: how its copy of this same mover is run here and how
 * often the server has had to correct it, a correction being the one visible symptom of the two simulations
 * disagreeing. "This same mover", because the old category looked up "the body's mover" again on the client, which
 * could be a different one from the one the server had read.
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
        block(say("es.debugger.mover.world"), reading.world(), WHITE, into);
        input(reading.input(), into);
        layered(reading.layered(), into);
        modifiers(reading.modifiers(), into);
        if (!reading.tags().isEmpty()) {
            into.add(new DebugLine(say("es.debugger.mover.tags"), HEADING));
            into.add(new DebugLine("  " + String.join(", ", reading.tags()), WHITE));
        }
        if (!reading.state().isEmpty()) {
            into.add(new DebugLine(say("es.debugger.mover.state"), HEADING));
            for (Block block : reading.state()) {
                into.add(new DebugLine("  " + block.id(), WHITE));
                fieldLines("    ", block.fields(), into);
            }
        }
    }

    private static void header(
            MoverDebugSnapshot.Header header, @Nullable MovementComponent own, List<DebugLine> into) {
        if (!header.driving()) {
            into.add(new DebugLine("  " + say("es.debugger.mover.observing"), DebugLine.BAD));
        }
        String server = "  " + say("es.debugger.mover.server", role(header.role()), header.driver());
        if (header.backlog() > 0) {
            server += say("es.debugger.mover.queued", header.backlog());
        }
        into.add(new DebugLine(server, DIM));
        if (own != null) {
            // this machine's own copy, not the server's (see the class note)
            String client = "  " + say("es.debugger.mover.this_client", role(lower(own.role())));
            if (own.role() == MovementRole.AUTONOMOUS) {
                // and where the reason is: MoveDebug logs each correction with what the two sides
                // disagreed about first
                client += own.correctionsApplied() == 0
                        ? say("es.debugger.mover.never_corrected")
                        : say("es.debugger.mover.corrected", own.correctionsApplied(), fixed(own.correctionDistance()));
                if (own.scheduledReplays() > 0) {
                    // a shove the server put on a frame this client had already run, replayed into place: not a
                    // disagreement, but the same smoothing over the same kind of jump
                    client += say(
                            "es.debugger.mover.late_shoves",
                            own.scheduledReplays(),
                            fixed(own.scheduledReplayDistance()));
                }
            }
            into.add(new DebugLine(client, own.correctionsApplied() == 0 ? DIM : MODIFIED));
        }
    }

    /** A role as the reading writes it ({@code DebugText.lower}), in the player's language. */
    private static String role(String written) {
        return nameOr("es.debugger.mover.role." + written.replace(' ', '_'), written);
    }

    private static void mode(MoverDebugSnapshot.Mode mode, List<DebugLine> into) {
        into.add(new DebugLine(say("es.debugger.mover.mode", DebugNames.mode(mode.current())), HEADING));
        StringBuilder since = new StringBuilder();
        if (!mode.previous().isEmpty()) {
            since.append(say("es.debugger.mover.from", DebugNames.mode(mode.previous())));
            if (mode.ticksIn() >= 0) {
                since.append(
                        mode.ticksIn() == 1
                                ? say("es.debugger.mover.tick_ago")
                                : say("es.debugger.mover.ticks_ago", mode.ticksIn()));
            }
        }
        if (mode.requested()) {
            since.append(since.isEmpty() ? "" : "  ").append(say("es.debugger.mover.requested"));
        }
        if (!since.isEmpty()) {
            into.add(new DebugLine("  " + since, mode.requested() ? MODIFIED : WHITE));
        }
        if (mode.table().size() > 1) {
            List<String> names = new ArrayList<>(mode.table().size());
            for (String id : mode.table()) {
                names.add(DebugNames.mode(id));
            }
            into.add(new DebugLine("  " + say("es.debugger.mover.modes", String.join(", ", names)), DIM));
        }
        if (!mode.transitions().isEmpty()) {
            List<String> names = new ArrayList<>(mode.transitions().size());
            for (String rule : mode.transitions()) {
                names.add(transition(rule));
            }
            into.add(new DebugLine("  " + say("es.debugger.mover.leaves_by", String.join(", ", names)), DIM));
        }
    }

    /** A rule as the reading lists it — its id, then {@code (global)} for one of the table's — by its name. */
    private static String transition(String listed) {
        boolean global = listed.endsWith(GLOBAL);
        String id = global ? listed.substring(0, listed.length() - GLOBAL.length()) : listed;
        String name = nameOr(MoveTransition.labelKey(id), id);
        return global ? say("es.debugger.mover.global", name) : name;
    }

    /** What {@code MoverReading} writes after a rule of the whole table. */
    private static final String GLOBAL = " (global)";

    private static void motion(MoverDebugSnapshot.Motion motion, List<DebugLine> into) {
        into.add(new DebugLine(say("es.debugger.mover.motion"), HEADING));
        // Faster than the mode says it goes is worth a colour: a layered move, a modifier or an
        // outside push is carrying the body, and which one is further down this panel.
        boolean over = motion.speed() > motion.maxSpeed() + 0.01f;
        into.add(new DebugLine(
                "  "
                        + say(
                                "es.debugger.mover.speed",
                                fixed(motion.speed()),
                                fixed(motion.maxSpeed()),
                                fixed(motion.verticalSpeed())),
                over ? MODIFIED : WHITE));
        into.add(new DebugLine("  " + say("es.debugger.mover.velocity", vec(motion.velocity())), WHITE));
        into.add(new DebugLine(
                "  " + say("es.debugger.mover.intent", vec(motion.intent())),
                motion.intent().isZero() ? DIM : WHITE));
        into.add(new DebugLine(
                "  "
                        + say(
                                "es.debugger.mover.facing",
                                degrees(motion.orientation().x()),
                                degrees(motion.orientation().y()),
                                degrees(motion.orientation().z())),
                WHITE));
        if (!motion.turnRate().isZero()) {
            // the rate comes as (pitch, yaw, roll); said in the facing line's order, yaw first
            into.add(new DebugLine(
                    "  "
                            + say(
                                    "es.debugger.mover.turning",
                                    degrees(motion.turnRate().y()),
                                    degrees(motion.turnRate().x()),
                                    degrees(motion.turnRate().z())),
                    WHITE));
        }
    }

    private static void input(MoverDebugSnapshot.Input input, List<DebugLine> into) {
        into.add(new DebugLine(say("es.debugger.mover.input", input.tick()), HEADING));
        if (input.isEmpty()) {
            into.add(new DebugLine("  " + say("es.debugger.mover.nothing_asked"), DIM));
            return;
        }
        into.add(new DebugLine(
                "  " + say("es.debugger.mover.move", vec(input.intent()), input.type()),
                input.intent().isZero() ? DIM : WHITE));
        if (input.flags() != 0) {
            into.add(new DebugLine("  " + say("es.debugger.mover.held", flags(input.flags())), WHITE));
        }
        if (!input.suggestedMode().isEmpty()) {
            into.add(new DebugLine(
                    "  " + say("es.debugger.mover.suggested_mode", DebugNames.mode(input.suggestedMode())), MODIFIED));
        }
        if (!input.orientation().isZero()) {
            into.add(new DebugLine("  " + say("es.debugger.mover.face", vec(input.orientation())), WHITE));
        }
        for (Block block : input.blocks()) {
            MoveIntentBlockType<?> type = MoveIntentBlocks.byId(block.id());
            into.add(new DebugLine("  " + (type == null ? block.id() : nameOr(type.labelKey(), block.id())), WHITE));
            fieldLines("    ", block.fields(), into);
        }
    }

    private static void layered(List<MoverDebugSnapshot.Move> moves, List<DebugLine> into) {
        if (moves.isEmpty()) {
            return;
        }
        into.add(new DebugLine(say("es.debugger.mover.layered_moves"), HEADING));
        for (MoverDebugSnapshot.Move move : moves) {
            StringBuilder text = new StringBuilder(
                    "  " + move.type() + "  " + move.mix() + "  " + clock(move.elapsed(), move.duration()));
            if (move.priority() != 0) {
                text.append("  p").append(move.priority());
            }
            if (!move.finish().equals("maintain")) {
                text.append("  ").append(say("es.debugger.mover.then", move.finish()));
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
        into.add(new DebugLine(say("es.debugger.mover.modifiers"), HEADING));
        for (MoverDebugSnapshot.Modifier modifier : modifiers) {
            StringBuilder text = new StringBuilder("  " + modifier.type() + " #" + modifier.handle() + "  "
                    + clock(modifier.elapsed(), modifier.duration()));
            if (modifier.queued()) {
                text.append("  ").append(say("es.debugger.mover.queued_tag"));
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

    /** By the names the character's input fields have in the editor; the two it has not, by the debugger's. */
    private static String flagName(int flag) {
        String field =
                switch (flag) {
                    case MoveFlags.JUMP -> "jump";
                    case MoveFlags.SNEAK -> "crouch";
                    case MoveFlags.SPRINT -> "sprint";
                    case MoveFlags.DESCEND -> "descend";
                    case MoveFlags.PRONE -> "prone";
                    case MoveFlags.TOGGLE_FLY -> "toggle_flight";
                    default -> null;
                };
        if (field != null) {
            return say("es.move_input.es_character." + field);
        }
        return switch (flag) {
            case MoveFlags.LOOK -> say("es.debugger.mover.flag.look");
            case MoveFlags.TAPPED -> say("es.debugger.mover.flag.tapped");
            default -> say("es.debugger.mover.flag.bit", Integer.numberOfTrailingZeros(flag));
        };
    }

    /** {@code elapsed / duration s}, and "until cancelled" for a duration that never runs out. */
    private static String clock(float elapsed, float duration) {
        return duration < 0f
                ? say("es.debugger.mover.until_cancelled", number(elapsed))
                : say("es.debugger.mover.clock", number(elapsed), number(duration));
    }

    static String vec(Vec vector) {
        return fixed(vector.x()) + ", " + fixed(vector.y()) + ", " + fixed(vector.z());
    }
}
