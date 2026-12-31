package com.lowdragmc.entitystudio.runtime.sequence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.lowdragmc.entitystudio.dev.SequenceDemo;
import io.netty.buffer.Unpooled;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/**
 * Playback payloads written and read back. Single player hands a packet across as the object it is, so a field read
 * out of order would otherwise only show on a dedicated server.
 */
class SequencePayloadsTest {

    private static <T> T sent(StreamCodec<FriendlyByteBuf, T> codec, T payload) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        codec.encode(buffer, payload);
        T read = codec.decode(buffer);
        assertEquals(0, buffer.readableBytes(), "everything written is read");
        return read;
    }

    @Test
    void aPlaybackBeginningIsReadAsItWasWritten() {
        CompoundTag inline = SequenceCodec.write(SequenceDemo.build("estest:lunge", "estest:fall"));
        SequencePayloads.Start whole = new SequencePayloads.Start(
                7,
                6,
                true,
                "",
                inline,
                new Vec3(1.5, 64, -3.25),
                new Quaternionf().rotationY(1.2f),
                0.75f,
                1.5f,
                true,
                false,
                0.4f,
                3,
                5,
                List.of(
                        new SequencePayloads.Bound(SequenceBinding.idOf("attacker"), 41),
                        new SequencePayloads.Bound(SequenceBinding.idOf("victim"), 42)),
                // the victim measured from where it stood (doc 69 §34)
                List.of(new SequencePayloads.Origin(
                        SequenceBinding.idOf("victim"), new Vec3(4.5, 64, 2.5), new Quaternionf().rotationY(-0.7f))));
        assertEquals(whole, sent(SequencePayloads.Start.STREAM_CODEC, whole));

        SequencePayloads.Start named = new SequencePayloads.Start(
                8,
                SequencePayloads.Start.NONE,
                false,
                "es:finisher",
                null,
                Vec3.ZERO,
                new Quaternionf(),
                0f,
                1f,
                false,
                true,
                0f,
                0,
                8,
                List.of(),
                List.of());
        assertEquals(named, sent(SequencePayloads.Start.STREAM_CODEC, named));
    }

    @Test
    void whereAPlaybackIsAndThatItIsOverAreReadAsWritten() {
        SequencePayloads.State state = new SequencePayloads.State(7, 2.5f, 0.5f, true, 4);
        assertEquals(state, sent(SequencePayloads.State.STREAM_CODEC, state));

        SequencePayloads.Stop playedOut = new SequencePayloads.Stop(7, true);
        assertEquals(playedOut, sent(SequencePayloads.Stop.STREAM_CODEC, playedOut));
        SequencePayloads.Stop stopped = new SequencePayloads.Stop(7, false);
        assertEquals(stopped, sent(SequencePayloads.Stop.STREAM_CODEC, stopped));
    }

    @Test
    void aClientsClaimOnAnAnimationIsReadAsWritten() {
        SequencePayloads.Claim claim =
                new SequencePayloads.Claim(7, SequenceBinding.idOf("attacker"), 1, 2, 40_000, 0.35f);
        assertEquals(claim, sent(SequencePayloads.Claim.STREAM_CODEC, claim));
    }

    @Test
    void aBodyMadeOrTakenAwayWhilePlayingIsReadAsWritten() {
        SequencePayloads.Rebind made = new SequencePayloads.Rebind(7, SequenceBinding.idOf("prop"), 314);
        assertEquals(made, sent(SequencePayloads.Rebind.STREAM_CODEC, made));
        SequencePayloads.Rebind gone = new SequencePayloads.Rebind(7, SequenceBinding.idOf("prop"), -1);
        assertEquals(gone, sent(SequencePayloads.Rebind.STREAM_CODEC, gone));
    }

    @Test
    void anEditorsPreviewIsAskedForAndAnsweredAsWritten() {
        Map<UUID, UUID> cast = new HashMap<>();
        cast.put(SequenceBinding.idOf("victim"), UUID.randomUUID());
        CompoundTag sequence = SequenceCodec.write(SequenceDemo.build("estest:lunge", "estest:fall"));
        SequencePreviews.Show show = new SequencePreviews.Show(5, sequence, 1.25f, true, cast, null, null);
        assertEquals(show, sent(SequencePreviews.Show.STREAM_CODEC, show));
        // laid out at a place of the editor's choosing, which is sent only when there is one
        SequencePreviews.Show placed = new SequencePreviews.Show(
                6,
                sequence,
                0f,
                false,
                cast,
                new SequencePreviews.Placed(new Vec3(-12.5, 70.25, 3000.125), 135f),
                null);
        assertEquals(placed, sent(SequencePreviews.Show.STREAM_CODEC, placed));
        // or on an object of the scene it is previewed in
        SequencePreviews.Show onAnObject =
                new SequencePreviews.Show(7, sequence, 0f, false, cast, null, UUID.randomUUID());
        assertEquals(onAnObject, sent(SequencePreviews.Show.STREAM_CODEC, onAnObject));
        SequencePreviews.StillObjects still =
                new SequencePreviews.StillObjects(Set.of(UUID.randomUUID(), UUID.randomUUID()));
        assertEquals(still, sent(SequencePreviews.StillObjects.STREAM_CODEC, still));

        SequencePreviews.Steer steer = new SequencePreviews.Steer(0.5f, false, false);
        assertEquals(steer, sent(SequencePreviews.Steer.STREAM_CODEC, steer));
        SequencePreviews.Steer jumped = new SequencePreviews.Steer(1.5f, true, true);
        assertEquals(jumped, sent(SequencePreviews.Steer.STREAM_CODEC, jumped));

        SequencePreviews.Showing showing =
                new SequencePreviews.Showing(5, 12, Set.of(SequenceBinding.idOf("victim")), Set.of(3, 99));
        assertEquals(showing, sent(SequencePreviews.Showing.STREAM_CODEC, showing));
    }

    /** What a client sends is not trusted to be a size a server can afford to read. */
    @Test
    void aPreviewAskedForWithMoreBodiesCastThanAnySequenceHasIsRefused() {
        Map<UUID, UUID> cast = new HashMap<>();
        for (int i = 0; i < 257; i++) {
            cast.put(UUID.randomUUID(), UUID.randomUUID());
        }
        SequencePreviews.Show show = new SequencePreviews.Show(1, new CompoundTag(), 0f, false, cast, null, null);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        SequencePreviews.Show.STREAM_CODEC.encode(buffer, show);
        assertThrows(RuntimeException.class, () -> SequencePreviews.Show.STREAM_CODEC.decode(buffer));
    }
}
