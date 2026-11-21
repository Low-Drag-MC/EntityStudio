package com.lowdragmc.entitystudio.runtime.sequence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** Which sections have a binding follow, and what its keys are measured from when what it follows is tipped. */
class AttachTrackTest {

    private static AttachTrack.Section follows(Sequence sequence, String binding, float time) {
        return AttachTrack.followedAt(sequence, sequence.binding(binding), time);
    }

    @Test
    void aSectionHasItsBindingFollowWhatItNamesWhileItLasts() {
        Sequence sequence = Sequence.builder()
                .duration(4f)
                .role("actor", tracks -> {})
                .camera("chase", tracks -> tracks.attach(AttachTrack.Section.of(1f, 2f, "actor")))
                .build();
        assertNull(follows(sequence, "chase", 0.5f), "before its section");
        assertEquals(
                sequence.binding("actor").id(), follows(sequence, "chase", 1f).target());
        assertNotNull(follows(sequence, "chase", 2.9f));
        assertNull(follows(sequence, "chase", 3f), "a section ends before its last moment");
        assertNull(follows(sequence, "actor", 2f), "what is followed follows nothing for it");
    }

    /**
     * A section is over at its own end; one that runs to the sequence's end would then be over a moment before the
     * sequence is, and its binding played there — and left there — off what it follows.
     */
    @Test
    void aSectionThatRunsToTheSequencesEndLastsItsLastMoment() {
        Sequence sequence = Sequence.builder()
                .duration(3f)
                .role("actor", tracks -> {})
                .camera("chase", tracks -> tracks.attach(AttachTrack.Section.of(0f, 3f, "actor")))
                .camera("early", tracks -> tracks.attach(AttachTrack.Section.of(0f, 2.9f, "actor")))
                .build();
        assertNotNull(follows(sequence, "chase", 3f), "⭐ at the sequence's last moment");
        assertNull(follows(sequence, "early", 3f), "one that ends before the sequence does is over there");
        assertNull(follows(sequence, "early", 2.9f));
        assertNotNull(follows(sequence, "chase", 5f), "past the end is the end");
    }

    /**
     * A section drawn to the end of the sequence from the second frame of thirty a second: its start and its length
     * sum to a float step short of the sequence's length. It is to the end all the same.
     */
    @Test
    void aSectionWhoseEndIsSummedAFloatStepShortStillRunsToTheEnd() {
        AttachTrack.Section late = AttachTrack.Section.of(2f / 30f, 217f / 30f, "actor");
        assertTrue(late.end() < 7.3f, "what this is about: its end is short of the sequence's, " + late.end());
        Sequence sequence = Sequence.builder()
                .duration(7.3f)
                .role("actor", tracks -> {})
                .camera("late", tracks -> tracks.attach(late))
                .build();
        assertNotNull(follows(sequence, "late", 7.3f), "⭐ on at the sequence's last moment");
    }

    @Test
    void whatIsLookedUpAtTheEndIsLookedUpAHairBeforeIt() {
        Sequence sequence = Sequence.builder().duration(3f).build();
        assertEquals(1.5f, sequence.within(1.5f), "any other moment is itself");
        float last = sequence.within(3f);
        assertTrue(last < 3f && last > 2.9999f, "a hair before: " + last);
        assertEquals(last, sequence.within(7f));
        assertEquals(0f, Sequence.builder().duration(0f).build().within(0f), "nothing is before an empty one");
        // an hour in, a float step is a quarter of a millisecond: still before the end
        float hour = Sequence.within(3600f, 3600f);
        assertTrue(hour < 3600f, "an hour long: " + hour);
    }

    @Test
    void aSectionNamingItselfOrNobodyFollowsNothing() {
        Sequence sequence = Sequence.builder()
                .duration(4f)
                .role("self", tracks -> tracks.attach(AttachTrack.Section.of(0f, 4f, "self")))
                .role("lost", tracks -> tracks.attach(AttachTrack.Section.of(0f, 4f, "not in the sequence")))
                .build();
        assertNull(follows(sequence, "self", 1f));
        assertNull(follows(sequence, "lost", 1f));
    }

