package com.lowdragmc.entitystudio.core.rpc;

/**
 * Where a remote call runs — Unreal's {@code Server} / {@code Client} / {@code NetMulticast}
 * function specifiers ({@code ObjectMacros.h}), and nothing else: there is no
 * {@code Reliable} / {@code Unreliable} axis because Minecraft's connection is TCP and every
 * message is reliable and ordered (doc 24 §6.2).
 */
public enum RpcKind {

    /**
     * Called on a client, runs on the server. Only the client whose player owns the entity may call it
     * ({@code ESEntityRuntime.owningPlayer}); on any other client the call is absorbed, as Unreal absorbs a call with
     * no connection to send on.
     */
    SERVER,

    /**
     * Called on the server, runs on the client of the player who owns the entity. With no owning player it runs on
     * the server, as Unreal runs one on an authority with no owner.
     */
    CLIENT,

    /**
     * Called on the server, runs on the server and on every client that is told about the entity — the same
     * recipients component state goes to.
     */
    MULTICAST
}
