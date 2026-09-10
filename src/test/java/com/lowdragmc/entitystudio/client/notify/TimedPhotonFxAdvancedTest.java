package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.CurveReader;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The advanced half of {@link TimedPhotonFxNotify}: the window's progress and the pose's curves
 * reach the FX's slots the way Unreal's {@code TimedNiagaraEffectAdvanced} pushes them into Niagara
 * user parameters — and the settings survive the file.
 */
class TimedPhotonFxAdvancedTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    /** A playback that remembers what was written where. */
    private static final class Recording implements FxHandle {
        final Map<String, Object> written = new LinkedHashMap<>();
        float rate = 1f;

        @Override public boolean isAlive() { return true; }
        @Override public void stop(boolean force) { }
        @Override public void restart() { }
        @Override public void setPlayRate(float rate) { this.rate = rate; }
        @Override public float playRate() { return rate; }
        @Override public boolean set(String object, String path, Object value) {
            written.put(object + "/" + path, value);
            return true;
        }
        @Override public boolean clear(String object, String path) { return written.remove(object + "/" + path) != null; }
    }

    @Test
    void progressRunsForwardOrReverseOverTheWindowAndIsClamped() {
        assertEquals(0.25f, TimedPhotonFxNotify.progressAt(0.25f, 1f, TimedPhotonFxNotify.Progress.FORWARD), 1e-6f);
        assertEquals(0.75f, TimedPhotonFxNotify.progressAt(0.25f, 1f, TimedPhotonFxNotify.Progress.REVERSE), 1e-6f);
        assertEquals(1f, TimedPhotonFxNotify.progressAt(3f, 1f, TimedPhotonFxNotify.Progress.FORWARD), 1e-6f, "past the end is the end");
        assertEquals(0f, TimedPhotonFxNotify.progressAt(3f, 1f, TimedPhotonFxNotify.Progress.REVERSE), 1e-6f);
        assertEquals(1f, TimedPhotonFxNotify.progressAt(0.1f, 0f, TimedPhotonFxNotify.Progress.FORWARD), 1e-6f,
                "a window of no length is over at once, not a division by zero");
    }

    @Test
    void theWindowsProgressAndThePosesCurvesReachTheirSlots() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setProgress(TimedPhotonFxNotify.Progress.FORWARD);
        notify.setProgressTarget("emitter", "rate");
        notify.setCurves(List.of(
                new TimedPhotonFxNotify.CurveBinding("Mouth", "emitter", "size"),
                new TimedPhotonFxNotify.CurveBinding("Nobody", "emitter", "thickness"),
                new TimedPhotonFxNotify.CurveBinding("", "emitter", "unbound")));
        CurveReader curves = name -> "Mouth".equals(name) ? 0.7f : Float.NaN;
        Recording fx = new Recording();

        notify.pushBindings(fx, 0.5f, 2f, curves);

        assertEquals(0.25f, fx.written.get("emitter/rate"), "half a second of a two-second window");
        assertEquals(0.7f, fx.written.get("emitter/size"), "the curve the pose has");
        assertFalse(fx.written.containsKey("emitter/thickness"), "a curve the pose has not got is left alone");
        assertFalse(fx.written.containsKey("emitter/unbound"), "a row with no curve named writes nothing");
        assertEquals(2, fx.written.size());
    }

    @Test
    void nothingIsWrittenWhenNothingIsBound() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        Recording fx = new Recording();
        notify.pushBindings(fx, 0.5f, 1f, name -> 1f);
        assertTrue(fx.written.isEmpty(), "the plain Timed Effect touches no slot");
        notify.setProgress(TimedPhotonFxNotify.Progress.FORWARD);
        notify.pushBindings(fx, 0.5f, 1f, name -> 1f);
        assertTrue(fx.written.isEmpty(), "progress with no slot chosen has nowhere to go");
        // a slot chosen but Progress left at None: the author's word is None, and the slot keeps its authored value
        notify.setProgress(TimedPhotonFxNotify.Progress.NONE);
        notify.setProgressTarget("emitter", "rate");
        notify.pushBindings(fx, 0.5f, 1f, name -> 1f);
        assertTrue(fx.written.isEmpty(), "None writes nothing even with a slot picked");
    }

    @Test
    void theAdvancedSettingsSurviveTheFile() {
        TimedPhotonFxNotify notify = new TimedPhotonFxNotify("photon:test");
        notify.setProgress(TimedPhotonFxNotify.Progress.REVERSE);
        notify.setProgressTarget("emitter", "rate");
        notify.setCurves(List.of(new TimedPhotonFxNotify.CurveBinding("Mouth", "emitter", "size"),
                new TimedPhotonFxNotify.CurveBinding("Blink", "eyes", "duration")));
        CompoundTag tag = notify.save();

        TimedPhotonFxNotify back = new TimedPhotonFxNotify();
        back.load(tag);
        assertEquals("photon:test", back.fx());
        assertEquals(TimedPhotonFxNotify.Progress.REVERSE, back.progress());
        assertEquals("emitter", back.progressObject());
        assertEquals("rate", back.progressPath());
        assertEquals(notify.curves(), back.curves());

        TimedPhotonFxNotify plain = new TimedPhotonFxNotify();
        plain.load(new TimedPhotonFxNotify("photon:test").save());
        assertEquals(TimedPhotonFxNotify.Progress.NONE, plain.progress(), "a notify saved before Advanced existed reads as plain");
        assertTrue(plain.curves().isEmpty());
    }

    // ---- Attached: a number over the window rather than a flag ----

    /**
     * A fresh notify follows the bone for the whole window, as a Timed Effect always has — and holds
     * no Photon object at all while it says so.
     *
     * <p>⚠️ That is the only half of this field a headless test can reach. Photon's
     * {@code NumberFunction} builds a codec from a Minecraft registry in its static initialiser, so
     * constructing a constant or a curve here throws before the assertion runs; what an author writes
     * into the field is covered where it is written, in {@code es_notify_tracks}.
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