    /** A camera is made by each client for itself: it can follow a body, and no body the server moves can follow it. */
    @Test
    void aBodyTheServerMovesDoesNotFollowWhatOnlyClientsHave() {
        Sequence sequence = Sequence.builder()
                .duration(4f)
                .role("actor", tracks -> tracks.attach(AttachTrack.Section.of(0f, 4f, "lens")))
                .camera("lens", tracks -> {})
                .camera("chase", tracks -> tracks.attach(AttachTrack.Section.of(0f, 4f, "lens")))
                .light("fill", tracks -> tracks.attach(AttachTrack.Section.of(0f, 4f, "actor")))
                .build();
        assertNull(follows(sequence, "actor", 1f), "a role after a camera");
        assertNotNull(follows(sequence, "chase", 1f), "a camera after a camera");
        assertNotNull(follows(sequence, "fill", 1f), "a light after a role");
    }

    /**
     * Two that follow each other would each be put from where the other was last, further off every tick. Neither
     * follows while they do; in turn, each does; and a third that follows one of a circle still follows it.
     */
    @Test
    void noneOfACircleFollowsWhileItIsOne() {
        Sequence sequence = Sequence.builder()
                .duration(6f)
                .role("one", tracks -> tracks.attach(AttachTrack.Section.of(0f, 2f, "other")))
                .role(
                        "other",
                        tracks -> tracks.attach(
                                AttachTrack.Section.of(1f, 1f, "one"), AttachTrack.Section.of(3f, 1f, "one")))
                .role("third", tracks -> tracks.attach(AttachTrack.Section.of(0f, 6f, "one")))
                .role("a", tracks -> tracks.attach(AttachTrack.Section.of(0f, 6f, "b")))
                .role("b", tracks -> tracks.attach(AttachTrack.Section.of(0f, 6f, "c")))
                .role("c", tracks -> tracks.attach(AttachTrack.Section.of(0f, 6f, "a")))
                .build();
        assertNotNull(follows(sequence, "one", 0.5f), "only one of them follows yet");
        assertNull(follows(sequence, "one", 1.5f), "each names the other");
        assertNull(follows(sequence, "other", 1.5f));
        assertNotNull(follows(sequence, "other", 3.5f), "in turn, not at once");
        assertNotNull(follows(sequence, "third", 1.5f), "what follows one of a circle is not of it");
        assertNull(follows(sequence, "a", 1f), "a circle of three");
        assertNull(follows(sequence, "b", 1f));
        assertNull(follows(sequence, "c", 1f));
    }

    /**
     * Keys are angles from what they are measured from, whole: a level facing put into a frame that is tipped and
     * rolled, then played back out of it, is the same facing. Adding yaws alone is right only for a frame that is
     * level, as the origin of a sequence is.
     */
    @Test
    void aFacingGoesIntoATippedFrameAndComesBackOutTheSame() {
        SequenceOrigin level = SequenceOrigin.at(new Vec3(3, 64, -2), 40f);
        Quaternionf keyed = Orientation.toQuaternion(30f, 10f, 5f, new Quaternionf());
        Vector3f played = Orientation.yawPitchRollOf(level.toLevel(keyed, new Quaternionf()), new Vector3f());
        assertEquals(70f, played.x, 1e-3f, "on a level frame the yaws add");
        assertEquals(10f, played.y, 1e-3f);
        assertEquals(5f, played.z, 1e-3f);

        SequenceOrigin tipped =
                new SequenceOrigin(new Vec3(3, 64, -2), Orientation.toQuaternion(40f, -20f, 15f, new Quaternionf()));
        Quaternionf wanted = Orientation.toQuaternion(100f, 25f, 0f, new Quaternionf());
        Quaternionf inFrame = tipped.fromLevel(wanted, new Quaternionf());
        Vector3f keys = Orientation.yawPitchRollOf(new Quaternionf(inFrame), new Vector3f());
        // not what adding the yaws would have keyed
        assertEquals(false, Math.abs(keys.x - 60f) < 1f && Math.abs(keys.y - 25f) < 1f && Math.abs(keys.z) < 1f);
        Quaternionf back =
                tipped.toLevel(Orientation.toQuaternion(keys.x, keys.y, keys.z, new Quaternionf()), new Quaternionf());
        Vector3f angles = Orientation.yawPitchRollOf(back, new Vector3f());
        assertEquals(100f, angles.x, 1e-2f);
        assertEquals(25f, angles.y, 1e-2f);
        assertEquals(0f, angles.z, 1e-2f);
    }
}
