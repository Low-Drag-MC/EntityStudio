package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import java.util.*;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Keyframes and named curves, for any document that has them — the half of a {@link ClipDocument} a
 * {@link com.lowdragmc.entitystudio.gui.editor.montage.MontageDocument} needs too, so both editors' timelines share
 * one Curves track and one curve box.
 *
 * <p>In Unreal a montage carries curves of its own exactly as a sequence does ({@code UAnimMontage} inherits
 * {@code RawCurveData} and {@code EvaluateCurveData} from {@code UAnimSequenceBase}), and Persona edits them in the
 * same widget. Rather than write that widget twice, or have it talk to an interface with fifteen methods, the
 * machinery lives here and both documents extend it: {@code CurveTrackEditor} and {@code CurveRowEditor} work
 * against a {@code KeyedDocument} and do not care which kind of asset is open.
 *
 * <p>The nested types are still reachable as {@code ClipDocument.Curve}, {@code ClipDocument.Key} and so on: Java
 * looks an inherited member type up through the subclass.
 */
public abstract class KeyedDocument {

    /** Two keys closer together than this are the same instant. Also the timeline's snap tolerance floor. */
    public static final float TIME_EPSILON = 1e-4f;

    /** Named float curves, in the order they are shown and written. */
    private final List<Curve> curves = new ArrayList<>();

    /**
     * Editable views over keys that belong to something else in the document: an FX notify's property animation,
     * whose curves live on the notify (doc 27 §10).
     *
     * <p>Kept by key rather than rebuilt with the rows: the timeline's rows are value objects made fresh on every
     * rebuild, but a channel is identity to everything that edits keys (the undo stack holds
     * {@code Map<KeyChannel, snapshot>}), so a row handing out a new channel object each time would undo into an
     * orphan.
     */
    private final Map<String, ExternalChannel> external = new HashMap<>();

    /** Bumped by every mutation; a document's caches rebuild only when it moves. */
    private int version;

    public int version() {
        return version;
    }

    /**
     * Says something changed. Subclasses may override to invalidate more, but must call {@code super}.
     *
     * <p>Also where {@linkplain ExternalChannel external channels} are written back. Every path that edits a key ends
     * here (a drag, a paste, an undo's snapshot restore, the Details pane), and the far side of an external channel is
     * read by the preview every tick, so flushing when the author is finished would make the preview lag a drag for
     * as long as the mouse is held.
     */
    protected void touch() {
        version++;
        for (ExternalChannel channel : external.values()) {
            channel.push();
        }
    }

    /**
     * The external channel under {@code key}, made by {@code factory} the first time it is asked
     * for — see {@link #external}.
     */
    @SuppressWarnings("unchecked")
    public <T extends ExternalChannel> T externalChannel(String key, Supplier<T> factory) {
        ExternalChannel existing = external.get(key);
        if (existing != null) {
            return (T) existing;
        }
        T made = factory.get();
        external.put(key, made);
        return made;
    }

    // ------------------------------------------------------------------ nested types

    /**
     * Anything with an interpolation mode and a list of keys: a base channel, a named curve, one axis set of an
     * additive correction. Exists so the key machinery (insert, move, delete, re-tangent, switch interpolation) is
     * written once, rather than in copies that drift.
     */
    public abstract static class KeyChannel {
        Interpolation interp;
        final List<Key> keys = new ArrayList<>();

        KeyChannel(Interpolation interp) {
            this.interp = interp;
        }

        /** How many floats one key carries. */
        public abstract int components();

        /** What the details pane and element ids call this channel. */
        public abstract String label();

        /**
         * Where this channel's keys may sit, in the timeline's own seconds: anywhere from zero on, for a channel that
         * is part of the animation itself.
         *
         * <p>A channel belonging to something placed in the animation says otherwise: an FX notify's property
         * animation is authored over its own window, so a key outside the window has nowhere to go. Clamped by the
         * document rather than at each of the places that move a key (the graph's drag, its double-click, a group
         * drag, a paste, the Details pane's time field), so there is one answer.
         */
        protected float lowestTime() {
            return 0f;
        }

