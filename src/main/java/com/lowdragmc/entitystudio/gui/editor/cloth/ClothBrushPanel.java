package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.core.cloth.ClothPaintOps;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeWidgets;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.FlexWrap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Painting (doc 72 §5): the tool — Paint, Smooth, Fill, Gradient — and its settings, the one-click changes to the whole
 * layer (or skin blend), and how values are coloured. Settings are this tab's and the editor's, never the cloth's: no
 * undo; the changes to the values are each one, through the painter.
 */
final class ClothBrushPanel extends UIElement {

    private final ClothEditorState state;
    private final ClothPainter painter;
    private final Inspector inspector = new Inspector();
    private final List<Runnable> conditions = new ArrayList<>();

    ClothBrushPanel(ClothEditorState state, ClothPainter painter) {
        this.state = state;
        this.painter = painter;
        addClass("es-cloth-brush");
        layout(l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));
        inspector.layout(l -> l.widthPercent(100).flex(1).minHeight(0));
        addChild(inspector);
        inspector.inspect(IConfigurable.create(this::build));
        addEventListener(UIEvents.TICK, e -> conditions.forEach(Runnable::run));
    }

    private void build(ConfiguratorGroup father) {
        ConfiguratorGroup tool = group(father, "tool");
        tool.addConfigurator(tools());
        tool.addConfigurator(when(
                number("value", state::value, state::setValue, 0, 1, 0.05f, picker(), "es.cloth.brush.pick"),
                () -> state.tool() != ClothEditorState.Tool.SMOOTH && state.tool() != ClothEditorState.Tool.GRADIENT));
        tool.addConfigurator(when(
                number(
                        "radius",
                        ClothViewOptions::radius,
                        ClothViewOptions::setRadius,
                        ClothViewOptions.MIN_RADIUS,
                        ClothViewOptions.MAX_RADIUS,
                        0.01f),
                () -> state.tool() != ClothEditorState.Tool.FILL));
        tool.addConfigurator(when(
                number("strength", ClothViewOptions::strength, ClothViewOptions::setStrength, 0, 1, 0.05f),
                () -> state.tool() == ClothEditorState.Tool.PAINT || state.tool() == ClothEditorState.Tool.SMOOTH));
        tool.addConfigurator(when(
                number("hardness", ClothViewOptions::hardness, ClothViewOptions::setHardness, 0, 1, 0.05f),
                () -> state.tool() == ClothEditorState.Tool.PAINT || state.tool() == ClothEditorState.Tool.SMOOTH));
        tool.addConfigurator(when(
                number("threshold", state::threshold, state::setThreshold, 0, 1, 0.01f),
                () -> state.tool() == ClothEditorState.Tool.FILL));
        tool.addConfigurator(when(
                number(
                        "gradient_low",
                        state::gradientLow,
                        v -> {
                            state.setGradientLow(v);
                            reapplyGradient();
                        },
                        0,
                        1,
                        0.05f),
                () -> state.tool() == ClothEditorState.Tool.GRADIENT));
        tool.addConfigurator(when(
                number(
                        "gradient_high",
                        state::gradientHigh,
                        v -> {
                            state.setGradientHigh(v);
                            reapplyGradient();
                        },
                        0,
                        1,
                        0.05f),
                () -> state.tool() == ClothEditorState.Tool.GRADIENT));
        tool.addConfigurator(when(
                buttons(button("gradient_clear", "es_cloth_gradient_clear", () -> {
                    state.clearGradient();
                    state.notifyChanged();
                })),
                () -> state.tool() == ClothEditorState.Tool.GRADIENT));

        ConfiguratorGroup whole = group(father, "whole");
        whole.addConfigurator(when(
                buttons(
                        button(
                                "fill_all",
                                "es_cloth_fill_all",
                                () -> painter.changeAll(
                                        "es.cloth.edit.fill_all",
                                        values -> ClothPaintOps.setAll(values, state.value()))),
                        button(
                                "clear",
                                "es_cloth_clear",
                                () -> painter.changeAll(
                                        "es.cloth.edit.clear", values -> ClothPaintOps.setAll(values, 0))),
                        button(
                                "invert",
                                "es_cloth_invert",
                                () -> painter.changeAll("es.cloth.edit.invert", ClothPaintOps::invert)),
                        button(
                                "smooth_all",
                                "es_cloth_smooth_all",
                                () -> painter.smoothAll(ClothViewOptions.strength()))),
                state::hasPaintTarget));
        whole.addConfigurator(when(
                number(
                        "multiply_by",
                        state::multiplyBy,
                        state::setMultiplyBy,
                        0,
                        10,
                        0.05f,
                        button(
                                "multiply",
                                "es_cloth_multiply",
                                () -> painter.changeAll(
                                        "es.cloth.edit.multiply",
                                        values -> ClothPaintOps.multiply(values, state.multiplyBy()))),
                        "es.cloth.brush.multiply"),
                state::hasPaintTarget));

        ConfiguratorGroup display = group(father, "display");
        SelectorConfigurator<ClothViewOptions.ColourMap> map = new SelectorConfigurator<>(
                "es.cloth.brush.colour_map",
                ClothViewOptions::colourMap,
                ClothViewOptions::setColourMap,
                ClothViewOptions.ColourMap.GREYSCALE,
                true,
                List.of(ClothViewOptions.ColourMap.values()),
                m -> I18n.get("es.cloth.brush.colour_map." + m.name().toLowerCase(Locale.ROOT)));
        map.setTips("es.cloth.brush.colour_map.tips");
        display.addConfigurator(ConfiguratorLayouts.shrinkLabel(map));
        BooleanConfigurator auto = new BooleanConfigurator(
                "es.cloth.brush.auto_range", ClothViewOptions::autoRange, ClothViewOptions::setAutoRange, false, true);
        auto.setTips("es.cloth.brush.auto_range.tips");
        display.addConfigurator(ConfiguratorLayouts.shrinkLabel(auto));
        display.addConfigurator(when(
                number("view_min", state::viewMin, v -> state.setViewRange(v, state.viewMax()), 0, 1, 0.05f),
                () -> !ClothViewOptions.autoRange()));
        display.addConfigurator(when(
                number("view_max", state::viewMax, v -> state.setViewRange(state.viewMin(), v), 0, 1, 0.05f),
                () -> !ClothViewOptions.autoRange()));
    }

    // ------------------------------------------------------------------ the tools

    /**
     * The four tools, the one in use in yellow: a row of their own, no name before them, each as wide as its word and
     * the four sharing what is left — beside a name they were cut to a few letters each at the default size — and on
     * two rows when the pane is too narrow for one.
     */
    private Configurator tools() {
        Configurator row = new Configurator();
        row.setTips("es.cloth.brush.tool.tips");
        for (ClothEditorState.Tool tool : ClothEditorState.Tool.values()) {
            String name = tool.name().toLowerCase(Locale.ROOT);
            Button button = new Button();
            button.setText("es.cloth.tool." + name).setOnClick(e -> state.setTool(tool));
            button.style(style -> style.tooltips(Component.translatable("es.cloth.tool." + name + ".tips")));
            button.setId("es_cloth_tool_" + name);
            button.layout(l -> l.flexGrow(1).height(14));
            ClothEditorState.Tool[] shown = {null};
            button.addEventListener(UIEvents.TICK, e -> {
                if (shown[0] != state.tool()) {
                    shown[0] = state.tool();
                    ClothEditorView.showOn(button, state.tool() == tool);
                }
            });
            row.inlineContainer.addChild(button);
        }
        row.inlineContainer.layout(
                l -> l.flexDirection(FlexDirection.ROW).wrap(FlexWrap.WRAP).gapAll(2));
        return row;
    }

    /**
     * The eyedropper beside the value, a toggle: pressed, the next click on the cloth takes the value there and lets it
     * go; pressed again, it stops. In the tools' look for the one in use.
     */
    private Button picker() {
        Button pick = new Button();
        pick.setText("es.cloth.brush.pick").setOnClick(e -> painter.setPicking(!painter.picking()));
        pick.style(style -> style.tooltips(Component.translatable("es.cloth.brush.pick.tips")));
        pick.setId("es_cloth_pick");
        // followed from the pane, which ticks while the Value row is hidden: Shift+G arms and lets go of it there too
        Boolean[] shown = {null};
        conditions.add(() -> {
            if (!Boolean.valueOf(painter.picking()).equals(shown[0])) {
                shown[0] = painter.picking();
                ClothEditorView.showOn(pick, shown[0]);
            }
        });
        return wholeWords(pick, "es.cloth.brush.pick");
    }

    /** A field's least width beside a button: a number like {@code 0.035} shows whole */
    private static final float FIELD_MIN = 28;
    /** A button's own padding around its words */
    private static final float BUTTON_PADDING = 8;

    /**
     * {@code button} sharing its row as {@code StateTreeWidgets.fit} has it, but never narrower than its words: in a
     * narrow pane the field beside it, or the row's line, gives way instead — "Pick" was cut to "Pi".
     */
    private static Button wholeWords(Button button, String key) {
        StateTreeWidgets.fit(button);
        float words = wordsWidth(key);
        button.layout(l -> l.minWidth(words));
        return button;
    }

    /** How wide a button of these words must be; nothing where there is no client to measure them with. */
    private static float wordsWidth(String key) {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft == null ? 0 : minecraft.font.width(I18n.get(key)) + BUTTON_PADDING;
    }

    private void reapplyGradient() {
        if (state.writable) {
            painter.applyGradient();
        }
    }

    // ------------------------------------------------------------------ rows

    private static ConfiguratorGroup group(ConfiguratorGroup father, String name) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.cloth.brush.group." + name, false);
        group.setTips("es.cloth.brush.group." + name + ".tips");
        father.addConfigurator(group);
        return group;
    }

    /** Shown only while {@code on}: a setting of another tool is not there at all, rather than there and inert. */
    private Configurator when(Configurator row, BooleanSupplier on) {
        row.setActive(state.writable);
        conditions.add(ClothParametersPanel.showWhile(row, on));
        return row;
    }

    private Configurator number(
            String name,
            Supplier<Float> get,
            Consumer<Float> set,
            float min,
            float max,
            float wheel,
            @Nullable Button beside,
            String besideKey) {
        NumberConfigurator row = new NumberConfigurator(
                "es.cloth.brush." + name, get::get, v -> set.accept(v.floatValue()), get.get(), true);
        row.setRange(min, max).setWheel(wheel).setType(ConfigNumber.Type.FLOAT);
        row.setTips("es.cloth.brush." + name + ".tips");
        row.textField.setId("es_cloth_brush_" + name);
        ConfiguratorLayouts.shrinkLabel(row);
        if (beside != null) {
            row.inlineContainer.addChild(beside);
            row.textField.layout(l -> l.flex(1).minWidth(FIELD_MIN));
            // the field and the button both whole: the row's name gives way first
            float least = FIELD_MIN + 2 + wordsWidth(besideKey);
            row.inlineContainer.layout(
                    l -> l.flexDirection(FlexDirection.ROW).gapAll(2).minWidth(least));
        }
        return row;
    }

    private Configurator number(
            String name, Supplier<Float> get, Consumer<Float> set, float min, float max, float wheel) {
        return number(name, get, set, min, max, wheel, null, "");
    }

    private static Button button(String name, String id, Runnable action) {
        Button button = new Button();
        button.setText("es.cloth.brush." + name).setOnClick(e -> action.run());
        button.style(style -> style.tooltips(Component.translatable("es.cloth.brush." + name + ".tips")));
        button.setId(id);
        return wholeWords(button, "es.cloth.brush." + name);
    }

    /** Buttons in a row that wraps when the pane is narrow, no label. */
    private static Configurator buttons(Button... buttons) {
        Configurator row = new Configurator();
        row.inlineContainer.addChildren(buttons);
        row.inlineContainer.layout(
                l -> l.flexDirection(FlexDirection.ROW).wrap(FlexWrap.WRAP).gapAll(2));
        return row;
    }
}
