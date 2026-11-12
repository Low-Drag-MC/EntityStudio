package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveExtrapolation;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentWeightMode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>What the curve asset editor does, without its widgets</b> — Unreal's {@code FCurveEditor} ({@code CurveEditor.cpp}) with
 * the commands its panel binds ({@code SCurveEditorPanel.cpp:349-493}) and its view's key and selection handling
 * ({@code SInteractiveCurveEditorView.cpp}), for one curve: the selection and how a click, a marquee or a command changes it,
 * the snapping, and every command — interpolation, weighted tangents, flatten, straighten, delete, copy, cut, paste, Smart Snap,
 * pre/post-infinity, adding a key, the filters, the key fields. {@link CurveEditorPanel} and {@link CurveEditorView} are its
 * widgets.
 *
 * <p>As Unreal has it but stated: commands that need a selection — Pre/Post-Infinity, Weighted Tangents, Flatten, Straighten —
 * do nothing with none, while an interpolation with none selected goes to every key; a curve that takes no edit has nothing
 * selectable. Unlike Unreal, choosing what is selected is not an undo step, and an emptied selection is no selection
 * (doc 52 §4.18).
 */
public final class CurveEditor {

    /** What the editor edits for — Unreal's curve owner and transaction system, for one curve. */
    public interface Host {
        /** What the curve is called: the plot's caption, the hover text, the curve menu. */
        String curveName();

        /** Whether it takes edits; false: nothing can be selected or added, no filter runs. */
        boolean canEdit();

        /** Before a change: the curve as it is, remembered once until {@link #endChange}. */
        void beginChange();

        /** After the change begun: one undo step named {@code name}, if the curve changed. */
        void endChange(Component name);
    }

    /** Unreal's interpolation commands ({@code CurveEditorCommands.cpp:30-35}), in the order its menus list them. */
    public enum Interpolation {
        AUTO(
                RichCurveInterpMode.CUBIC,
                RichCurveTangentMode.AUTO,
                "es.curve_editor.interp.auto",
                "es.curve_editor.interp.auto.tips",
                "es.curve_editor.undo.interp_auto",
                GLFW.GLFW_KEY_1),
        USER(
                RichCurveInterpMode.CUBIC,
                RichCurveTangentMode.USER,
                "es.curve_editor.interp.user",
                "es.curve_editor.interp.user.tips",
                "es.curve_editor.undo.interp_user",
                GLFW.GLFW_KEY_2),
        BREAK(
                RichCurveInterpMode.CUBIC,
                RichCurveTangentMode.BREAK,
                "es.curve_editor.interp.break",
                "es.curve_editor.interp.break.tips",
                "es.curve_editor.undo.interp_break",
                GLFW.GLFW_KEY_3),
        LINEAR(
                RichCurveInterpMode.LINEAR,
                RichCurveTangentMode.AUTO,
                "es.curve_editor.interp.linear",
                "es.curve_editor.interp.linear.tips",
                "es.curve_editor.undo.interp_linear",
                GLFW.GLFW_KEY_4),
        CONSTANT(
                RichCurveInterpMode.CONSTANT,
                RichCurveTangentMode.AUTO,
                "es.curve_editor.interp.constant",
                "es.curve_editor.interp.constant.tips",
                "es.curve_editor.undo.interp_constant",
                GLFW.GLFW_KEY_5);

        public final RichCurveInterpMode interpMode;
        public final RichCurveTangentMode tangentMode;
        final String nameKey;
        final String tipsKey;
        final String undoKey;
        final int keyCode;

        Interpolation(
                RichCurveInterpMode interpMode,
                RichCurveTangentMode tangentMode,
                String nameKey,
                String tipsKey,
                String undoKey,
                int keyCode) {
            this.interpMode = interpMode;
            this.tangentMode = tangentMode;
            this.nameKey = nameKey;
            this.tipsKey = tipsKey;
            this.undoKey = undoKey;
            this.keyCode = keyCode;
        }
    }

    /** The filter window's filters, in its order. */
    public enum Filter {
        BAKE("es_curve_filter_bake", "es.curve_editor.filter.bake"),
        SIMPLIFY("es_curve_filter_simplify", "es.curve_editor.filter.simplify"),
        SMART_REDUCE("es_curve_filter_smart_reduce", "es.curve_editor.filter.smart_reduce"),
        SMART_SNAP("es_curve_filter_smart_snap", "es.curve_editor.filter.smart_snap");

        final String id;
        final String nameKey;

        Filter(String id, String nameKey) {
            this.id = id;
            this.nameKey = nameKey;
        }
    }

    /** Unreal's {@code ECurveEditorPasteMode}. */
    public enum PasteMode {
        /** The keys between the first and last pasted replaced. */
        OVERWRITE_RANGE,
        /** The keys kept, but for one at a pasted key's very time. */
        MERGE
    }

    /** The filters' settings — Unreal's filter class default objects: kept for the session, shared by every editor. */
    static final CurveEditorFilters.BakeSettings BAKE_SETTINGS = new CurveEditorFilters.BakeSettings();

