package com.lowdragmc.entitystudio.core.debug;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * <b>What the server's copy of a controller holds</b> — the two lock counters, which are never replicated
 * ({@code ControllerComponent}'s class note): each side keeps its own, and the client cannot know the
 * server's without being told.
 *
 * <p>Why that matters is the whole reason this reading exists. A player's walk and view are made on their own
 * machine, so a lock taken on the server's copy of their controller stops <b>nothing</b> — the counter goes
 * up, a script reads {@code Is Move Input Ignored} as true, and the player walks on. Any other body's input is
 * made on the server, where these are the counters that count.
 *
 * @param ignoreMove locks on walking held on the server — Unreal's {@code IgnoreMoveInput}
 * @param ignoreLook locks on the view held on the server — Unreal's {@code IgnoreLookInput}
 */
public record ControllerDebugSnapshot(int ignoreMove, int ignoreLook) {

    public static final StreamCodec<ByteBuf, ControllerDebugSnapshot> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT,
            ControllerDebugSnapshot::ignoreMove,
            ByteBufCodecs.VAR_INT,
            ControllerDebugSnapshot::ignoreLook,
            ControllerDebugSnapshot::new);
}