        protected float highestTime() {
            return Float.MAX_VALUE;
        }

        /**
         * How few keys this channel may be left with. Zero for the animation's own channels: a row whose last key was
         * deleted is a legitimate transient state there and is left out of the asset.
         *
         * <p>One for a channel whose keys are a value something reads every frame: an FX property animation with an
         * empty channel has nothing to write, and a {@link ClipCurve} cannot be built without a key, so the
         * alternative to refusing the last removal is a row that looks deletable and an exception at the next save.
         */
        protected int minKeys() {
            return 0;
        }

        final float clampTime(float time) {
            return Math.max(lowestTime(), Math.min(highestTime(), time));
        }

        public Interpolation interp() {
            return interp;
        }

        public int keyCount() {
            return keys.size();
        }

        public Key key(int index) {
            return keys.get(index);
        }
        /** Live view, ordered by time. Mutate through the document, never directly. */
        public List<Key> keys() {
            return keys;
        }

        public int indexOf(Key key) {
            for (int i = 0; i < keys.size(); i++) {
                if (keys.get(i) == key) return i;
            }
            return -1;
        }

        public float endTime() {
            return keys.isEmpty() ? 0f : keys.get(keys.size() - 1).time;
        }
    }

    /**
     * A channel whose keys are kept somewhere else and edited through here. The keys in this object are the editable
     * copy, and {@link #push} writes them back to wherever they live; the document calls it on every mutation, which
     * covers the author's side.
     *
     * <p>The other direction is the subclass's own business: the far side can be replaced by an undo of the notify
     * itself, or its window moved so the same keys mean different instants, and neither passes through here.
     * {@code FxDriveChannel} re-reads in its {@code sync()}, which the row calls on every draw and which compares
     * the curve object it last wrote; an identity check is the whole of its invalidation.
     */
    public abstract static class ExternalChannel extends KeyChannel {

        protected ExternalChannel(Interpolation interp) {
            super(interp);
        }

        /** Writes the keys back. Called after every edit of this document. */
        protected abstract void push();

        /**
         * Replaces the keys with copies of {@code from} without telling the document: reading is no edit. For a channel
         * in another package, which can reach neither the key list nor {@link Key}'s constructor.
         */
        protected final void load(Interpolation interp, List<KeySnapshot> from) {
            this.interp = interp;
            keys.clear();
            for (KeySnapshot key : from) {
                keys.add(new Key(
                        key.time(),
                        key.value().clone(),
                        key.inTangent().clone(),
                        key.outTangent().clone()));
            }
        }
    }

    /**
     * One named float curve — Unreal's {@code FFloatCurve}, the second of its three timeline rows.
     * Named, not bound to anything: see {@link ClipCurve}.
     */
    public static final class Curve extends KeyChannel {
        String name;

        Curve(String name, Interpolation interp) {
            super(interp);
            this.name = name;
        }

        public String name() {
            return name;
        }

        @Override
        public int components() {
            return 1;
        }

        @Override
        public String label() {
            return name;
        }
    }

    /**
     * One keyframe. {@code inTangent}/{@code outTangent} only mean anything while the channel is
     * {@link Interpolation#CUBIC} (glTF CUBICSPLINE stores {@code (in, value, out)} per key, in units per second).
     * They are kept across a switch to LINEAR/STEP and back, so toggling interpolation to look is not destructive.
     */
    public static final class Key {
        float time;
        final float[] value;
        final float[] inTangent;
        final float[] outTangent;

        Key(float time, float[] value, float[] inTangent, float[] outTangent) {
            this.time = time;
            this.value = value;
            this.inTangent = inTangent;
            this.outTangent = outTangent;
        }

        public float time() {
            return time;
        }
        /** Live array of {@code components()} floats. Write through {@link KeyedDocument#setKeyValue}. */
        public float[] value() {
            return value;
        }

        public float[] inTangent() {
            return inTangent;
        }

        public float[] outTangent() {
            return outTangent;
        }
    }