    static final CurveEditorFilters.SimplifySettings SIMPLIFY_SETTINGS = new CurveEditorFilters.SimplifySettings();
    static final CurveEditorFilters.SmartReduceSettings SMART_REDUCE_SETTINGS =
            new CurveEditorFilters.SmartReduceSettings();

    private static final CurveEditorGrid.Lines NO_LINES = new CurveEditorGrid.Lines(List.of(), List.of(), List.of());

    private final RichCurve curve;
    private final Host host;
    public final CurveEditorModel model;
    public final CurveEditorSelection selection = new CurveEditorSelection();

    // Unreal's FCurveEditor attributes: this editor's own, afresh each time it opens (CurveEditor.cpp:93-95)
    private boolean timeSnap = true;
    private boolean valueSnap = true;
    private double timeSnapRate = 10.0;

    @Nullable
    private Double gridSpacing;
    /** The value grid as the plot draws it now — what value snapping lands on. */
    private Supplier<CurveEditorGrid.Lines> valueGridLines = () -> NO_LINES;
    /** How deep the changes begun and not yet ended go ({@link #beginChange}). */
    private int openChanges;

    public CurveEditor(RichCurve curve, Host host) {
        this.curve = curve;
        this.host = host;
        this.model = new CurveEditorModel(curve, () -> !host.canEdit());
    }

    // ------------------------------------------------------------------------------------------------------------ the
    // state

    public RichCurve curve() {
        return curve;
    }

    public String curveName() {
        return host.curveName();
    }

    /** Whether the curve takes edits — Unreal's {@code !IsReadOnly()}. */
    public boolean editable() {
        return !model.isReadOnly();
    }

    public boolean timeSnap() {
        return timeSnap;
    }

    public void setTimeSnap(boolean on) {
        timeSnap = on;
    }

    public boolean valueSnap() {
        return valueSnap;
    }

    public void setValueSnap(boolean on) {
        valueSnap = on;
    }

    /** Frames a second the time snaps to — and the time grid is drawn from. */
    public double timeSnapRate() {
        return timeSnapRate;
    }

    public void setTimeSnapRate(double fps) {
        if (fps > 0 && Double.isFinite(fps)) {
            timeSnapRate = fps;
        }
    }

    /** The value grid's fixed spacing, or null for Automatic. */
    @Nullable
    public Double gridSpacing() {
        return gridSpacing;
    }

    /** A spacing of 0 or less is refused: Unreal's grid never finishes drawing one. */
    public void setGridSpacing(@Nullable Double spacing) {
        if (spacing == null || (spacing > 0 && Double.isFinite(spacing))) {
            gridSpacing = spacing;
        }
    }

    void setValueGridLines(Supplier<CurveEditorGrid.Lines> lines) {
        valueGridLines = lines;
    }

    /** Unreal's {@code FCurveSnapMetrics::SnapInputSeconds}: on, the nearest frame of the snapping rate. */
    public double snapTime(double time) {
        return timeSnap ? CurveEditorGrid.snapTime(time, timeSnapRate) : time;
    }

    /** Unreal's {@code SnapOutput}: on, the nearest line of the value grid as drawn now. */
    public double snapValue(double value) {
        return valueSnap ? CurveEditorGrid.snapValue(value, valueGridLines.get()) : value;
    }

    // ------------------------------------------------------------------------------------------------------------
    // changes

    /**
     * Unreal's nested transactions ({@code UTransBuffer::Begin}/{@code End}): only the outermost change reaches the host,
     * under its own name — a command pressed mid-drag goes into the drag's step.
     */
    void beginChange() {
        if (openChanges++ == 0) {
            host.beginChange();
        }
    }

    void endChange(Component name) {
        if (openChanges > 0 && --openChanges == 0) {
            host.endChange(name);
        }
    }

    /** Whether a change is open — a drag's, from where it starts to the release; Unreal refuses to undo then. */
    public boolean changeOpen() {
        return openChanges > 0;
    }

