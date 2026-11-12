package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A curve a row edits that is not an object of its own where it is kept</b> (doc 53) — kept as text in an animation graph
 * node's option ({@link #ofText}), or in a record shared by everything holding it, a montage's blend ({@link #ofCopy}). A curve
 * row ({@link CurveFieldConfigurator}) edits one object in place, frame after frame; this gives it that object — read once,
 * edited in place, written back as what is kept — and a new one only when what is kept changed under it (an undo).
 */
public final class HeldCurve {

    private final Supplier<Object> stamp;
    private final Supplier<RichCurve> read;
    private final Consumer<RichCurve> write;

    @Nullable
    private Object seen;

    @Nullable
    private RichCurve working;

    @Nullable
    private Supplier<RichCurve> shownWhenEmpty;

    private HeldCurve(Supplier<Object> stamp, Supplier<RichCurve> read, Consumer<RichCurve> write) {
        this.stamp = stamp;
        this.read = read;
        this.write = write;
    }

    /** A curve kept as its text ({@link RichCurveCodec#toText}): read again when the text is another. */
    public static HeldCurve ofText(Supplier<String> text, Consumer<String> writeText) {
        HeldCurve[] self = new HeldCurve[1];
        self[0] = new HeldCurve(
                () -> Objects.requireNonNullElse(text.get(), ""), () -> RichCurveCodec.fromText(text.get()), curve -> {
                    String written = RichCurveCodec.toText(curve);
                    self[0].seen = written;
                    writeText.accept(written);
                });
        return self[0];
    }

    /**
     * A curve kept in something shared and not to be changed in place: edited as a copy, and each edit kept as a copy of its
     * own; read again when what is kept is another object.
     */
    public static HeldCurve ofCopy(Supplier<RichCurve> kept, Consumer<RichCurve> keep) {
        HeldCurve[] self = new HeldCurve[1];
        self[0] = new HeldCurve(
                kept::get,
                () -> {
                    RichCurve now = kept.get();
                    return now == null ? new RichCurve() : now.copy();
                },
                curve -> {
                    RichCurve stored = curve.copy();
                    // before keeping it: what keeping it sets off may read this again
                    self[0].seen = stored;
                    keep.accept(stored);
                    // ⚠️ A host that keeps nothing when nothing changed — a montage's blend — still holds the equal
                    // curve it
                    // had: that is what this wrote. Taken for another, the next read gave a new working curve, and the
                    // curve editor window, still on the old one, went on editing a curve nobody kept.
                    RichCurve now = kept.get();
                    if (now != stored && stored.equals(now)) {
                        self[0].seen = now;
                    }
                });
        return self[0];
    }

    /**
     * What a curve of no keys is shown and edited as — a blend's curve plays linear when it has none, so it is shown as the
     * Linear it plays — while what is kept stays as it is until the curve is edited. Returns this.
     */
    public HeldCurve showEmptyAs(Supplier<RichCurve> shape) {
        this.shownWhenEmpty = shape;
        return this;
    }

    /** The curve to edit: the same object while what is kept is what this wrote or read last. */
    public RichCurve get() {
        Object now = stamp.get();
        if (working == null || !sameStamp(now)) {
            seen = now;
            working = read.get();
        }
        if (shownWhenEmpty != null && working.isEmpty()) {
            working.set(shownWhenEmpty.get());
        }
        return working;
    }

    /** {@code curve} — the one {@link #get} gave, edited — kept. */
    public void set(RichCurve curve) {
        working = curve;
        write.accept(curve);
    }

    private boolean sameStamp(@Nullable Object now) {
        return now instanceof String text ? text.equals(seen) : now == seen;
    }
}
