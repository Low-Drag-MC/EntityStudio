package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveExtrapolation;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentWeightMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The curve asset editor's commands and selection ({@link CurveEditor}, doc 52 research {@code ue-curve-editor.md} §3–§4):
 * what each command does to the curve, to which keys, as how many undo steps, and how a click or a marquee changes what is
 * selected. Expected values worked out from Unreal's code.
 */
class CurveEditorTest {

    private static final float EPS = 1e-6f;

    /** A host that keeps the undo steps made, by name, as the asset tab does (a step only when the curve changed). */
    private static final class Host implements CurveEditor.Host {
        RichCurve curve;
        boolean canEdit = true;
        final List<String> steps = new ArrayList<>();
        int openChanges;
        @Nullable
        private CompoundTag before;

        @Override
        public String curveName() {
            return "Curve";
        }

        @Override
        public boolean canEdit() {
            return canEdit;
        }

        @Override
        public void beginChange() {
            openChanges++;
            if (before == null) {
                before = RichCurveCodec.writeCurve(curve);
            }
        }

        @Override
        public void endChange(Component name) {
            openChanges--;
            CompoundTag was = before;
            before = null;
            if (was != null && !was.equals(RichCurveCodec.writeCurve(curve))) {
                steps.add(name.getContents() instanceof TranslatableContents translatable ? translatable.getKey()
                        : name.getString());
            }
        }
    }

    private final Host host = new Host();

    private CurveEditor editor(RichCurve curve) {
        host.curve = curve;
        return new CurveEditor(curve, host);
    }

    private static RichCurveKey key(RichCurve curve, float time, float value, RichCurveInterpMode interp,
                                    RichCurveTangentMode mode) {
        RichCurveKey key = curve.addKey(time, value);
        key.interpMode = interp;
        key.tangentMode = mode;
        return key;
    }

    // ------------------------------------------------------------------------------------------------------ interpolation

    @Test
    void anInterpolationGoesToEveryKeyWithNoneSelectedElseToTheSelectionAsOneStep() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey b = curve.addKey(1, 2);
        RichCurveKey c = curve.addKey(2, 0);
        CurveEditor editor = editor(curve);
        editor.setKeyInterpolation(CurveEditor.Interpolation.AUTO);
        for (RichCurveKey key : List.of(a, b, c)) {
            assertEquals(RichCurveInterpMode.CUBIC, key.interpMode);
            assertEquals(RichCurveTangentMode.AUTO, key.tangentMode);
        }
        assertTrue(editor.isInterpolationCommon(CurveEditor.Interpolation.AUTO));
        assertEquals(List.of("es.curve_editor.undo.interp_auto"), host.steps);

