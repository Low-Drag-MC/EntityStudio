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
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * <b>The Bindings tab</b> — Unreal's {@code SBindingView} ({@code SPropertyBindingView.cpp:22-259}): every binding of the tree in
 * the order it keeps them, four columns Source | Path | Target | Path; a cell with something wrong carries the error icon and
 * its reason, a cell without keeps the icon's room. Nothing is selected; a click on a cell brings it into view — a struct's
 * cell the struct, a path's the property ({@code StateTreeEditorModeToolkit.cpp:131-147}). Made again when the tree changes.
 */
final class StateTreeBindingsPanel extends UIElement {

    private static final int ERROR = 0xFFFF5555;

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
        for (String key : List.of("es.state_tree.bindings.source", "es.state_tree.bindings.path",
                "es.state_tree.bindings.target", "es.state_tree.bindings.path")) {
            Label title = new Label();
            title.setText(Component.translatable(key));
            title.textStyle(style -> style.textAlignVertical(Vertical.CENTER));
            title.layout(l -> {
                l.flex(1);
                l.height(12);
                l.paddingHorizontal(2);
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
        List<StateTreeEditorBindings.TableRow> rows = StateTreeEditorBindings.table(host.document().data());
        for (int i = 0; i < rows.size(); i++) {
            StateTreeEditorBindings.TableRow line = rows.get(i);
            UIElement row = row();
            row.setId("es_st_bindings_row_" + i);
            PropertyBindingPath source = line.binding().sourcePath();
            PropertyBindingPath target = line.binding().targetPath();
            row.addChildren(cell(line.sourceStruct(), "es_st_bindings_" + i + "_source_struct",
                            PropertyBindingPath.empty(source.structId())),
                    cell(line.sourcePath(), "es_st_bindings_" + i + "_source_path", source),
                    cell(line.targetStruct(), "es_st_bindings_" + i + "_target_struct",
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

    /** A cell: the error icon's room (the icon when something is wrong, with why), then the words; a click focuses it. */
    private UIElement cell(StateTreeEditorBindings.Cell content, String id, PropertyBindingPath focus) {
        UIElement cell = new UIElement().layout(l -> {
            l.flex(1);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.height(12);
            l.paddingHorizontal(2);
            l.gapAll(1);
        });
        cell.setId(id);
        Label icon = new Label();
        icon.setText(Component.literal(content.error() == null ? "" : "⚠"));
        icon.textStyle(style -> style.textColor(ERROR).textAlignVertical(Vertical.CENTER));
        icon.layout(l -> {
            l.width(8);
            l.height(12);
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
