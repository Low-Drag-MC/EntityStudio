package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothPaintMesh;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeWidgets;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The cloth's painted layers (doc 72 §5): each a name, a use (the parameter it varies) and whether it is the one used —
 * only one per use is, and ticking another says which it turned off. The selected row is the one the tools paint. New,
 * rename, delete, duplicate, turn on, change of use and the two Copy From are each an undo step.
 */
final class ClothLayersPanel extends UIElement {

    private final ClothEditorState state;
    private final ClothEdits edits;
    private final ScrollerView list = new ScrollerView();
    private final List<Row> rows = new ArrayList<>();
    /** The masks the rows were built for, by identity: an undo puts back copies, which are other rows */
    private final List<ClothMask> builtFor = new ArrayList<>();

    ClothLayersPanel(ClothEditorState state, ClothEdits edits) {
        this.state = state;
        this.edits = edits;
        addClass("es-cloth-layers");
        layout(l -> l.widthPercent(100)
                .heightPercent(100)
                .flexDirection(FlexDirection.COLUMN)
                .gapAll(2));

        UIElement bar = new UIElement();
        bar.layout(l -> l.widthPercent(100)
                .height(14)
                .flexDirection(FlexDirection.ROW)
                .gapAll(2)
                .flexShrink(0)
                .alignItems(AlignItems.CENTER));
        Button add = StateTreeWidgets.iconButton(Icons.ADD, "es.cloth.layers.add.tips", 14, e -> addLayer());
        add.setId("es_cloth_layer_add");
        Button duplicate =
                StateTreeWidgets.iconButton(Icons.COPY, "es.cloth.layers.duplicate.tips", 14, e -> duplicate());
        duplicate.setId("es_cloth_layer_duplicate");
        Button delete = StateTreeWidgets.iconButton(Icons.REMOVE, "es.cloth.layers.delete.tips", 14, e -> delete());
        delete.setId("es_cloth_layer_delete");
        Button copyFrom = new Button();
        copyFrom.setText("es.cloth.layers.copy_from").setOnClick(e -> copyMenu(e.x, e.y));
        copyFrom.style(style -> style.tooltips(Component.translatable("es.cloth.layers.copy_from.tips")));
        copyFrom.setId("es_cloth_layer_copy_from");
        StateTreeWidgets.fit(copyFrom);
        bar.addChildren(add, duplicate, delete, copyFrom);
        for (UIElement button : List.of(add, duplicate, delete, copyFrom)) {
            button.addEventListener(UIEvents.TICK, e -> button.setActive(state.writable));
        }
        addChild(bar);

        list.layout(l -> l.widthPercent(100).flex(1).minHeight(0));
        addChild(list);

        Label hint = new Label();
        hint.setText("es.cloth.layers.hint");
        hint.textStyle(style -> style.adaptiveWidth(false)
                .adaptiveHeight(true)
                .textWrap(TextWrap.WRAP)
                .textColor(ColorPattern.LIGHT_GRAY.color));
        hint.layout(l -> l.widthPercent(100).minWidth(0).flexShrink(0));
        addChild(hint);

        addEventListener(UIEvents.TICK, e -> follow());
        rebuild();
    }

