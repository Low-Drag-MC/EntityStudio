package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A correction has to arrive as the state the authority was actually in.
 *
 * <p>The interesting cases are the absences. A block the sender never allocated, a block the
 * receiver has but the sender does not — both are silent when got wrong, and both change what the
 * replay after the correction computes.
 */
class MoveStateCodecTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    private static MoveState walking() {
        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        state.velocity.set(1.5f, -0.25f, 3.75f);
        // non-zero on purpose: every field here has to be one a missing line in the codec would
        // change, and a facing of zero round-trips perfectly through a codec that never wrote it
        state.yaw = -117.5f;
        state.pitch = 12.25f;
        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);
        legs.grounded = true;
        legs.groundNormal.set(0f, 1f, 0f);
        legs.jumpCount = 2;
        legs.airTicks = 7;
        legs.jumpWasHeld = true;
        return state;
    }

    @Test
    void aStateSurvivesTheRoundTripExactly() {
        MoveState sent = walking();
        CompoundTag tag = MoveStateCodec.write(sent, ESRegistries.lookup());

        MoveState received = new MoveState();
        MoveStateCodec.read(tag, received, ESRegistries.lookup());

        assertTrue(received.matches(sent), "a correction must arrive as the state that was sent");
        assertEquals(MovementModes.WALKING, received.modeId);
        assertEquals(2, received.block(CharacterMoveBlock.TYPE).jumpCount);
    }

    /**
     * The blocks travel under their <b>id</b>.
     *
     * <p>Asserted on the tag rather than on the round trip, because a positional encoding round-trips
     * perfectly against itself — it only fails between two installations whose mods registered in a
     * different order, which no test on one machine can reproduce.
     */
    @Test
    void blocksAreKeyedByIdNotByPosition() {
        CompoundTag tag = MoveStateCodec.write(walking(), ESRegistries.lookup());
        CompoundTag blocks = tag.getCompound("blocks");
        assertTrue(blocks.contains(CharacterMoveBlock.TYPE.id()),
                "expected the block under \"" + CharacterMoveBlock.TYPE.id() + "\", got " + blocks);
        assertFalse(blocks.contains(String.valueOf(CharacterMoveBlock.TYPE.index())),
                "a registration index must never be what a block is addressed by");
    }

    /** A mover that never needed a block sends nothing for it — absence is the message. */
    @Test
    void aBlockNobodyAllocatedIsNotSent() {
        MoveState bare = new MoveState();
        bare.modeId = "test:hover";
        CompoundTag tag = MoveStateCodec.write(bare, ESRegistries.lookup());
        assertFalse(tag.contains("blocks"), "nothing was allocated, so nothing should travel");

        MoveState received = new MoveState();
        MoveStateCodec.read(tag, received, ESRegistries.lookup());
        assertNull(received.peek(CharacterMoveBlock.TYPE));
    }

    /**
     * <b>A block the sender does not have clears the one the receiver does.</b>
     *
     * <p>The case that matters and the one that is easy to get wrong: leaving the receiver's own
     * block standing reconstructs a state the authority was never in — legs still grounded, a jump
     * budget still spent — and the replay from that state diverges immediately. Every other
     * assertion here would still pass.
     */
    @Test
    void aBlockTheSenderLacksIsClearedNotKept() {
        MoveState bare = new MoveState();
        bare.modeId = "test:hover";

        MoveState received = walking();
        assertTrue(received.block(CharacterMoveBlock.TYPE).grounded, "set up grounded");

        MoveStateCodec.read(MoveStateCodec.write(bare, ESRegistries.lookup()), received,
                ESRegistries.lookup());

        CharacterMoveBlock legs = received.peek(CharacterMoveBlock.TYPE);
        assertTrue(legs == null || !legs.grounded, "the receiver kept a state the sender never had");
        assertTrue(legs == null || legs.jumpCount == 0);
    }
}
