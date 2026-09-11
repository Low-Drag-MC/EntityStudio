package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.client.notify.TimedPhotonFxNotify;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageDocument;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The one place the notify's {@code 0..1} and the timeline's seconds agree</b> — what the drive
 * row edits through (doc 27 §10).
 *
 * <p>Every assertion here is about that conversion holding in both directions and under the two
 * things that move it: a key dragged (seconds in, progress out) and the window itself moved or
 * stretched (progress in, seconds out).
 */
class FxDriveChannelTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    private static final float EPS = 1e-4f;

    /** A montage with one Timed Photon FX window at {@code 1..3 s} animating one scalar property. */
    private static final class Fixture {
        final MontageDocument document = MontageDocument.empty("Drive");
        final ClipDocument.NotifyItem item;
        final TimedPhotonFxNotify notify;

        Fixture(ClipCurve authored) {
            notify = new TimedPhotonFxNotify("photon:test");
            notify.setDrives(List.of(new FxPropertyDrive("trail", "config.size", new ClipCurve[]{authored})));
            item = document.addNotify(1f, 0, notify);
            document.setNotifyDuration(item, 2f);
        }

        FxDriveChannel channel() {
            return document.externalChannel("drive:" + item.id() + ":0:0",
                    () -> new FxDriveChannel(document, item.id(), 0, 0, "size"));
        }

        ClipCurve authored() {
            return ((FxPropertyDrive) notify.drives().get(0)).channel(0);
        }

        float authoredAt(float progress) {
            return authored().valueAt(progress);
        }
    }

    private static ClipCurve ramp(float from, float to) {
        return new ClipCurve("", Interpolation.LINEAR, new float[]{0f, 1f}, new float[]{from, to});
    }

    // ---- progress in, seconds out ----

    @Test
    void theWindowsZeroToOneArrivesAsSecondsOnTheTimeline() {
        Fixture f = new Fixture(ramp(0f, 10f));

        FxDriveChannel channel = f.channel();

        assertEquals(2, channel.keyCount());
        assertEquals(1f, channel.key(0).time(), EPS, "progress 0 is where the window opens");
        assertEquals(3f, channel.key(1).time(), EPS, "progress 1 is where it closes");
        assertEquals(0f, channel.key(0).value()[0], EPS);
        assertEquals(10f, channel.key(1).value()[0], EPS);
        assertEquals(Interpolation.LINEAR, channel.interp());
    }

    @Test
    void aCurveOverPartOfTheWindowLandsInThatPartOfIt() {
        Fixture f = new Fixture(new ClipCurve("", Interpolation.STEP,
                new float[]{0.25f, 0.5f}, new float[]{4f, 8f}));

        FxDriveChannel channel = f.channel();

        assertEquals(1.5f, channel.key(0).time(), EPS);
        assertEquals(2f, channel.key(1).time(), EPS);
        assertEquals(Interpolation.STEP, channel.interp(), "and it is still a step channel");
    }

    /**
     * ⚠️ The envelope belongs to the <b>window</b>, so moving the notify carries the keys with it and
     * stretching it stretches them. That is the whole reason the notify stores progress rather than
     * seconds, and it is what a re-read has to deliver.
     */
    @Test
    void movingTheWindowCarriesTheKeysAndStretchingItStretchesThem() {
        Fixture f = new Fixture(ramp(0f, 10f));
        FxDriveChannel channel = f.channel();

        f.document.moveNotify(f.item, 5f);
        channel.sync();

        assertEquals(5f, channel.key(0).time(), EPS);
        assertEquals(7f, channel.key(1).time(), EPS);
        assertEquals(0f, f.authoredAt(0f), EPS, "and the authored curve did not move");
        assertEquals(10f, f.authoredAt(1f), EPS);

        f.document.setNotifyDuration(f.item, 0.5f);
        channel.sync();

        assertEquals(5f, channel.key(0).time(), EPS);
        assertEquals(5.5f, channel.key(1).time(), EPS);
    }

    /** A notify rebuilt under the row — an undo of the notify list — is picked up by identity. */
    @Test
    void aCurveReplacedUnderTheRowIsReadAgain() {
        Fixture f = new Fixture(ramp(0f, 10f));
        FxDriveChannel channel = f.channel();

        f.notify.setDrives(List.of(new FxPropertyDrive("trail", "config.size",
                new ClipCurve[]{new ClipCurve("", Interpolation.LINEAR,
                        new float[]{0f, 0.5f, 1f}, new float[]{1f, 2f, 3f})})));
        channel.sync();

        assertEquals(3, channel.keyCount(), "nothing polled a version: the curve object is the stamp");
        assertEquals(2f, channel.key(1).value()[0], EPS);
        assertEquals(2f, channel.key(1).time(), EPS);
    }

    // ---- seconds in, progress out ----

    @Test
    void aDraggedKeyIsWrittenBackAsProgress() {
        Fixture f = new Fixture(ramp(0f, 10f));
        FxDriveChannel channel = f.channel();
        ClipCurve before = f.authored();

        f.document.moveKey(channel, channel.key(0), 2f);

        assertNotSame(before, f.authored(), "the notify holds a new curve, so the preview reads the edit");
        assertEquals(0f, f.authoredAt(0.4f), EPS, "the key sits at progress 0.5, holding 0 before it");
        assertEquals(5f, f.authoredAt(0.75f), EPS);
        assertEquals(10f, f.authoredAt(1f), EPS);
    }

    @Test
    void anEditedValueIsWrittenBackAtOnce() {
        Fixture f = new Fixture(ramp(0f, 10f));
        FxDriveChannel channel = f.channel();

        f.document.setKeyValue(channel, channel.key(1), 0, -4f);

        assertEquals(-4f, f.authoredAt(1f), EPS);
    }

    @Test
    void anInsertedKeyIsWrittenBackAndADeletedOneToo() {
        Fixture f = new Fixture(ramp(0f, 10f));
        FxDriveChannel channel = f.channel();

        f.document.insertKey(channel, 2f, new float[]{7f});

        assertEquals(3, channel.keyCount());
        assertEquals(7f, f.authoredAt(0.5f), EPS);

        f.document.removeKey(channel, channel.key(1));

        assertEquals(5f, f.authoredAt(0.5f), EPS, "back to the ramp");
    }

    /**
     * ⚠️ A key outside the window is not a key that fires late, it is a key with nowhere to go: the
     * curve is sampled over the window's {@code 0..1} and nothing else.
     *
     * <p>A <b>drag</b> is clamped — a key that exists, pushed against the edge — and an
     * <b>insert</b> is refused. Clamping an insert would land it on the boundary key and overwrite
     * the value the author put there, which is what a double-click in the graph left of the window,
     * or a paste with the playhead outside it, would otherwise do.
     */
    @Test
    void aKeyCannotBeDraggedOutOfTheWindowNorInsertedOutsideIt() {
        Fixture f = new Fixture(ramp(0f, 10f));
        FxDriveChannel channel = f.channel();

        f.document.moveKey(channel, channel.key(0), -5f);
        assertEquals(1f, channel.key(0).time(), EPS, "clamped to where the window opens");

        assertNull(f.document.insertKey(channel, 99f, new float[]{3f}), "nowhere to put it");
        assertEquals(2, channel.keyCount());
        assertEquals(10f, f.authoredAt(1f), EPS, "and the key at the far end still holds its own value");

        assertNull(f.document.insertKey(channel, -3f, new float[]{3f}), "nor before the window opens");
        assertEquals(2, channel.keyCount());
        assertEquals(0f, f.authoredAt(0f), EPS);
    }

    /**
     * ⚠️ A property animation always holds a value. An empty channel has nothing to write every tick
     * and a {@link ClipCurve} cannot be built without a key, so the last removal is refused rather
     * than leaving a row that looks deletable and an exception at the next save.
     */
    @Test
    void theLastKeyOfAChannelCannotBeRemoved() {
        Fixture f = new Fixture(ramp(0f, 10f));
        FxDriveChannel channel = f.channel();

        assertTrue(f.document.removeKey(channel, channel.key(1)));
        assertFalse(f.document.removeKey(channel, channel.key(0)));
        assertEquals(1, channel.keyCount());
        assertEquals(0f, f.authoredAt(0.5f), EPS, "and what is left is what it holds across the window");
    }

    /** A tangent is a slope, so it converts with the axis it is a slope along. */
    @Test
    void tangentsConvertWithTheTimeAxis() {
        Fixture f = new Fixture(new ClipCurve("", Interpolation.CUBIC,
                new float[]{0f, 1f}, new float[]{0f, 0f, 4f, 4f, 10f, 4f}));
        FxDriveChannel channel = f.channel();

        // 4 per progress over a two-second window is 2 per second
        assertEquals(2f, channel.key(0).outTangent()[0], EPS);
        assertEquals(2f, channel.key(1).inTangent()[0], EPS);

        f.document.setKeyTangent(channel.key(0), false, 0, 3f);

        assertEquals(Interpolation.CUBIC, f.authored().interp());
        assertEquals(6f, f.authored().copyValues()[2], EPS, "and 3 per second is 6 per progress");
    }

    // ---- identity ----

    /**
     * ⚠️ The same channel object across rebuilds. The timeline's rows are value objects made fresh on
     * every rebuild, but the undo stack holds {@code Map<KeyChannel, snapshot>} — a row that handed
     * out a new channel each time would undo into an orphan.
     */
    @Test
    void theChannelIsTheSameObjectEveryTimeTheRowAsksForIt() {
        Fixture f = new Fixture(ramp(0f, 10f));

        assertSame(f.channel(), f.channel());
    }

    /**
     * ⚠️ A channel that outlives the animation it was made for must not write into whatever lands
     * on its index. Channels are kept across rebuilds, so this is the normal case: remove one of two
     * property animations, add another, and the next edit anywhere would otherwise put the removed
     * one's keys into the new one.
     */
    @Test
    void aChannelDoesNotWriteOverACurveThatIsNotTheOneItRead() {
        Fixture f = new Fixture(ramp(0f, 10f));
        FxDriveChannel channel = f.channel();
        f.document.setKeyValue(channel, channel.key(1), 0, 7f);
        assertEquals(7f, f.authoredAt(1f), EPS);

        // something else replaces the curve under it — an undo, or a row that was re-bound
        f.notify.setDrives(List.of(new FxPropertyDrive("trail", "config.size",
                new ClipCurve[]{ramp(100f, 200f)})));
        f.document.setKeyValue(channel, channel.key(0), 0, -1f);

        assertEquals(100f, f.authoredAt(0f), EPS, "the newcomer is left alone");
        assertEquals(200f, f.authoredAt(1f), EPS);

        channel.sync();
        f.document.setKeyValue(channel, channel.key(0), 0, -1f);
        assertEquals(-1f, f.authoredAt(0f), EPS, "and once it has read it, it writes to it again");
    }

    /** A channel whose notify has gone writes nowhere, and picks it up again if it comes back. */
    @Test
    void aChannelWhoseNotifyWasDeletedWritesNowhere() {
        Fixture f = new Fixture(ramp(0f, 10f));
        FxDriveChannel channel = f.channel();
        f.document.removeNotify(f.item);

        f.document.setKeyValue(channel, channel.key(0), 0, 5f);   // must not throw

        assertEquals(0f, f.authoredAt(0f), EPS, "the orphaned notify kept what it had");
    }

    /** A transform property is three of these, one per channel, and each is its own curve. */
    @Test
    void aVectorPropertyIsOneChannelPerComponent() {
        MontageDocument document = MontageDocument.empty("Drive");
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setDrives(List.of(new FxPropertyDrive("trail", FxProperties.POSITION,
                new ClipCurve[]{ramp(0f, 1f), ramp(0f, 2f), ramp(0f, 3f)})));
        ClipDocument.NotifyItem item = document.addNotify(0f, 0, notify);
        document.setNotifyDuration(item, 1f);

        FxDriveChannel y = document.externalChannel("y",
                () -> new FxDriveChannel(document, item.id(), 0, 1, "position.y"));
        document.setKeyValue(y, y.key(1), 0, 9f);

        FxPropertyDrive drive = (FxPropertyDrive) notify.drives().get(0);
        assertEquals(1f, drive.channel(0).valueAt(1f), EPS, "x untouched");
        assertEquals(9f, drive.channel(1).valueAt(1f), EPS);
        assertEquals(3f, drive.channel(2).valueAt(1f), EPS, "z untouched");
    }
}