    /** The rows again when the list of layers is no longer the one they show; otherwise each row follows its layer. */
    private void follow() {
        List<ClothMask> masks = state.asset().masks;
        boolean same = masks.size() == builtFor.size();
        for (int i = 0; same && i < masks.size(); i++) {
            same = masks.get(i) == builtFor.get(i);
        }
        if (!same) {
            rebuild();
        }
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).follow(i == state.layerIndex());
        }
    }

    void rebuild() {
        list.clearAllScrollViewChildren();
        rows.clear();
        builtFor.clear();
        List<ClothMask> masks = state.asset().masks;
        for (int i = 0; i < masks.size(); i++) {
            Row row = new Row(masks.get(i), i);
            rows.add(row);
            builtFor.add(masks.get(i));
            list.addScrollViewChild(row.element);
        }
        if (masks.isEmpty()) {
            Label none = new Label();
            none.setText("es.cloth.layers.none");
            none.textStyle(style -> style.adaptiveWidth(false)
                    .adaptiveHeight(true)
                    .textWrap(TextWrap.WRAP)
                    .textColor(ColorPattern.LIGHT_GRAY.color));
            none.layout(l -> l.widthPercent(100));
            list.addScrollViewChild(none);
        }
    }

    /** A swatch a use: the same colour for a use wherever it is shown */
    static int colourOf(ClothTarget target) {
        return switch (target) {
            case MAX_DISTANCE -> 0xFFE04848;
            case BACKSTOP_DISTANCE, BACKSTOP_RADIUS -> 0xFF4878E0;
            case ANIM_DRIVE_STIFFNESS, ANIM_DRIVE_DAMPING -> 0xFF40C8D8;
            case TETHER_STIFFNESS, TETHER_SCALE, TETHER_ENDS -> 0xFFE0B040;
            case DRAG, LIFT, OUTER_DRAG, OUTER_LIFT, PRESSURE -> 0xFF60C860;
            case EDGE_STIFFNESS, BENDING_STIFFNESS, AREA_STIFFNESS, BUCKLING_STIFFNESS, FLATNESS_RATIO -> 0xFFA070E0;
        };
    }

    static String targetKey(ClothTarget target) {
        return "es.cloth.target." + target.name().toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ one row

    private final class Row {
        final ClothMask mask;
        final UIElement element = new UIElement();
        final Toggle enabled = new Toggle();
        final TextField name = new TextField();
        final Selector<ClothTarget> use = new Selector<>();

        Row(ClothMask mask, int index) {
            this.mask = mask;
            element.layout(l -> l.widthPercent(100)
                    .height(16)
                    .flexDirection(FlexDirection.ROW)
                    .gapAll(2)
                    .alignItems(AlignItems.CENTER)
                    .paddingHorizontal(1));
            element.setId("es_cloth_layer_" + index);
            element.addEventListener(UIEvents.MOUSE_DOWN, e -> state.selectLayer(indexOf(mask)));

            enabled.toggleLabel.setText("");
            enabled.setOn(mask.enabled, false);
            enabled.setOnToggleChanged(this::turn);
            enabled.style(style -> style.tooltips(Component.translatable("es.cloth.layers.enabled.tips")));
            enabled.layout(l -> l.width(12).height(12).flexShrink(0));
            enabled.setId("es_cloth_layer_enabled_" + index);

            UIElement swatch = new UIElement();
            swatch.layout(l -> l.width(4).height(12).flexShrink(0));
            ColorRectTexture[] swatches = new ColorRectTexture[ClothTarget.values().length];
            swatch.style(style -> style.backgroundTexture(DynamicTexture.of(() -> {
                int t = mask.target.ordinal();
                if (swatches[t] == null) {
                    swatches[t] = new ColorRectTexture(colourOf(mask.target));
                }
                return swatches[t];
            })));
            swatch.style(style -> style.tooltips(Component.translatable("es.cloth.layers.swatch.tips")));

            name.setAnyString();
            name.setText(mask.name, false);
            name.setTextResponder(this::rename);
            name.layout(l -> l.flex(1).minWidth(20).height(12));
            name.style(style -> style.tooltips(Component.translatable("es.cloth.layers.name.tips")));
            name.addEventListener(UIEvents.FOCUS, e -> state.selectLayer(indexOf(mask)));
            name.setId("es_cloth_layer_name_" + index);

            use.setCandidates(List.of(ClothTarget.values()));
            use.setCandidateUIProvider(target -> new Label()
                    .textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL)
                            .textAlignHorizontal(Horizontal.LEFT)
                            .textAlignVertical(Vertical.CENTER))
                    .setText(target == null ? "---" : I18n.get(targetKey(target)))
                    .setOverflowVisible(false));
            use.setSelected(mask.target, false);
            use.setOnValueChanged(this::retarget);
            // the name and the use share the row, so a narrow pane cuts both rather than squeezing the name away
            use.layout(l -> l.flex(1).minWidth(30).maxWidth(90).height(12));
            use.style(style -> style.tooltips(Component.translatable("es.cloth.layers.use.tips")));
            use.setId("es_cloth_layer_use_" + index);

            element.addChildren(enabled, swatch, name, use);
            for (UIElement control : List.of(enabled, name, use)) {
                control.setActive(state.writable);
            }
        }

        private Boolean shownSelected;

        void follow(boolean selected) {
            if (!Boolean.valueOf(selected).equals(shownSelected)) {
                shownSelected = selected;
                element.style(style ->
                        style.backgroundTexture(selected ? ColorPattern.T_BLUE.rectTexture() : IGuiTexture.EMPTY));
            }
            if (enabled.isOn() != mask.enabled) {
                enabled.setOn(mask.enabled, false);
            }
            if (use.getValue() != mask.target) {
                use.setSelected(mask.target, false);
            }
            if (!name.isFocused() && !name.getValue().equals(mask.name)) {
                name.setText(mask.name, false);
            }
        }

        private void turn(boolean on) {
            if (on == mask.enabled) {
                return;
            }
            ClothMask[] off = new ClothMask[1];
            edits.asset(Component.translatable(on ? "es.cloth.edit.layer_on" : "es.cloth.edit.layer_off"), null, () -> {
                if (on) {
                    off[0] = state.asset().enable(liveMask(this));
                } else {
                    liveMask(this).enabled = false;
                }
            });
            if (off[0] != null) {
                state.tell(
                        Component.translatable(
                                "es.cloth.status.turned_off",
                                off[0].name,
                                Component.translatable(targetKey(off[0].target))),
                        true);
            }
        }

        private void rename(String text) {
            if (text.equals(mask.name)) {
                return;
            }
            edits.asset(Component.translatable("es.cloth.edit.layer_rename"), name, () -> liveMask(this).name = text);
        }

        private void retarget(ClothTarget target) {
            if (target == null || target == mask.target) {
                return;
            }
            ClothMask[] off = new ClothMask[1];
            edits.asset(
                    Component.translatable("es.cloth.edit.layer_use"),
                    null,
                    () -> off[0] = state.asset().retarget(liveMask(this), target));
            if (off[0] != null) {
                state.tell(
                        Component.translatable(
                                "es.cloth.status.turned_off",
                                off[0].name,
                                Component.translatable(targetKey(off[0].target))),
                        true);
            }
        }
    }

    /**
     * The layer a row stands for as the cloth has it now: an edit snapshots the cloth, and the one it changes is the
     * one at the row's place.
     */
    private ClothMask liveMask(Row row) {
        int index = indexOf(row.mask);
        return index >= 0 ? state.asset().masks.get(index) : row.mask;
    }

    private int indexOf(ClothMask mask) {
        List<ClothMask> masks = state.asset().masks;
        for (int i = 0; i < masks.size(); i++) {
            if (masks.get(i) == mask) {
                return i;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------ the bar's actions

    private void addLayer() {
        ClothAsset asset = state.asset();
        ClothTarget target = ClothTarget.MAX_DISTANCE;
        for (ClothTarget each : ClothTarget.values()) {
            if (asset.masks.stream().noneMatch(m -> m.target == each)) {
                target = each;
                break;
            }
        }
        ClothTarget use = target;
        edits.asset(Component.translatable("es.cloth.edit.layer_add"), null, () -> {
            boolean free = asset.enabledMask(use) == null;
            asset.masks.add(new ClothMask(freshName(asset), use, free, new float[asset.particleCount()]));
        });
        state.selectLayer(asset.masks.size() - 1);
    }

    private void duplicate() {
        ClothMask selected = state.layer();
        if (selected == null) {
            return;
        }
        ClothAsset asset = state.asset();
        int at = state.layerIndex() + 1;
        edits.asset(Component.translatable("es.cloth.edit.layer_duplicate"), null, () -> {
            ClothMask copy = asset.masks.get(at - 1).copy();
            copy.name = Component.translatable("es.cloth.layers.copy_name", copy.name)
                    .getString();
            // a second one on for the same use would leave which one counts to the order of the list
            copy.enabled = false;
            asset.masks.add(at, copy);
        });
        state.selectLayer(at);
    }

    private void delete() {
        int index = state.layerIndex();
        ClothAsset asset = state.asset();
        if (index < 0 || index >= asset.masks.size()) {
            return;
        }
        edits.asset(Component.translatable("es.cloth.edit.layer_delete"), null, () -> asset.masks.remove(index));
        state.selectLayer(Math.max(0, index - 1));
    }

    private String freshName(ClothAsset asset) {
        for (int n = 1; ; n++) {
            String candidate =
                    Component.translatable("es.cloth.layers.new_name", n).getString();
            if (asset.masks.stream().noneMatch(m -> m.name.equals(candidate))) {
                return candidate;
            }
        }
    }

    /** Copy From: another layer's values, or a channel of the part's vertex colours, into the selected layer. */
    private void copyMenu(float x, float y) {
        ClothMask target = state.layer();
        Editor editor = editor();
        if (target == null || editor == null || !state.writable) {
            return;
        }
        ClothAsset asset = state.asset();
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.branch(Component.translatable("es.cloth.layers.copy_from.layer"), sub -> {
            for (ClothMask other : asset.masks) {
                if (other != target && other.values.length == target.values.length) {
                    sub.leaf(Component.literal(other.name), () -> copyValues(other.values.clone()));
                }
            }
        });
        SubMesh part = simPart();
        if (part != null && part.colors() != null) {
            menu.branch(Component.translatable("es.cloth.layers.copy_from.colour"), sub -> {
                String[] channels = {"red", "green", "blue", "alpha"};
                for (int c = 0; c < 4; c++) {
                    int channel = c;
                    sub.leaf(Component.translatable("es.cloth.layers.channel." + channels[c]), () -> {
                        float[] values = ClothPaintMesh.of(part).fromVertexColours(part, channel, 1);
                        if (values != null) {
                            copyValues(values);
                        }
                    });
                }
            });
        } else {
            menu.leaf(Component.translatable("es.cloth.layers.copy_from.no_colour"), () -> {});
        }
        editor.openMenu(x, y, menu);
    }

    private void copyValues(float[] values) {
        int index = state.layerIndex();
        edits.asset(Component.translatable("es.cloth.edit.layer_copy"), null, () -> {
            ClothMask layer = state.asset().masks.get(index);
            if (values.length == layer.values.length) {
                layer.values = values;
            }
        });
    }

    @Nullable
    private SubMesh simPart() {
        ClothAsset asset = state.asset();
        Mesh mesh = ClothParts.mesh(asset.mesh);
        int part = asset.simSubmeshIndex();
        return mesh == null || part < 0 || part >= mesh.submeshCount() ? null : mesh.submesh(part);
    }

    @Nullable
    private Editor editor() {
        for (UIElement element = getParent(); element != null; element = element.getParent()) {
            if (element instanceof View view) {
                return view.getEditor();
            }
        }
        return null;
    }
}
