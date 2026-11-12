package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.SERVER_ONLY;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.degrees;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.core.debug.ControllerDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerReading;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import java.util.List;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A controller's section</b>: where it aims, whether it is the one steering the body, and its two locks —
 * on the side where they count.
 *
 * <p>Unreal's {@code AController::DisplayDebug} says {@code CONTROLLER <name> Pawn <name>} and nothing else
 * ({@code Controller.cpp:720-738}). The locks are ours to add, because the counters are not replicated and each
 * side keeps its own ({@code ControllerComponent}'s class note): a player's walk and view are made on their own
 * client, so a lock taken on the server's copy stops nothing — and nothing but this says so. The other way round
 * for any other body, whose input is made on the server. Where the input is made is {@link InputMadeOn}'s answer,
 * the one the input sections give too.
 *
 * <p>The aim is this client's copy — the body's rotation, which is what the controller reads too.
 */
public final class ControllerDebugger implements ComponentDebugger<ControllerComponent> {

    public static final ControllerDebugger INSTANCE = new ControllerDebugger();

    private ControllerDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.controller";
    }

    /** Whether a controller is the one its body is steered by. */
    public enum Steering {
        /** It is: its view lock holds the camera, its control rotation is the request's. */
        THIS_ONE,
        /** Another mount's controller steers the body; this one's view lock holds no camera. */
        ANOTHER,
        /** Nothing steers the body — no mount controls it. */
        NONE
    }

    @Override
    public void describe(DebugContext<ControllerComponent> context, List<DebugLine> into) {
        ControllerComponent controller = context.local();
        if (controller == null) {
            return;
        }
        Entity body = context.entity();
        lines(
                InputMadeOn.of(body),
                DebugNames.entity(body),
                steering(controller, body),
                controller.controlYaw(),
                controller.controlPitch(),
                controller.ignoreMoveInputCount(),
                controller.ignoreLookInputCount(),
                context.reading(ControllerReading.INSTANCE),
                into);
    }

    /** One line, and the faults: a body wearing two prefabs can carry two controllers. */
    @Override
    public void describeBrief(DebugContext<ControllerComponent> context, List<DebugLine> into) {
        ControllerComponent controller = context.local();
        if (controller == null) {
            return;
        }
        Entity body = context.entity();
        brief(
                InputMadeOn.of(body),
                steering(controller, body),
                controller.controlYaw(),
                controller.controlPitch(),
                controller.ignoreMoveInputCount(),
                controller.ignoreLookInputCount(),
                context.reading(ControllerReading.INSTANCE),
                into);
    }

    private static Steering steering(ControllerComponent controller, Entity body) {
        ControllerComponent driving = ESEntityRuntime.drivingController(body);
        return driving == controller ? Steering.THIS_ONE : driving == null ? Steering.NONE : Steering.ANOTHER;
    }

    /**
     * {@code F3 + E}'s lines, from plain data — what {@link #describeBrief} says: the aim and the locks that count in
     * one line, then the same faults the window gives. Nothing of another player's locks, which are on their client.
     */
    public static void brief(
            InputMadeOn madeOn,
            Steering steering,
            float yaw,
            float pitch,
            int move,
            int look,
            @Nullable ControllerDebugSnapshot server,
            List<DebugLine> into) {
        StringBuilder line =
                new StringBuilder("  aim ").append(degrees(yaw)).append(", ").append(degrees(pitch));
        // the locks of the side the input is made on — none for another player's, which this client cannot read
        int countedMove =
                madeOn.onThisClient() ? move : madeOn == InputMadeOn.SERVER && server != null ? server.ignoreMove() : 0;
        int countedLook =
                madeOn.onThisClient() ? look : madeOn == InputMadeOn.SERVER && server != null ? server.ignoreLook() : 0;
        if (countedMove > 0) {
            line.append(" · move locked ×").append(countedMove);
        }
        if (countedLook > 0) {
            line.append(" · look locked ×").append(countedLook);
        }
        if (steering != Steering.THIS_ONE) {
            line.append(" · not steering");
        }
        into.add(new DebugLine(line.toString(), countedMove > 0 || countedLook > 0 ? MODIFIED : WHITE));
        if (madeOn == InputMadeOn.SERVER) {
            clientLocksStopNothing(move, look, into);
        } else {
            serverLocksStopNothing(server, into);
        }
    }

    /**
     * The window's lines, from plain data — what {@link #describe} says, callable without a context.
     *
     * @param madeOn where the body's input is made
     * @param owner  the body's name, for "made on X's client"
     * @param move   locks on walking on this client's copy
     * @param look   locks on the view on this client's copy
     * @param server the server's copy, or null while none has arrived
     */
    public static void lines(
            InputMadeOn madeOn,
            String owner,
            Steering steering,
            float yaw,
            float pitch,
            int move,
            int look,
            @Nullable ControllerDebugSnapshot server,
            List<DebugLine> into) {
        into.add(new DebugLine("Control", HEADING));
        into.add(new DebugLine("  yaw " + degrees(yaw) + "  pitch " + degrees(pitch), WHITE));
        into.add(
                switch (steering) {
                    case THIS_ONE -> new DebugLine("  steers this body", DIM);
                    case ANOTHER ->
                        new DebugLine(
                                "  another mount's controller steers this body — this one's view lock "
                                        + "holds no camera",
                                MODIFIED);
                    case NONE -> new DebugLine("  nothing steers this body — no mount controls it", DIM);
                });

        switch (madeOn) {
            case THIS_CLIENT, NOT_STEERED -> {
                into.add(new DebugLine("Locks  (made on this client)", HEADING));
                into.add(lock("move", move, MODIFIED));
                into.add(lock("look", look, MODIFIED));
                if (move > 0 || look > 0) {
                    // they stack: two takes and one give-back is a camera nobody can turn
                    into.add(new DebugLine("  each needs its own release — /es lock reset frees them all", DIM));
                }
                serverLocksStopNothing(server, into);
            }
            case THEIR_CLIENT -> {
                into.add(new DebugLine("Locks", HEADING));
                into.add(madeOn.elsewhere(owner));
                serverLocksStopNothing(server, into);
            }
            case SERVER -> {
                into.add(new DebugLine("Locks  (made on the server)", HEADING));
                if (server != null) {
                    into.add(lock("move", server.ignoreMove(), SERVER_ONLY));
                    into.add(lock("look", server.ignoreLook(), SERVER_ONLY));
                }
                clientLocksStopNothing(move, look, into);
            }
        }
    }

    /** A client script taking a lock on its own copy of a body whose input is made on the server: nothing reads it. */
    private static void clientLocksStopNothing(int move, int look, List<DebugLine> into) {
        if (move > 0 || look > 0) {
            into.add(new DebugLine(
                    "  this client's copy holds " + counts(move, look) + " — a lock here "
                            + "stops nothing: this body's input is made on the server",
                    BAD));
        }
    }

    /**
     * ⚠️ The mistake this section exists for: a script on the server calling {@code Set Ignore Move Input} on a
     * player. The counter goes up, {@code Is Move Input Ignored} answers true there, and the player walks on.
     */
    private static void serverLocksStopNothing(@Nullable ControllerDebugSnapshot server, List<DebugLine> into) {
        if (server == null || (server.ignoreMove() == 0 && server.ignoreLook() == 0)) {
            return;
        }
        into.add(new DebugLine(
                "  the server's copy holds " + counts(server.ignoreMove(), server.ignoreLook())
                        + " — a lock there stops nothing for a player: Client Ignore Move / Look Input takes it on "
                        + "their client",
                BAD));
    }

    private static DebugLine lock(String what, int count, int lockedColour) {
        return count == 0
                ? new DebugLine("  " + what + " free", DIM)
                : new DebugLine("  " + what + " locked ×" + count, lockedColour);
    }

    private static String counts(int move, int look) {
        return "move ×" + move + ", look ×" + look;
    }
}
