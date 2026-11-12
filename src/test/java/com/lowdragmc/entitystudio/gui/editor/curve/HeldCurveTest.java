package com.lowdragmc.entitystudio.gui.editor.curve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.curve.CurvePresets;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import org.junit.jupiter.api.Test;

/**
 * The working curve a curve row edits when the curve is not an object of its own where it is kept (doc 53 §5.3): one object
 * while what is kept is what was written or read, a new one when what is kept changed under it, and what is kept never edited
 * in place.
 */
class HeldCurveTest {

    /** Linear keys at (time, value) pairs. */
    private static RichCurve curve(float... timeValues) {
        RichCurve curve = new RichCurve();
        for (int i = 0; i < timeValues.length; i += 2) {
            curve.addKey(timeValues[i], timeValues[i + 1]);
        }
        return curve;
    }

    @Test
    void aSharedCurveIsEditedAsACopyAndKeptAsOne() {
        RichCurve shared = curve(0f, 0f, 1f, 1f);
        RichCurve[] kept = {shared};
        HeldCurve held = HeldCurve.ofCopy(() -> kept[0], value -> kept[0] = value);

        RichCurve working = held.get();
        assertNotSame(shared, working);
        assertEquals(shared, working);
        assertSame(working, held.get(), "one object while nothing changed");

        working.addKey(0.5f, 0.2f);
        assertEquals(2, shared.numKeys(), "the shared curve is not edited in place");
        held.set(working);
        assertNotSame(working, kept[0], "kept as a copy");
        assertEquals(working, kept[0]);
        assertSame(working, held.get(), "and still the same object to edit");

        working.addKey(0.75f, 0.9f);
        assertEquals(3, kept[0].numKeys(), "what was kept is not the working curve");
    }

    /**
     * ⚠️ A montage's blend keeps nothing when nothing changed: an edit that leaves the curve as it was (a key dragged and
     * snapped back) is not kept, and the equal curve kept before stays. That is still what was written — taken for another,
     * the next read gave a new working curve, and the curve editor window, on the old one, edited a curve nobody kept.
     */
    @Test
    void aHostThatKeepsNothingWhenNothingChangedKeepsTheWorkingCurve() {
        RichCurve[] kept = {curve(0f, 0f, 1f, 1f)};
        HeldCurve held = HeldCurve.ofCopy(() -> kept[0], value -> {
            if (!value.equals(kept[0])) {
                kept[0] = value;
            }
        });

        RichCurve working = held.get();
        held.set(working); // nothing changed
        assertSame(working, held.get(), "the curve being edited is still the one to edit");

        working.addKey(0.5f, 0.2f);
        held.set(working);
        assertEquals(3, kept[0].numKeys(), "so the next edit is kept");
    }

    /** An edit the host does not keep (a document that is not writable) is undone on the next read. */
    @Test
    void anEditThatIsNotKeptIsReadAgain() {
        RichCurve[] kept = {curve(0f, 0f, 1f, 1f)};
        HeldCurve held = HeldCurve.ofCopy(() -> kept[0], value -> {});

        RichCurve working = held.get();
        working.addKey(0.5f, 0.2f);
        held.set(working);
        RichCurve again = held.get();
        assertNotSame(working, again);
        assertEquals(kept[0], again);
    }

    /** What is kept changed under it — an undo — and the next read is of that. */
    @Test
    void aCurveChangedUnderItIsReadAgain() {
        RichCurve[] kept = {curve(0f, 0f, 1f, 1f)};
        HeldCurve held = HeldCurve.ofCopy(() -> kept[0], value -> kept[0] = value);
        RichCurve working = held.get();

        kept[0] = curve(0f, 1f, 1f, 0f);
        RichCurve again = held.get();
        assertNotSame(working, again);
        assertEquals(kept[0], again);
    }

    @Test
    void aCurveKeptAsTextIsReadOnceAndWrittenAsText() {
        String[] text = {RichCurveCodec.toText(curve(0f, 0f, 1f, 1f))};
        HeldCurve held = HeldCurve.ofText(() -> text[0], value -> text[0] = value);

        RichCurve working = held.get();
        assertEquals(RichCurveCodec.fromText(text[0]), working);
        assertSame(working, held.get());

        working.addKey(0.5f, 0.2f);
        held.set(working);
        assertEquals(RichCurveCodec.toText(working), text[0]);
        assertSame(working, held.get(), "its own text is not another curve");

        text[0] = RichCurveCodec.toText(curve(0f, 1f, 1f, 0f)); // an undo
        RichCurve again = held.get();
        assertNotSame(working, again);
        assertEquals(RichCurveCodec.fromText(text[0]), again);
    }

    /**
     * A blend's curve of no keys plays linear and is shown as that line — and kept as no keys until it is drawn: picking
     * Custom writes the mode alone. The shared curve is never the one given the line (a montage's default blend is one curve
     * behind every montage).
     */
    @Test
    void aCurveOfNoKeysIsShownAsTheGivenShapeAndKeptAsNone() {
        String[] text = {""};
        HeldCurve asText =
                HeldCurve.ofText(() -> text[0], value -> text[0] = value).showEmptyAs(CurvePresets::linear);
        RichCurve shown = asText.get();
        assertEquals(CurvePresets.linear(), shown);
        assertEquals("", text[0], "nothing written by showing it");

        shown.addKey(0.5f, 0.2f);
        asText.set(shown);
        assertEquals(3, RichCurveCodec.fromText(text[0]).numKeys(), "the first edit keeps the line's keys with it");

        RichCurve shared = new RichCurve();
        RichCurve[] kept = {shared};
        HeldCurve asCopy =
                HeldCurve.ofCopy(() -> kept[0], value -> kept[0] = value).showEmptyAs(CurvePresets::linear);
        assertEquals(CurvePresets.linear(), asCopy.get());
        assertTrue(shared.isEmpty(), "the shared curve is not given the line");
        assertSame(shared, kept[0]);
    }

    /** Every key deleted, it is the line again — what a curve of no keys plays — not a flat line that plays as another. */
    @Test
    void aCurveEditedDownToNoKeysIsShownAsTheGivenShape() {
        String[] text = {RichCurveCodec.toText(curve(0f, 0f, 0.5f, 0.2f, 1f, 1f))};
        HeldCurve held =
                HeldCurve.ofText(() -> text[0], value -> text[0] = value).showEmptyAs(CurvePresets::linear);
        RichCurve working = held.get();
        while (!working.isEmpty()) {
            working.deleteKey(working.lastKey());
        }
        held.set(held.get());
        assertEquals(CurvePresets.linear(), RichCurveCodec.fromText(text[0]));
    }
}
