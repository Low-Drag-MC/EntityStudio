package com.lowdragmc.entitystudio.client.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Which emitters of a Play Effect or a Timed Photon FX window take the body's pose as the effect starts (doc 95): the
 * list survives the file, and a notify that copies nothing is saved exactly as it was before there was a list.
 */
class PoseCopyNotifyTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    @Test
    void playEffectKeepsItsPoseCopiesThroughTheFile() {
        PlayPhotonFxNotify notify = new PlayPhotonFxNotify("photon:test");
        notify.setPoseCopies(List.of("Frozen pose", "Second ghost"));

        PlayPhotonFxNotify back = new PlayPhotonFxNotify();
        back.load(notify.save());

        assertEquals("photon:test", back.fx());
        assertEquals(List.of("Frozen pose", "Second ghost"), back.poseCopies(), "both, in order");
    }

    @Test
    void timedWindowKeepsItsPoseCopiesThroughTheFile() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setPoseCopies(List.of("Frozen pose"));

        TimedPhotonFxNotify back = new TimedPhotonFxNotify();
        back.load(notify.save());

        assertEquals("photon:test", back.fx());
        assertEquals(List.of("Frozen pose"), back.poseCopies());
    }

    @Test
    void aNotifyThatCopiesNothingWritesWhatItWroteBefore() {
        CompoundTag play = new PlayPhotonFxNotify("photon:test").save();
        CompoundTag timed = new TimedPhotonFxNotify("photon:test").save();
        assertFalse(play.contains(PoseCopyRows.KEY), "no key for an empty list");
        assertFalse(timed.contains(PoseCopyRows.KEY));

        PlayPhotonFxNotify withList = new PlayPhotonFxNotify("photon:test");
        withList.setPoseCopies(List.of("Frozen pose"));
        CompoundTag listed = withList.save();
        assertTrue(listed.contains(PoseCopyRows.KEY), "control: a list does write the key");
        listed.remove(PoseCopyRows.KEY);
        assertEquals(play, listed, "and nothing else differs");
    }

    @Test
    void loadingAFileWithoutTheListClearsIt() {
        PlayPhotonFxNotify play = new PlayPhotonFxNotify("photon:test");
        play.setPoseCopies(List.of("Frozen pose"));
        play.load(new PlayPhotonFxNotify("photon:test").save());
        assertTrue(play.poseCopies().isEmpty(), "an undo back to before the row was added takes it away");

        TimedPhotonFxNotify timed = new TimedPhotonFxNotify("photon:test");
        timed.setPoseCopies(List.of("Frozen pose"));
        timed.load(new TimedPhotonFxNotify("photon:test").save());
        assertTrue(timed.poseCopies().isEmpty());
    }

    @Test
    void theListHandedInIsNotTheListKept() {
        ArrayList<String> rows = new ArrayList<>(List.of("Frozen pose"));
        PlayPhotonFxNotify notify = new PlayPhotonFxNotify("photon:test");
        notify.setPoseCopies(rows);
        rows.add("Late row");
        assertEquals(List.of("Frozen pose"), notify.poseCopies(), "an editor's list changing later does not leak in");
        notify.setPoseCopies(null);
        assertTrue(notify.poseCopies().isEmpty());
    }
}