        editor.selectAdd(b, CurveEditorSelection.KEY);
        editor.setKeyInterpolation(CurveEditor.Interpolation.CONSTANT);
        assertEquals(RichCurveInterpMode.CONSTANT, b.interpMode);
        assertEquals(RichCurveInterpMode.CUBIC, a.interpMode, "only the selection");
        assertTrue(editor.isInterpolationCommon(CurveEditor.Interpolation.CONSTANT), "the tick reads the selection");
        editor.deselectAllKeys();
        for (CurveEditor.Interpolation entry : CurveEditor.Interpolation.values()) {
            assertFalse(editor.isInterpolationCommon(entry), "with none selected every key counts: mixed");
        }
    }

    @Test
    void aSelectedHandleCountsAsItsKeyForCommands() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey b = curve.addKey(1, 1);
        CurveEditor editor = editor(curve);
        editor.selectAdd(b, CurveEditorSelection.LEAVE);
        editor.setKeyInterpolation(CurveEditor.Interpolation.LINEAR);
        editor.setKeyInterpolation(CurveEditor.Interpolation.USER);
        assertEquals(RichCurveInterpMode.CUBIC, b.interpMode);
        assertEquals(RichCurveInterpMode.LINEAR, a.interpMode);
        editor.deleteSelection();
        assertFalse(curve.contains(b), "Delete takes a key whose only selected part is a handle");
        assertTrue(editor.selection.isEmpty());
    }

    // ------------------------------------------------------------------------------------------------------ weighted

    @Test
    void weightedTangentsActOnTheSelectionOnlyAndTurnOnIfAnyCubicKeyHasNone() {
        RichCurve curve = new RichCurve();
        key(curve, 0, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        RichCurveKey b = key(curve, 1, 1, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        RichCurveKey linear = key(curve, 2, 0, RichCurveInterpMode.LINEAR, RichCurveTangentMode.AUTO);
        CurveEditor editor = editor(curve);
        curve.autoSetTangents();
        editor.toggleWeightedTangents();
        assertEquals(RichCurveTangentWeightMode.WEIGHTED_NONE, b.tangentWeightMode, "nothing selected: nothing happens");
        assertTrue(host.steps.isEmpty());

        editor.selectAdd(linear, CurveEditorSelection.KEY);
        assertFalse(editor.canToggleWeightedTangents(), "a Linear key alone cannot be weighted");
        editor.selectAdd(b, CurveEditorSelection.KEY);
        assertTrue(editor.canToggleWeightedTangents());
        editor.toggleWeightedTangents();
        assertEquals(RichCurveTangentWeightMode.WEIGHTED_BOTH, b.tangentWeightMode);
        assertEquals(RichCurveTangentMode.USER, b.tangentMode);
        float seeded = b.arriveTangentWeight;
        assertTrue(seeded > 0);
        editor.deselectAllKeys();
        editor.selectAdd(b, CurveEditorSelection.KEY);
        assertTrue(editor.isWeightedCommon());
        editor.toggleWeightedTangents();
        assertEquals(RichCurveTangentWeightMode.WEIGHTED_NONE, b.tangentWeightMode, "all weighted: off");
        assertEquals(seeded, b.arriveTangentWeight, "turning off keeps the weights");
        assertEquals(List.of("es.curve_editor.undo.toggle_weighted", "es.curve_editor.undo.toggle_weighted"), host.steps);
    }

    // ------------------------------------------------------------------------------------------------------ flatten, straighten

    @Test
    void flattenZeroesTheTangentsMakesAutoUserAndReseedsAWeightedKeysWeights() {
        RichCurve curve = new RichCurve();
        key(curve, 0, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        RichCurveKey sloped = key(curve, 1, 1, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        RichCurveKey neighbour = key(curve, 2, 2, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        RichCurveKey weighted = key(curve, 4, 1, RichCurveInterpMode.CUBIC, RichCurveTangentMode.USER);
        weighted.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_BOTH;
        weighted.arriveTangent = 2;
        weighted.leaveTangent = 2;
        weighted.arriveTangentWeight = 1;
        weighted.leaveTangentWeight = 1;
        curve.autoSetTangents();
        assertEquals(1f, sloped.leaveTangent, EPS, "((1 − 0) + (2 − 1)) / 2");
        neighbour.arriveTangent = 5;
        neighbour.leaveTangent = 5;
        CurveEditor editor = editor(curve);
        editor.selectAdd(sloped, CurveEditorSelection.KEY);
        editor.selectAdd(weighted, CurveEditorSelection.KEY);
        editor.flattenSelection();
        assertEquals(0f, sloped.arriveTangent);
        assertEquals(0f, sloped.leaveTangent);
        assertEquals(RichCurveTangentMode.USER, sloped.tangentMode);
        assertEquals(0f, weighted.arriveTangent);
        assertEquals(RichCurveTangentWeightMode.WEIGHTED_BOTH, weighted.tangentWeightMode, "unweighted and back");
        // reseeded from the now flat tangent over the 2 s to the key before; the last key has no leaving side to seed
        assertEquals(2f / 3f, weighted.arriveTangentWeight, EPS);
        assertEquals(1f, weighted.leaveTangentWeight, EPS);
        // the auto pass ran: the Auto key between them now reads ((2 − 1) + (1 − 2)) / (4 − 1)
        assertEquals(0f, neighbour.leaveTangent, EPS);
        assertEquals(List.of("es.curve_editor.undo.flatten"), host.steps);
    }

    @Test
    void straightenGivesBothTangentsTheirMeanAndKeepsABreakKeyBroken() {
        RichCurve curve = new RichCurve();
        key(curve, 0, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.USER);
        RichCurveKey broken = key(curve, 1, 1, RichCurveInterpMode.CUBIC, RichCurveTangentMode.BREAK);
        broken.arriveTangent = 1;
        broken.leaveTangent = 3;
        RichCurveKey linear = key(curve, 2, 0, RichCurveInterpMode.LINEAR, RichCurveTangentMode.AUTO);
        CurveEditor editor = editor(curve);
        editor.selectAdd(broken, CurveEditorSelection.KEY);
        editor.selectAdd(linear, CurveEditorSelection.KEY);
        editor.straightenSelection();
        assertEquals(2f, broken.arriveTangent);
        assertEquals(2f, broken.leaveTangent);
        assertEquals(RichCurveTangentMode.BREAK, broken.tangentMode, "only Auto becomes User");
        assertEquals(RichCurveTangentMode.AUTO, linear.tangentMode, "a Linear key has no tangents to straighten");
        assertEquals(List.of("es.curve_editor.undo.straighten"), host.steps);
    }

    // ------------------------------------------------------------------------------------------------------ delete, extrapolation

    @Test
    void deletingTheLastKeyLeavesTheValueAtZeroAsTheDefault() {
        RichCurve curve = new RichCurve();
        curve.addKey(-1, 0);
        curve.addKey(1, 2);
        CurveEditor editor = editor(curve);
        editor.selectAllKeys();
        editor.deleteSelection();
        assertEquals(0, curve.numKeys());
        assertEquals(1f, curve.defaultValue, EPS, "the curve read 1 at 0");
        assertEquals(List.of("es.curve_editor.undo.delete_keys"), host.steps);
    }

    @Test
    void preAndPostInfinityNeedASelection() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        curve.addKey(1, 1);
        CurveEditor editor = editor(curve);
        editor.setExtrapolation(RichCurveExtrapolation.CYCLE, true);
        assertEquals(RichCurveExtrapolation.CONSTANT, curve.preInfinityExtrap, "nothing selected: no curve to set it on");
        editor.selectAdd(a, CurveEditorSelection.KEY);
        editor.setExtrapolation(RichCurveExtrapolation.CYCLE, true);
        editor.setExtrapolation(RichCurveExtrapolation.OSCILLATE, false);
        assertEquals(RichCurveExtrapolation.CYCLE, curve.preInfinityExtrap);
        assertEquals(RichCurveExtrapolation.OSCILLATE, curve.postInfinityExtrap);
        assertEquals(RichCurveExtrapolation.CYCLE, editor.commonExtrapolation(true));
        assertEquals(List.of("es.curve_editor.undo.pre_cycle", "es.curve_editor.undo.post_oscillate"), host.steps);
    }

    // ------------------------------------------------------------------------------------------------------ adding keys

    @Test
    void addKeySnapsTimeAndValueSelectsANearbyKeyInsteadAndCarriesTheInterpolation() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = key(curve, 0, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        key(curve, 1, 0.8f, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        curve.autoSetTangents();
        CurveEditor editor = editor(curve);
        editor.setValueGridLines(() -> new CurveEditorGrid.Lines(List.of(0.0, 1.0), List.of("0", "1"),
                List.of(0.25, 0.5, 0.75)));
        editor.addKeyAt(0.04);
        assertEquals(2, curve.numKeys(), "0.04 snaps to 0 at 10 fps: the key there is selected instead");
        assertEquals(List.of(a), editor.selectedKeys());
        assertTrue(host.steps.isEmpty());

        assertEquals(0.4f, curve.eval(0.5f), EPS, "flat at both ends: halfway up to 0.8");
        editor.addKeyAt(0.53);
        assertEquals(3, curve.numKeys());
        RichCurveKey added = curve.key(1);
        assertEquals(0.5f, added.time, 1e-7f);
        assertEquals(0.5f, added.value, "the curve's 0.4 there, snapped to the nearest line, 0.5");
        assertEquals(RichCurveInterpMode.CUBIC, added.interpMode, "the key before it is cubic Auto");
        assertEquals(RichCurveTangentMode.AUTO, added.tangentMode);
        assertEquals(List.of(added), editor.selectedKeys());
        assertEquals(List.of("es.curve_editor.undo.add_key"), host.steps);
    }

    @Test
    void aKeyAddedAfterACubicUserKeyIsCubicAutoItsTangentsWorkedOut() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = key(curve, 0, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.USER);
        a.leaveTangent = 1;
        RichCurveKey b = key(curve, 1, 1, RichCurveInterpMode.CUBIC, RichCurveTangentMode.USER);
        b.arriveTangent = 1;
        CurveEditor editor = editor(curve);
        editor.setValueSnap(false);
        editor.addKeyAt(0.5);
        RichCurveKey inside = curve.key(1);
        assertEquals(RichCurveInterpMode.CUBIC, inside.interpMode);
        assertEquals(RichCurveTangentMode.AUTO, inside.tangentMode, "User is not carried over");
        assertEquals(0.5f, inside.value, EPS, "the line from (0, 0) to (1, 1)");
        assertEquals(1f, inside.leaveTangent, EPS, "((0.5 − 0) + (1 − 0.5)) / 1");
        assertEquals(1f, a.leaveTangent, "the User keys keep theirs");
        editor.addKeyAt(2.0);
        RichCurveKey outside = curve.key(3);
        assertEquals(2f, outside.time);
        assertEquals(1f, outside.value, "past the last key the curve holds its value");
        assertEquals(0f, outside.arriveTangent, "the last cubic Auto key arrives flat");
    }

    @Test
    void middleClickInsertingTakesTheSnappedMouseOrKeepsTheCurveAndLeavesItsChangeOpen() {
        RichCurve curve = new RichCurve();
        curve.addKey(0, 0);
        curve.addKey(1, 1);
        CurveEditor editor = editor(curve);
        editor.setValueGridLines(() -> new CurveEditorGrid.Lines(List.of(0.0, 1.0), List.of("0", "1"),
                List.of(0.25, 0.5, 0.75)));
        RichCurveKey free = editor.insertKey(0.31, 0.9, false);
        assertEquals(0.3f, free.time, 1e-7f);
        assertEquals(1f, free.value, "the mouse's 0.9 snapped to the nearest line");
        assertEquals(RichCurveInterpMode.LINEAR, free.interpMode);
        assertEquals(List.of(free), editor.selectedKeys());
        assertEquals(1, host.openChanges, "left open for the drag");
        editor.endChange(Component.translatable("es.curve_editor.undo.insert_and_move"));

        // the curve there before the key goes in: 1, from (0.3, 1) on to (1, 1)
        float there = curve.eval(0.7f);
        RichCurveKey kept = editor.insertKey(0.66, 0.0, true);
        assertEquals(0.7f, kept.time, 1e-7f);
        assertEquals(RichCurveTangentMode.USER, kept.tangentMode);
        assertEquals(there, kept.value, 1e-6f, "Ctrl: the value off the curve, not the mouse's 0");
        editor.endChange(Component.empty());

        RichCurve flat = new RichCurve();
        flat.addKey(0, 2);
        flat.addKey(1, 2);
        CurveEditor level = editor(flat);
        RichCurveKey onFlat = level.insertKey(0.5, 7, false);
        assertEquals(2f, onFlat.value, "a curve of one value takes that value");
        level.endChange(Component.empty());
    }

    /**
     * Unreal's nested transactions: a command run while a drag's change is open goes into the drag's step, named as the drag
     * — not a step of its own that leaves the rest of the drag in none.
     */
    @Test
    void aCommandMidDragGoesIntoTheDragsStep() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        curve.addKey(1, 1);
        CurveEditor editor = editor(curve);
        editor.selectAdd(a, CurveEditorSelection.KEY);
        editor.beginChange();
        assertTrue(editor.changeOpen());
        a.value = 0.5f;
        editor.setKeyInterpolation(CurveEditor.Interpolation.CONSTANT);
        assertTrue(host.steps.isEmpty(), "inside the drag's change: no step yet");
        a.value = 0.25f;
        editor.endChange(Component.translatable("es.curve_editor.undo.move_key"));
        assertFalse(editor.changeOpen());
        assertEquals(List.of("es.curve_editor.undo.move_key"), host.steps, "one step, the drag's");
        assertEquals(0, host.openChanges);
    }

    // ------------------------------------------------------------------------------------------------------ key fields

    @Test
    void aTypedTimeMovesEverySelectedKeyThereStackingThem() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey b = curve.addKey(1, 1);
        CurveEditor editor = editor(curve);
        editor.selectAllKeys();
        assertNull(editor.sharedKeyValue(true), "different times: Multiple Values");
        editor.setSelectedKeys(true, 3);
        assertEquals(3f, a.time);
        assertEquals(3f, b.time);
        assertEquals(1f, b.value, "each keeps its value");
        assertEquals(3f, editor.sharedKeyValue(true));
        editor.setSelectedKeys(true, 3);
        assertEquals(List.of("es.curve_editor.undo.edit_time"), host.steps, "the same again is no step");
        editor.setSelectedKeys(false, 4);
        assertEquals(4f, a.value);
        assertEquals(List.of("es.curve_editor.undo.edit_time", "es.curve_editor.undo.edit_value"), host.steps);
    }

    // ------------------------------------------------------------------------------------------------------ filters

    @Test
    void aFilterRunsOnTheSelectionAndSelectsWhatItGivesBackOrOnEveryKeyLeavingTheSelectionAlone() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey middle = curve.addKey(1, 1);
        RichCurveKey c = curve.addKey(2, 2);
        CurveEditor editor = editor(curve);
        editor.selectAdd(a, CurveEditorSelection.KEY);
        editor.selectAdd(c, CurveEditorSelection.KEY);
        editor.applyFilter(false);
        assertFalse(curve.contains(middle), "every key between the selected ones is looked at");
        assertEquals(List.of(a, c), editor.selectedKeys());
        assertEquals(List.of("es.curve_editor.undo.filtered_curves"), host.steps);

        RichCurve other = new RichCurve();
        RichCurveKey x = other.addKey(0, 0);
        other.addKey(1, 1);
        other.addKey(2, 2);
        CurveEditor all = editor(other);
        all.applyFilter(false);
        assertEquals(2, other.numKeys());
        assertTrue(all.selection.isEmpty(), "nothing was selected: nothing is");
        assertTrue(other.contains(x));
    }

    // ------------------------------------------------------------------------------------------------------ selection

    @Test
    void aPressOnAPartOfASelectedKeyWidensTheSelectionToThatPartOfEverySelectedKey() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey b = curve.addKey(1, 1);
        RichCurveKey c = curve.addKey(2, 0);
        CurveEditor editor = editor(curve);
        editor.selectByClick(a, CurveEditorSelection.KEY, false, false, false);
        editor.selectByClick(b, CurveEditorSelection.KEY, true, false, false);
        assertEquals(List.of(a, b), editor.selection.keys(), "Shift adds");
        editor.selectByClick(a, CurveEditorSelection.KEY, false, false, false);
        assertEquals(List.of(a, b), editor.selection.keys(), "a selected key pressed: the selection kept, to drag");
        editor.selectByClick(b, CurveEditorSelection.LEAVE, false, false, false);
        assertEquals(CurveEditorSelection.LEAVE, editor.selection.flagsOf(a),
                "the leaving handle of every selected key instead, so they turn together");
        assertEquals(CurveEditorSelection.LEAVE, editor.selection.flagsOf(b));
        editor.selectByClick(c, CurveEditorSelection.ARRIVE, false, false, false);
        assertEquals(List.of(c), editor.selection.keys(), "a part of an unselected key: it alone");
        assertEquals(CurveEditorSelection.ARRIVE, editor.selection.flagsOf(c));
        editor.selectByClick(c, CurveEditorSelection.ARRIVE, false, false, true);
        assertTrue(editor.selection.isEmpty(), "Ctrl toggles it off — and an emptied selection is none");
        editor.selectByClick(a, CurveEditorSelection.KEY, false, false, false);
        editor.selectByClick(a, CurveEditorSelection.KEY, false, true, false);
        assertTrue(editor.selection.isEmpty(), "Alt takes away");
    }

    /** Unreal's {@code Toggle}: Ctrl on a part of a key selected in another part takes that part away — never adds it. */
    @Test
    void ctrlOnAnotherPartOfASelectedKeyAddsNothing() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey b = curve.addKey(1, 1);
        CurveEditor editor = editor(curve);
        editor.selectByClick(a, CurveEditorSelection.KEY, false, false, false);
        editor.selectByClick(a, CurveEditorSelection.LEAVE, false, false, true);
        assertEquals(CurveEditorSelection.KEY, editor.selection.flagsOf(a), "selected already: the handle not added");
        editor.selectByClick(b, CurveEditorSelection.LEAVE, false, false, true);
        assertEquals(CurveEditorSelection.LEAVE, editor.selection.flagsOf(b), "not selected: added");
        editor.selectByClick(a, CurveEditorSelection.KEY, false, false, true);
        assertEquals(List.of(b), editor.selection.keys(), "the part it has: taken away");
    }

    @Test
    void aClickOnTheCurveSelectsAllItsKeysTheModifiersAddingTakingOrToggling() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey b = curve.addKey(1, 1);
        CurveEditor editor = editor(curve);
        editor.selectAdd(a, CurveEditorSelection.LEAVE);
        editor.selectCurveByClick(false, false, false);
        assertEquals(CurveEditorSelection.KEY, editor.selection.flagsOf(a), "plainly: the keys alone, as keys");
        assertEquals(CurveEditorSelection.KEY, editor.selection.flagsOf(b));
        editor.selectCurveByClick(false, true, false);
        assertTrue(editor.selection.isEmpty());
        editor.selectAdd(a, CurveEditorSelection.KEY);
        editor.selectCurveByClick(false, false, true);
        assertEquals(List.of(b), editor.selection.keys(), "Ctrl toggles each");
    }

    @Test
    void aMarqueePrefersKeysUnlessAddingToHandlesAndShiftDropsTheOtherKind() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey b = curve.addKey(1, 1);
        CurveEditor editor = editor(curve);
        CurveEditorSelection.Handle aKey = new CurveEditorSelection.Handle(a, CurveEditorSelection.KEY);
        CurveEditorSelection.Handle aLeave = new CurveEditorSelection.Handle(a, CurveEditorSelection.LEAVE);
        CurveEditorSelection.Handle bArrive = new CurveEditorSelection.Handle(b, CurveEditorSelection.ARRIVE);
        editor.selectByMarquee(List.of(aKey, aLeave, bArrive), false, false, false);
        assertEquals(List.of(a), editor.selection.keys(), "keys in it: only the keys");
        assertEquals(CurveEditorSelection.KEY, editor.selection.flagsOf(a));

        editor.selectByMarquee(List.of(aLeave, bArrive), false, false, false);
        assertEquals(CurveEditorSelection.LEAVE, editor.selection.flagsOf(a), "no keys in it: the handles");
        assertEquals(CurveEditorSelection.ARRIVE, editor.selection.flagsOf(b));

        editor.selectByMarquee(List.of(aKey), true, false, false);
        assertEquals(CurveEditorSelection.LEAVE, editor.selection.flagsOf(a),
                "Shift onto handles alone: handles preferred, the key in it not added");
        assertEquals(CurveEditorSelection.ARRIVE, editor.selection.flagsOf(b));

        editor.selectByMarquee(List.of(aKey), false, false, false);
        editor.selectByMarquee(List.of(new CurveEditorSelection.Handle(b, CurveEditorSelection.KEY), bArrive), true, false,
                false);
        assertEquals(List.of(a, b), editor.selection.keys(), "Shift onto keys: keys preferred, the handle in it dropped");
        assertEquals(CurveEditorSelection.KEY, editor.selection.flagsOf(b));

        editor.selectByMarquee(List.of(), false, false, false);
        assertTrue(editor.selection.isEmpty(), "an empty marquee with no modifier clears");
    }

    @Test
    void nothingOnACurveThatTakesNoEditCanBeSelectedOrChanged() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        CurveEditor editor = editor(curve);
        editor.selectAdd(a, CurveEditorSelection.KEY);
        host.canEdit = false;
        editor.cleanseSelection();
        assertTrue(editor.selection.isEmpty(), "a curve locked under its selection drops it");
        editor.selectAllKeys();
        editor.selectByClick(a, CurveEditorSelection.KEY, false, false, false);
        assertTrue(editor.selection.isEmpty());
        editor.setKeyInterpolation(CurveEditor.Interpolation.CONSTANT);
        editor.addKeyAt(0.5);
        editor.applyFilter(true);
        assertEquals(1, curve.numKeys());
        assertEquals(RichCurveInterpMode.LINEAR, a.interpMode);
        assertTrue(host.steps.isEmpty());
    }

    @Test
    void anUndoReplacingTheKeysDropsTheOldOnesFromTheSelection() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        CurveEditor editor = editor(curve);
        editor.selectAdd(a, CurveEditorSelection.KEY);
        RichCurveCodec.readCurve(RichCurveCodec.writeCurve(curve), curve);
        editor.cleanseSelection();
        assertTrue(editor.selection.isEmpty());
        assertNotNull(curve.key(0));
        assertSame(curve, editor.curve());
    }
}
