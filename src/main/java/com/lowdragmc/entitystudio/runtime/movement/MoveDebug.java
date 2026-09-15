package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import net.minecraft.world.entity.Entity;

/**
 * <b>Why a correction happened</b>, written to the log when somebody asks for it
 * ({@code /es movelog true}).
 *
 * <p>A correction is the server telling a predicting client "you were not where you thought you
 * were" ({@link MoveCorrection}), and the honest answer to "what is there to correct in a single
 * player world?" is: nothing, <i>unless the two simulations disagree</i>. Singleplayer still runs a
 * real server — the integrated one, on its own thread, at 20 ticks a second — and the client still
 * predicts ahead of it so that moving feels immediate. When those two arrive at different answers
 * the server's wins, and what a player sees is a snap.
 *
 * <p>So a correction is never the point; the <b>divergence behind it</b> is. This prints one line
 * from each side of the same {@code seq} so the two can be read against each other, and it prints
 * the three things most likely to differ:
 *
 * <ul>
 *   <li><b>yaw</b> — root motion is rotated into the world by the body's facing, so two sides
 *       holding different yaws send the same clip travelling in different directions. A mouse moved
 *       during a dodge is exactly how the two come to differ.</li>
 *   <li><b>the montage moves carrying the body</b>, with each one's playhead — two sides a tick
 *       apart on the same clip extract different travel out of it.</li>
 *   <li><b>the mode</b> — walking and falling do not produce the same movement from the same
 *       input.</li>
 * </ul>
 *
 * <p>⚠️ The switch is a plain static, which is enough for the singleplayer case it exists for: one
 * JVM, so the client thread and the integrated server thread see the same one. On a dedicated
 * server it turns on only the side the command ran on.
 */
public final class MoveDebug {

    private MoveDebug() {
    }

    /** ⚠️ Read from two threads — the client's and the integrated server's. */
    public static volatile boolean logCorrections;

    /** Set by the command, so the two sides' counters can be read as one run. */
    private static volatile int serverCorrections;
    private static volatile int clientCorrections;
    private static volatile int hostAccepts;
    private static volatile long lastServerTick;

    public static void reset() {
        serverCorrections = 0;
        clientCorrections = 0;
        hostAccepts = 0;
        lastServerTick = 0;
    }

    /** Divergences a host absorbed that would have been corrections before — see {@link #hostAccepted}. */
    public static int hostAccepts() {
        return hostAccepts;
    }

    public static int serverCorrections() {
        return serverCorrections;
    }

    public static int clientCorrections() {
        return clientCorrections;
    }

    /**
     * The server has decided the client is wrong. {@code claim} is where the client said it ended
     * the move, {@code entity} is where the server says it did.
     */
    static void serverCorrecting(int seq, double[] claim, Entity entity, MovementComponent mover) {
        serverCorrections++;
        if (!logCorrections) {
            return;
        }
        long tick = entity.level().getGameTime();
        double dx = entity.getX() - claim[0];
        double dy = entity.getY() - claim[1];
        double dz = entity.getZ() - claim[2];
        MoveState state = mover.state();
        EntityStudio.LOGGER.info(
                "[es][server] correct #{} seq={} tick={} (+{} since last) off by {} ({}, {}, {}) "
                        + "server=({}, {}, {}) client=({}, {}, {}) yaw={} mode={} carrying={}",
                serverCorrections, seq, tick, tick - lastServerTick,
                round(Math.sqrt(dx * dx + dy * dy + dz * dz)), round(dx), round(dy), round(dz),
                round(entity.getX()), round(entity.getY()), round(entity.getZ()),
                round(claim[0]), round(claim[1]), round(claim[2]),
                round(state.yaw), state.modeId, state.layered.moves());
        lastServerTick = tick;
    }

    /**
     * The host's own character: the server took the client's answer rather than correcting it.
     *
     * <p>Counted as a <b>would-have-been</b> correction so the two arrangements can be compared on
     * the same run — anything over {@link MoveCorrection#POSITION_TOLERANCE} here is a snap that the
     * old behaviour would have shown and this one does not.
     */
    static void hostAccepted(int seq, double[] claim, Entity entity, MovementComponent mover) {
        double dx = entity.getX() - claim[0];
        double dy = entity.getY() - claim[1];
        double dz = entity.getZ() - claim[2];
        double off = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (off <= MoveCorrection.POSITION_TOLERANCE) {
            return;
        }
        hostAccepts++;
        if (!logCorrections) {
            return;
        }
        MoveState state = mover.state();
        EntityStudio.LOGGER.info(
                "[es][server] accepted #{} seq={} tick={} the client's answer, {} from the server's "
                        + "own ({}, {}, {}) yaw={} mode={} carrying={}",
                hostAccepts, seq, entity.level().getGameTime(), round(off),
                round(dx), round(dy), round(dz), round(state.yaw), state.modeId,
                state.layered.moves());
    }

    /** The client has put itself back and replayed. {@code jumped} is what the body visibly moved. */
    static void clientCorrected(int seq, double jumped, Entity entity, MovementComponent mover) {
        clientCorrections++;
        if (!logCorrections) {
            return;
        }
        MoveState state = mover.state();
        EntityStudio.LOGGER.info(
                "[es][client] corrected #{} seq={} tick={} jumped {} now=({}, {}, {}) yaw={} "
                        + "mode={} carrying={}",
                clientCorrections, seq, entity.level().getGameTime(), round(jumped),
                round(entity.getX()), round(entity.getY()), round(entity.getZ()),
                round(state.yaw), state.modeId, state.layered.moves());
    }

    /** Three decimals is a millimetre on a block, and keeps a line readable. */
    private static String round(double value) {
        return String.format("%.3f", value);
    }
}
