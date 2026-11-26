package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.client.debug.DebugNames.nameOr;
import static com.lowdragmc.entitystudio.client.debug.DebugNames.say;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.debug.CharacterMoverDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMoverReading;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * What a character mover adds, shown under {@link MoverDebugger}'s section, which every {@code MovementComponent} has:
 * the answers Unreal's {@code UCharacterMoverComponent} gives on top of its base class, as the server gives them
 * ({@link CharacterMoverReading}).
 */
public final class CharacterMoverDebugger implements ComponentDebugger<CharacterMovementComponent> {

    public static final CharacterMoverDebugger INSTANCE = new CharacterMoverDebugger();

    private CharacterMoverDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.character_mover";
    }

    @Override
    public void describe(DebugContext<CharacterMovementComponent> context, List<DebugLine> into) {
        lines(context.reading(CharacterMoverReading.INSTANCE), into);
    }

    /** The lines, from a reading — callable without a context. */
    public static void lines(@Nullable CharacterMoverDebugSnapshot reading, List<DebugLine> into) {
        if (reading == null) {
            return;
        }
        into.add(new DebugLine(say("es.debugger.character_mover.heading"), HEADING));
        List<String> states = new ArrayList<>(reading.states().size());
        for (String state : reading.states()) {
            states.add(nameOr("es.debugger.character_mover.state." + state.replace(' ', '_'), state));
        }
        into.add(new DebugLine("  " + (states.isEmpty() ? "—" : String.join(", ", states)), WHITE));
        if (!reading.groundNormal().isZero()) {
            into.add(new DebugLine(
                    "  " + say("es.debugger.character_mover.floor_normal", MoverDebugger.vec(reading.groundNormal())),
                    DIM));
        }
        StringBuilder jump = new StringBuilder("  ");
        if (!reading.handlesJump()) {
            jump.append(say("es.debugger.character_mover.jump_hook"));
        } else {
            jump.append(say(
                    reading.canJump()
                            ? "es.debugger.character_mover.jump_ready"
                            : "es.debugger.character_mover.jump_not_now"));
        }
        if (reading.airJumps() > 0) {
            jump.append("  ")
                    .append(
                            reading.airJumpsLeft() >= 0
                                    ? say(
                                            "es.debugger.character_mover.air_jumps_left",
                                            reading.airJumpsLeft(),
                                            reading.airJumps())
                                    : say("es.debugger.character_mover.air_jumps", reading.airJumps()));
        }
        into.add(new DebugLine(jump.toString(), reading.airJumpsLeft() > 0 ? MODIFIED : WHITE));
    }
}
