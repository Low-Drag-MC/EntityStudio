package com.lowdragmc.entitystudio.core.ability;

/**
 * <b>How an ability behaves across the network, and what it runs on</b> — the part of Unreal's
 * {@code UGameplayAbility} class defaults its details panel files under <i>Advanced</i>
 * ({@code GameplayAbility.h:691–715}), with its defaults ({@code GameplayAbility.cpp:64–107}; the two net policies
 * are never assigned there, so they are the zero values).
 *
 * @param executionPolicy                        where it runs
 * @param securityPolicy                         what a client may ask of it on the server
 * @param serverRespectsRemoteAbilityCancellation whether the server's run ends when the client's does
 * @param retriggerInstancedAbility              whether starting it while it runs ends that run and starts again,
 *                                               rather than being refused — a Per Actor ability's alone, as in Unreal
 *                                               ({@code AbilitySystemComponent_Abilities.cpp:1832-1852}): a Per
 *                                               Execution one simply runs again beside it
 * @param replicateInputDirectly                 whether the client tells the server of every press and release
 *                                               of its input while it runs — Unreal's {@code bReplicateInputDirectly}
 *                                               ({@code GameplayAbility.h:478-480}), off by default: a reliable call
 *                                               per press, which only reaches the ability's own input hooks.
 *                                               {@code Wait Input Press} and {@code Wait Input Release} send what
 *                                               they wait for themselves
 * @param instancingPolicy                       what it runs on — see {@link InstancingPolicy}; Unreal files it under
 *                                               the same Advanced category
 */
public record AbilityNetSettings(NetExecutionPolicy executionPolicy, NetSecurityPolicy securityPolicy,
                                 boolean serverRespectsRemoteAbilityCancellation,
                                 boolean retriggerInstancedAbility, boolean replicateInputDirectly,
                                 InstancingPolicy instancingPolicy) {

    /**
     * Unreal's: predicted locally, nothing refused, the server's run ends with the client's, no retrigger, and a new
     * instance for every activation ({@code GameplayAbility.cpp:102}).
     */
    public static final AbilityNetSettings DEFAULT = new AbilityNetSettings(
            NetExecutionPolicy.LOCAL_PREDICTED, NetSecurityPolicy.CLIENT_OR_SERVER, true, false, false,
            InstancingPolicy.INSTANCED_PER_EXECUTION);

    public AbilityNetSettings {
        executionPolicy = executionPolicy == null ? NetExecutionPolicy.LOCAL_PREDICTED : executionPolicy;
        securityPolicy = securityPolicy == null ? NetSecurityPolicy.CLIENT_OR_SERVER : securityPolicy;
        instancingPolicy = instancingPolicy == null ? InstancingPolicy.INSTANCED_PER_EXECUTION : instancingPolicy;
    }

    /** These settings, running where {@code policy} says. */
    public AbilityNetSettings withExecutionPolicy(NetExecutionPolicy policy) {
        return new AbilityNetSettings(policy, securityPolicy, serverRespectsRemoteAbilityCancellation,
                retriggerInstancedAbility, replicateInputDirectly, instancingPolicy);
    }

    /** These settings, telling the server of every press and release as {@code replicate} says. */
    public AbilityNetSettings withReplicateInputDirectly(boolean replicate) {
        return new AbilityNetSettings(executionPolicy, securityPolicy, serverRespectsRemoteAbilityCancellation,
                retriggerInstancedAbility, replicate, instancingPolicy);
    }

    /** These settings, running on what {@code policy} says. */
    public AbilityNetSettings withInstancingPolicy(InstancingPolicy policy) {
        return new AbilityNetSettings(executionPolicy, securityPolicy, serverRespectsRemoteAbilityCancellation,
                retriggerInstancedAbility, replicateInputDirectly, policy);
    }

    /** These settings, restarting a run already going when started again — only a Per Actor ability reads it. */
    public AbilityNetSettings withRetriggerInstancedAbility(boolean retrigger) {
        return new AbilityNetSettings(executionPolicy, securityPolicy, serverRespectsRemoteAbilityCancellation,
                retrigger, replicateInputDirectly, instancingPolicy);
    }

    /** Whether the grant keeps one instance for every activation — {@link InstancingPolicy#INSTANCED_PER_ACTOR}. */
    public boolean instancedPerActor() {
        return instancingPolicy == InstancingPolicy.INSTANCED_PER_ACTOR;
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
