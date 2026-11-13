package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.*;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Why a correction happened, written to the log on request ({@code /es movelog true}).
 *
 * <p>Singleplayer still runs a real server (the integrated one, on its own thread) and the client predicts ahead of
 * it, so a correction ({@link MoveCorrection}) means the two simulations disagreed. The divergence behind it is the
 * point: this prints one line from each side for the same {@code seq}, with the things most likely to differ —
 *
 * <ul>
 *   <li>yaw: root motion is rotated into the world by the facing, so a mouse moved during a dodge sends the same clip
 *       in different directions;
 *   <li>the montage moves carrying the body and their playheads: a tick apart on one clip is different travel;
 *   <li>the mode: walking and falling do not move the same from the same input.
 * </ul>
 *
 * <p>The switch is a plain static: enough for singleplayer, where client and integrated server share one JVM. On a
 * dedicated server it turns on only the side the command ran on.
 */
public final class MoveDebug {

    private MoveDebug() {}

    /** Read from two threads: the client's and the integrated server's. */
    public static volatile boolean logCorrections;

    /** Set by the command, so the two sides' counters can be read as one run. */
    private static volatile int serverCorrections;

    private static volatile int clientCorrections;
    private static volatile long lastServerTick;
    /** Of {@link #serverCorrections}, those whose first difference upstream was the facing ({@link #blame}). */
    private static volatile int facingCorrections;

    private static final String FACING = "FACING";

    public static void reset() {
        serverCorrections = 0;
        clientCorrections = 0;
        facingCorrections = 0;
        lastServerTick = 0;
    }

    public static int serverCorrections() {
        return serverCorrections;
    }

    /**
     * How many server corrections came from the two sides facing different ways with everything else upstream the
     * same: a body turning toward something the two ends had in different places (doc 54).
     */
    public static int facingCorrections() {
        return facingCorrections;
    }

    public static int clientCorrections() {
        return clientCorrections;
    }

    /**
     * Everything that decides how fast a body moves, on one line, so it can be read from two machines and diffed. A
     * correction blamed {@code NOTHING UPSTREAM} leaves two places for the difference: the settings a mode reads and
     * the environment it was sampled into; asked for one at a time, the one that mattered gets missed.
     *
     * <p>Here rather than on {@link MovementComponent} because {@code env} is not public and should not become so for
     * a diagnosis.
     */
    public static String terms(@Nullable MovementComponent mover) {
        if (mover == null) {
            return "no mover";
        }
        MoveState state = mover.state();
        var character = mover.settings().characterMovement();
        MoveEnv env = mover.env;
        // the stance: the walking target is scaled by it, so two copies disagreeing on it disagree on speed with
        // every other term identical
        var legs = state.block(CharacterMoveBlock.TYPE);
        // which mover: a tree can carry several and only one drives the body; two lines a tick that look like one
        // mover contradicting itself are two movers
        return "mover=" + Integer.toHexString(System.identityHashCode(mover))
                + (mover.ownsTarget() ? "" : "(observing)")
                + " prediction=" + (mover.peekPrediction() != null)
                + " role=" + mover.role()
                + " mode=" + state.modeId
                + " stance="
                + (legs == null
                        ? "none"
                        : (legs.crouching ? "crouch" : legs.sprinting ? "sprint" : "walk")
                                + (legs.grounded ? "" : "/air"))
                + " vel=" + round(state.velocity.x) + "," + round(state.velocity.y) + "," + round(state.velocity.z)
                + " speed=" + round(state.horizontalSpeed())
                + " | maxWalk=" + round(character == null ? 0f : character.maxSpeed)
                + " accel=" + round(character == null ? 0f : character.acceleration)
                + " braking=" + round(character == null ? 0f : character.deceleration)
                + " | speedFactor=" + round(env.speedFactor)
                + " blockSpeed=" + round(env.blockSpeedFactor)
                + " friction=" + round(env.groundFriction)
                + " step=" + round(env.stepHeight)
                + " fluid=" + round(env.fluidHeight)
                // last, never omitted: a layered move with an OVERRIDE mix mode replaces the velocity the mode
                // computed, which answers "the mode says 4.317 and the body does something else"
                + " carrying=" + state.layered.moves();
    }

