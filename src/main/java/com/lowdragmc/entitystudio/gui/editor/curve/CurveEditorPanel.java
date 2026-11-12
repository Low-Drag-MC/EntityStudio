package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveExtrapolation;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.CommandEvents;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.FlexWrap;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The curve asset editor's widgets</b> — Unreal's {@code SCurveEditorPanel} as the curve asset tab builds it for one
 * {@code UCurveFloat} ({@code CurveAssetEditor.cpp:301-381}): the toolbar — View, the selected keys' Time and Value, Axis
 * Snapping, time and value snapping, the tangent mode, Weighted Tangents, Flatten, Straighten, Curves (pre- and post-infinity),
 * Filter... — over the plot ({@link CurveEditorView}); what they do is {@link CurveEditor}'s.
 *
 * <p>Keys, while the panel or the plot has the focus: F fits, 1–5 set Auto, User, Break, Linear, Constant (all keys when none
 * is selected), 6 flattens, Ctrl+W toggles weighted tangents, Delete deletes, Enter adds a key under the mouse, Ctrl+A / Ctrl+D
 * / Ctrl+I select all, none, the rest; Ctrl+C / Ctrl+X copy and cut, Ctrl+V / Ctrl+Shift+V / Alt+V paste, merge and paste
 * relative; Ctrl+H smart-snaps; Escape ends a marquee or a pan, else clears the selection. There are no buffered curves
 * (doc 52 §4.18).
 */
public class CurveEditorPanel extends UIElement {

    /** Unreal's time-snap presets ({@code SCurveEditorPanel.cpp:1566-1576}): the rate and its label. */
    private static final double[] SNAP_RATES = {12, 15, 24, 25, 30, 48, 50, 60, 100, 120, 240};

    private static final String[] SNAP_RATE_LABELS = {
        "82ms (1/12s)",
        "66ms (1/15s)",
        "42ms (1/24s)",
        "40ms (1/25s)",
        "33ms (1/30s)",
        "21ms (1/48s)",
        "20ms (1/50s)",
        "16ms (1/60s)",
        "10ms (1/100s)",
        "8ms (1/120s)",
        "4ms (1/240s)"
    };
    /** Unreal's grid spacings ({@code SCurveEditorPanel.cpp:1593-1617}); then Automatic. */
    private static final double[] GRID_SPACINGS = {0.1, 0.5, 1, 2, 5, 10, 50, 100};

    public final CurveEditor editor;
    public final CurveEditorView view;
    public final TextField timeField = new TextField();
    public final TextField valueField = new TextField();
    /** What each key field was last given to show. */
    private String shownTime = "";

    private String shownValue = "";
    /** A time or a value being typed, its change open until the typing ends, and where its keys were when it began. */
    private boolean typing;

    private final List<RichCurveKey> typingKeys = new ArrayList<>();
    private final List<float[]> typingFrom = new ArrayList<>();

    @Nullable
    private CurveEditorFilterDialog filterDialog;

    public CurveEditorPanel(RichCurve curve, CurveEditor.Host host) {
        editor = new CurveEditor(curve, host);
        addClass("es-curve-editor-panel");
        layout(layout -> layout.flexDirection(FlexDirection.COLUMN));
        view = new CurveEditorView(this);
        view.setId("es_curve_editor_view");
        view.layout(layout -> layout.widthPercent(100).flex(1).minHeight(60));
        editor.setValueGridLines(view::valueLines);
        addChild(buildToolbar());
        addChild(view);
        addEventListener(UIEvents.KEY_DOWN, this::onKeyDown);
        // Unreal refuses to undo or redo while a transaction is open (EditorTransaction.cpp:1465-1475): not halfway
        // through a drag, whose change is open from its start to the release
        addEventListener(UIEvents.EXECUTE_COMMAND, e -> {
            if (editor.changeOpen() && (CommandEvents.UNDO.equals(e.command) || CommandEvents.REDO.equals(e.command))) {
                e.stopPropagation();
            }
        });
        addEventListener(UIEvents.TICK, e -> {
            editor.cleanseSelection();
            updateKeyFields();
        });
        addEventListener(UIEvents.REMOVED, e -> {
            // a typing under way ends as it stands: LDLib2 takes the keyboard from nothing it removes
            finishKeyField(timeField.isFocused());
            closeFilterDialog();
        });
    }