    /** One undo step named {@code nameKey} around {@code edit} — Unreal's scoped transaction. */
    private void change(String nameKey, Runnable edit) {
        beginChange();
        try {
            edit.run();
        } finally {
            endChange(Component.translatable(nameKey));
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // selection

    /** Unreal's {@code FSelectionCleanser}: keys an undo or a filter took away no longer selected, nothing on a locked curve. */
    public void cleanseSelection() {
        selection.retainKeysOf(curve);
        if (!editable()) {
            selection.clear();
        }
    }

    /** Unreal's {@code FCurveEditorSelection::Add}: nothing on a curve that takes no edit. */
    public void selectAdd(RichCurveKey key, int parts) {
        if (editable() && curve.contains(key)) {
            selection.add(key, parts);
        }
    }

    /** Unreal's {@code Toggle}: nothing on a curve that takes no edit. */
    public void selectToggle(RichCurveKey key, int parts) {
        if (editable() && curve.contains(key)) {
            selection.toggle(key, parts);
        }
    }

    /** "Select All Keys" (Ctrl+A): every key, as a key. */
    public void selectAllKeys() {
        selection.clear();
        for (RichCurveKey key : curve.keys()) {
            selectAdd(key, CurveEditorSelection.KEY);
        }
    }

    /** "Deselect All Keys" (Ctrl+D). */
    public void deselectAllKeys() {
        selection.clear();
    }

    /** "Invert Selection" (Ctrl+I): with keys selected, every other key instead — as keys. */
    public void invertSelection() {
        if (selection.isEmpty()) {
            return;
        }
        List<RichCurveKey> previously = selection.keys();
        selection.clear();
        for (RichCurveKey key : curve.keys()) {
            if (!previously.contains(key)) {
                selectAdd(key, CurveEditorSelection.KEY);
            }
        }
    }

    /** The selected keys still on the curve, in the order selected. */
    public List<RichCurveKey> selectedKeys() {
        List<RichCurveKey> keys = new ArrayList<>();
        for (RichCurveKey key : selection.keys()) {
            if (curve.contains(key)) {
                keys.add(key);
            }
        }
        return keys;
    }

    /**
     * Unreal's {@code HandleDirectKeySelectionByMouse} ({@code SInteractiveCurveEditorView.cpp:1497-1609}) — a press on a key
     * or a handle: Shift adds, Alt takes away, Ctrl toggles; plainly, a part of a key already selected some way widens the
     * selection to that part of every selected key (so they turn together) — a key part keeps the whole selection — and anything
     * else is selected alone.
     */
    public void selectByClick(RichCurveKey key, int type, boolean shift, boolean alt, boolean control) {
        if (shift) {
            selectAdd(key, type);
        } else if (alt) {
            selection.remove(key, type);
        } else if (control) {
            selectToggle(key, type);
        } else if (selection.flagsOf(key) != 0) {
            if (type == CurveEditorSelection.LEAVE || type == CurveEditorSelection.ARRIVE) {
                int opposite =
                        type == CurveEditorSelection.LEAVE ? CurveEditorSelection.ARRIVE : CurveEditorSelection.LEAVE;
                List<RichCurveKey> others = new ArrayList<>();
                for (RichCurveKey selected : selection.keys()) {
                    // not the keys selected only on the other side
                    if (selection.flagsOf(selected) != opposite) {
                        others.add(selected);
                    }
                }
                if (!selection.isSelected(key, type)) {
                    selection.clear();
                }
                for (RichCurveKey other : others) {
                    selectAdd(other, type);
                }
                selectAdd(key, type);
            } else if (!selection.isSelected(key, CurveEditorSelection.KEY)) {
                List<RichCurveKey> others = selection.keys();
                selection.clear();
                for (RichCurveKey other : others) {
                    selectAdd(other, CurveEditorSelection.KEY);
                }
                selectAdd(key, CurveEditorSelection.KEY);
            }
        } else {
            selection.clear();
            selectAdd(key, type);
        }
    }

    /**
     * A click on the curve away from its points ({@code SInteractiveCurveEditorView.cpp:1822-1885}): all its keys — Shift adds
     * them, Alt takes them away, Ctrl toggles them, plainly they alone.
     */
    public void selectCurveByClick(boolean shift, boolean alt, boolean control) {
        if (!shift && !alt && !control) {
            selection.clear();
        }
        for (RichCurveKey key : curve.keys()) {
            if (shift) {
                selectAdd(key, CurveEditorSelection.KEY);
            } else if (alt) {
                selection.remove(key, CurveEditorSelection.KEY);
            } else if (control) {
                selectToggle(key, CurveEditorSelection.KEY);
            } else {
                selectAdd(key, CurveEditorSelection.KEY);
            }
        }
    }

    /**
     * Unreal's marquee release ({@code CurveEditorDragOperation_Marquee.cpp:184-251}) over the points it found: no modifier
     * replaces the selection; keys are preferred to handles unless the selection being added to holds only handles; Shift adds
     * (dropping whichever of keys and handles is not preferred), Alt takes away, Ctrl toggles.
     */
    public void selectByMarquee(List<CurveEditorSelection.Handle> points, boolean shift, boolean alt, boolean control) {
        boolean anyModifier = shift || alt || control;
        if (!anyModifier) {
            selection.clear();
        }
        boolean selectionHasKeys = false;
        boolean selectionHasTangents = false;
        for (RichCurveKey key : selection.keys()) {
            int flags = selection.flagsOf(key);
            selectionHasKeys |= flags == CurveEditorSelection.KEY;
            selectionHasTangents |= flags == CurveEditorSelection.ARRIVE || flags == CurveEditorSelection.LEAVE;
        }
        boolean preferPoints;
        boolean preferTangents;
        if (selectionHasKeys && selectionHasTangents) {
            preferPoints = false;
            preferTangents = false;
        } else {
            boolean marqueeHasKeys = points.stream().anyMatch(point -> point.type() == CurveEditorSelection.KEY);
            // Unreal's three cases as it writes them (GetSelectionPreferences)
            preferPoints = (marqueeHasKeys && !anyModifier)
                    || (anyModifier && selectionHasKeys)
                    || (marqueeHasKeys && anyModifier && !selectionHasTangents);
            preferTangents = !preferPoints && anyModifier && selectionHasTangents;
        }
        if (shift) {
            // adding to the selection: only keys, or only handles
            for (RichCurveKey key : selection.keys()) {
                int flags = selection.flagsOf(key);
                if (preferPoints == (flags != CurveEditorSelection.KEY)) {
                    selection.remove(key, flags);
                }
            }
        }
        for (CurveEditorSelection.Handle point : points) {
            boolean isKey = point.type() == CurveEditorSelection.KEY;
            if (alt) {
                selection.remove(point.key(), point.type());
            } else if (control) {
                if (!preferPoints || isKey) {
                    selectToggle(point.key(), point.type());
                }
            } else if (preferPoints) {
                if (isKey) {
                    selectAdd(point.key(), point.type());
                }
            } else if (preferTangents) {
                if (!isKey) {
                    selectAdd(point.key(), point.type());
                }
            } else {
                selectAdd(point.key(), point.type());
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // commands

    /**
     * The common attributes — Unreal's {@code UpdateCommonCurveInfo} ({@code AttributeAccumulationUtils.cpp:12-97}): of the
     * selected keys, or of every key when none is; each attribute kept only where every key has it the same.
     */
    CurveEditorModel.KeyAttributes commonKeyAttributes() {
        CurveEditorModel.KeyAttributes common = null;
        for (RichCurveKey key : selection.isEmpty() ? curve.keys() : selectedKeys()) {
            CurveEditorModel.KeyAttributes attributes = model.keyAttributes(key, true);
            common = common == null ? attributes : maskCommon(common, attributes);
        }
        return common == null ? new CurveEditorModel.KeyAttributes() : common;
    }

    /** Unreal's {@code FKeyAttributes::MaskCommon}. */
    private static CurveEditorModel.KeyAttributes maskCommon(
            CurveEditorModel.KeyAttributes a, CurveEditorModel.KeyAttributes b) {
        CurveEditorModel.KeyAttributes common = new CurveEditorModel.KeyAttributes();
        common.interpMode = a.interpMode == b.interpMode ? a.interpMode : null;
        common.tangentMode = a.tangentMode == b.tangentMode ? a.tangentMode : null;
        common.tangentWeightMode = a.tangentWeightMode == b.tangentWeightMode ? a.tangentWeightMode : null;
        common.arriveTangent =
                a.arriveTangent != null && a.arriveTangent.equals(b.arriveTangent) ? a.arriveTangent : null;
        common.leaveTangent = a.leaveTangent != null && a.leaveTangent.equals(b.leaveTangent) ? a.leaveTangent : null;
        common.arriveTangentWeight =
                a.arriveTangentWeight != null && a.arriveTangentWeight.equals(b.arriveTangentWeight)
                        ? a.arriveTangentWeight
                        : null;
        common.leaveTangentWeight = a.leaveTangentWeight != null && a.leaveTangentWeight.equals(b.leaveTangentWeight)
                ? a.leaveTangentWeight
                : null;
        return common;
    }

    /** Unreal's {@code CanSetKeyInterpolation}: the curve has keys. */
    public boolean canSetKeyInterpolation() {
        return curve.numKeys() > 0;
    }

    /** Whether the keys in scope all have this interpolation (and, cubic, this tangent mode) — the entry's tick. */
    public boolean isInterpolationCommon(Interpolation entry) {
        CurveEditorModel.KeyAttributes common = commonKeyAttributes();
        if (common.interpMode != entry.interpMode) {
            return false;
        }
        return entry.interpMode != RichCurveInterpMode.CUBIC || common.tangentMode == entry.tangentMode;
    }

    /**
     * Unreal's {@code HandleSetKeyAttributesCommand} ({@code SCurveEditorPanel.cpp:974-1017}): the selected keys — or every key
     * when none is — given the interpolation and the mode in one go, the tangents worked out once. "Set Interp Auto", …
     */
    public void setKeyInterpolation(Interpolation entry) {
        if (!canSetKeyInterpolation()) {
            return;
        }
        List<RichCurveKey> keys = selection.isEmpty() ? new ArrayList<>(curve.keys()) : selectedKeys();
        change(
                entry.undoKey,
                () -> model.setKeyAttributes(
                        keys,
                        List.of(new CurveEditorModel.KeyAttributes()
                                .interp(entry.interpMode)
                                .tangentMode(entry.tangentMode))));
    }

    /** Unreal's {@code CanToggleWeightedTangents}: a key in scope is cubic, and the curve has keys. */
    public boolean canToggleWeightedTangents() {
        if (!canSetKeyInterpolation()) {
            return false;
        }
        for (RichCurveKey key : selection.isEmpty() ? curve.keys() : selectedKeys()) {
            if (model.keyAttributes(key, true).tangentWeightMode != null) {
                return true;
            }
        }
        return false;
    }

    /** Weighted Tangents' tick: every key in scope cubic and weighted both sides. */
    public boolean isWeightedCommon() {
        CurveEditorModel.KeyAttributes common = commonKeyAttributes();
        return common.interpMode == RichCurveInterpMode.CUBIC
                && common.tangentWeightMode == RichCurveTangentWeightMode.WEIGHTED_BOTH;
    }

    /**
     * Unreal's {@code ToggleWeightedTangents} ({@code SCurveEditorPanel.cpp:1066-1118}), Ctrl+W: on the selected keys only —
     * weights on both sides if any cubic one has none, else off.
     */
    public void toggleWeightedTangents() {
        List<RichCurveKey> keys = selectedKeys();
        if (keys.isEmpty()) {
            return;
        }
        RichCurveTangentWeightMode target = RichCurveTangentWeightMode.WEIGHTED_NONE;
        for (RichCurveKey key : keys) {
            CurveEditorModel.KeyAttributes attributes = model.keyAttributes(key, true);
            if (attributes.tangentWeightMode != null
                    && attributes.arriveTangentWeight == null
                    && attributes.leaveTangentWeight == null) {
                target = RichCurveTangentWeightMode.WEIGHTED_BOTH;
                break;
            }
        }
        RichCurveTangentWeightMode mode = target;
        change(
                "es.curve_editor.undo.toggle_weighted",
                () -> model.setKeyAttributes(keys, List.of(new CurveEditorModel.KeyAttributes().weightMode(mode))));
    }

    /** Unreal's {@code CanFlattenOrStraightenSelection}: something selected. */
    public boolean canFlattenOrStraighten() {
        return !selection.isEmpty() && editable();
    }

    /**
     * Unreal's {@code FlattenSelection} ({@code CurveEditor.cpp:2065-2135}), 6: each selected key with tangents — both made 0,
     * Auto made User; a weighted one turned unweighted and back, its weights seeded afresh.
     */
    public void flattenSelection() {
        List<RichCurveKey> keys = new ArrayList<>();
        List<CurveEditorModel.KeyAttributes> attributes = new ArrayList<>();
        List<RichCurveKey> weightedKeys = new ArrayList<>();
        for (RichCurveKey key : selectedKeys()) {
            CurveEditorModel.KeyAttributes set = model.keyAttributes(key, true);
            if (set.tangentMode == null || (set.arriveTangent == null && set.leaveTangent == null)) {
                continue;
            }
            set.arrive(0.f).leave(0.f);
            if (set.tangentMode == RichCurveTangentMode.AUTO || set.tangentMode == RichCurveTangentMode.SMART_AUTO) {
                set.tangentMode(RichCurveTangentMode.USER);
            }
            if (set.tangentWeightMode != null && set.tangentWeightMode != RichCurveTangentWeightMode.WEIGHTED_NONE) {
                set.weightMode(RichCurveTangentWeightMode.WEIGHTED_NONE);
                weightedKeys.add(key);
            }
            keys.add(key);
            attributes.add(set);
        }
        change("es.curve_editor.undo.flatten", () -> {
            if (!keys.isEmpty()) {
                model.setKeyAttributes(keys, attributes);
                if (!weightedKeys.isEmpty()) {
                    model.setKeyAttributes(
                            weightedKeys,
                            List.of(new CurveEditorModel.KeyAttributes()
                                    .weightMode(RichCurveTangentWeightMode.WEIGHTED_BOTH)));
                }
            }
        });
    }

    /**
     * Unreal's {@code StraightenSelection} ({@code CurveEditor.cpp:2137-2180}): each selected key with both tangents given their
     * mean, Auto made User.
     */
    public void straightenSelection() {
        List<RichCurveKey> keys = new ArrayList<>();
        List<CurveEditorModel.KeyAttributes> attributes = new ArrayList<>();
        for (RichCurveKey key : selectedKeys()) {
            CurveEditorModel.KeyAttributes set = model.keyAttributes(key, true);
            if (set.tangentMode == null || set.arriveTangent == null || set.leaveTangent == null) {
                continue;
            }
            float tangent = (set.leaveTangent + set.arriveTangent) * 0.5f;
            set.arrive(tangent).leave(tangent);
            if (set.tangentMode == RichCurveTangentMode.AUTO || set.tangentMode == RichCurveTangentMode.SMART_AUTO) {
                set.tangentMode(RichCurveTangentMode.USER);
            }
            keys.add(key);
            attributes.add(set);
        }
        change("es.curve_editor.undo.straighten", () -> {
            if (!keys.isEmpty()) {
                model.setKeyAttributes(keys, attributes);
            }
        });
    }

    /**
     * Unreal's {@code DeleteSelection} ({@code CurveEditor.cpp:2036-2063}), Delete: every selected key — a handle selected is
     * its key — the value at 0 kept as the default when none is left; the selection cleared.
     */
    public void deleteSelection() {
        List<RichCurveKey> keys = selectedKeys();
        if (keys.isEmpty() || !editable()) {
            return;
        }
        change("es.curve_editor.undo.delete_keys", () -> model.removeKeys(keys, 0.0f));
        selection.clear();
    }

    /** The common pre- or post-infinity — of this curve, the only one there is. */
    public RichCurveExtrapolation commonExtrapolation(boolean pre) {
        return pre ? curve.preInfinityExtrap : curve.postInfinityExtrap;
    }

    /**
     * Unreal's {@code SetCurveAttributes} ({@code SCurveEditorPanel.cpp:1019-1034}): the extrapolation set on the curves with
     * keys selected — so with none selected, nothing happens.
     */
    public void setExtrapolation(RichCurveExtrapolation mode, boolean pre) {
        if (selection.isEmpty() || !canSetKeyInterpolation() || !editable()) {
            return;
        }
        change(extrapolationUndoKey(mode, pre), () -> model.setCurveAttributes(pre ? mode : null, pre ? null : mode));
    }

    static String extrapolationNameKey(RichCurveExtrapolation mode) {
        return switch (mode) {
            case CYCLE -> "es.curve_editor.extrap.cycle";
            case CYCLE_WITH_OFFSET -> "es.curve_editor.extrap.cycle_with_offset";
            case OSCILLATE -> "es.curve_editor.extrap.oscillate";
            case LINEAR -> "es.curve_editor.extrap.linear";
            case CONSTANT -> "es.curve_editor.extrap.constant";
            case NONE -> "es.curve_editor.extrap.none";
        };
    }

    private static String extrapolationUndoKey(RichCurveExtrapolation mode, boolean pre) {
        return switch (mode) {
            case CYCLE -> pre ? "es.curve_editor.undo.pre_cycle" : "es.curve_editor.undo.post_cycle";
            case CYCLE_WITH_OFFSET ->
                pre ? "es.curve_editor.undo.pre_cycle_with_offset" : "es.curve_editor.undo.post_cycle_with_offset";
            case OSCILLATE -> pre ? "es.curve_editor.undo.pre_oscillate" : "es.curve_editor.undo.post_oscillate";
            case LINEAR -> pre ? "es.curve_editor.undo.pre_linear" : "es.curve_editor.undo.post_linear";
            case CONSTANT, NONE -> pre ? "es.curve_editor.undo.pre_constant" : "es.curve_editor.undo.post_constant";
        };
    }

    /**
     * Unreal's {@code AddKeyAtTime} ({@code SInteractiveCurveEditorView.cpp:2244-2346}) — "Add Key", Enter: at the snapped time,
     * the curve's value there, snapped; a key already within a ten-thousandth of a second is selected instead; a new one takes
     * the interpolation of the key before it (cubic only ever Auto: Unreal's branch for a User or Break one needs its
     * off-by-default "Cubic Add Key Prefers User Tangent" preference, not offered here). It alone selected.
     */
    public void addKeyAt(double time) {
        if (!editable()) {
            return;
        }
        double snappedTime = snapTime(time);
        double value = snapValue(curve.eval((float) snappedTime));
        RichCurveKey existing = null;
        for (RichCurveKey key : curve.keys()) {
            if (key.time >= snappedTime - 1e-4 && key.time <= snappedTime + 1e-4) {
                existing = key;
                break;
            }
        }
        selection.clear();
        if (existing != null) {
            selectAdd(existing, CurveEditorSelection.KEY);
            return;
        }
        CurveEditorModel.InterpolationMode modes =
                model.getInterpolationMode(snappedTime, RichCurveInterpMode.LINEAR, RichCurveTangentMode.AUTO);
        CurveEditorModel.KeyAttributes attributes =
                new CurveEditorModel.KeyAttributes().interp(modes.interpMode()).tangentMode(modes.tangentMode());
        List<RichCurveKey> added = new ArrayList<>();
        change(
                "es.curve_editor.undo.add_key",
                () -> added.addAll(
                        model.addKeys(List.of(new float[] {(float) snappedTime, (float) value}), List.of(attributes))));
        for (RichCurveKey key : added) {
            selectAdd(key, CurveEditorSelection.KEY);
        }
    }

    /**
     * Unreal's middle-button insert ({@code SInteractiveCurveEditorView.cpp:1639-1711}): at the snapped time and the snapped
     * value — {@code keepCurve} (Ctrl) keeps the curve, the value read off it and the tangents estimated, User; a curve of one
     * value takes that value — with the interpolation of the key before it; it alone selected. The change it begins is left open
     * for the drag that follows: the caller ends it.
     */
    public RichCurveKey insertKey(double time, double value, boolean keepCurve) {
        CurveEditorModel.InterpolationMode modes =
                model.getInterpolationMode(time, RichCurveInterpMode.LINEAR, RichCurveTangentMode.AUTO);
        CurveEditorModel.KeyAttributes attributes =
                new CurveEditorModel.KeyAttributes().interp(modes.interpMode()).tangentMode(modes.tangentMode());
        time = snapTime(time);
        value = snapValue(value);
        if (keepCurve) {
            attributes.tangentMode(RichCurveTangentMode.USER);
            value = curve.eval((float) time);
            attributes.leave((float) tangentValue(time, value, 0.1));
            attributes.arrive((float) tangentValue(time, value, -0.1));
        }
        RichCurve.Range range = curve.valueRange();
        if (range.min() == range.max()) {
            value = range.min();
        }
        beginChange();
        RichCurveKey key = model.addKeys(List.of(new float[] {(float) time, (float) value}), List.of(attributes))
                .getFirst();
        selection.clear();
        selectAdd(key, CurveEditorSelection.KEY);
        return key;
    }

    /**
     * Unreal's {@code GetTangentValue} ({@code SInteractiveCurveEditorView.cpp:1469-1495}): the slope from {@code time} a tenth
     * of a second to one side, halved until it settles or ten times.
     */
    double tangentValue(double time, double value, double deltaTime) {
        double target = curve.eval((float) (time + deltaTime));
        double tangent = (target - value) / Math.abs(deltaTime);
        double previous = Double.MAX_VALUE;
        int count = 10;
        while (Math.abs(Math.abs(tangent) - Math.abs(previous)) > 1e-8 && count > 0) {
            previous = tangent;
            deltaTime /= 2.0;
            target = curve.eval((float) (time + deltaTime));
            tangent = (target - value) / Math.abs(deltaTime);
            --count;
        }
        return tangent;
    }

    /**
     * Unreal's {@code FilterUtils::ApplyFilter}: the selected keys, or every key — then those it gives back selected. Smart Snap
     * snaps to whole frames of the time snapping rate (Unreal's: the time slider's, none in the asset editor).
     */
    public void applyFilter(Filter filter) {
        if (!editable()) {
            return;
        }
        boolean hadSelection = !selection.isEmpty();
        List<RichCurveKey> keySet = hadSelection ? selectedKeys() : new ArrayList<>(curve.keys());
        if (filter == Filter.SMART_SNAP && hadSelection) {
            keySet.removeIf(key -> !selection.isSelected(key, CurveEditorSelection.KEY));
        }
        List<RichCurveKey> out = new ArrayList<>();
        String undoKey = hadSelection
                ? (selection.count() == 1
                        ? "es.curve_editor.undo.filtered_curve"
                        : "es.curve_editor.undo.filtered_curves")
                : "es.curve_editor.undo.filtered_all";
        change(
                undoKey,
                () -> out.addAll(
                        switch (filter) {
                            case BAKE -> CurveEditorFilters.bake(model, keySet, BAKE_SETTINGS);
                            case SIMPLIFY -> CurveEditorFilters.simplify(model, keySet, SIMPLIFY_SETTINGS);
                            case SMART_REDUCE -> CurveEditorFilters.smartReduce(model, keySet, SMART_REDUCE_SETTINGS);
                            case SMART_SNAP -> CurveEditorFilters.smartSnap(model, keySet, timeSnapRate);
                        }));
        if (hadSelection) {
            selection.clear();
            for (RichCurveKey key : out) {
                selectAdd(key, CurveEditorSelection.KEY);
            }
        }
    }

    /** Unreal's {@code CanSmartSnapSelection}: a key itself, not only a handle, selected. */
    public boolean canSmartSnapSelection() {
        return editable() && selection.any(CurveEditorSelection.KEY);
    }

    /**
     * Unreal's {@code SmartSnapSelection} ({@code CurveEditor.cpp:2202-2220}), Ctrl+H: the keys selected as keys snapped to whole
     * frames of the time snapping rate ({@link CurveEditorFilters#smartSnap}); those moved left selected.
     */
    public void smartSnapSelection() {
        if (!canSmartSnapSelection()) {
            return;
        }
        List<RichCurveKey> keys = selectedKeys();
        keys.removeIf(key -> !selection.isSelected(key, CurveEditorSelection.KEY));
        List<RichCurveKey> moved = new ArrayList<>();
        change(
                "es.curve_editor.undo.smart_snap",
                () -> moved.addAll(CurveEditorFilters.smartSnap(model, keys, timeSnapRate)));
        selection.clear();
        for (RichCurveKey key : moved) {
            selectAdd(key, CurveEditorSelection.KEY);
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // clipboard

    /**
     * Unreal's {@code CopySelection} ({@code CurveEditor.cpp:1423-1530}) as text for the clipboard: the selected keys from the
     * earliest at 0, with the attributes set on them and not those worked out; none selected, the whole curve where it is
     * (Unreal's curve selected in the tree, its attributes worked out too — not here, so that pasting it does not turn its Auto
     * keys User). Null when there is no key to copy.
     */
    @Nullable
    public String copySelection() {
        boolean wholeCurve = selection.isEmpty();
        List<RichCurveKey> keys = wholeCurve ? curve.keys() : selectedKeys();
        if (keys.isEmpty()) {
            return null;
        }
        double offset = wholeCurve ? 0.0 : Double.MAX_VALUE;
        if (!wholeCurve) {
            for (RichCurveKey key : keys) {
                offset = Math.min(offset, key.time);
            }
        }
        List<double[]> positions = new ArrayList<>(keys.size());
        List<CurveEditorModel.KeyAttributes> attributes = new ArrayList<>(keys.size());
        for (RichCurveKey key : keys) {
            positions.add(new double[] {key.time - offset, key.value});
            attributes.add(model.keyAttributes(key, false));
        }
        return CurveEditorClipboard.write(new CurveEditorClipboard.Buffer(positions, attributes, offset, wholeCurve));
    }

    /** Unreal's {@code CutSelection}: copied, then deleted, one undo step. */
    @Nullable
    public String cutSelection() {
        String copied = copySelection();
        if (copied != null && editable()) {
            change("es.curve_editor.undo.cut_keys", this::deleteSelection);
        }
        return copied;
    }

    /**
     * Unreal's {@code PasteKeys} ({@code CurveEditor.cpp:1799-2034}, {@code CopyBufferCurveToCurveID} :1748-1797) — Paste (Ctrl+V),
     * Paste &amp; Merge (Ctrl+Shift+V), Paste Relative (Alt+V): keys copied from 0 start at {@code time}, Unreal's scrubber, here
     * the time under the mouse snapped (with none, where they were copied from, as Unreal's asset editor pastes); a whole curve
     * where it was. Relative, their values are moved so that the first lands on the last key at or before that time — or on the
     * curve there with none — where the keys are to start when {@code time} is null (Unreal: time 0). The keys between the first
     * and last pasted are deleted first unless merging; the pasted keys are left selected. One undo step.
     *
     * @return whether anything was pasted: not for text that is not keys, nor keys that would land past a float's range
     */
    public boolean pasteKeys(@Nullable String clipboard, PasteMode mode, boolean relative, @Nullable Double time) {
        CurveEditorClipboard.Buffer buffer = editable() ? CurveEditorClipboard.read(clipboard) : null;
        if (buffer == null) {
            return false;
        }
        double shift = buffer.absolute() ? 0.0 : time != null ? snapTime(time) : buffer.timeOffset();
        List<float[]> positions = new ArrayList<>(buffer.positions().size());
        float[] earliest = null;
        for (double[] copied : buffer.positions()) {
            float[] position = {(float) (copied[0] + shift), (float) copied[1]};
            if (!Float.isFinite(position[0])) {
                return false;
            }
            positions.add(position);
            if (earliest == null || position[0] < earliest[0]) {
                earliest = position;
            }
        }
        float firstTime = earliest[0];
        double currentTime = time != null ? snapTime(time) : firstTime;
        float inset = relative ? relativeInset(earliest, currentTime) : 0.0f;
        float lastTime = -Float.MAX_VALUE;
        for (float[] position : positions) {
            position[1] += inset;
            if (!Float.isFinite(position[1])) {
                return false;
            }
            lastTime = Math.max(lastTime, position[0]);
        }
        float rangeStart = firstTime;
        float rangeEnd = lastTime;
        List<RichCurveKey> added = new ArrayList<>();
        change("es.curve_editor.undo.paste_keys", () -> {
            if (mode == PasteMode.OVERWRITE_RANGE) {
                List<RichCurveKey> inRange = new ArrayList<>();
                for (RichCurveKey key : curve.keys()) {
                    if (key.time >= rangeStart && key.time <= rangeEnd) {
                        inRange.add(key);
                    }
                }
                if (!inRange.isEmpty()) {
                    model.removeKeys(inRange, (float) currentTime);
                }
            }
            added.addAll(model.addKeys(positions, buffer.attributes()));
        });
        selection.clear();
        for (RichCurveKey key : added) {
            selectAdd(key, CurveEditorSelection.KEY);
        }
        return true;
    }

    /** Unreal's {@code FindRelativeKeyPasteInset}: what takes the earliest pasted key to the last key at or before the time. */
    private float relativeInset(float[] earliest, double currentTime) {
        RichCurveKey previous = null;
        for (RichCurveKey key : curve.keys()) {
            if (key.time <= currentTime && (previous == null || previous.time < key.time)) {
                previous = key;
            }
        }
        float value = previous != null ? previous.value : curve.eval((float) currentTime);
        return value - earliest[1];
    }

    /** The selected keys' time or value when they all share it, else null — Unreal's "Multiple Values". */
    @Nullable
    public Float sharedKeyValue(boolean time) {
        return shared(selectedKeys(), time);
    }

    /** {@code keys}' time or value when they all share it, else null; null for none. */
    @Nullable
    static Float shared(Iterable<RichCurveKey> keys, boolean time) {
        Float shared = null;
        for (RichCurveKey key : keys) {
            float value = time ? key.time : key.value;
            if (shared == null) {
                shared = value;
            } else if (shared != value) {
                return null;
            }
        }
        return shared;
    }

    /**
     * Unreal's {@code FRichCurveKeyProxy} commit ({@code RichCurveKeyProxy.h:50-76}): each selected key in turn given the typed
     * time (or value) and its own value (or time), moved, its tangents worked out — keys may stack. "Edit Time" / "Edit Value".
     */
    public void setSelectedKeys(boolean time, float typed) {
        List<RichCurveKey> keys = selectedKeys();
        if (keys.isEmpty() || !editable()) {
            return;
        }
        boolean differs = false;
        for (RichCurveKey key : keys) {
            differs |= (time ? key.time : key.value) != typed;
        }
        if (!differs) {
            return;
        }
        change(time ? "es.curve_editor.undo.edit_time" : "es.curve_editor.undo.edit_value", () -> {
            for (RichCurveKey key : keys) {
                float[] position = time ? new float[] {typed, key.value} : new float[] {key.time, typed};
                model.setKeyPositions(List.of(key), List.of(position));
            }
        });
    }
}
