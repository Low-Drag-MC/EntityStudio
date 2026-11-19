package com.lowdragmc.entitystudio.runtime.sequence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

/** A sequence read from a file that is not what this version wrote: whatever of it can be played still is. */
class SequenceCodecTest {

    @Test
    void anEmptyFileIsAnEmptySequence() {
        Sequence read = SequenceCodec.read(new CompoundTag());
        assertEquals(0f, read.duration());
        assertEquals(Sequence.DEFAULT_FRAME_RATE, read.frameRate());
        assertTrue(read.bindings().isEmpty());
        assertTrue(read.tracks().isEmpty());
    }

    /** A length that is no number would be a playback that never ends, holding its bodies for good. */
    @Test
    void aLengthThatIsNoNumberIsNoLength() {
        CompoundTag tag = SequenceCodec.write(Sequence.builder().duration(3f).build());
        tag.putFloat("duration", Float.NaN);
        assertEquals(0f, SequenceCodec.read(tag).duration());
        tag.putFloat("duration", Float.POSITIVE_INFINITY);
        assertEquals(0f, SequenceCodec.read(tag).duration());
        tag.putFloat("duration", -2f);
        assertEquals(0f, SequenceCodec.read(tag).duration());

        tag.putFloat("frameRate", Float.NaN);
        assertEquals(Sequence.DEFAULT_FRAME_RATE, SequenceCodec.read(tag).frameRate());
    }

    @Test
    void aTrackOfAKindNobodyRegisteredIsLeftOutAndTheRestKept() {
        Sequence written = Sequence.builder()
                .duration(2f)
                .role("actor", tracks -> tracks.event(1f, "hit", new CompoundTag()))
                .fade(keys -> keys.key(0f, 1f).key(1f, 0f))
                .build();
        CompoundTag tag = SequenceCodec.write(written);
        CompoundTag unknown = new CompoundTag();
        unknown.putString("type", "another_mod:wobble");
        unknown.put("data", new CompoundTag());
        ListTag own = tag.getList("tracks", Tag.TAG_COMPOUND);
        own.add(0, unknown);
        ListTag roles = tag.getList("bindings", Tag.TAG_COMPOUND).getCompound(0).getList("tracks", Tag.TAG_COMPOUND);
        roles.add(unknown.copy());

        Sequence read = SequenceCodec.read(tag);
        assertEquals(written, read);
        assertTrue(read.bindings().get(0).tracks().get(0) instanceof EventTrack);
    }

    @Test
    void aSlotWithNoIdOrAKindNobodyKnowsIsStillASlot() {
        CompoundTag tag = SequenceCodec.write(
                Sequence.builder().duration(1f).role("actor", tracks -> {}).build());
        CompoundTag slot = tag.getList("bindings", Tag.TAG_COMPOUND).getCompound(0);
        slot.remove("id");
        slot.putString("kind", "HOLOGRAM");

        SequenceBinding read = SequenceCodec.read(tag).bindings().get(0);
        assertEquals(SequenceBinding.idOf("actor"), read.id(), "named by its name, as one made in code is");
        assertEquals(SequenceBinding.Kind.ROLE, read.kind());
    }
}
