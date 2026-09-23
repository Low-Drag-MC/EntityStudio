package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** <b>What a request schedules</b>, as it crosses the wire. */
class ScheduledIntentBlockTest {

    /** ⭐ Both kinds, with their delays and their contents, survive the trip. */
    @Test
    void itCrossesTheWire() {
        ScheduledIntentBlock sent = new ScheduledIntentBlock();
        sent.add(6, TeleportEffect.to(1, 2, 3));
        sent.add(4, LinearVelocityMove.push(new Vector3f(0f, 0f, 5f), 0.5f, MoveMixMode.OVERRIDE_VELOCITY));

        ESStateBytes bytes = new ESStateBytes(64);
        ScheduledIntentBlock.SCHEMA.write(sent, -1L, bytes);
        ScheduledIntentBlock received = new ScheduledIntentBlock();
        ScheduledIntentBlock.SCHEMA.read(received, -1L, ESStateBytes.reading(bytes.toByteArray()));

        assertEquals(2, received.entries().size());
        assertEquals(6, received.entries().get(0).delay());
        TeleportEffect teleport = assertInstanceOf(TeleportEffect.class, received.entries().get(0).effect());
        assertEquals(2.0, teleport.y, 1e-9);
        assertEquals(4, received.entries().get(1).delay());
        LinearVelocityMove move = assertInstanceOf(LinearVelocityMove.class, received.entries().get(1).move());
        assertEquals(0.5f, move.duration, 1e-6f);
    }

    /** A copy is deep: a replayed request must not share objects with the one it copied. */
    @Test
    void aCopyIsItsOwn() {
        ScheduledIntentBlock original = new ScheduledIntentBlock();
        original.add(3, TeleportEffect.to(1, 2, 3));
        ScheduledIntentBlock copy = new ScheduledIntentBlock();
        copy.copyFrom(original);

        assertNotSame(original.entries().get(0).effect(), copy.entries().get(0).effect());
        assertEquals(3, copy.entries().get(0).delay());
    }

    /** It is read off a packet, so it is bounded. */
    @Test
    void itIsBounded() {
        ScheduledIntentBlock block = new ScheduledIntentBlock();
        for (int i = 0; i < ScheduledIntentBlock.MAX_ENTRIES; i++) {
            assertTrue(block.add(1, TeleportEffect.to(i, 0, 0)));
        }
        assertFalse(block.add(1, TeleportEffect.to(0, 0, 0)));
    }

    /** A delay off a client's packet is capped, so the frame it names cannot overflow. */
    @Test
    void aHostileDelayIsCapped() {
        ScheduledIntentBlock block = new ScheduledIntentBlock();
        block.add(Integer.MAX_VALUE, TeleportEffect.to(0, 0, 0));
        block.sanitise();
        assertEquals(ScheduledIntentBlock.MAX_DELAY, block.entries().get(0).delay());
    }

    /** The soonest is the next frame: a delay under one is one. */
    @Test
    void theSoonestIsTheNextFrame() {
        ScheduledIntentBlock block = new ScheduledIntentBlock();
        block.add(0, TeleportEffect.to(0, 0, 0));
        assertEquals(1, block.entries().get(0).delay());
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
        assertNull(ScheduledIntentBlock.readItem(in));
        assertEquals(42, in.varInt());
    }
}
