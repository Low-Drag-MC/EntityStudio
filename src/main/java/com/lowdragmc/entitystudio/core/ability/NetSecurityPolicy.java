package com.lowdragmc.entitystudio.core.ability;

/**
 * What a client may ask of an ability on the server — Unreal's {@code EGameplayAbilityNetSecurityPolicy}.
 */
public enum NetSecurityPolicy {
    /** Nothing refused. The default, as Unreal's. */
    CLIENT_OR_SERVER,
    /** A client's request to start it is refused; a client may still end it. */
    SERVER_ONLY_EXECUTION,
    /** A client may start it but not end or cancel it. */
    SERVER_ONLY_TERMINATION,
    /** A client may neither start it nor end it. */
    SERVER_ONLY;

    /** Whether the server refuses a client's request to start it. */
    public boolean refusesClientExecution() {
        return this == SERVER_ONLY_EXECUTION || this == SERVER_ONLY;
    }

    /** Whether the server refuses a client's request to end or cancel it. */
    public boolean refusesClientTermination() {
        return this == SERVER_ONLY_TERMINATION || this == SERVER_ONLY;
    }
}
