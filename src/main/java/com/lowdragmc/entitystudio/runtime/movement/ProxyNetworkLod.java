package com.lowdragmc.entitystudio.runtime.movement;

/**
 * <b>What a client does with somebody else's body between packets</b> — Unreal's
 * {@code ENetworkLOD}, and named after it.
 *
 * <p>A {@link MovementRole#SIMULATED} copy is told where the body is every few ticks and has to
 * decide what to draw in between. Unreal makes that a setting rather than a rule
 * ({@code SimulatedProxyNetworkLOD}) with three levels — {@code Interpolated},
 * {@code SimExtrapolate} and {@code ForwardPredict} — and <b>ships ForwardPredict as the default</b>
 * ({@code DefaultNetworkPrediction.ini}). The same call is made here for the same reason: a
 * simulation nobody runs is a position nobody can fill in.
 *
 * <p>⚠️ {@code SimExtrapolate} is not here. It is {@code UMETA(Hidden)} in Unreal — an unfinished
 * middle level — and transcribing a level Epic does not ship would be inventing one.
 */
public enum ProxyNetworkLod {

    /**
     * <b>Run the same simulation forward.</b>
     *
     * <p>The body carries itself between packets and each packet snaps the truth back, with the
     * difference spent on the drawing rather than on the simulation — see
     * {@code MovementComponent.absorbReplicatedPosition}, which was written for this and has been
     * waiting for it.
     *
     * <p>⚠️⚠️ <b>It runs with no input</b>, and that is the one place this falls short of Unreal's.
     * Unreal copies the replicated {@code InputCmd} onto the proxy ({@code bSyncInputsForSimProxy});
     * we do not replicate {@code MoveInput} yet. So the prediction is <b>exact</b> for motion a
     * layered move owns — a knock-up, a dash, a shove, none of which are steered — and a coast for
     * motion that comes from a mode reacting to input nobody sent. Both are better than standing
     * still until the next packet, which is what the alternative amounts to.
     */
    FORWARD_PREDICT,

    /**
     * <b>Do not simulate; take the position as it arrives.</b>
     *
     * <p>What this was before there was anything to carry a body forward with, and still the right
     * answer for a body whose movement is mostly steering: predicting with no input would guess
     * wrong every tick and be corrected every packet, which reads worse than lag.
     */
    INTERPOLATED;

    /**
     * What a mover takes when nobody says otherwise.
     *
     * <p>⚠️ A setting rather than a constant because Unreal makes it one — {@code
     * SimulatedProxyNetworkLOD} lives in {@code DefaultNetworkPrediction.ini}, not in code. It is
     * also what lets {@code MpProxyArcScenario} run the same flight both ways in one session, which
     * is the only way a claim about one being smoother than the other can be a measurement rather
     * than an impression.
     */
    private static volatile ProxyNetworkLod defaultLod = FORWARD_PREDICT;

    public static ProxyNetworkLod defaultLod() {
        return defaultLod;
    }

    /** ⚠️ Takes effect the next time a copy takes up a role, not on movers that already have one. */
    public static void setDefaultLod(ProxyNetworkLod lod) {
        defaultLod = lod;
    }
}
