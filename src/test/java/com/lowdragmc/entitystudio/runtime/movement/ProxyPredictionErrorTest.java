package com.lowdragmc.entitystudio.runtime.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Why a proxy should run the arc rather than carry on along it</b> — the premise behind
 * {@link ProxyNetworkLod#FORWARD_PREDICT}, as a number.
 *
 * <p>A simulated proxy is told where a body is every few ticks. Between packets it has to fill in,
 * and until now it filled in with the last replicated velocity held constant
 * ({@code MovementComponent.drift}). On anything travelling in a straight line that is exact. On an
 * arc it is a <b>chord</b>, and this measures the gap the chord leaves.
 *
 * <p>The arc is {@code KnockUpExample}'s, written out as arithmetic rather than driven through the
 * compiler: what is under test is the shape of the error, not the graph, and a test that needed a
 * library and a world to state "a straight line is not a curve" would be testing the wrong thing.
 */
class ProxyPredictionErrorTest {

    /** Vanilla broadcasts a mob's position at most this often — {@code EntityType.Builder}'s default. */
    private static final int PACKET_EVERY = 3;
    private static final float DT = 1f / 20f;
    private static final float HEIGHT = 2.5f;
    private static final float DURATION = 0.9f;

    /** {@code vy = peak · (1 − 2n)³}, sampled at the middle of the slice — see KnockUpExample. */
    private static float verticalSpeed(float elapsed) {
        float n = (elapsed + DT * 0.5f) / DURATION;
        float s = 1f - 2f * n;
        return (8f * HEIGHT / DURATION) * s * s * s;
    }

    /** The authority's path: the curve, integrated a tick at a time. */
    private float[] truth(int ticks) {
        float[] height = new float[ticks + 1];
        for (int tick = 0; tick < ticks; tick++) {
            height[tick + 1] = height[tick] + verticalSpeed(tick * DT) * DT;
        }
        return height;
    }

    /**
     * What a proxy draws when it holds the last replicated velocity between packets.
     *
     * <p>⚠️ Snapped on every packet, which is the part that is <i>seen</i>: the error does not
     * accumulate, it is paid back in a jump three times a second.
     */
    private float[] extrapolated(float[] truth, int ticks) {
        float[] drawn = new float[ticks + 1];
        float velocity = 0f;
        for (int tick = 0; tick < ticks; tick++) {
            if (tick % PACKET_EVERY == 0) {
                drawn[tick] = truth[tick];                                  // the packet lands
                velocity = (truth[tick + 1] - truth[tick]) / DT;            // and its velocity with it
            }
            drawn[tick + 1] = drawn[tick] + velocity * DT;
        }
        return drawn;
    }

    /** What a proxy draws when it runs the same move: the curve, from each confirmed position. */
    private float[] predicted(float[] truth, int ticks) {
        float[] drawn = new float[ticks + 1];
        for (int tick = 0; tick < ticks; tick++) {
            if (tick % PACKET_EVERY == 0) {
                drawn[tick] = truth[tick];
            }
            drawn[tick + 1] = drawn[tick] + verticalSpeed(tick * DT) * DT;
        }
        return drawn;
    }

    private static float worstGap(float[] a, float[] b) {
        float worst = 0f;
        for (int i = 0; i < a.length; i++) {
            worst = Math.max(worst, Math.abs(a[i] - b[i]));
        }
        return worst;
    }

    /**
     * ⭐ The chord is out by a visible fraction of a block; running the move is out by nothing.
     *
     * <p>This is the whole argument for the change, and the reason it shows up as stutter rather
     * than as drift: every one of those gaps is closed by the next packet, so the body is repeatedly
     * pulled back to where it should have been.
     */
    @Test
    void holdingTheLastVelocityAcrossAnArcLeavesAVisibleGap() {
        int ticks = Math.round(DURATION / DT);
        float[] truth = truth(ticks);

        float chord = worstGap(extrapolated(truth, ticks), truth);
        float curve = worstGap(predicted(truth, ticks), truth);

        assertTrue(chord > 0.2f,
                () -> "a straight line across this arc should be out by a visible amount, was " + chord);
        assertTrue(curve < 1e-3f,
                () -> "running the same move should land on the same place, was out by " + curve);
        assertTrue(chord > curve * 100f,
                () -> "chord " + chord + " against curve " + curve);
    }

    /**
     * ⚠️⚠️ <b>And it is worst at the ENDS, not at the apex</b> — which is the opposite of what it
     * looks like it should be, and the test was written asserting the apex before the numbers said
     * otherwise (0.019 of a block there against 0.293 at the launch).
     *
     * <p>The reason is that the error comes from the velocity changing under a held value, not from
     * the <i>path</i> curving. This arc's vertical speed is {@code peak · s³}, whose rate of change
     * is largest where {@code |s|} is largest — at launch and at landing — and smallest at the top,
     * where the hang comes from. So the body is smoothest exactly where it lingers and roughest at
     * the moment it is thrown, which is where it was reported.
     */
    @Test
    void theGapIsWorstWhereTheSpeedChangesFastest() {
        int ticks = Math.round(DURATION / DT);
        float[] truth = truth(ticks);
        float[] drawn = extrapolated(truth, ticks);

        int apex = 0;
        for (int tick = 1; tick <= ticks; tick++) {
            if (truth[tick] > truth[apex]) {
                apex = tick;
            }
        }
        float nearApex = 0f;
        for (int tick = Math.max(0, apex - PACKET_EVERY); tick <= Math.min(ticks, apex + PACKET_EVERY); tick++) {
            nearApex = Math.max(nearApex, Math.abs(drawn[tick] - truth[tick]));
        }
        float atTheStart = 0f;
        for (int tick = 0; tick <= PACKET_EVERY; tick++) {
            atTheStart = Math.max(atTheStart, Math.abs(drawn[tick] - truth[tick]));
        }
        float apexGap = nearApex;
        float startGap = atTheStart;
        assertTrue(startGap > apexGap * 5f,
                () -> "the launch should be far the worst of it: " + startGap + " at the launch "
                        + "against " + apexGap + " at the apex");
    }

    // ---- and when the prediction may be preferred to the packet ----

    private static double squared(double gap) {
        return gap * gap;
    }

    /**
     * ⭐ An ordinary prediction is <b>ahead</b> of the packet and must not be mistaken for a wrong
     * one. This is the case that, got wrong, puts the whole stutter back.
     */
    @Test
    void aPredictionThatIsMerelyNewerIsKept() {
        // a knock-up leads the packet by about an update interval of travel: 1.5 blocks
        assertTrue(MovementComponent.mayKeepPrediction(squared(1.5)),
                "the lead a healthy arc takes must never trip the valve");
        assertTrue(MovementComponent.mayKeepPrediction(squared(3.0)),
                "nor twice that, which a faster move would reach");
    }

    /**
     * ⚠️⚠️⚠️ And one that has genuinely diverged is taken. Without this the refusal has no test at
     * all and a proxy whose prediction went wrong — a block it has that the server does not — can
     * never be put back while the move runs.
     */
    /**
     * ⚠️⚠️ And one that has come off entirely is given up.
     *
     * <p>Without any test at all the refusal is unbounded, which is what it was: every counter that
     * looks like a bound ({@code sinceAuthoritative} and the two limits reading it) is reset by the
     * very packet being thrown away, so a proxy whose prediction went wrong could never be put back
     * while the move ran — or ever, on a move that never ends.
     *
     * <p>⚠️⚠️⚠️ The valve is deliberately far out, and three tighter rules were built and thrown
     * away to establish that it has to be. Measured on {@code es_mp_proxy_arc}, watcher-side,
     * biggest single-frame step, against 0.09 for refusing everything: taking a packet every five
     * scored 1.66/1.61/1.16; comparing against the entity's {@code deltaMovement} scored
     * 1.48/1.55/0.12; comparing against the mover's own velocity scored 1.08/1.88/1.34 and turned a
     * check red. Every one is a <b>backwards</b> jerk, because a packet is an update interval old
     * by definition. Do not tune this down without re-running that scenario.
     */
    @Test
    void aPredictionThatHasRunAwayIsGivenUp() {
        assertTrue(!MovementComponent.mayKeepPrediction(
                        squared(MovementComponent.RUNAWAY_PREDICTION_BLOCKS + 1)),
                "a body that far from where the server says it is has stopped drawing the same arc");
    }
}
