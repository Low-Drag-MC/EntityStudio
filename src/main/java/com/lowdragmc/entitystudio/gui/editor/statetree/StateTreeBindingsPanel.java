package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * <b>The Bindings tab</b> — Unreal's {@code SBindingView} ({@code SPropertyBindingView.cpp:22-259}): every binding of the tree,
 * in its order, as Source | Path | Target | Path; a cell with something wrong carries the error icon and its reason, a cell
 * without keeps the icon's room. Nothing is selected; a click on a cell brings it into view — a struct's cell the struct, a
 * path's the property ({@code StateTreeEditorModeToolkit.cpp:131-147}). Made again when the tree changes.
 */
final class StateTreeBindingsPanel extends UIElement {

    private static final int ERROR = 0xFFFF5555;
    /** A cell's padding either side, its ⚠ slot, and the gap after it — which a column title starts after too. */
    private static final int CELL_PADDING = 2;

    private static final int ICON_SLOT = 8;
    private static final int CELL_GAP = 1;

    private final StateTreeEditorView host;
    private final ScrollerView scroller = new ScrollerView();
    private int builtVersion = Integer.MIN_VALUE;

    StateTreeBindingsPanel(StateTreeEditorView host) {
        this.host = host;
        setId("es_st_bindings");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });
        UIElement header = row();
        header.setId("es_st_bindings_header");
        header.style(style -> style.backgroundTexture(new ColorRectTexture(0xFF2A2A2A)));
        for (String key : List.of(
                "es.state_tree.bindings.source",
                "es.state_tree.bindings.path",
                "es.state_tree.bindings.target",
                "es.state_tree.bindings.path")) {
            // clipped and rolling as a cell is, white on the header's own dark fill whatever the theme's text is, and
            // starting where a cell's words do — after its ⚠ slot and the gap
            Label title = StateTreeWidgets.fit(new Label());
            title.setText(Component.translatable(key));
            title.textStyle(style -> style.textAlignVertical(Vertical.CENTER).textColor(0xFFFFFFFF));
            title.layout(l -> {
                l.height(12);
                l.paddingLeft(CELL_PADDING + ICON_SLOT + CELL_GAP);
                l.paddingRight(CELL_PADDING);
            });
            header.addChild(title);
        }
        addChild(header);
        scroller.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        addChild(scroller);
        addEventListener(UIEvents.TICK, e -> {
            if (builtVersion != host.document().version()) {
                rebuild();
            }
        });
    }

    private void rebuild() {
        builtVersion = host.document().version();
        scroller.clearAllScrollViewChildren();
        List<StateTreeEditorBindings.TableRow> rows =
                StateTreeEditorBindings.table(host.document().data());
        for (int i = 0; i < rows.size(); i++) {
            StateTreeEditorBindings.TableRow line = rows.get(i);
            UIElement row = row();
            row.setId("es_st_bindings_row_" + i);
            PropertyBindingPath source = line.binding().sourcePath();
            PropertyBindingPath target = line.binding().targetPath();
            row.addChildren(
                    cell(
                            line.sourceStruct(),
                            "es_st_bindings_" + i + "_source_struct",
                            PropertyBindingPath.empty(source.structId())),
                    cell(line.sourcePath(), "es_st_bindings_" + i + "_source_path", source),
                    cell(
                            line.targetStruct(),
                            "es_st_bindings_" + i + "_target_struct",
                            PropertyBindingPath.empty(target.structId())),
                    cell(line.targetPath(), "es_st_bindings_" + i + "_target_path", target));
            scroller.addScrollViewChild(row);
        }
    }

    private static UIElement row() {
        return new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.widthPercent(100);
            l.paddingVertical(1);
        });
    }

    private UIElement cell(StateTreeEditorBindings.Cell content, String id, PropertyBindingPath focus) {
        UIElement cell = new UIElement().layout(l -> {
            l.flex(1);
            l.minWidth(0);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.height(12);
            l.paddingHorizontal(CELL_PADDING);
            l.gapAll(CELL_GAP);
        });
        cell.setId(id);
        Label icon = new Label();
        icon.setText(Component.literal(content.error() == null ? "" : "⚠"));
        icon.textStyle(style -> style.textColor(ERROR).textAlignVertical(Vertical.CENTER));
        icon.layout(l -> {
            l.width(ICON_SLOT);
            l.height(12);
            l.flexShrink(0);
        });
        if (content.error() != null) {
            icon.setId(id + "_error");
            icon.style(style -> style.tooltips(StateTreeTexts.text(content.error())));
        }
        Label text = new Label();
        text.setId(id + "_text");
        text.setText(StateTreeTexts.text(content.text()));
        text.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER));
        text.layout(l -> {
            l.flex(1);
            l.height(12);
        });
        text.setOverflowVisible(false);
        cell.addChildren(icon, text);
        cell.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                host.focusBindingPath(focus);
                e.stopPropagation();
            }
        });
        return cell;
    }
}
