package com.lowdragmc.entitystudio.core.rpc;

import org.jetbrains.annotations.Nullable;

/**
 * How a remote call arrived at its handler.
 *
 * @param kind   which kind of call this is
 * @param sender for a {@link RpcKind#SERVER} call that came over the wire, the player entity that
 *               sent it; null for a call the same side made on itself — a server calling its own
 *               server RPC runs it locally, as Unreal does
 * @param local  whether the call never left this machine
 */
public record RpcInvocation(RpcKind kind, @Nullable Object sender, boolean local) {

    public static RpcInvocation local(RpcKind kind) {
        return new RpcInvocation(kind, null, true);
    }

    public static RpcInvocation remote(RpcKind kind, @Nullable Object sender) {
        return new RpcInvocation(kind, sender, false);
    }
}
