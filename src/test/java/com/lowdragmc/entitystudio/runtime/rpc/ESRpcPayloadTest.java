package com.lowdragmc.entitystudio.runtime.rpc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

/**
 * {@link ESRpcPayload} on the wire (doc 94, gap 15): the calls a client made in one go arrive as they were sent, in
 * order, and a payload no client of ours would send — no calls, too many, too large together — is refused as it is
 * read.
 */
class ESRpcPayloadTest {

    private static RegistryFriendlyByteBuf buffer() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
    }

    private static ESRpcPayload roundTrip(ESRpcPayload payload) {
        RegistryFriendlyByteBuf buf = buffer();
        ESRpcPayload.STREAM_CODEC.encode(buf, payload);
        return ESRpcPayload.STREAM_CODEC.decode(buf);
    }

    @Test
    void theCallsOfOneGoArriveInOrder() {
        List<byte[]> sent = List.of(new byte[] {1, 2, 3}, new byte[0], new byte[] {9});
        ESRpcPayload read = roundTrip(new ESRpcPayload(sent));
        assertEquals(sent.size(), read.messages().size());
        for (int i = 0; i < sent.size(); i++) {
            assertArrayEquals(sent.get(i), read.messages().get(i), "call " + i);
        }
    }

    @Test
    void oneCallIsAPayloadOfOne() {
        ESRpcPayload read = roundTrip(new ESRpcPayload(new byte[] {4, 5}));
        assertEquals(1, read.messages().size());
        assertArrayEquals(new byte[] {4, 5}, read.messages().getFirst());
    }

    @Test
    void theMostCallsAndBytesOneMayCarryAreRead() {
        List<byte[]> sent = new ArrayList<>();
        for (int i = 0; i < ESRpcPayload.MAX_CALLS; i++) {
            sent.add(new byte[ESRpcPayload.MAX_MESSAGE / ESRpcPayload.MAX_CALLS]);
        }
        assertEquals(
                ESRpcPayload.MAX_CALLS,
                roundTrip(new ESRpcPayload(sent)).messages().size());
    }

    @Test
    void aPayloadNoClientSendsIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> roundTrip(new ESRpcPayload(List.of())));
        List<byte[]> tooMany = new ArrayList<>();
        for (int i = 0; i <= ESRpcPayload.MAX_CALLS; i++) {
            tooMany.add(new byte[] {1});
        }
        assertThrows(IllegalArgumentException.class, () -> roundTrip(new ESRpcPayload(tooMany)));
        List<byte[]> tooLarge = List.of(new byte[ESRpcPayload.MAX_MESSAGE], new byte[1]);
        assertThrows(IllegalArgumentException.class, () -> roundTrip(new ESRpcPayload(tooLarge)));
    }
}