    /**
     * One channel's keys, copied out: the undo unit for everything the curve box does, for the same reason the clip
     * document snapshots ({@link ClipDocument#snapshot}). Photon's curve editor does the same
     * ({@code AnimatedProperty.snapshotChannels}, used by its {@code AnimationTrackEditor}).
     */
    public record KeySnapshot(float time, float[] value, float[] inTangent, float[] outTangent) {}

    // ------------------------------------------------------------------ named curves

    /** Live view, in the order they are shown and written. */
    public List<Curve> curves() {
        return curves;
    }

    @Nullable
    public Curve curve(String curveName) {
        for (Curve curve : curves) {
            if (curve.name.equals(curveName)) {
                return curve;
            }
        }
        return null;
    }

    /**
     * Adds an empty curve, making the name unique: a curve is its name, the whole addressing scheme for
     * {@code Get Curve Value} and for the blend that unions two clips' curves alike. Two rows called {@code FootIK}
     * would silently add together with nothing in the timeline to show why.
     */
    public Curve addCurve(String curveName, Interpolation interp) {
        Curve created = new Curve(uniqueCurveName(curveName), interp);
        curves.add(created);
        touch();
        return created;
    }

    /**
     * Puts an existing curve back — what an undo does. The same instance, not an equal one: other history entries
     * hold references to it (a "move this curve" entry captured the object), and if undoing the add and redoing it
     * produced a fresh instance, that move would mutate something the document no longer contains. Nothing would
     * throw; the curve would just stop responding to its own undo history.
     */
    public void insertCurve(Curve curve) {
        if (curves.contains(curve)) return;
        curves.add(curve);
        touch();
    }

    public boolean removeCurve(Curve curve) {
        if (!curves.remove(curve)) return false;
        touch();
        return true;
    }

    /** @return false when the name is empty or already taken — the rename is refused, not merged. */
    public boolean renameCurve(Curve curve, String curveName) {
        String next = curveName == null ? "" : curveName.trim();
        if (next.isEmpty() || next.equals(curve.name)) {
            return false;
        }
        Curve clash = curve(next);
        if (clash != null && clash != curve) {
            return false;
        }
        curve.name = next;
        touch();
        return true;
    }

    private String uniqueCurveName(String wanted) {
        String base = wanted == null || wanted.isBlank() ? "Curve" : wanted.trim();
        if (curve(base) == null) {
            return base;
        }
        for (int i = 1; ; i++) {
            String candidate = base + " " + i;
            if (curve(candidate) == null) {
                return candidate;
            }
        }
    }

    // ------------------------------------------------------------------ keys

    /**
     * Writes a key at {@code time}. A key already within {@link #TIME_EPSILON} is overwritten rather than joined by a
     * second one: a {@code Track} needs strictly ascending times, and keying twice at one instant means nothing.
     *
     * <p>Refused, not clamped, for a time the channel has no room for ({@link KeyChannel#lowestTime}). Clamping is
     * right for a drag (an existing key pushed against the edge) and wrong for an insert: the edge is where the
     * boundary key already sits, so a double-click in the graph left of a notify's window, or a paste with the
     * playhead outside it, would overwrite the value the author put there rather than add anything.
     *
     * @param value copied, not retained.
     * @return null when the channel has no room for a key at that time.
     */
    @Nullable
    public Key insertKey(KeyChannel channel, float time, float[] value) {
        float at = channel.clampTime(time);
        if (Math.abs(at - time) > TIME_EPSILON) {
            return null;
        }
        int comp = channel.components();
        Key existing = keyAt(channel, at);
        if (existing != null) {
            System.arraycopy(value, 0, existing.value, 0, comp);
            touch();
            return existing;
        }
        Key key = new Key(at, Arrays.copyOf(value, comp), new float[comp], new float[comp]);
        int index = insertionIndex(channel, at);
        channel.keys.add(index, key);
        if (channel.interp == Interpolation.CUBIC) {
            // a fresh CUBIC key with zero tangents is a flat spot in the curve. Only this key gets an automatic
            // tangent: re-tangenting the whole channel would throw away every tangent the author shaped by hand.
            for (int c = 0; c < comp; c++) {
                float tangent = autoTangent(channel, index, c);
                key.inTangent[c] = tangent;
                key.outTangent[c] = tangent;
            }
        }
        touch();
        return key;
    }

