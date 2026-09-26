package com.lowdragmc.entitystudio.core.ability;

/**
 * <b>How an ability behaves across the network</b> — the part of Unreal's {@code UGameplayAbility}
 * class defaults its details panel files under <i>Advanced</i> ({@code GameplayAbility.h:691–715}),
 * with its defaults ({@code GameplayAbility.cpp:64–107}; the two policies are never assigned there,
 * so they are the zero values).
 *
 * @param executionPolicy                        where it runs
 * @param securityPolicy                         what a client may ask of it on the server
 * @param serverRespectsRemoteAbilityCancellation whether the server's run ends when the client's does
 * @param retriggerInstancedAbility              whether starting it while it runs restarts it,
 *                                               rather than being refused
 */
public record AbilityNetSettings(NetExecutionPolicy executionPolicy, NetSecurityPolicy securityPolicy,
                                 boolean serverRespectsRemoteAbilityCancellation,
                                 boolean retriggerInstancedAbility) {

    /** Unreal's: predicted locally, nothing refused, the server's run ends with the client's, no retrigger. */
    public static final AbilityNetSettings DEFAULT = new AbilityNetSettings(
            NetExecutionPolicy.LOCAL_PREDICTED, NetSecurityPolicy.CLIENT_OR_SERVER, true, false);

    public AbilityNetSettings {
        executionPolicy = executionPolicy == null ? NetExecutionPolicy.LOCAL_PREDICTED : executionPolicy;
        securityPolicy = securityPolicy == null ? NetSecurityPolicy.CLIENT_OR_SERVER : securityPolicy;
    }

    /** These settings, running where {@code policy} says. */
    public AbilityNetSettings withExecutionPolicy(NetExecutionPolicy policy) {
        return new AbilityNetSettings(policy, securityPolicy, serverRespectsRemoteAbilityCancellation,
                retriggerInstancedAbility);
    }

    /** Whether the ending or cancelling of a run is told to the other side — Unreal's rule in {@code ReplicateEndOrCancelAbility}. */
    public boolean replicatesEnd() {
        return executionPolicy == NetExecutionPolicy.LOCAL_PREDICTED
                || executionPolicy == NetExecutionPolicy.SERVER_INITIATED;
    }

    public boolean isDefault() {
        return equals(DEFAULT);
    }
}