    /**
     * Logs {@link #terms} once per solved tick, for the next {@code ticks} ticks. A test sampling every few hundred
     * milliseconds sees one point in five or ten ticks, which cannot tell "alternates between two values" from "reset
     * every third tick". Costs one volatile read per solve when off.
     */
    public static void trace(int ticks) {
        traceTicks = ticks;
    }

    private static volatile int traceTicks;

    /**
     * A shove {@code MovementComponent.absorbExternalPush} decided was somebody else's, behind {@link #trace}'s
     * countdown. A body walking on open flat ground should produce none; when it does, what we left against what we
     * found is the diagnosis.
     *
     * @param verdict what became of it: taken next tick, put on a frame for the driving client, or left to the server
     */
    static void push(
            MovementComponent mover,
            String verdict,
            float ourX,
            float ourY,
            float ourZ,
            float nowX,
            float nowY,
            float nowZ) {
        if (traceTicks <= 0) {
            return;
        }
        Entity host = mover.hostEntity();
        EntityStudio.LOGGER.info(
                "[es][{}] push {}: we left {},{},{} and found {},{},{}",
                host != null && host.level().isClientSide ? "trace client" : "trace server",
                verdict,
                round(ourX),
                round(ourY),
                round(ourZ),
                round(nowX),
                round(nowY),
                round(nowZ));
    }

    /**
     * What one server tick took off the request queue, behind {@link #trace}'s countdown. The server simulates once
     * per queued request, so a tick draining two is the body simulated twice; if one asked for nothing, the body
     * brakes every other tick for no reason the client can see.
     */
    static void drained(List<MoveIntent> due) {
        if (traceTicks <= 0 || due.isEmpty()) {
            return;
        }
        StringBuilder out = new StringBuilder();
        for (var move : due) {
            var block = move.peek(CharacterIntentBlock.TYPE);
            out.append(" seq=")
                    .append(move.seq())
                    .append(
                            block == null
                                    ? "(no character block)"
                                    : "(fwd=" + round(block.forward) + " strafe=" + round(block.strafe) + ")");
        }
        EntityStudio.LOGGER.info("[es][trace server] drained {} request(s):{}", due.size(), out);
    }

    /** Called at the end of every solve; see {@link #trace}. */
    static void traced(MovementComponent mover, MoveInput input) {
        if (traceTicks <= 0) {
            return;
        }
        traceTicks--;
        Entity host = mover.hostEntity();
        EntityStudio.LOGGER.info(
                "[es][{}] tick {} {} | intent={},{},{}",
                host != null && host.level().isClientSide ? "trace client" : "trace server",
                input.tick,
                terms(mover),
                round(input.intent.x),
                round(input.intent.y),
                round(input.intent.z));
    }

    /** One side is carrying a montage's travel and the other is not — the worst kind of disagreement. */
    private static boolean isMontagePresence(float track, float claimed) {
        return Math.abs(track - claimed) > 1e-4f && (track == MoveBatch.NO_TRACK || claimed == MoveBatch.NO_TRACK);
    }