    /** The key at (or within {@link #TIME_EPSILON} of) {@code time}, or null. */
    @Nullable
    public Key keyAt(KeyChannel channel, float time) {
        for (Key key : channel.keys) {
            if (Math.abs(key.time - time) <= TIME_EPSILON) {
                return key;
            }
        }
        return null;
    }

    private static int insertionIndex(KeyChannel channel, float time) {
        int i = 0;
        while (i < channel.keys.size() && channel.keys.get(i).time < time) {
            i++;
        }
        return i;
    }

    /** @return false when the channel may not go that empty ({@link KeyChannel#minKeys}), or had no such key. */
    public boolean removeKey(KeyChannel channel, Key key) {
        if (channel.keys.size() <= channel.minKeys() || !channel.keys.remove(key)) return false;
        touch();
        return true;
    }

    /**
     * Moves a key in time, keeping the list sorted.
     *
     * @return false when another key already occupies that instant — the caller's drag is refused
     *         rather than silently merging two keys into one.
     */
    public boolean moveKey(KeyChannel channel, Key key, float newTime) {
        float at = channel.clampTime(newTime);
        if (at == key.time) return true;
        Key blocker = keyAt(channel, at);
        if (blocker != null && blocker != key) {
            return false;
        }
        channel.keys.remove(key);
        key.time = at;
        channel.keys.add(insertionIndex(channel, at), key);
        touch();
        return true;
    }

    public void setKeyValue(KeyChannel channel, Key key, int component, float value) {
        if (component < 0 || component >= channel.components()) return;
        if (key.value[component] == value) return;
        key.value[component] = value;
        touch();
    }

    public void setKeyTangent(Key key, boolean incoming, int component, float value) {
        float[] target = incoming ? key.inTangent : key.outTangent;
        if (component < 0 || component >= target.length) return;
        if (target[component] == value) return;
        target[component] = value;
        touch();
    }

    /**
     * Switches a channel's interpolation. Going to CUBIC synthesises {@linkplain #autoTangent automatic tangents}
     * when the keys have none authored, so the curve becomes a curve instead of a row of flat spots; going away from
     * CUBIC keeps the tangents on the keys, so coming back is not a fresh guess.
     */
    public void setInterpolation(KeyChannel channel, Interpolation interp) {
        if (channel.interp == interp) return;
        boolean wasCubic = channel.interp == Interpolation.CUBIC;
        channel.interp = interp;
        if (interp == Interpolation.CUBIC && !wasCubic && !hasAuthoredTangents(channel)) {
            retangent(channel);
        }
        touch();
    }

    /** One key's tangents set as {@link #setInterpolation} synthesises them: through its neighbours, flat at the ends. */
    public void autoTangents(KeyChannel channel, Key key) {
        int index = channel.keys.indexOf(key);
        if (index < 0) return;
        for (int c = 0; c < channel.components(); c++) {
            float tangent = autoTangent(channel, index, c);
            key.inTangent[c] = tangent;
            key.outTangent[c] = tangent;
        }
        touch();
    }

    private static boolean hasAuthoredTangents(KeyChannel channel) {
        for (Key key : channel.keys) {
            for (int c = 0; c < key.inTangent.length; c++) {
                if (key.inTangent[c] != 0f || key.outTangent[c] != 0f) return true;
            }
        }
        return false;
    }

    private static void retangent(KeyChannel channel) {
        int comp = channel.components();
        for (int k = 0; k < channel.keys.size(); k++) {
            Key key = channel.keys.get(k);
            for (int c = 0; c < comp; c++) {
                float tangent = autoTangent(channel, k, c);
                key.inTangent[c] = tangent;
                key.outTangent[c] = tangent;
            }
        }
    }