    /** "Fit" (F): the selected keys, else the whole curve, both ways. */
    public void zoomToFit() {
        view.zoomToFit(editor.selection.isEmpty() ? null : editor.selectedKeys());
    }

    // ------------------------------------------------------------------------------------------------------------
    // clipboard

    /** "Copy" (Ctrl+C): the selected keys — or, none selected, the whole curve — onto the clipboard. */
    public void copyKeys() {
        String copied = editor.copySelection();
        if (copied != null) {
            Minecraft.getInstance().keyboardHandler.setClipboard(copied);
        }
    }

    /** "Cut" (Ctrl+X). */
    public void cutKeys() {
        String copied = editor.cutSelection();
        if (copied != null) {
            Minecraft.getInstance().keyboardHandler.setClipboard(copied);
        }
    }

    /** A paste ({@link CurveEditor#pasteKeys}) from the clipboard — then, with Auto Frame on, the pasted keys framed. */
    public void pasteKeys(CurveEditor.PasteMode mode, boolean relative, @Nullable Double time) {
        if (editor.pasteKeys(Minecraft.getInstance().keyboardHandler.getClipboard(), mode, relative, time)
                && CurveEditorSettings.autoFrame()) {
            zoomToFit();
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // filters

    /** "Filter..." — Unreal's filter window, one at a time, Bake chosen. */
    public void openFilterDialog() {
        if (filterDialog != null && filterDialog.isOpen()) {
            filterDialog.bringToFront();
            return;
        }
        var mui = getModularUI();
        if (mui == null) {
            return;
        }
        filterDialog = new CurveEditorFilterDialog(this);
        filterDialog.open(mui);
    }

    private void closeFilterDialog() {
        if (filterDialog != null) {
            filterDialog.close();
            filterDialog = null;
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // keyboard

    /** The panel's keys — Unreal's command bindings ({@code CurveEditorCommands.cpp}, {@code SCurveEditorPanel.cpp:349-493}). */
    private void onKeyDown(UIEvent event) {
        if (event.target instanceof TextField
                || (event.target != null && event.target.getParent() instanceof TextField)) {
            return;
        }
        boolean control = (event.modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
        boolean shift = (event.modifiers & GLFW.GLFW_MOD_SHIFT) != 0;
        boolean alt = (event.modifiers & GLFW.GLFW_MOD_ALT) != 0;
        boolean plain = !control && !shift && !alt;
        boolean controlOnly = control && !shift && !alt;
        boolean handled = true;
        int key = event.keyCode;
        if (key == GLFW.GLFW_KEY_ESCAPE && plain) {
            if (!view.cancelViewDrag()) {
                editor.selection.clear();
            }
        } else if (key == GLFW.GLFW_KEY_F && plain) {
            zoomToFit();
        } else if (key == GLFW.GLFW_KEY_6 && plain) {
            editor.flattenSelection();
        } else if (key == GLFW.GLFW_KEY_W && controlOnly) {
            if (editor.canToggleWeightedTangents()) {
                editor.toggleWeightedTangents();
            }
        } else if (key == GLFW.GLFW_KEY_DELETE && plain) {
            editor.deleteSelection();
        } else if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && plain) {
            editor.addKeyAt(view.space().screenToSeconds(view.cachedMouseX()));
        } else if (key == GLFW.GLFW_KEY_A && controlOnly) {
            editor.selectAllKeys();
        } else if (key == GLFW.GLFW_KEY_D && controlOnly) {
            editor.deselectAllKeys();
        } else if (key == GLFW.GLFW_KEY_I && controlOnly) {
            editor.invertSelection();
        } else if (key == GLFW.GLFW_KEY_C && controlOnly) {
            copyKeys();
        } else if (key == GLFW.GLFW_KEY_X && controlOnly) {
            cutKeys();
        } else if (key == GLFW.GLFW_KEY_V && controlOnly) {
            pasteKeys(CurveEditor.PasteMode.OVERWRITE_RANGE, false, view.hoveredTime());
        } else if (key == GLFW.GLFW_KEY_V && control && shift && !alt) {
            pasteKeys(CurveEditor.PasteMode.MERGE, false, view.hoveredTime());
        } else if (key == GLFW.GLFW_KEY_V && alt && !control && !shift) {
            pasteKeys(CurveEditor.PasteMode.OVERWRITE_RANGE, true, view.hoveredTime());
        } else if (key == GLFW.GLFW_KEY_H && controlOnly) {
            editor.smartSnapSelection();
        } else {
            handled = false;
            if (plain) {
                for (CurveEditor.Interpolation entry : CurveEditor.Interpolation.values()) {
                    if (entry.keyCode == key) {
                        editor.setKeyInterpolation(entry);
                        handled = true;
                        break;
                    }
                }
            }
        }
        if (handled) {
            event.stopPropagation();
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // toolbar

    /** Unreal's toolbar ({@code SCurveEditorPanel.cpp:1387-1556}), left to right; it wraps when the tab is narrow. */
    private UIElement buildToolbar() {
        UIElement bar = new UIElement();
        bar.addClass("es-curve-editor-toolbar");
        bar.layout(layout -> {
            layout.widthPercent(100);
            layout.flexDirection(FlexDirection.ROW);
            layout.wrap(FlexWrap.WRAP);
            layout.alignItems(AlignItems.CENTER);
            layout.gapAll(2);
            layout.paddingAll(2);
        });
        bar.addChild(menuButton(
                "es_curve_view_menu",
                () -> Component.translatable("es.curve_editor.view"),
                "es.curve_editor.view.tips",
                this::viewMenu));
        bar.addChild(keyField(timeField, "es_curve_key_time", "es.curve_editor.time.tips", true));
        bar.addChild(keyField(valueField, "es_curve_key_value", "es.curve_editor.value.tips", false));
        bar.addChild(menuButton(
                "es_curve_axis_snap",
                () -> Component.translatable(axisSnapNameKey(CurveEditorSettings.axisSnap())),
                "es.curve_editor.axis_snapping.tips",
                this::axisSnapMenu));
        bar.addChild(toggle(
                "es_curve_time_snap", "es.curve_editor.input_snapping.tips", editor::timeSnap, editor::setTimeSnap));
        bar.addChild(menuButton(
                "es_curve_time_snap_rate",
                this::timeSnapRateText,
                "es.curve_editor.time_snapping.tips",
                this::timeSnapMenu));
        bar.addChild(toggle(
                "es_curve_value_snap",
                "es.curve_editor.output_snapping.tips",
                editor::valueSnap,
                editor::setValueSnap));
        bar.addChild(menuButton(
                "es_curve_grid_spacing",
                this::gridSpacingText,
                "es.curve_editor.grid_snapping.tips",
                this::gridSpacingMenu));
        Button tangentMode = menuButton("es_curve_tangent_mode", this::tangentModeLabel, null, this::tangentModeMenu);
        Component[] tangentTips = {null};
        tangentMode.addEventListener(UIEvents.TICK, e -> {
            Component tips = tangentModeTooltip();
            if (!tips.equals(tangentTips[0])) {
                tangentTips[0] = tips;
                tangentMode.style(style -> style.tooltips(tips));
            }
        });
        bar.addChild(tangentMode);
        Button weighted = commandButton(
                "es_curve_weighted",
                "es.curve_editor.weighted",
                "es.curve_editor.weighted.tips",
                editor::toggleWeightedTangents);
        bar.addChild(weighted);
        Button flatten = commandButton(
                "es_curve_flatten",
                "es.curve_editor.flatten",
                "es.curve_editor.flatten.tips",
                editor::flattenSelection);
        bar.addChild(flatten);
        Button straighten = commandButton(
                "es_curve_straighten",
                "es.curve_editor.straighten",
                "es.curve_editor.straighten.tips",
                editor::straightenSelection);
        bar.addChild(straighten);
        boolean[] weightedShown = {false};
        // ⚠️ from the bar, not each button's own tick: LDLib2 does not tick an element that is not active, so a button
        // that turned itself off would never turn itself on again
        bar.addEventListener(UIEvents.TICK, e -> {
            weighted.setActive(editor.canToggleWeightedTangents() && editor.editable());
            flatten.setActive(editor.canFlattenOrStraighten());
            straighten.setActive(editor.canFlattenOrStraighten());
            // Unreal's toggle button: checked while every key in scope is weighted both sides
            boolean checked = editor.isWeightedCommon();
            if (checked != weightedShown[0]) {
                weightedShown[0] = checked;
                weighted.textStyle(
                        style -> style.textColor(checked ? ColorPattern.YELLOW.color : ColorPattern.WHITE.color));
            }
        });
        bar.addChild(menuButton(
                "es_curve_curves_menu",
                () -> Component.translatable("es.curve_editor.curves"),
                "es.curve_editor.curves.tips",
                this::curvesMenu));
        bar.addChild(commandButton(
                "es_curve_filter", "es.curve_editor.filter", "es.curve_editor.filter.tips", this::openFilterDialog));
        return bar;
    }

    private static Button commandButton(String id, String nameKey, String tipsKey, Runnable action) {
        Button button = new Button();
        button.setText(nameKey, true).setOnClick(e -> action.run()).setId(id);
        button.layout(layout -> layout.height(14));
        button.style(style -> style.tooltips(Component.translatable(tipsKey)));
        return button;
    }

    /** A combo button: its label read each frame, its menu opened under it. */
    private static Button menuButton(
            String id, Supplier<Component> label, @Nullable String tipsKey, Supplier<TreeBuilder.Menu> menu) {
        Button button = new Button();
        Component[] shown = {label.get()};
        button.setText(shown[0]).setId(id);
        button.layout(layout -> layout.height(14));
        if (tipsKey != null) {
            button.style(style -> style.tooltips(Component.translatable(tipsKey)));
        }
        button.addEventListener(UIEvents.TICK, e -> {
            Component text = label.get();
            if (!text.equals(shown[0])) {
                shown[0] = text;
                button.setText(text);
            }
        });
        button.setOnClick(e -> openMenuUnder(button, menu.get()));
        return button;
    }

    private static Toggle toggle(String id, String tipsKey, Supplier<Boolean> on, Consumer<Boolean> set) {
        Toggle toggle = new Toggle();
        toggle.noText().setOn(on.get(), false).setOnToggleChanged(set::accept).setId(id);
        toggle.layout(layout -> layout.width(11).height(11));
        // read back each tick: a toggle that only writes shows its last click, not the setting
        toggle.addEventListener(UIEvents.TICK, e -> toggle.setOn(on.get(), false));
        toggle.style(style -> style.tooltips(Component.translatable(tipsKey)));
        return toggle;
    }

    /**
     * Unreal's key detail fields ({@code SCurveKeyDetailPanel.cpp:179-213}): the selected keys' time or value, shared or
     * "Multiple Values"; what is typed is set on every selected key as it is typed, the typing one undo step — "Edit Time" or
     * "Edit Value" — when it ends, on Enter or leaving the field.
     */
    private UIElement keyField(TextField field, String id, String tipsKey, boolean time) {
        field.setId(id);
        field.setNumbersOnlyFloat(-Float.MAX_VALUE, Float.MAX_VALUE);
        field.layout(layout -> layout.width(60).height(14));
        field.style(style -> style.tooltips(Component.translatable(tipsKey)));
        field.setTextResponder(text -> typeKeyField(time));
        field.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == GLFW.GLFW_KEY_ENTER || e.keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                finishKeyField(time);
            }
        });
        field.addEventListener(UIEvents.BLUR, e -> finishKeyField(time));
        return field;
    }

    private void updateKeyFields() {
        // a field holding no number (emptied, a lone "-") tells no one — LDLib2 keeps its last number — so it is looked
        // at
        if (typing
                && ((timeField.isFocused() && timeField.isError())
                        || (valueField.isFocused() && valueField.isError()))) {
            editor.model.setKeyPositions(typingKeys, typingFrom);
        }
        boolean any = !editor.selection.isEmpty() && editor.editable();
        updateKeyField(timeField, any, true);
        updateKeyField(valueField, any, false);
    }

    private void updateKeyField(TextField field, boolean any, boolean time) {
        field.setActive(any);
        if (field.isFocused()) {
            return;
        }
        Float shared = any ? editor.sharedKeyValue(time) : null;
        String text = shared == null ? "" : CurveEditorGrid.asNumber(shared, 6).replace(",", "");
        if (time) {
            shownTime = text;
        } else {
            shownValue = text;
        }
        if (!text.equals(field.getValue())) {
            field.setValue(text, false);
        }
        Component placeholder = Component.translatable(
                !any ? (time ? "es.curve_editor.time" : "es.curve_editor.value") : "es.curve_editor.multiple_values");
        if (!placeholder.equals(field.getTextFieldStyle().placeholder())) {
            field.textFieldStyle(style -> style.placeholder(placeholder));
        }
    }

    /**
     * The number typed so far set on the selected keys. What the field was showing is not a number to set — it is rounded, and
     * setting it would move the keys (Unreal makes no change of a value that reads the same, {@code PropertyHandleImpl.cpp:543-545})
     * — so the field read as it was, or no number at all ("-" on the way to one), puts the keys back where they were when the
     * typing began. The first number that moves a key opens the typing's change; the rest go into it.
     */
    private void typeKeyField(boolean time) {
        TextField field = time ? timeField : valueField;
        if (!field.isFocused()) {
            return;
        }
        Float number = typedNumber(time);
        if (!typing) {
            List<RichCurveKey> keys = editor.selectedKeys();
            if (number == null || keys.isEmpty() || !editor.editable() || !moves(keys, time, number)) {
                return;
            }
            typing = true;
            typingKeys.addAll(keys);
            for (RichCurveKey key : keys) {
                typingFrom.add(new float[] {key.time, key.value});
            }
            editor.beginChange();
        }
        applyKeyField(time, number);
    }

    /** The number the field holds to set — none when it reads as it was shown, or holds no number. */
    @Nullable
    private Float typedNumber(boolean time) {
        TextField field = time ? timeField : valueField;
        String typed = field.getValue();
        if (field.isError() || typed.equals(time ? shownTime : shownValue)) {
            return null;
        }
        try {
            return Float.parseFloat(typed);
        } catch (NumberFormatException ignored) {
            // nothing typed, or "-" on the way to a number
            return null;
        }
    }

    /** {@code number} set on the selected keys, or with none the keys back where the typing found them. */
    private void applyKeyField(boolean time, @Nullable Float number) {
        if (number == null) {
            editor.model.setKeyPositions(typingKeys, typingFrom);
        } else {
            editor.setSelectedKeys(time, number);
        }
    }

    private static boolean moves(List<RichCurveKey> keys, boolean time, float number) {
        for (RichCurveKey key : keys) {
            if ((time ? key.time : key.value) != number) {
                return true;
            }
        }
        return false;
    }

    /**
     * The typing done — Enter, the field left, or the panel taken away: its change closed, one undo step, none if the keys are
     * back where they were; the field keeps what was typed, so typing the old one back sets it.
     */
    private void finishKeyField(boolean time) {
        if (!typing) {
            return;
        }
        // ended on what the field holds — no number, or as it was shown: where the keys were; LDLib2 tells no one of a
        // number typed back after no number, being its last, so it is set again here
        applyKeyField(time, typedNumber(time));
        typing = false;
        typingKeys.clear();
        typingFrom.clear();
        editor.endChange(
                Component.translatable(time ? "es.curve_editor.undo.edit_time" : "es.curve_editor.undo.edit_value"));
        String typed = (time ? timeField : valueField).getValue();
        if (time) {
            shownTime = typed;
        } else {
            shownValue = typed;
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // menus

    /** One interpolation entry of a menu: ticked when common, greyed out with no keys. */
    void interpolationEntry(TreeBuilder.Menu menu, CurveEditor.Interpolation entry) {
        IGuiTexture tick = editor.isInterpolationCommon(entry) ? Icons.CHECK : IGuiTexture.EMPTY;
        if (editor.canSetKeyInterpolation()) {
            menu.leaf(tick, entry.nameKey, () -> editor.setKeyInterpolation(entry));
        } else {
            menu.disabledLeaf(tick, Component.translatable(entry.nameKey));
        }
    }

    /** One extrapolation entry of a menu: ticked when it is the curve's, greyed out with no keys. */
    void extrapolationEntry(TreeBuilder.Menu menu, RichCurveExtrapolation mode, boolean pre) {
        IGuiTexture tick = editor.commonExtrapolation(pre) == mode ? Icons.CHECK : IGuiTexture.EMPTY;
        String name = CurveEditor.extrapolationNameKey(mode);
        if (editor.canSetKeyInterpolation()) {
            menu.leaf(tick, name, () -> editor.setExtrapolation(mode, pre));
        } else {
            menu.disabledLeaf(tick, Component.translatable(name));
        }
    }

    /** Weighted Tangents in a menu: ticked when common, greyed out when no key in scope is cubic. */
    void weightedEntry(TreeBuilder.Menu menu) {
        IGuiTexture tick = editor.isWeightedCommon() ? Icons.CHECK : IGuiTexture.EMPTY;
        if (editor.canToggleWeightedTangents()) {
            menu.leaf(tick, "es.curve_editor.weighted", editor::toggleWeightedTangents);
        } else {
            menu.disabledLeaf(tick, Component.translatable("es.curve_editor.weighted"));
        }
    }

    /** Unreal's View menu ({@code SCurveEditorPanel.cpp:1167-1213}): Fit, Tangent Visibility, the view toggles. */
    private TreeBuilder.Menu viewMenu() {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.disabledLeaf("es.curve_editor.frame");
        menu.leaf("es.curve_editor.fit", this::zoomToFit);
        menu.crossLine();
        menu.disabledLeaf("es.curve_editor.tangent_visibility");
        for (CurveEditorSettings.TangentVisibility visibility : CurveEditorSettings.TangentVisibility.values()) {
            menu.leaf(
                    CurveEditorSettings.tangentVisibility() == visibility ? Icons.CHECK : IGuiTexture.EMPTY,
                    tangentVisibilityNameKey(visibility),
                    () -> CurveEditorSettings.setTangentVisibility(visibility));
        }
        menu.crossLine();
        menu.leaf(
                CurveEditorSettings.autoFrame() ? Icons.CHECK : IGuiTexture.EMPTY,
                "es.curve_editor.auto_frame",
                () -> CurveEditorSettings.setAutoFrame(!CurveEditorSettings.autoFrame()));
        menu.leaf(
                CurveEditorSettings.toolTips() ? Icons.CHECK : IGuiTexture.EMPTY,
                "es.curve_editor.curve_tool_tips",
                () -> CurveEditorSettings.setToolTips(!CurveEditorSettings.toolTips()));
        menu.leaf(
                CurveEditorSettings.valueIndicators() ? Icons.CHECK : IGuiTexture.EMPTY,
                "es.curve_editor.value_indicators",
                () -> CurveEditorSettings.setValueIndicators(!CurveEditorSettings.valueIndicators()));
        return menu;
    }

    private static String tangentVisibilityNameKey(CurveEditorSettings.TangentVisibility visibility) {
        return switch (visibility) {
            case ALL_TANGENTS -> "es.curve_editor.tangents.all";
            case USER_TANGENTS -> "es.curve_editor.tangents.user";
            case SELECTED_KEYS -> "es.curve_editor.tangents.selected";
            case NO_TANGENTS -> "es.curve_editor.tangents.none";
        };
    }

    private static String axisSnapNameKey(CurveEditorSettings.AxisSnap snap) {
        return switch (snap) {
            case NONE -> "es.curve_editor.axis_snap.both";
            case X -> "es.curve_editor.axis_snap.x";
            case Y -> "es.curve_editor.axis_snap.y";
        };
    }

    /** Unreal's Axis Snapping menu: Both, X Only, Y Only — kept for every curve editor. */
    private TreeBuilder.Menu axisSnapMenu() {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        for (CurveEditorSettings.AxisSnap snap : CurveEditorSettings.AxisSnap.values()) {
            menu.leaf(
                    CurveEditorSettings.axisSnap() == snap ? Icons.CHECK : IGuiTexture.EMPTY,
                    axisSnapNameKey(snap),
                    () -> CurveEditorSettings.setAxisSnap(snap));
        }
        return menu;
    }

    /** The rate as Unreal's picker shows it: a preset's label, else {@code FFrameRate::ToPrettyText} ("10 fps"). */
    private Component timeSnapRateText() {
        for (int i = 0; i < SNAP_RATES.length; i++) {
            if (SNAP_RATES[i] == editor.timeSnapRate()) {
                return Component.literal(SNAP_RATE_LABELS[i]);
            }
        }
        return Component.translatable("es.curve_editor.fps", CurveEditorGrid.asNumber(editor.timeSnapRate(), 3));
    }

    /** Unreal's frame-rate picker ({@code SFrameRatePicker}): the presets and Custom. */
    private TreeBuilder.Menu timeSnapMenu() {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        for (int i = 0; i < SNAP_RATES.length; i++) {
            double rate = SNAP_RATES[i];
            menu.leaf(
                    editor.timeSnapRate() == rate ? Icons.CHECK : IGuiTexture.EMPTY,
                    Component.literal(SNAP_RATE_LABELS[i]),
                    () -> editor.setTimeSnapRate(rate));
        }
        menu.crossLine();
        menu.leaf(
                "es.curve_editor.custom",
                () -> askNumber(
                        "es.curve_editor.custom_rate",
                        CurveEditorGrid.asNumber(editor.timeSnapRate(), 3).replace(",", ""),
                        editor::setTimeSnapRate));
        return menu;
    }

    private Component gridSpacingText() {
        Double spacing = editor.gridSpacing();
        return spacing == null
                ? Component.translatable("es.curve_editor.grid.automatic")
                : Component.literal(CurveEditorGrid.asNumber(spacing, 6));
    }

    /** Unreal's Grid Spacing list ({@code SGridLineSpacingList}): the spacings, Automatic and Custom. */
    private TreeBuilder.Menu gridSpacingMenu() {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        Double current = editor.gridSpacing();
        menu.disabledLeaf("es.curve_editor.grid_spacing");
        for (double spacing : GRID_SPACINGS) {
            menu.leaf(
                    current != null && current == spacing ? Icons.CHECK : IGuiTexture.EMPTY,
                    Component.literal(CurveEditorGrid.asNumber(spacing, 6)),
                    () -> editor.setGridSpacing(spacing));
        }
        menu.leaf(
                current == null ? Icons.CHECK : IGuiTexture.EMPTY,
                "es.curve_editor.grid.automatic",
                () -> editor.setGridSpacing(null));
        menu.crossLine();
        menu.leaf(
                "es.curve_editor.custom",
                () -> askNumber(
                        "es.curve_editor.custom_spacing",
                        current == null
                                ? ""
                                : CurveEditorGrid.asNumber(current, 6).replace(",", ""),
                        editor::setGridSpacing));
        return menu;
    }

    /** A number typed into a small dialog; something not a number, or 0 or less, changes nothing. */
    private void askNumber(String titleKey, String initial, DoubleConsumer onNumber) {
        var mui = getModularUI();
        if (mui == null) {
            return;
        }
        // ⚠️ no validator: one turns away each keystroke that is not yet a number ("0" on the way to "0.5")
        Dialog.stringEditorDialog(titleKey, initial, null, text -> {
                    if (text == null) {
                        return;
                    }
                    try {
                        onNumber.accept(Double.parseDouble(text.trim()));
                    } catch (NumberFormatException ignored) {
                        // not a number: nothing changes, as the setters refuse 0 and less
                    }
                })
                .show(mui);
    }

    /** Unreal's {@code GetTangentModeLabel}: the common mode's name, "Mixed" or "No keys". */
    private Component tangentModeLabel() {
        if (!editor.canSetKeyInterpolation()) {
            return Component.translatable("es.curve_editor.tangent_mode.no_keys");
        }
        CurveEditorModel.KeyAttributes common = editor.commonKeyAttributes();
        if (common.interpMode == RichCurveInterpMode.CONSTANT) {
            return Component.translatable("es.curve_editor.interp.constant");
        }
        if (common.interpMode == RichCurveInterpMode.LINEAR) {
            return Component.translatable("es.curve_editor.interp.linear");
        }
        if (common.interpMode == RichCurveInterpMode.CUBIC && common.tangentMode != null) {
            return switch (common.tangentMode) {
                case AUTO -> Component.translatable("es.curve_editor.tangent_mode.cubic_auto");
                case SMART_AUTO -> Component.translatable("es.curve_editor.tangent_mode.cubic_smart");
                case USER -> Component.translatable("es.curve_editor.tangent_mode.cubic_user");
                case BREAK -> Component.translatable("es.curve_editor.tangent_mode.cubic_break");
                default -> Component.translatable("es.curve_editor.tangent_mode.mixed");
            };
        }
        return Component.translatable("es.curve_editor.tangent_mode.mixed");
    }

    private Component tangentModeTooltip() {
        if (!editor.canSetKeyInterpolation()) {
            return Component.translatable("es.curve_editor.tangent_mode.no_keys.tips");
        }
        for (CurveEditor.Interpolation entry : CurveEditor.Interpolation.values()) {
            if (editor.isInterpolationCommon(entry)) {
                return Component.translatable(entry.tipsKey);
            }
        }
        return Component.translatable("es.curve_editor.tangent_mode.mixed.tips");
    }

    /** Unreal's {@code MakeTangentModeMenu}: Auto, User, Break, Linear, Constant. */
    private TreeBuilder.Menu tangentModeMenu() {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        for (CurveEditor.Interpolation entry : CurveEditor.Interpolation.values()) {
            interpolationEntry(menu, entry);
        }
        return menu;
    }

    /** Unreal's Curves menu ({@code SCurveEditorPanel.cpp:1215-1245}): Pre-Infinity and Post-Infinity. */
    private TreeBuilder.Menu curvesMenu() {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        RichCurveExtrapolation[] order = {
            RichCurveExtrapolation.CONSTANT,
            RichCurveExtrapolation.CYCLE,
            RichCurveExtrapolation.CYCLE_WITH_OFFSET,
            RichCurveExtrapolation.LINEAR,
            RichCurveExtrapolation.OSCILLATE
        };
        menu.disabledLeaf("es.curve_editor.pre_infinity");
        for (RichCurveExtrapolation mode : order) {
            extrapolationEntry(menu, mode, true);
        }
        menu.crossLine();
        menu.disabledLeaf("es.curve_editor.post_infinity");
        for (RichCurveExtrapolation mode : order) {
            extrapolationEntry(menu, mode, false);
        }
        return menu;
    }

    private static void openMenuUnder(UIElement anchor, TreeBuilder.Menu menu) {
        openMenuUnder(anchor, menu, "es_curve_toolbar_menu");
    }

    /**
     * A window's close button at the far right of its title bar, as LDLib2's own windows have theirs: a white glyph themes
     * re-tint ({@code __white_icon__}), so that it shows on a light title bar too.
     */
    static Button addCloseButton(Dialog window, Runnable close) {
        UIElement spacer = new UIElement();
        spacer.layout(layout -> layout.flex(1));
        Button button = new Button();
        button.setOnClick(e -> close.run());
        button.noText().addPreIcon(Icons.WINDOW_CLOSE);
        button.addClass("__white_icon__");
        button.layout(layout -> layout.height(12).setAspectRatio(1f));
        window.titleBar.addChildren(spacer, button);
        return button;
    }

    /** {@code menu} opened under {@code anchor}, its root element named {@code id}. */
    public static void openMenuUnder(UIElement anchor, TreeBuilder.Menu menu, String id) {
        var mui = anchor.getModularUI();
        if (mui == null) {
            return;
        }
        var root = mui.ui.rootElement;
        var at = root.worldToLocalLayoutOffset(
                new Vector2f(anchor.getPositionX(), anchor.getPositionY() + anchor.getSizeHeight()));
        var opened = new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle);
        opened.setId(id);
        opened.layout(layout -> {
            layout.left(at.x);
            layout.top(at.y);
        });
        root.addChild(opened);
    }

    /** {@code menu} opened at the screen point {@code (screenX, screenY)}, {@code beforeEntry} run before an entry's action. */
    static void openContextMenu(
            UIElement owner, TreeBuilder.Menu menu, float screenX, float screenY, Runnable beforeEntry) {
        var mui = owner.getModularUI();
        if (mui == null) {
            return;
        }
        var root = mui.ui.rootElement;
        var at = root.worldToLocalLayoutOffset(new Vector2f(screenX, screenY));
        var opened = new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(node -> {
                    beforeEntry.run();
                    TreeBuilder.Menu.handle(node);
                });
        opened.setId("es_curve_context_menu");
        opened.addClass("__node-graph-view_context-menu__");
        Style.importantPipeline(opened.getLayout(), layout -> layout.left(at.x).top(at.y));
        root.addChild(opened);
    }
}
