package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.client.notify.TimedPhotonFxNotify;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyDocument;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * One channel of one FX notify's property animation, as the timeline edits it (doc 27 §10).
 *
 * <p>The notify stores its curves over the window's own {@code 0..1}, which makes an envelope belong to the swing
 * rather than the clip: moving or stretching the window carries the shape with it. The timeline draws and drags in
 * the document's seconds. This is the one place the two agree:
 *
 * <pre>  seconds = window.start + progress × window.length       progress = (seconds − start) / length</pre>
 *
 * <p>and a tangent, being a slope, converts with them: the curve holds value-per-progress, a timeline key
 * value-per-second.
 *
 * <p>The notify is the truth and this is a view of it. Two things change it from outside: an undo that restores the
 * whole notify list (rebuilding the notify objects), and a drag of the window. One identity check catches both:
 * {@link #pulled} is the curve object last read or written, so anything that replaces it, including the drive's own
 * record being rebuilt, is seen on the next frame. Nothing polls a version number.
 *
 * <p>In this package on purpose: {@code KeyChannel}'s keys and interpolation are package-private, and a channel that
 * cannot fill its own keys would need them opened up to everything.
 */
public final class FxDriveChannel extends KeyedDocument.ExternalChannel {

    /**
     * A floor under the window's length, so the progress↔seconds conversion never divides by zero. The editor cannot
     * produce one ({@code NotifyList.setDuration} keeps a state notify at {@code MIN_STATE_DURATION}, 1/30 s), but a
     * window arriving from a file is not the editor's to vouch for.
     */
    private static final float MIN_WINDOW = KeyedDocument.TIME_EPSILON;

    /**
     * What a channel's curve belongs to and is measured across: a notify's window, or anything else with a length
     * that animates an FX over it (a sequence's effect section).
     */
    public interface Window {

        /** Seconds into the document. */
        float start();

        /** Seconds. */
        float length();

        /** The keyframed animation the channel is one curve of, or null — gone, or a colour now. */
        @Nullable
        FxPropertyDrive drive();

        /** Puts {@code drive} where {@link #drive()} was read from. */
        void write(FxPropertyDrive drive);
    }

    /**
     * Finds the window again each time it is wanted, or null while there is none. Looked up rather than held: an undo
     * of anything structural rebuilds what a document holds, so a held reference would write into an object the
     * document no longer contains, with no exception, just edits going nowhere.
     */
    private final Supplier<Window> window;

    private final int channelIndex;
    private final String label;

    /** The curve object these keys were last read from, or last written as. See the class note. */
    @Nullable
    private ClipCurve pulled;

    private float builtStart;
    private float builtLength = 1f;

    /** What the keys make as last read or written: built again the same, nothing of them has been edited. */
    @Nullable
    private ClipCurve unedited;

    /** A channel of a notify's property animation. */
    public FxDriveChannel(NotifyDocument document, int notifyId, int driveIndex, int channelIndex, String label) {
        this(new NotifyWindow(document, notifyId, driveIndex), channelIndex, label);
    }

    /** A channel of whatever {@code window} finds. */
    public FxDriveChannel(Supplier<Window> window, int channelIndex, String label) {
        super(Interpolation.LINEAR);
        this.window = window;
        this.channelIndex = channelIndex;
        this.label = label;
        sync();
    }

    @Override
    public int components() {
        return 1;
    }

    @Override
    public String label() {
        return label;
    }

    /** The keys live inside the window; see {@link KeyedDocument.KeyChannel#lowestTime}. */
    @Override
    protected float lowestTime() {
        return builtStart;
    }

    @Override
    protected float highestTime() {
        return builtStart + builtLength;
    }

    /** A property animation always holds a value; see {@link KeyedDocument.KeyChannel#minKeys}. */
    @Override
    protected int minKeys() {
        return 1;
    }

    // ------------------------------------------------------------------ the two directions

    /**
     * Re-reads the keys when the notify has changed under the editor — a different curve object, or
     * a window that has moved. Cheap and called on every draw; see the class note.
     */
    public void sync() {
        Window owner = window.get();
        FxPropertyDrive drive = owner == null ? null : owner.drive();
        if (drive == null || channelIndex >= drive.channelCount()) {
            return;
        }
        ClipCurve source = drive.channel(channelIndex);
        float start = owner.start();
        float length = Math.max(MIN_WINDOW, owner.length());
        if (source == pulled && start == builtStart && length == builtLength) {
            return;
        }
        builtStart = start;
        builtLength = length;
        pulled = source;
        read(source, start, length);
        unedited = write(start, length);
    }

    /**
     * Writes back only over the curve it last read or wrote; anything else there is someone else's, and
     * {@link #sync} will take it on the next draw.
     *
     * <p>Without that check a channel outlives what it was made for and writes into whatever lands on its index:
     * remove the first of two property animations, add another, and the next edit anywhere in the document would put
     * the removed one's keys into the new one. The channels are kept across rebuilds on purpose
     * ({@link KeyedDocument#externalChannel}), so outliving what they point at is the normal case.
     */
    @Override
    protected void push() {
        Window owner = window.get();
        FxPropertyDrive drive = owner == null ? null : owner.drive();
        if (drive == null
                || channelIndex >= drive.channelCount()
                || keys.isEmpty()
                || drive.channel(channelIndex) != pulled) {
            return; // the notify was deleted, the drive re-bound, or this is not our curve
        }
        ClipCurve built = write(builtStart, builtLength);
        if (built.equals(unedited)) {
            // Asked of every channel for every edit anywhere in the document. One whose keys are as they were writes
            // nothing: written all the same, it would tell the document it changed — and a document that hears that
            // in the middle of somebody else's edit takes the edit for stale and throws it away (a sequence's rows)
            return;
        }
        unedited = built;
        pulled = built;
        owner.write(drive.withChannel(channelIndex, built));
    }

    /** The notify's curve as timeline keys. */
    private void read(ClipCurve source, float start, float length) {
        keys.clear();
        interp = source.interp();
        boolean cubic = interp == Interpolation.CUBIC;
        float[] times = source.copyTimes();
        float[] values = source.copyValues();
        for (int k = 0; k < times.length; k++) {
            float value = cubic ? values[k * 3 + 1] : values[k];
            // value per progress becomes value per second
            float in = cubic ? values[k * 3] / length : 0f;
            float out = cubic ? values[k * 3 + 2] / length : 0f;
            keys.add(new KeyedDocument.Key(
                    start + times[k] * length, new float[] {value}, new float[] {in}, new float[] {out}));
        }
    }

    /**
     * The timeline keys as the notify's curve. The times are forced strictly ascending: no two keys share an instant
     * ({@link KeyedDocument#moveKey} refuses that), but dividing by the window's length can land two keys a hair
     * apart on one float, and {@code ClipCurve} throws on that, from inside a mouse drag.
     */
    private ClipCurve write(float start, float length) {
        boolean cubic = interp == Interpolation.CUBIC;
        int count = keys.size();
        float[] times = new float[count];
        float[] values = new float[count * (cubic ? 3 : 1)];
        for (int k = 0; k < count; k++) {
            KeyedDocument.Key key = keys.get(k);
            float at = Math.max(0f, Math.min(1f, (key.time() - start) / length));
            times[k] = k > 0 && at <= times[k - 1] ? Math.nextUp(times[k - 1]) : at;
            if (cubic) {
                // and back: value per second becomes value per progress
                values[k * 3] = key.inTangent()[0] * length;
                values[k * 3 + 1] = key.value()[0];
                values[k * 3 + 2] = key.outTangent()[0] * length;
            } else {
                values[k] = key.value()[0];
            }
        }
        return new ClipCurve("", interp, times, values);
    }

    // ------------------------------------------------------------------ the far side

    /**
     * A notify's window, looked up by the notify's id: an undo of anything structural (a notify deleted, replaced, a
     * whole-document restore) rebuilds the items and their notify objects. By id, a channel whose notify is
     * momentarily gone writes nowhere and finds it again when a redo brings it back.
     */
    private static final class NotifyWindow implements Supplier<Window>, Window {

        private final NotifyDocument document;
        private final int notifyId;
        private final int driveIndex;

        /** The notify as of the last {@link #get}. */
        @Nullable
        private ClipDocument.NotifyItem item;

        NotifyWindow(NotifyDocument document, int notifyId, int driveIndex) {
            this.document = document;
            this.notifyId = notifyId;
            this.driveIndex = driveIndex;
        }

        @Override
        @Nullable
        public Window get() {
            item = null;
            for (ClipDocument.NotifyItem candidate : document.notifies()) {
                if (candidate.id() == notifyId) {
                    item = candidate.instance() instanceof TimedPhotonFxNotify ? candidate : null;
                    break;
                }
            }
            return item == null ? null : this;
        }

        @Override
        public float start() {
            return item == null ? 0f : item.time();
        }

        @Override
        public float length() {
            return item == null ? 0f : item.duration();
        }

        /** The keyframed animation behind this channel, or null — a colour one has no curves to edit. */
        @Override
        @Nullable
        public FxPropertyDrive drive() {
            if (item == null) {
                return null;
            }
            var drives = ((TimedPhotonFxNotify) item.instance()).drives();
            return driveIndex < drives.size() && drives.get(driveIndex) instanceof FxPropertyDrive drive ? drive : null;
        }

        @Override
        public void write(FxPropertyDrive drive) {
            if (item != null) {
                ((TimedPhotonFxNotify) item.instance()).setDrive(driveIndex, drive);
            }
        }
    }
}
