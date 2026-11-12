package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.FlexWrap;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The curve editor's filter window</b> — Unreal's {@code SCurveEditorFilterPanel} ({@code SCurveEditorFilterPanel.cpp}):
 * "Curve Editor Filters", the filters to choose from — here Bake, Simplify, Smart Reduce and Smart Snap, those that matter for
 * one curve — the chosen one's settings (kept for the session, as Unreal edits the filter class's default object), "Current
 * Filter: … (N Keys)" and Apply, which runs it on the selected keys, or on every key with none selected. One window at a time;
 * Bake chosen first.
 */
final class CurveEditorFilterDialog {

    private static final float WIDTH = 300;
    private static final float HEIGHT = 220;

    private final CurveEditorPanel panel;

    @Nullable
    private Dialog dialog;

    private CurveEditor.Filter filter = CurveEditor.Filter.BAKE;
    private final UIElement details = new UIElement();
    /** Which rows the chosen filter's edit conditions turn on — run from {@link #details}, which is never turned off. */
    private Runnable editConditions = () -> {};

    CurveEditorFilterDialog(CurveEditorPanel panel) {
        this.panel = panel;
        // ⚠️ from the panel of rows, not each row's own tick: LDLib2 does not tick an element that is not active, so a
        // row that turned itself off would never turn itself on again
        details.addEventListener(UIEvents.TICK, e -> editConditions.run());
    }

    boolean isOpen() {
        return dialog != null && dialog.getParent() != null;
    }

    void bringToFront() {
        if (dialog != null) {
            dialog.focus();
        }
    }

    void close() {
        if (dialog != null) {
            dialog.close();
            dialog = null;
        }
    }

    void open(ModularUI mui) {
        Dialog window = new Dialog();
        window.setId("es_curve_filter_dialog");
        window.setTitle(Component.translatable("es.curve_editor.filters.title").getString());
        CurveEditorPanel.addCloseButton(window, this::close);
        window.setAutoClose(false);
        window.allowInteraction();
        float x = panel.getPositionX() + Math.max(0, (panel.getSizeWidth() - WIDTH) / 2);
        float y = panel.getPositionY() + Math.max(0, (panel.getSizeHeight() - HEIGHT) / 2);
        window.windowMode(x, y, WIDTH, HEIGHT);
        window.setClickOutsideClose(false);

        UIElement content = new UIElement();
        content.layout(layout -> {
            layout.widthPercent(100);
            layout.flex(1);
            layout.flexDirection(FlexDirection.COLUMN);
            layout.gapAll(2);
        });
        UIElement classes = new UIElement();
        classes.layout(layout -> {
            layout.widthPercent(100);
            layout.flexDirection(FlexDirection.ROW);
            layout.wrap(FlexWrap.WRAP);
            layout.gapAll(2);
        });
        for (CurveEditor.Filter each : CurveEditor.Filter.values()) {
            classes.addChild(classButton(each));
        }
        details.layout(layout -> {
            layout.widthPercent(100);
            layout.flex(1);
        });
        UIElement footer = new UIElement();
        footer.layout(layout -> {
            layout.widthPercent(100);
            layout.flexDirection(FlexDirection.ROW);
            layout.alignItems(AlignItems.CENTER);
            layout.gapAll(2);
        });
        Label current = new Label();
        current.setId("es_curve_filter_current");
        current.bindDataSource(SupplierDataSource.of(this::currentFilterText));
        current.textStyle(style -> style.textAlignVertical(Vertical.CENTER));
        current.layout(layout -> layout.flex(1));
        Button apply = new Button();
        apply.setText("es.curve_editor.filter.apply", true).setId("es_curve_filter_apply");
        apply.setOnClick(e -> panel.editor.applyFilter(filter));
        // ⚠️ from the row, not the button's own tick: LDLib2 does not tick an element that is not active
        footer.addEventListener(UIEvents.TICK, e -> apply.setActive(panel.editor.editable()));
        footer.addChildren(current, apply);
        content.addChildren(classes, details, footer);
        window.addContent(content);
        rebuildDetails();
        window.show(mui);
        dialog = window;
    }

    private Button classButton(CurveEditor.Filter each) {
        Button button = new Button();
        button.setText(each.nameKey, true).setId(each.id);
        button.setOnClick(e -> {
            filter = each;
            rebuildDetails();
        });
        boolean[] shown = {filter != each};
        button.addEventListener(UIEvents.TICK, e -> {
            boolean chosen = filter == each;
            if (chosen != shown[0]) {
                shown[0] = chosen;
                button.textStyle(
                        style -> style.textColor(chosen ? ColorPattern.YELLOW.color : ColorPattern.WHITE.color));
            }
        });
        return button;
    }

