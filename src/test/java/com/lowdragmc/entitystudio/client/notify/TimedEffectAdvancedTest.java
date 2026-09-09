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
 * The advanced half of {@link TimedEffectNotify}: the window's progress and the pose's curves
 * reach the FX's slots the way Unreal's {@code TimedNiagaraEffectAdvanced} pushes them into Niagara
 * user parameters — and the settings survive the file.
 */
class TimedEffectAdvancedTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    /** A playback that remembers what was written where. */
    private static final class Recording implements FxHandle {
        final Map<String, Object> written = new LinkedHashMap<>();

        @Override public boolean isAlive() { return true; }
        @Override public void stop(boolean force) { }
        @Override public void restart() { }
        @Override public boolean set(String object, String path, Object value) {
            written.put(object + "/" + path, value);
            return true;
        }
        @Override public boolean clear(String object, String path) { return written.remove(object + "/" + path) != null; }
    }

    @Test
    void progressRunsForwardOrReverseOverTheWindowAndIsClamped() {
        assertEquals(0.25f, TimedEffectNotify.progressAt(0.25f, 1f, TimedEffectNotify.Progress.FORWARD), 1e-6f);
        assertEquals(0.75f, TimedEffectNotify.progressAt(0.25f, 1f, TimedEffectNotify.Progress.REVERSE), 1e-6f);
        assertEquals(1f, TimedEffectNotify.progressAt(3f, 1f, TimedEffectNotify.Progress.FORWARD), 1e-6f, "past the end is the end");
        assertEquals(0f, TimedEffectNotify.progressAt(3f, 1f, TimedEffectNotify.Progress.REVERSE), 1e-6f);
        assertEquals(1f, TimedEffectNotify.progressAt(0.1f, 0f, TimedEffectNotify.Progress.FORWARD), 1e-6f,
                "a window of no length is over at once, not a division by zero");
    }

    @Test
    void theWindowsProgressAndThePosesCurvesReachTheirSlots() {
        TimedEffectNotify notify = new TimedEffectNotify("photon:test");
        notify.setProgress(TimedEffectNotify.Progress.FORWARD);
        notify.setProgressTarget("emitter", "rate");
        notify.setCurves(List.of(
                new TimedEffectNotify.CurveBinding("Mouth", "emitter", "size"),
                new TimedEffectNotify.CurveBinding("Nobody", "emitter", "thickness"),
                new TimedEffectNotify.CurveBinding("", "emitter", "unbound")));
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
        TimedEffectNotify notify = new TimedEffectNotify("photon:test");
        Recording fx = new Recording();
        notify.pushBindings(fx, 0.5f, 1f, name -> 1f);
        assertTrue(fx.written.isEmpty(), "the plain Timed Effect touches no slot");
        notify.setProgress(TimedEffectNotify.Progress.FORWARD);
        notify.pushBindings(fx, 0.5f, 1f, name -> 1f);
        assertTrue(fx.written.isEmpty(), "progress with no slot chosen has nowhere to go");
        // a slot chosen but Progress left at None: the author's word is None, and the slot keeps its authored value
        notify.setProgress(TimedEffectNotify.Progress.NONE);
        notify.setProgressTarget("emitter", "rate");
        notify.pushBindings(fx, 0.5f, 1f, name -> 1f);
        assertTrue(fx.written.isEmpty(), "None writes nothing even with a slot picked");
    }

    @Test
    void theAdvancedSettingsSurviveTheFile() {
        TimedEffectNotify notify = new TimedEffectNotify("photon:test");
        notify.setProgress(TimedEffectNotify.Progress.REVERSE);
        notify.setProgressTarget("emitter", "rate");
        notify.setCurves(List.of(new TimedEffectNotify.CurveBinding("Mouth", "emitter", "size"),
                new TimedEffectNotify.CurveBinding("Blink", "eyes", "duration")));
        CompoundTag tag = notify.save();

        TimedEffectNotify back = new TimedEffectNotify();
        back.load(tag);
        assertEquals("photon:test", back.effect());
        assertEquals(TimedEffectNotify.Progress.REVERSE, back.progress());
        assertEquals("emitter", back.progressObject());
        assertEquals("rate", back.progressPath());
        assertEquals(notify.curves(), back.curves());

        TimedEffectNotify plain = new TimedEffectNotify();
        plain.load(new TimedEffectNotify("photon:test").save());
        assertEquals(TimedEffectNotify.Progress.NONE, plain.progress(), "a notify saved before Advanced existed reads as plain");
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
        TimedEffectNotify notify = new TimedEffectNotify("photon:test");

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
        assertFalse(new TimedEffectNotify("photon:test").save().contains("attach"));
    }
}
