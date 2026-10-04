package com.lowdragmc.entitystudio.client.debug.builtin;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.core.debug.CharacterMoverDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.debug.DebugLine;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMoverReading;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.WHITE;

/**
 * <b>What a character mover adds</b> — shown under {@link MovementDebugger}'s section, which every
 * {@code MovementComponent} has: the answers Unreal's {@code UCharacterMoverComponent} gives on top of
 * its base class, as the server gives them ({@link CharacterMoverReading}).
 */
public final class CharacterMovementDebugger implements ComponentDebugger<CharacterMovementComponent> {

    public static final CharacterMovementDebugger INSTANCE = new CharacterMovementDebugger();

    private CharacterMovementDebugger() {
    }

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
        into.add(new DebugLine("Character", HEADING));
        into.add(new DebugLine("  " + (reading.states().isEmpty() ? "—" : String.join(", ", reading.states())),
                WHITE));
        if (!reading.groundNormal().isZero()) {
            into.add(new DebugLine("  floor normal " + MovementDebugger.vec(reading.groundNormal()), DIM));
        }
        StringBuilder jump = new StringBuilder("  jump ");
        if (!reading.handlesJump()) {
            jump.append("left to a hook (handle jump off)");
        } else {
            jump.append(reading.canJump() ? "ready" : "not now");
        }
        if (reading.airJumps() > 0) {
            jump.append("  air jumps ");
            if (reading.airJumpsLeft() >= 0) {
                jump.append(reading.airJumpsLeft()).append(" left of ");
            }
            jump.append(reading.airJumps());
        }
        into.add(new DebugLine(jump.toString(), reading.airJumpsLeft() > 0 ? MODIFIED : WHITE));
    }
}