    /** The chosen filter's settings: Unreal's Details view over its default object. */
    private void rebuildDetails() {
        details.clearAllChildren();
        editConditions = () -> {};
        if (filter == CurveEditor.Filter.SMART_SNAP) {
            // Unreal's has no settings: it snaps to the frame rate the editor has
            Label about = new Label();
            about.setId("es_curve_filter_smart_snap_about");
            about.bindDataSource(SupplierDataSource.of(() -> Component.translatable(
                    "es.curve_editor.filter.smart_snap.tips",
                    CurveEditorGrid.asNumber(panel.editor.timeSnapRate(), 3))));
            about.textStyle(
                    style -> style.adaptiveWidth(false).adaptiveHeight(true).textWrap(TextWrap.WRAP));
            about.layout(layout -> layout.widthPercent(100));
            details.addChild(about);
            return;
        }
        ConfiguratorGroup group = new ConfiguratorGroup("", false);
        group.setCanCollapse(false);
        if (filter == CurveEditor.Filter.BAKE) {
            CurveEditorFilters.BakeSettings settings = CurveEditor.BAKE_SETTINGS;
            NumberConfigurator interval = new NumberConfigurator(
                    "es.curve_editor.filter.bake_interval",
                    () -> settings.bakeIntervalInSeconds,
                    value -> settings.bakeIntervalInSeconds = value.floatValue(),
                    0.1f,
                    true);
            interval.setRange(0f, Float.MAX_VALUE);
            interval.setTips("es.curve_editor.filter.bake_interval.tips");
            BooleanConfigurator override = new BooleanConfigurator(
                    "es.curve_editor.filter.custom_range_override",
                    () -> settings.customRangeOverride,
                    value -> settings.customRangeOverride = value,
                    false,
                    true);
            override.setTips("es.curve_editor.filter.custom_range_override.tips");
            NumberConfigurator min = new NumberConfigurator(
                    "es.curve_editor.filter.custom_range_min",
                    () -> settings.customRangeMinInSeconds,
                    value -> settings.customRangeMinInSeconds = value.floatValue(),
                    0f,
                    true);
            min.setTips("es.curve_editor.filter.custom_range.tips");
            NumberConfigurator max = new NumberConfigurator(
                    "es.curve_editor.filter.custom_range_max",
                    () -> settings.customRangeMaxInSeconds,
                    value -> settings.customRangeMaxInSeconds = value.floatValue(),
                    1f,
                    true);
            max.setTips("es.curve_editor.filter.custom_range.tips");
            // Unreal's edit condition: the range only with the override on
            editConditions = () -> {
                min.setActive(settings.customRangeOverride);
                max.setActive(settings.customRangeOverride);
            };
            group.addConfigurators(interval, override, min, max);
        } else if (filter == CurveEditor.Filter.SMART_REDUCE) {
            CurveEditorFilters.SmartReduceSettings settings = CurveEditor.SMART_REDUCE_SETTINGS;
            NumberConfigurator tolerance = new NumberConfigurator(
                    "es.curve_editor.filter.tolerance_percentage",
                    () -> settings.tolerancePercentage,
                    value -> settings.tolerancePercentage = value.floatValue(),
                    5f,
                    true);
            tolerance.setRange(0f, 100f);
            tolerance.setTips("es.curve_editor.filter.tolerance_percentage.tips");
            NumberConfigurator rate = new NumberConfigurator(
                    "es.curve_editor.filter.sample_rate",
                    () -> settings.sampleRate,
                    value -> settings.sampleRate = value.doubleValue(),
                    30.0,
                    true);
            rate.setRange(1.0, Double.MAX_VALUE);
            rate.setTips("es.curve_editor.filter.sample_rate.tips");
            BooleanConfigurator deleteStatic = new BooleanConfigurator(
                    "es.curve_editor.filter.delete_static_channels",
                    () -> settings.deleteStaticChannels,
                    value -> settings.deleteStaticChannels = value,
                    false,
                    true);
            deleteStatic.setTips("es.curve_editor.filter.delete_static_channels.tips");
            BooleanConfigurator onlyStatic = new BooleanConfigurator(
                    "es.curve_editor.filter.only_reduce_static_channels",
                    () -> settings.onlyReduceStaticChannels,
                    value -> settings.onlyReduceStaticChannels = value,
                    false,
                    true);
            onlyStatic.setTips("es.curve_editor.filter.only_reduce_static_channels.tips");
            group.addConfigurators(tolerance, rate, deleteStatic, onlyStatic);
        } else {
            CurveEditorFilters.SimplifySettings settings = CurveEditor.SIMPLIFY_SETTINGS;
            NumberConfigurator tolerance = new NumberConfigurator(
                    "es.curve_editor.filter.tolerance",
                    () -> settings.tolerance,
                    value -> settings.tolerance = value.floatValue(),
                    0.1f,
                    true);
            tolerance.setTips("es.curve_editor.filter.tolerance.tips");
            BooleanConfigurator tryRemove = new BooleanConfigurator(
                    "es.curve_editor.filter.try_remove_user_tangents",
                    () -> settings.tryRemoveUserSetTangentKeys,
                    value -> settings.tryRemoveUserSetTangentKeys = value,
                    false,
                    true);
            tryRemove.setTips("es.curve_editor.filter.try_remove_user_tangents.tips");
            NumberConfigurator rate = new NumberConfigurator(
                    "es.curve_editor.filter.sample_rate",
                    () -> settings.sampleRate,
                    value -> settings.sampleRate = value.doubleValue(),
                    120.0,
                    true);
            rate.setRange(0.0, Double.MAX_VALUE);
            rate.setTips("es.curve_editor.filter.sample_rate.tips");
            editConditions = () -> rate.setActive(settings.tryRemoveUserSetTangentKeys);
            group.addConfigurators(tolerance, tryRemove, rate);
        }
        details.addChild(group);
    }

    /** Unreal's {@code GetCurrentFilterText}: the filter and what it would run on. */
    private Component currentFilterText() {
        Component name = Component.translatable(filter.nameKey);
        int selected = panel.editor.selection.count();
        if (selected > 0) {
            return Component.translatable("es.curve_editor.filter.current_keys", name, selected);
        }
        return Component.translatable("es.curve_editor.filter.current_all", name);
    }
}
