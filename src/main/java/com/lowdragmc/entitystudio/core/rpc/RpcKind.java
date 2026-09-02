package com.lowdragmc.entitystudio.core.rpc;

/**
 * Where a remote call runs — Unreal's {@code Server} / {@code Client} / {@code NetMulticast}
 * function specifiers ({@code ObjectMacros.h}), and nothing else: there is no
 * {@code Reliable} / {@code Unreliable} axis because Minecraft's connection is TCP and every
 * message is reliable and ordered (doc 24 §6.2).
 */
public enum RpcKind {

    /**
     * Called on a client, runs on the server. Only the connection that <b>owns</b> the entity may
     * call it — the client steering the body — and a copy that does not own it has its call
     * absorbed, as Unreal absorbs a call with no connection to send on.
     */
    SERVER,

    /** Called on the server, runs on the client that owns the entity — its own player's client. */
    CLIENT,

    /**
     * Called on the server, runs on the server <b>and</b> on every client that is told about the
     * entity — the same recipients component state goes to.
     */
    MULTICAST
}
