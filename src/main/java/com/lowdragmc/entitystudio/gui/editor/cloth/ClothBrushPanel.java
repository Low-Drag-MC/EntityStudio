package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothPaintMesh;
import com.lowdragmc.entitystudio.core.cloth.ClothPaintOps;
import com.lowdragmc.entitystudio.core.cloth.ClothValueEdit;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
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
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Painting (doc 72 §5): the tool — Paint, Smooth, Fill, Gradient — and its settings, the one-click changes to the whole
 * layer, and how values are coloured. Settings are this tab's and the editor's, never the cloth's: no undo; the changes
 * to the layer are each one.
 */
final class ClothBrushPanel extends UIElement {

    private final ClothEditorState state;
    private final ClothPainter painter;
    private final ClothPainter.Edits edits;
    private final Inspector inspector = new Inspector();
    private final List<Runnable> conditions = new ArrayList<>();

    ClothBrushPanel(ClothEditorState state, ClothPainter painter, ClothPainter.Edits edits) {
        this.state = state;
        this.painter = painter;
        this.edits = edits;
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
                number("value", state::value, state::setValue, 0, 1, 0.05f, picker()),
                () -> state.tool() != ClothEditorState.Tool.SMOOTH && state.tool() != ClothEditorState.Tool.GRADIENT));
        tool.addConfigurator(when(
                number(
                        "radius",
                        ClothViewOptions::radius,
                        ClothViewOptions::setRadius,
                        ClothViewOptions.MIN_RADIUS,
                        ClothViewOptions.MAX_RADIUS,
                        0.01f,
                        null),
                () -> state.tool() != ClothEditorState.Tool.FILL));
        tool.addConfigurator(when(
                number("strength", ClothViewOptions::strength, ClothViewOptions::setStrength, 0, 1, 0.05f, null),
                () -> state.tool() == ClothEditorState.Tool.PAINT || state.tool() == ClothEditorState.Tool.SMOOTH));
        tool.addConfigurator(when(
                number("hardness", ClothViewOptions::hardness, ClothViewOptions::setHardness, 0, 1, 0.05f, null),
                () -> state.tool() == ClothEditorState.Tool.PAINT || state.tool() == ClothEditorState.Tool.SMOOTH));
        tool.addConfigurator(when(
                number("threshold", state::threshold, state::setThreshold, 0, 1, 0.01f, null),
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
                        0.05f,
                        null),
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
                        0.05f,
                        null),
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
                                () -> change(
                                        "es.cloth.edit.fill_all",
                                        values -> ClothPaintOps.setAll(values, state.value()))),
                        button(
                                "clear",
                                "es_cloth_clear",
                                () -> change("es.cloth.edit.clear", values -> ClothPaintOps.setAll(values, 0))),
                        button(
                                "invert",
                                "es_cloth_invert",
                                () -> change("es.cloth.edit.invert", ClothPaintOps::invert)),
                        button("smooth_all", "es_cloth_smooth_all", this::smoothAll)),
                () -> state.layer() != null));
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
                                () -> change(
                                        "es.cloth.edit.multiply",
                                        values -> ClothPaintOps.multiply(values, state.multiplyBy())))),
                () -> state.layer() != null));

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
                number("view_min", state::viewMin, v -> state.setViewRange(v, state.viewMax()), 0, 1, 0.05f, null),
                () -> !ClothViewOptions.autoRange()));
        display.addConfigurator(when(
                number("view_max", state::viewMax, v -> state.setViewRange(state.viewMin(), v), 0, 1, 0.05f, null),
                () -> !ClothViewOptions.autoRange()));
    }

    // ------------------------------------------------------------------ the tools

    /** The four tools as one row of buttons, the one in use in yellow. */
    private Configurator tools() {
        Configurator row = new Configurator("es.cloth.brush.tool");
        row.setTips("es.cloth.brush.tool.tips");
        for (ClothEditorState.Tool tool : ClothEditorState.Tool.values()) {
            String name = tool.name().toLowerCase(Locale.ROOT);
            Button button = new Button();
            button.setText("es.cloth.tool." + name).setOnClick(e -> state.setTool(tool));
            button.style(style -> style.tooltips(Component.translatable("es.cloth.tool." + name + ".tips")));
            button.setId("es_cloth_tool_" + name);
            button.layout(l -> l.flex(1).minWidth(28).height(14));
            ClothEditorState.Tool[] shown = {null};
            button.addEventListener(UIEvents.TICK, e -> {
                if (shown[0] != state.tool()) {
                    shown[0] = state.tool();
                    ClothEditorView.showOn(button, state.tool() == tool);
                }
            });
            row.inlineContainer.addChild(button);
        }
        row.inlineContainer.layout(l ->
                l.flexDirection(FlexDirection.ROW).wrap(FlexWrap.WRAP).gapAll(2).marginLeft(2));
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    /** The eyedropper beside the value: the next click on the cloth takes the value there. */
    private Button picker() {
        Button pick = new Button();
        pick.setText("es.cloth.brush.pick").setOnClick(e -> painter.armPicking());
        pick.style(style -> style.tooltips(Component.translatable("es.cloth.brush.pick.tips")));
        pick.setId("es_cloth_pick");
        StateTreeWidgets.fit(pick);
        return pick;
    }

    private void reapplyGradient() {
        ClothMask layer = state.layer();
        if (layer != null && state.writable) {
            painter.applyGradient(layer);
        }
    }

    // ------------------------------------------------------------------ the whole layer

    private void change(String name, UnaryOperatorOnValues operation) {
        ClothMask layer = state.layer();
        if (layer == null || !state.writable) {
            return;
        }
        float[] before = layer.values.clone();
        operation.apply(layer.values);
        ClothValueEdit edit = ClothValueEdit.diff(state.layerIndex(), before, layer.values);
        if (edit != null) {
            edits.values(edit, Component.translatable(name));
        }
    }

    private void smoothAll() {
        ClothAsset asset = state.asset();
        Mesh mesh = ClothParts.mesh(asset.mesh);
        int part = asset.simSubmeshIndex();
        if (mesh == null || part < 0 || part >= mesh.submeshCount()) {
            return;
        }
        ClothPaintMesh paint = painter.mesh() != null && painter.mesh().pointCount() == asset.particleCount()
                ? painter.mesh()
                : ClothPaintMesh.of(mesh.submesh(part));
        if (paint.pointCount() != asset.particleCount()) {
            return;
        }
        change(
                "es.cloth.edit.smooth_all",
                values -> ClothPaintOps.smoothAll(values, paint, ClothViewOptions.strength()));
    }

    @FunctionalInterface
    private interface UnaryOperatorOnValues {
        void apply(float[] values);
    }

    // ------------------------------------------------------------------ rows

    private static ConfiguratorGroup group(ConfiguratorGroup father, String name) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.cloth.brush.group." + name, false);
        group.setTips("es.cloth.brush.group." + name + ".tips");
        father.addConfigurator(group);
        return group;
    }

    private Configurator when(Configurator row, BooleanSupplier on) {
        conditions.add(() -> row.setActive(state.writable && on.getAsBoolean()));
        return row;
    }

    private Configurator number(
            String name,
            Supplier<Float> get,
            Consumer<Float> set,
            float min,
            float max,
            float wheel,
            @Nullable UIElement beside) {
        NumberConfigurator row = new NumberConfigurator(
                "es.cloth.brush." + name, get::get, v -> set.accept(v.floatValue()), get.get(), true);
        row.setRange(min, max).setWheel(wheel).setType(ConfigNumber.Type.FLOAT);
        row.setTips("es.cloth.brush." + name + ".tips");
        row.textField.setId("es_cloth_brush_" + name);
        if (beside != null) {
            row.inlineContainer.addChild(beside);
            row.inlineContainer.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2));
            row.textField.layout(l -> l.flex(1).minWidth(24));
        }
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    private static Button button(String name, String id, Runnable action) {
        Button button = new Button();
        button.setText("es.cloth.brush." + name).setOnClick(e -> action.run());
        button.style(style -> style.tooltips(Component.translatable("es.cloth.brush." + name + ".tips")));
        button.setId(id);
        StateTreeWidgets.fit(button);
        return button;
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
