package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.client.notify.TimedPhotonFxNotify;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyDocument;
import org.jetbrains.annotations.Nullable;

/**
 * <b>One channel of one FX notify's property animation, as the timeline edits it</b> (doc 27 §10).
 *
 * <p>The notify stores its curves over the <b>window's own {@code 0..1}</b> — that is what makes an
 * envelope belong to the swing rather than to the clip, so moving or stretching the window carries
 * the shape with it. The timeline draws and drags in the document's <b>seconds</b>. This is the one
 * place those two agree:
 *
 * <pre>  seconds = window.start + progress × window.length       progress = (seconds − start) / length</pre>
 *
 * <p>and a tangent, which is a slope, converts with them: the curve holds value-per-progress and a
 * timeline key holds value-per-second.
 *
 * <h2>Which side is the truth</h2>
 *
 * <p>The notify is, and this is a view of it. Two things can change it from outside: an undo that
 * restores the whole notify list (which rebuilds the notify objects), and a drag of the window.
 * Both are caught by one identity check — {@link #pulled} is the curve object last read or written,
 * so anything that replaces it, including the drive's own record being rebuilt, is seen on the next
 * frame. Nothing polls a version number.
 *
 * <p>⚠️ In this package on purpose: {@code KeyChannel}'s keys and its interpolation are
 * package-private, and a channel that cannot fill its own keys would need them opened up to
 * everything.
 */
public final class FxDriveChannel extends KeyedDocument.ExternalChannel {

    /**
     * A floor under the window's length, so that the progress↔seconds conversion never divides by
     * zero. Not a case the editor can produce — {@code NotifyList.setDuration} keeps a state notify
     * at {@code MIN_STATE_DURATION} (1/30 s) — but this is the only division in the class, and a
     * window arriving from a file is not the editor's to vouch for.
     */
    private static final float MIN_WINDOW = KeyedDocument.TIME_EPSILON;

    private final NotifyDocument document;
    private final int notifyId;
    private final int driveIndex;
    private final int channelIndex;
    private final String label;

    /** The curve object these keys were last read from, or last written as. See the class note. */
    @Nullable
    private ClipCurve pulled;
    private float builtStart;
    private float builtLength = 1f;

    public FxDriveChannel(NotifyDocument document, int notifyId, int driveIndex, int channelIndex,
                          String label) {
        super(Interpolation.LINEAR);
        this.document = document;
        this.notifyId = notifyId;
        this.driveIndex = driveIndex;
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
        ClipDocument.NotifyItem item = item();
        FxPropertyDrive drive = driveOf(item);
        if (drive == null || channelIndex >= drive.channelCount()) {
            return;
        }
        ClipCurve source = drive.channel(channelIndex);
        float start = item.time();
        float length = Math.max(MIN_WINDOW, item.duration());
        if (source == pulled && start == builtStart && length == builtLength) {
            return;
        }
        builtStart = start;
        builtLength = length;
        pulled = source;
        read(source, start, length);
    }

    /**
     * ⚠️ Writes back only over <b>the curve it last read or wrote</b>. Anything else there is
     * someone else's — and {@link #sync} will take it on the next draw.
     *
     * <p>Without that check a channel outlives what it was made for and then writes into whatever
     * lands on its index: remove the first of two property animations, add another, and the next
     * edit anywhere in the document would put the removed one's keys into the new one. The channels
     * are kept across rebuilds on purpose ({@link KeyedDocument#externalChannel}), so outliving the
     * thing they point at is the normal case, not a corner.
     */
    @Override
    protected void push() {
        ClipDocument.NotifyItem item = item();
        FxPropertyDrive drive = driveOf(item);
        if (drive == null || channelIndex >= drive.channelCount() || keys.isEmpty()
                || drive.channel(channelIndex) != pulled) {
            return;   // the notify was deleted, the drive re-bound, or this is not our curve
        }
        ClipCurve built = write(builtStart, builtLength);
        pulled = built;
        ((TimedPhotonFxNotify) item.instance()).setDrive(driveIndex, drive.withChannel(channelIndex, built));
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
            keys.add(new KeyedDocument.Key(start + times[k] * length, new float[]{value},
                    new float[]{in}, new float[]{out}));
        }
    }

    /**
     * The timeline keys as the notify's curve.
     *
     * <p>⚠️ The times are forced strictly ascending. They are already inside the window and no two
     * keys share an instant ({@link KeyedDocument#moveKey} refuses that), but the division by the
     * window's length is where two keys a hair apart could land on one float — and
     * {@code ClipCurve} throws rather than accept that, from inside a mouse drag.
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
     * The notify this channel belongs to, <b>looked up by id</b> rather than held.
     *
     * <p>An undo of anything structural — a notify deleted, replaced, a whole-document restore —
     * rebuilds the items and their notify objects, so a held reference would afterwards be writing
     * into an object the document no longer contains: no exception, just an author's edits going
     * nowhere. By id, a channel whose notify is momentarily gone writes nowhere and finds it again
     * when a redo brings it back.
     */
    @Nullable
    private ClipDocument.NotifyItem item() {
        for (ClipDocument.NotifyItem candidate : document.notifies()) {
            if (candidate.id() == notifyId) {
                return candidate.instance() instanceof TimedPhotonFxNotify ? candidate : null;
            }
        }
        return null;
    }

    /** The keyframed animation behind this channel, or null — a colour one has no curves to edit. */
    @Nullable
    private FxPropertyDrive driveOf(@Nullable ClipDocument.NotifyItem item) {
        if (item == null) {
            return null;
        }
        var drives = ((TimedPhotonFxNotify) item.instance()).drives();
        return driveIndex < drives.size() && drives.get(driveIndex) instanceof FxPropertyDrive drive
                ? drive : null;
    }
}