    /**
     * A key's automatic tangent — Unreal's {@code RCTM_Auto}, in units per second (glTF's convention, and Unreal's
     * for a rich curve).
     *
     * <p>The central difference through the two neighbours, the same value arriving and leaving, and zero at both
     * ends: {@code FRichCurve::AutoSetTangents} with the default tension of 0, spelled out. {@code AutoCalcTangent} is
     * {@code (1-tension) * ((P - Prev) + (Next - P))}, which collapses to {@code Next - Prev}, and
     * {@code ComputeCurveTangent} divides it by {@code NextTime - PrevTime}; "in 'auto' mode, arrive and leave
     * tangents are always the same", and the first key's leave and the last key's arrive are set flat.
     *
     * <p>Not the one-sided neighbour slopes this once computed: those reproduce the piecewise-linear curve exactly
     * (each Hermite segment collapses onto its own chord), so switching a channel to CUBIC changed nothing anyone
     * could see ("cubic and linear look identical", and it was true).
     */
    private static float autoTangent(KeyChannel channel, int index, int component) {
        if (index <= 0 || index >= channel.keys.size() - 1) {
            return 0f; // flat ends, so a curve does not shoot off past its first and last key
        }
        Key previous = channel.keys.get(index - 1);
        Key next = channel.keys.get(index + 1);
        float dt = next.time - previous.time;
        return dt <= 0f ? 0f : (next.value[component] - previous.value[component]) / dt;
    }

    /** The value of a named curve at {@code time}, or 0 when it has no keys. */
    public float sampleCurve(Curve curve, float time) {
        return curve.keys.isEmpty() ? 0f : buildCurve(curve).valueAt(Math.max(0f, time));
    }

    /**
     * One component of any channel at {@code time} — what the curve box draws and what "add a key here" starts the
     * other components from.
     *
     * <p>Evaluated as a one-component {@link ClipCurve} rather than by hand, so a component obeys exactly the
     * STEP/LINEAR/CUBIC rules its channel declares. Unreal splits the same way: a transform curve is nine
     * {@code FRichCurve}s, one per component, each sampled on its own (Persona's
     * {@code FAnimTimelineTrack_TransformCurve}).
     *
     * @return 0 for a channel with no keys — {@code sampleAdditive} is the one that knows a scale's
     *         "nothing" is 1 rather than 0, because only it knows what the numbers mean
     */
    public float sampleComponent(KeyChannel channel, int component, float time) {
        if (channel.keys.isEmpty() || component < 0 || component >= channel.components()) {
            return 0f;
        }
        float[][] packed = packKeys(channel, false);
        return new ClipCurve("c", channel.interp, packed[0], componentValues(packed[1], channel, component))
                .valueAt(Math.max(0f, time));
    }

    /** One component of a packed multi-component channel, re-packed as its own 1-component curve. */
    static float[] componentValues(float[] values, KeyChannel channel, int component) {
        int comp = channel.components();
        int per = channel.interp == Interpolation.CUBIC ? 3 : 1;
        int stride = comp * per;
        int keys = values.length / stride;
        float[] out = new float[keys * per];
        for (int k = 0; k < keys; k++) {
            for (int p = 0; p < per; p++) {
                out[k * per + p] = values[k * stride + p * comp + component];
            }
        }
        return out;
    }

    public List<KeySnapshot> snapshotKeys(KeyChannel channel) {
        List<KeySnapshot> out = new ArrayList<>(channel.keys.size());
        for (Key key : channel.keys) {
            out.add(new KeySnapshot(key.time, key.value.clone(), key.inTangent.clone(), key.outTangent.clone()));
        }
        return out;
    }

    /**
     * Puts a snapshot back, as new {@link Key} instances, so nothing may hold one across a restore. The curve box
     * addresses keys by index for this reason, the same choice Photon made.
     */
    public void restoreKeys(KeyChannel channel, List<KeySnapshot> snapshot) {
        channel.keys.clear();
        for (KeySnapshot key : snapshot) {
            channel.keys.add(new Key(
                    key.time(),
                    key.value().clone(),
                    key.inTangent().clone(),
                    key.outTangent().clone()));
        }
        touch();
    }

