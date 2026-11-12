package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.BaseRef;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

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

    private MoveDebug() {}

    /** ⚠️ Read from two threads — the client's and the integrated server's. */
    public static volatile boolean logCorrections;

    /** Set by the command, so the two sides' counters can be read as one run. */
    private static volatile int serverCorrections;

    private static volatile int clientCorrections;
    private static volatile long lastServerTick;
    /** Of {@link #serverCorrections}, the ones whose first difference upstream was the facing — see {@link #blame}. */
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
     * How many of the server's corrections were down to the two sides facing different ways with everything else
     * upstream the same — a body turning toward something the two ends had in different places (doc 54).
     */
    public static int facingCorrections() {
        return facingCorrections;
    }

    public static int clientCorrections() {
        return clientCorrections;
    }

    /**
     * <b>Everything that decides how fast a body moves, on one line</b>, so the same line can be
     * read from two machines and diffed.
     *
     * <p>⭐ The reason this exists rather than a handful of getters: a correction blamed
     * {@code NOTHING UPSTREAM} says the two sides ran the same mode with the same playhead and the
     * same facing and still parted, which leaves exactly two places for the difference to be — the
     * settings a mode reads, and the environment it was sampled into. Asking for them one at a time
     * across a test harness is how you find four of the five and miss the one that mattered.
     *
     * <p>Here rather than on {@link MovementComponent} because {@code env} is not public and should
     * not become public for a diagnosis; this class is in the same package and is already the place
     * the movement layer says things out loud.
     */
    public static String terms(@Nullable MovementComponent mover) {
        if (mover == null) {
            return "no mover";
        }
        MoveState state = mover.state();
        var character = mover.settings().characterMovement();
        MoveEnv env = mover.env;
        // ⚠️ The stance, because the walking target is maxWalkSpeed × stanceMultiplier(state) and a
        // stance that disagrees between two copies is a speed that disagrees between them — with
        // every other term identical, which is exactly how it presents.
        var legs = state.block(com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock.TYPE);
        // ⚠️⚠️ WHICH mover, because a tree can carry more than one and only one of them drives the
        // body. Two lines a tick that look like one mover contradicting itself are two movers.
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
                // ⚠️ Last, and never omitted: a layered move with an OVERRIDE mix mode replaces the
                // velocity the mode computed, so "the mode says 4.317 and the body does something
                // else" is answered here before it is answered anywhere else.
                + " carrying=" + state.layered.moves();
    }

    /**
     * <b>Log {@link #terms} once per solved tick, for the next {@code ticks} ticks.</b>
     *
     * <p>⭐ Why this exists rather than more sampling from a test: a scenario step fires every few
     * hundred milliseconds, which is five or ten simulated ticks, so what it reads is one point of
     * a waveform. That is enough to see that a body never reaches its walk speed and useless for
     * seeing <i>why</i> — "it alternates between two values" and "it is reset every third tick and
     * climbs" look identical through that window, and they have different causes. A countdown here
     * costs one volatile read per solve when it is off.
     */
    public static void trace(int ticks) {
        traceTicks = ticks;
    }

    private static volatile int traceTicks;

    /**
     * A shove {@code MovementComponent.absorbExternalPush} decided was somebody else's.
     *
     * <p>⚠️ Behind the same countdown as {@link #trace}, because what matters is not that one
     * happened but <b>what it was</b>: a body walking on flat ground with nothing near it should
     * produce none at all, and when it produces one every tick the difference between what we left
     * and what we found is the whole diagnosis.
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
     * What one server tick took off the request queue — see {@link #trace}.
     *
     * <p>⚠️ The server simulates <b>once per queued request</b>, so "how fast is this body going"
     * and "how many requests arrived" are the same question asked twice. A tick that drains two
     * requests when the client sends one a tick is a body being simulated twice, and if one of the
     * two asked for nothing it is a body braking every other tick for no reason the client can see.
     */
    static void drained(java.util.List<com.lowdragmc.entitystudio.core.movement.MoveIntent> due) {
        if (traceTicks <= 0 || due.isEmpty()) {
            return;
        }
        StringBuilder out = new StringBuilder();
        for (var move : due) {
            var block = move.peek(com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock.TYPE);
            out.append(" seq=")
                    .append(move.seq())
                    .append(
                            block == null
                                    ? "(no character block)"
                                    : "(fwd=" + round(block.forward) + " strafe=" + round(block.strafe) + ")");
        }
        EntityStudio.LOGGER.info("[es][trace server] drained {} request(s):{}", due.size(), out);
    }

    /** Called at the end of every solve — see {@link #trace}. */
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
     * <b>The first thing the two sides disagreed about that movement is computed from</b> — not the
     * position, which is the result.
     *
     * <p>Ordered by how completely each one changes the answer: a different mode ran different
     * physics for the whole tick, different modifiers ran it under different settings, a different
     * track position read the travel out of a different frame of the clip, and a different facing
     * pointed the same travel somewhere else. Anything left over means the two sides genuinely ran
     * the same simulation and still parted, which is a different and much more interesting
     * problem — floating point, or an input one of them never saw.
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
        if (Math.abs(net.minecraft.util.Mth.wrapDegrees(state.yaw - claim.yaw())) > 0.5f) {
            return FACING;
        }
        return "NOTHING UPSTREAM — same mode, same playhead, same facing, different answer";
    }

    /**
     * A one-shot montage event, at both ends of its journey.
     *
     * <p>⚠️⚠️⚠️ The blind spot this closes: a correction that reports the server had no montage
     * carrying the body cannot say <b>why</b>. "The client never asked" and "the client asked and
     * the ask was lost" call for opposite fixes, and the correction line looks identical either
     * way. One line where the request is put on a tick, one where a side acts on it, both naming
     * the same {@code seq} — a request that appears once has gone missing between them, and a
     * request that never appears at all was never made.
     */
    static void montageEvent(String where, int seq, int op, String ref, float at) {
        // ⚠️ WITH the anchor. A re-anchor and the start that made the montage are both "op=START
        // ref=X" and the pair is unreadable without it: the question these lines are here to
        // answer is which section the travel was pinned to, and only the position says.
        EntityStudio.LOGGER.info(
                "[es][{}] montage event seq={} op={} ref={} at={}",
                where,
                seq,
                op == 1 ? "START" : op == 2 ? "CANCEL" : "NONE",
                shortRef(ref),
                at);
    }

    /** The tail of an asset path — the whole thing is a directory nobody reading a log needs. */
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

    /** Three decimals is a millimetre on a block, and keeps a line readable. */
    private static String round(double value) {
        return String.format("%.3f", value);
    }
}
