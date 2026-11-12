package com.lowdragmc.entitystudio.client.notify;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * What a {@link TimedPhotonFxNotify} animates on its FX: the list of {@link FxPropertyDrive}s, where
 * the window's progress comes from, and that both survive the file.
 *
 * <p>This is where Unreal's {@code TimedNiagaraEffectAdvanced} half used to be tested — a progress
 * float and named pose curves pushed into Niagara user parameters. Neither exists any more; see
 * {@link FxPropertyDrive} for what took their place and why.
 */
class TimedPhotonFxDrivesTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    private static ClipCurve ramp(float from, float to) {
        return new ClipCurve("", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {from, to});
    }

    @Test
    void progressRunsOverTheWindowAndIsClamped() {
        assertEquals(0.25f, TimedPhotonFxNotify.progressAt(0.25f, 1f), 1e-6f);
        assertEquals(0.5f, TimedPhotonFxNotify.progressAt(1f, 2f), 1e-6f, "half a second of a two-second window");
        assertEquals(1f, TimedPhotonFxNotify.progressAt(3f, 1f), 1e-6f, "past the end is the end");
        assertEquals(0f, TimedPhotonFxNotify.progressAt(-1f, 1f), 1e-6f);
        assertEquals(
                1f,
                TimedPhotonFxNotify.progressAt(0.1f, 0f),
                1e-6f,
                "a window of no length is over at once, not a division by zero");
    }

    @Test
    void everyDriveIsPushedAtTheWindowsProgress() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setDrives(List.of(
                new FxPropertyDrive("trail", "config.size", new ClipCurve[] {ramp(1f, 3f)}),
                new FxPropertyDrive(
                        "trail", FxProperties.POSITION, new ClipCurve[] {ramp(0f, 10f), ramp(0f, 20f), ramp(0f, 30f)
                        })));
        RecordingFx fx = new RecordingFx();

        notify.pushDrives(fx, 0.5f);

        assertEquals(2f, fx.value("trail", "config.size"), 1e-5f);
        assertArrayEquals(new float[] {5f, 10f, 15f}, fx.values("trail", FxProperties.POSITION), 1e-5f);
    }

    /**
     * ⚠️ One scratch array serves every drive of the window, and a narrow drive leaves the cells past
     * its own channels holding the <b>previous</b> drive's values. What each drive writes is its own
     * channels and no more.
     */
    @Test
    void aNarrowDriveAfterAWideOneDoesNotInheritItsChannels() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setDrives(List.of(
                new FxPropertyDrive(
                        "trail", FxProperties.SCALE, new ClipCurve[] {ramp(7f, 7f), ramp(8f, 8f), ramp(9f, 9f)}),
                new FxPropertyDrive("trail", "config.size", new ClipCurve[] {ramp(1f, 1f)})));
        RecordingFx fx = new RecordingFx();

        notify.pushDrives(fx, 1f);

        assertEquals(1, fx.channels("trail", "config.size"));
        assertEquals(1f, fx.value("trail", "config.size"), 1e-5f);
        assertArrayEquals(new float[] {7f, 8f, 9f}, fx.values("trail", FxProperties.SCALE), 1e-5f);
    }

    /**
     * The sampling room grows for a drive wider than a vector, rather than truncating it.
     *
     * <p>⚠️ A <b>colour</b> is the wide one in practice — four cells, five for an HDR one — and it is
     * the reason this is not a fixed three. It cannot be built here: a colour animation holds a
     * Photon function, whose static initialiser wants a Minecraft registry
     * ({@code FxColorDrive}). What a width of five does to the scratch is the same either way.
     */
    @Test
    void aDriveWiderThanAVectorIsPushedWhole() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setDrives(List.of(new FxPropertyDrive("trail", "config.wide", new ClipCurve[] {
            ramp(0f, 1f), ramp(0.25f, 0.25f), ramp(0.5f, 0.5f), ramp(1f, 1f), ramp(1f, 3f)
        })));
        RecordingFx fx = new RecordingFx();

        notify.pushDrives(fx, 0.5f);

        assertEquals(5, fx.channels("trail", "config.wide"));
        assertArrayEquals(new float[] {0.5f, 0.25f, 0.5f, 1f, 2f}, fx.values("trail", "config.wide"), 1e-5f);
    }

    @Test
    void aWindowThatAnimatesNothingTouchesNothing() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        RecordingFx fx = new RecordingFx();

        notify.pushDrives(fx, 0.5f);

        assertTrue(notify.drives().isEmpty(), "a plain Timed Photon FX animates nothing");
        assertTrue(fx.written.isEmpty());
    }

    /**
     * An FX that has no such object says no to <b>that</b> drive, and the window carries on with the
     * rest of them.
     *
     * <p>⚠️ "Nothing was written" would be the test double's own doing — it refuses before it
     * records. What is production behaviour, and what this asserts, is that the loop does not stop at
     * the refusal: an author who renames one object in an FX keeps the other rows.
     */
    @Test
    void aDriveTheFxCannotAnswerForDoesNotStopTheRest() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setDrives(List.of(
                new FxPropertyDrive("gone", "config.size", new ClipCurve[] {ramp(1f, 2f)}),
                new FxPropertyDrive("trail", "config.size", new ClipCurve[] {ramp(4f, 4f)})));
        RecordingFx fx = new RecordingFx();
        fx.refuses = "gone";

        notify.pushDrives(fx, 1f);

        assertFalse(fx.wrote("gone", "config.size"), "the FX has no such object");
        assertEquals(4f, fx.value("trail", "config.size"), 1e-5f, "and the row after it still landed");
    }

    @Test
    void oneRowCanBeReplacedWithoutDisturbingTheRest() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setDrives(List.of(
                new FxPropertyDrive("a", "config.size", new ClipCurve[] {ramp(1f, 1f)}),
                new FxPropertyDrive("b", "config.size", new ClipCurve[] {ramp(2f, 2f)})));

        notify.setDrive(1, new FxPropertyDrive("c", "config.rate", new ClipCurve[] {ramp(3f, 3f)}));

        assertEquals("a", notify.drives().get(0).object());
        assertEquals("c", notify.drives().get(1).object());
        assertEquals("config.rate", notify.drives().get(1).property());

        notify.setDrive(7, new FxPropertyDrive("z", "config.size", new ClipCurve[] {ramp(9f, 9f)}));
        notify.setDrive(-1, new FxPropertyDrive("z", "config.size", new ClipCurve[] {ramp(9f, 9f)}));
        assertEquals(2, notify.drives().size(), "a row that is not there is not added");
    }

    @Test
    void theDrivesSurviveTheFile() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setDrives(List.of(
                new FxPropertyDrive("trail", "config.size", new ClipCurve[] {ramp(1f, 3f)}),
                new FxPropertyDrive(
                        "sparks", FxProperties.ROTATION, new ClipCurve[] {ramp(0f, 90f), ramp(0f, 0f), ramp(0f, 0f)})));
        CompoundTag tag = notify.save();

        TimedPhotonFxNotify back = new TimedPhotonFxNotify();
        back.load(tag);

        assertEquals("photon:test", back.fx());
        assertEquals(2, back.drives().size());
        RecordingFx fx = new RecordingFx();
        back.pushDrives(fx, 1f);
        assertEquals(3f, fx.value("trail", "config.size"), 1e-5f);
        assertArrayEquals(new float[] {90f, 0f, 0f}, fx.values("sparks", FxProperties.ROTATION), 1e-5f);
    }

    /**
     * A notify that animates nothing writes no key for it, so every clip saved before drives existed
     * loads unchanged — and one loaded twice does not accumulate rows.
     */
    @Test
    void aNotifyThatAnimatesNothingWritesNoKeyForIt() {
        assertFalse(new TimedPhotonFxNotify("photon:test").save().contains("drives"));

        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setDrives(List.of(new FxPropertyDrive("trail", "config.size", new ClipCurve[] {ramp(1f, 3f)})));
        CompoundTag tag = notify.save();
        notify.load(tag);
        notify.load(tag);
        assertEquals(1, notify.drives().size());

        notify.load(new TimedPhotonFxNotify("photon:test").save());
        assertTrue(notify.drives().isEmpty(), "loading a notify with none clears what was there");
    }

    // ---- Attached: a number over the window rather than a flag ----

    /**
     * A fresh notify follows the bone for the whole window, as a Timed Effect always has — and holds
     * no Photon object at all while it says so.
     *
     * <p>⚠️ That is the only half of this field a headless test can reach. Photon's
     * {@code NumberFunction} builds a codec from a Minecraft registry in its static initialiser, so
     * constructing a constant or a curve here throws before the assertion runs; what an author writes
     * into the field is not covered by any automated test.
     */
    @Test
    void attachedIsOneAcrossTheWindowByDefault() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");

        assertTrue(notify.attached());
        assertEquals(1f, notify.attachAt(0f), 1e-4f);
        assertEquals(1f, notify.attachAt(0.5f), 1e-4f);
        assertEquals(1f, notify.attachAt(1f), 1e-4f);
        assertEquals(1f, notify.attachAt(-1f), 1e-4f);
        assertEquals(1f, notify.attachAt(2f), 1e-4f);
    }

    /** And a notify with nothing authored writes no Attached at all — the file is as it was. */
    @Test
    void aNotifyThatFollowsTheBoneWritesNothingForIt() {
        assertFalse(new TimedPhotonFxNotify("photon:test").save().contains("attach"));
    }
}
