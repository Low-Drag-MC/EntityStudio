package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import org.joml.Vector3f;

// (applyTo lives at the bottom of this file)

/**
 * What a driving client asked for, in the client's own terms.
 *
 * <p>Deliberately <b>not</b> a {@link com.lowdragmc.entitystudio.core.movement.MoveInput}: this is
 * the wire shape, and the wire shape is a request. Forward/strafe rather than a world-space vector,
 * because turning a stick deflection into a direction needs a yaw and there must be exactly one of
 * those — the same yaw that becomes the control rotation. Letting the client send both would let the
 * two disagree, and the symptom would be a character walking somewhere other than it is looking.
 *
 * <p>No Minecraft in here, on purpose: everything this record does — clamping hostile numbers,
 * turning a yaw into a direction — is arithmetic that can be wrong, and arithmetic that can be wrong
 * should be provable without a server.
 *
 * <p><b>{@code seq} is what a correction names.</b> The client stamps each request with a number it
 * increments once per tick, applies it locally, and keeps it; the server applies each number exactly
 * once and reports back what it got. Without it there is nothing for "at that moment you were here"
 * to refer to, and every request looks like every other.
 */
public record MoveIntent(int seq, float forward, float strafe, float yaw, float pitch,
                               float orientationYaw, int flags) {

    public static final MoveIntent NONE =
            new MoveIntent(-1, 0f, 0f, 0f, 0f, 0f, MoveFlags.NONE);

    /** Same request, different number — what redundant resends of one tick's input are. */
    public MoveIntent withSeq(int seq) {
        return new MoveIntent(seq, forward, strafe, yaw, pitch, orientationYaw, flags);
    }

    /**
     * The same request with every field forced into a range the simulation can survive.
     *
     * <p>A client can send anything. Unclamped, {@code forward = 1e9} is a teleport with extra steps,
     * and a NaN is worse than large: it propagates into the velocity and stays there, because every
     * comparison against it is false, so nothing downstream ever decides to clamp it back.
     */
    public MoveIntent sanitised() {
        return new MoveIntent(seq,
                clamp(finite(forward), 1f), clamp(finite(strafe), 1f),
                wrapDegrees(finite(yaw)), clamp(finite(pitch), 90f),
                wrapDegrees(finite(orientationYaw)),
                flags);
        // flags are deliberately not masked: unknown bits are inert, because everything that reads
        // them asks for one bit by name. Masking to the bits this version knows would silently drop
        // the one a third-party movement mode claimed from MoveFlags.CUSTOM_0.
    }

    /**
     * The world-space push this request means, given its own yaw.
     *
     * <p><b>This is {@code Entity.getInputVector}, term for term</b>, with {@code strafe} in the
     * place of {@code xxa} and {@code forward} in the place of {@code zza}:
     * {@code (strafe·cos − forward·sin, 0, forward·cos + strafe·sin)}. Copying it rather than
     * deriving it is the point — an earlier version negated both strafe terms, which walks forward
     * correctly and strafes the wrong way, so A went right and D went left while every other entity
     * in the game did the opposite. Nothing about that is visible in a straight line, and the unit
     * test written alongside it asserted the mirrored answer as correct.
     *
     * <p>Horizontal, deliberately: pitch does not appear. Taking the look vector instead would give
     * a mover a vertical component for looking up, and a character that walks into the sky when the
     * player glances upward reads as a physics failure rather than an input one.
     *
     * <p>Not normalised: half a stick means half speed, and the solver clamps the total to 1.
     *
     * <p><b>{@link StrictMath}, not {@link Math}.</b> Both ends of a connection compute this now —
     * the client to predict, the server to decide — and {@code Math.sin} is only required to be
     * within one ulp, which a JVM is free to satisfy differently on a different machine or a
     * different architecture. One ulp of disagreement per tick is a position error that grows until
     * it crosses the correction threshold, so a player on one platform would be corrected constantly
     * while the developer's machine looked perfect. {@code StrictMath} is bit-for-bit specified.
     */
    public Vector3f worldPush(Vector3f dest) {
        float radians = yaw * ((float) StrictMath.PI / 180f);
        float sin = (float) StrictMath.sin(radians);
        float cos = (float) StrictMath.cos(radians);
        return dest.set(strafe * cos - forward * sin, 0f, forward * cos + strafe * sin);
    }

    public boolean has(int flag) {
        return MoveFlags.has(flags, flag);
    }

    public boolean isIdle() {
        return forward == 0f && strafe == 0f;
    }

    private static float clamp(float value, float limit) {
        return value < -limit ? -limit : Math.min(value, limit);
    }

    /**
     * Into <b>[-180, 180)</b> — {@code Mth.wrapDegrees}' range, arithmetic for arithmetic, written
     * here rather than taken from it to keep this class Minecraft-free.
     *
     * <p>Half-open at the top, so 180 folds to -180 and -180 stays put. Worth stating because the
     * obvious reading of the code is the other interval, and a caller that assumes it will be wrong
     * for exactly one input.
     */
    private static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360f;
        if (wrapped >= 180f) {
            wrapped -= 360f;
        }
        if (wrapped < -180f) {
            wrapped += 360f;
        }
        return wrapped;
    }

    private static float finite(float value) {
        return Float.isFinite(value) ? value : 0f;
    }

    /**
     * Turns this request into intent on a mover. <b>Both ends of the connection call this.</b>
     *
     * <p>Prediction is the client computing what the server is about to compute, so the two have to
     * agree exactly — and the cheapest way to guarantee that is one implementation rather than two
     * that look alike. A client that set the flags in a different order, or skipped the control
     * rotation, or converted the push itself, would diverge every tick and be corrected every tick,
     * and the code would read as correct on both sides.
     *
     * <p><b>No shared buffer.</b> There was one, on the argument that "the server calls this on the
     * server thread and a client on the client thread, and no process is both" — false for every
     * single-player world, where an integrated server runs in the same JVM as the client that is
     * also calling this to predict. Two threads writing one {@code Vector3f} produces a push that is
     * neither request's, intermittently. One small allocation per driven entity per tick is not
     * worth reasoning about.
     */
    public void applyTo(MoveTarget mover) {
        if (has(MoveFlags.LOOK)) {
            // Only when somebody was actually looking. The yaw travels either way — it is the frame
            // forward/strafe were measured in and the push cannot be reconstructed without it — but
            // latching it as a control rotation when it is merely the body's own facing makes every
            // mover in the world report itself as steered, which turns the body-to-look leash into
            // "may not turn away from where you already are".
            mover.setControlRotation(yaw(), pitch());
        }
        mover.setOrientationIntent(orientationYaw(), has(MoveFlags.ORIENT));
        mover.setIntentFlag(MoveFlags.JUMP, has(MoveFlags.JUMP));
        mover.setIntentFlag(MoveFlags.SPRINT, has(MoveFlags.SPRINT));
        mover.setIntentFlag(MoveFlags.SNEAK, has(MoveFlags.SNEAK));
        mover.setIntentFlag(MoveFlags.DESCEND, has(MoveFlags.DESCEND));

        if (!isIdle()) {
            mover.addInputVector(worldPush(new Vector3f()));
        }
    }

    /**
     * The part of a mover a request can reach.
     *
     * <p>An interface rather than the component itself because {@link MoveIntent} lives in
     * {@code core}, which may not name anything that touches Minecraft. It is also the honest
     * surface: a request is allowed to say where to go and what is being held down, and nothing else.
     */
    public interface MoveTarget {
        void setControlRotation(float yaw, float pitch);

        /** @param present false = "no opinion this tick"; the mover falls back to its settings */
        void setOrientationIntent(float yaw, boolean present);

        void setIntentFlag(int flag, boolean on);

        void addInputVector(org.joml.Vector3fc push);
    }
}
