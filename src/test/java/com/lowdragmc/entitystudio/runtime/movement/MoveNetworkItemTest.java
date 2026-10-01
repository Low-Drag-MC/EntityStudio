package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * <b>What an authority's schedule carries to the client driving the body</b> — the one movement
 * message with an effect or a move in it, and it runs server to client.
 */
class MoveNetworkItemTest {

    /** ⭐ Both kinds, with their contents, survive the trip. */
    @Test
    void anEffectAndAMoveCrossTheWire() {
        ESStateBytes bytes = new ESStateBytes(64);
        MoveNetwork.writeItem(bytes, TeleportEffect.to(1, 2, 3), null);
        MoveNetwork.writeItem(bytes, null,
                LinearVelocityMove.push(new Vector3f(0f, 0f, 5f), 0.5f, MoveMixMode.OVERRIDE_VELOCITY));

        ESStateBytes in = ESStateBytes.reading(bytes.toByteArray());
        TeleportEffect teleport = assertInstanceOf(TeleportEffect.class, MoveNetwork.readItem(in));
        assertEquals(2.0, teleport.targetLocation.y, 1e-9);
        LinearVelocityMove move = assertInstanceOf(LinearVelocityMove.class, MoveNetwork.readItem(in));
        assertEquals(0.5f, move.duration, 1e-6f);
    }

    /** An item of a kind this build lacks reads as nothing, and the rest of the stream survives. */
    @Test
    void anUnknownKindIsSkipped() {
        ESStateBytes bytes = new ESStateBytes(32);
        bytes.varInt(0);          // an effect
        bytes.varInt(9999);       // of no kind this build has
        byte[] body = {1, 2, 3};
        bytes.bytes(body, 0, body.length);
        bytes.varInt(42);         // what follows

        ESStateBytes in = ESStateBytes.reading(bytes.toByteArray());
        assertNull(MoveNetwork.readItem(in));
        assertEquals(42, in.varInt());
    }
}