    /**
     * The server has decided the client is wrong. {@code claim} is where the client said it ended
     * the move, {@code entity} is where the server says it did.
     */
    static void serverCorrecting(int seq, ServerPrediction.Claim claim, Entity entity, MovementComponent mover) {
        serverCorrections++;
        MoveState state = mover.state();
        float track = MoveBatch.trackOf(state);
        if (blame(state, claim, track).equals(FACING)) {
            facingCorrections++;
        }
        if (!logCorrections) {
            return;
        }
        long tick = entity.level().getGameTime();
        double dx = entity.getX() - claim.x();
        double dy = entity.getY() - claim.y();
        double dz = entity.getZ() - claim.z();
        EntityStudio.LOGGER.info(
                "[es][server] correct #{} seq={} tick={} (+{} since last) off by {} ({}, {}, {}) "
                        + "server=({}, {}, {}) client=({}, {}, {}) | BLAME {} | yaw {} vs {} | "
                        + "mode {} vs {} | track {} vs {} | carrying={}",
                serverCorrections,
                seq,
                tick,
                tick - lastServerTick,
                round(Math.sqrt(dx * dx + dy * dy + dz * dz)),
                round(dx),
                round(dy),
                round(dz),
                round(entity.getX()),
                round(entity.getY()),
                round(entity.getZ()),
                round(claim.x()),
                round(claim.y()),
                round(claim.z()),
                blame(state, claim, track),
                round(state.yaw),
                round(claim.yaw()),
                state.modeId,
                claim.mode(),
                round(track),
                round(claim.track()),
                state.layered.moves());
        var base = claim.base();
        if (!base.isNone()) {
            boolean same = state.movementBase().equals(new BaseRef(base.kind(), base.key(), base.part()));
            EntityStudio.LOGGER.info(
                    "[es][server]   on base {}#{}: client ({}, {}, {}) server {}",
                    base.kind(),
                    base.key(),
                    round(base.x()),
                    round(base.y()),
                    round(base.z()),
                    !same
                            ? "on another (" + state.movementBase() + ")"
                            : "(" + round(state.relativeX()) + ", "
                                    + round(state.relativeY()) + ", " + round(state.relativeZ()) + ")"
                                    + (state.isCarriedByBase() ? "" : " in the air off it"));
        }
        lastServerTick = tick;
    }

    /**
     * The first input to movement the two sides disagreed about — not the position, which is the result.
     *
     * <p>Ordered by how completely each changes the answer: mode (different physics all tick), modifiers (different
     * settings), track position (a different frame of the clip), facing (the same travel pointed elsewhere). Nothing
     * left means the same simulation still parted: floating point, or an input one side never saw.
     */
    private static String blame(MoveState state, ServerPrediction.Claim claim, float track) {
        if (!state.modeId.equals(claim.mode())) {
            return "MODE";
        }
        if (claim.modifiers() != MoveBatch.modifiersOf(state)) {
            return "MODIFIERS";
        }
        if (Math.abs(track - claim.track()) > 1e-4f) {
            return isMontagePresence(track, claim.track()) ? "MONTAGE PRESENCE" : "MONTAGE PLAYHEAD";
        }
        if (Math.abs(Mth.wrapDegrees(state.yaw - claim.yaw())) > 0.5f) {
            return FACING;
        }
        return "NOTHING UPSTREAM — same mode, same playhead, same facing, different answer";
    }

    /**
     * A one-shot montage event, at both ends of its journey. A correction showing no montage on the server cannot say
     * whether the client never asked or the ask was lost, which need opposite fixes. With one line where the request is
     * put on a tick and one where a side acts on it, both naming the same {@code seq}, a request seen once went
     * missing between them and one never seen was never made.
     */
    static void montageEvent(String where, int seq, int op, String ref, float at) {
        // with the anchor: a re-anchor and the original start are both "op=START ref=X", and only the position says
        // which section the travel was pinned to
        EntityStudio.LOGGER.info(
                "[es][{}] montage event seq={} op={} ref={} at={}",
                where,
                seq,
                op == 1 ? "START" : op == 2 ? "CANCEL" : "NONE",
                shortRef(ref),
                at);
    }

    /** The tail of an asset path. */
    private static String shortRef(String ref) {
        int slash = ref == null ? -1 : ref.lastIndexOf('/');
        return ref == null ? "" : slash < 0 ? ref : ref.substring(slash + 1);
    }

    /** The client has put itself back and replayed. {@code jumped} is what the body visibly moved. */
    static void clientCorrected(int seq, double jumped, Entity entity, MovementComponent mover) {
        clientCorrections++;
        if (!logCorrections) {
            return;
        }
        MoveState state = mover.state();
        EntityStudio.LOGGER.info(
                "[es][client] corrected #{} seq={} tick={} jumped {} now=({}, {}, {}) yaw={} " + "mode={} carrying={}",
                clientCorrections,
                seq,
                entity.level().getGameTime(),
                round(jumped),
                round(entity.getX()),
                round(entity.getY()),
                round(entity.getZ()),
                round(state.yaw),
                state.modeId,
                state.layered.moves());
    }

    /** Three decimals: a millimetre on a block. */
    private static String round(double value) {
        return String.format("%.3f", value);
    }
}
