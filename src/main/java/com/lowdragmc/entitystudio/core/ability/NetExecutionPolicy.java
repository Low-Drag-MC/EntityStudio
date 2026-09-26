package com.lowdragmc.entitystudio.core.ability;

/**
 * <b>Where an ability runs</b> — Unreal's {@code EGameplayAbilityNetExecutionPolicy}
 * ({@code GameplayAbilityTypes.h:59–76}). Of a body a player steers, the client is "local"; of one
 * nobody steers, the server is.
 */
public enum NetExecutionPolicy {
    /**
     * The steering client runs it at once and asks the server, which runs it too — and may say no,
     * when the client's run is undone. <b>The default</b>, as Unreal's.
     */
    LOCAL_PREDICTED,
    /** Only the steering side runs it; the server never hears of it. */
    LOCAL_ONLY,
    /** The server runs it and then tells the steering client to run it too. */
    SERVER_INITIATED,
    /** Only the server runs it. */
    SERVER_ONLY
}