    // ------------------------------------------------------------------ to and from the asset

    private ClipCurve buildCurve(Curve curve) {
        float[][] packed = packKeys(curve, false);
        return new ClipCurve(curve.name, curve.interp, packed[0], packed[1]);
    }

    /** @return {@code {times, values}} in the layout {@code Track} and {@link ClipCurve} both want. */
    static float[][] packKeys(KeyChannel channel, boolean fixHemisphere) {
        int comp = channel.components();
        boolean cubic = channel.interp == Interpolation.CUBIC;
        int keyCount = channel.keys.size();
        float[] times = new float[keyCount];
        float[] values = new float[keyCount * comp * (cubic ? 3 : 1)];
        float[] previous = fixHemisphere ? new float[comp] : null;
        for (int k = 0; k < keyCount; k++) {
            Key key = channel.keys.get(k);
            times[k] = key.time;
            float sign = 1f;
            if (fixHemisphere) {
                if (k == 0) {
                    System.arraycopy(key.value, 0, previous, 0, comp);
                } else {
                    float dot = 0f;
                    for (int c = 0; c < comp; c++) {
                        dot += previous[c] * key.value[c];
                    }
                    sign = dot < 0f ? -1f : 1f;
                    for (int c = 0; c < comp; c++) {
                        previous[c] = key.value[c] * sign;
                    }
                }
            }
            if (cubic) {
                int base = k * comp * 3;
                for (int c = 0; c < comp; c++) {
                    values[base + c] = key.inTangent[c] * sign;
                    values[base + comp + c] = key.value[c] * sign;
                    values[base + 2 * comp + c] = key.outTangent[c] * sign;
                }
            } else {
                int base = k * comp;
                for (int c = 0; c < comp; c++) {
                    values[base + c] = key.value[c] * sign;
                }
            }
        }
        return new float[][] {times, values};
    }

    /** The inverse of {@link #packKeys}: an asset's arrays back into editable keys. */
    static void unpackKeys(KeyChannel channel, float[] times, float[] values) {
        int comp = channel.components();
        boolean cubic = channel.interp == Interpolation.CUBIC;
        for (int k = 0; k < times.length; k++) {
            float[] value = new float[comp];
            float[] in = new float[comp];
            float[] out = new float[comp];
            if (cubic) {
                int base = k * comp * 3;
                System.arraycopy(values, base, in, 0, comp);
                System.arraycopy(values, base + comp, value, 0, comp);
                System.arraycopy(values, base + 2 * comp, out, 0, comp);
            } else {
                System.arraycopy(values, k * comp, value, 0, comp);
            }
            channel.keys.add(new Key(times[k], value, in, out));
        }
    }

    /** Every curve as an asset curve, skipping the ones with no keys — a row with none is not a curve. */
    protected List<ClipCurve> buildCurves() {
        List<ClipCurve> built = new ArrayList<>(curves.size());
        for (Curve curve : curves) {
            if (curve.keys.isEmpty()) {
                continue;
            }
            built.add(buildCurve(curve));
        }
        return built;
    }

    /** Reads an asset's curves in, replacing whatever is here — the other half of {@link #buildCurves}. */
    protected void readCurves(int count, IntFunction<ClipCurve> source) {
        curves.clear();
        for (int i = 0; i < count; i++) {
            ClipCurve from = source.apply(i);
            Curve curve = new Curve(from.name(), from.interp());
            unpackKeys(curve, from.copyTimes(), from.copyValues());
            curves.add(curve);
        }
    }

    /**
     * The last moment any curve has a key at. Whether that extends the document is the document's business, and the
     * two answer differently: a clip's duration is derived from its content, curves included, so a clip counts this;
     * a montage's length is its segments' alone ({@code CalculateSequenceLength} counts animation), so a montage curve
     * keyed past the last segment is never reached, as in Unreal.
     */
    protected float curvesEndTime() {
        float end = 0f;
        for (Curve curve : curves) {
            end = Math.max(end, curve.endTime());
        }
        return end;
    }
}
