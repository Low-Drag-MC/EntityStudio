package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEventListener;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.LongConsumer;

/**
 * A drawer of more tiles than a panel lays out one by one ({@link #INLINE}): one item of the panel's grid, a row wide
 * and as tall as its tiles' rows, with tiles built only for the rows in view and a few either side (doc 79 §6.18.4).
 *
 * <p>A row wide, rather than flowing on from its source's cell as a short drawer does: where each tile goes is then
 * arithmetic on this element's own width, not on the grid's wrapping.
 *
 * <p>Placed when it or the scrolled container is laid out anew, inside the frame's layout, so tiles scrolled or
 * opened into view are laid out in the frame that shows them; and once a frame before layout, for what moves neither
 * (the view made taller), a frame late.
 */
final class LargeDrawer<E> extends UIElement {
    /** The most tiles a drawer lays out one by one, as grid items after its source's cell. */
    static final int INLINE = 256;

    private static final int OVERSCAN_ROWS = 2;

    private static final float LIST_ROW = 10;

    private final List<E> entries;
    /** What of the panel shows. */
    private final UIElement view;
    /** What the panel scrolls: this drawer's parent. */
    private final UIElement scrolled;

    private final Function<E, UIElement> tile;
    private final boolean list;
    private final float tileWidth;
    private final float tileHeight;
    private final Map<Integer, UIElement> built = new HashMap<>();
    private final LongConsumer onFrame = nanos -> place();
    private final UIEventListener onLaidOut = event -> place();
    private int columns;
    private int first = 0;
    private int last = -1;

    /**
     * @param uiWidth the panel's tile size, which a grid tile is as wide as
     * @param tile    builds the tile for an entry, laid out as a grid or list tile of the panel; placed here
     */
    LargeDrawer(List<E> entries, ScrollerView panel, boolean list, int uiWidth, Function<E, UIElement> tile) {
        this.entries = List.copyOf(entries);
        this.view = panel.viewPort;
        this.scrolled = panel.viewContainer;
        this.tile = tile;
        this.list = list;
        this.tileWidth = uiWidth;
        // a grid tile is its icon box, the 2 between and its 14 tall name (SourceModelResource.createSubResourceTile)
        this.tileHeight = list ? LIST_ROW : uiWidth + 16;
        layout(layout -> {
            layout.widthPercent(100);
            layout.height(0);
        });
        addEventListener(UIEvents.LAYOUT_CHANGED, onLaidOut);
        addEventListener(UIEvents.MUI_CHANGED, e -> {
            if (e.customData instanceof ModularUI previous) {
                previous.removeFrameCallback(onFrame);
            }
            scrolled.removeEventListener(UIEvents.LAYOUT_CHANGED, onLaidOut);
            ModularUI now = getModularUI();
            if (now != null) {
                // told of every move, to the same UI too: one registration whatever the count
                now.removeFrameCallback(onFrame);
                now.addFrameCallback(onFrame);
                scrolled.addEventListener(UIEvents.LAYOUT_CHANGED, onLaidOut);
            }
        });
    }

    private void place() {
        float width = getContentWidth();
        if (!isDisplayed() || width <= 0) {
            return;
        }
        int columns = list ? 1 : Math.max(1, (int) (width / tileWidth));
        int rows = (entries.size() + columns - 1) / columns;
        if (columns != this.columns) {
            this.columns = columns;
            layout(layout -> layout.height(rows * tileHeight));
            for (UIElement made : built.values()) {
                removeChild(made);
            }
            built.clear();
            first = 0;
            last = -1;
        }
        float top = getContentY();
        float viewTop = view.getContentY();
        int firstRow = Math.max(0, (int) Math.floor((viewTop - top) / tileHeight) - OVERSCAN_ROWS);
        int lastRow = Math.min(
                rows - 1, (int) Math.floor((viewTop + view.getContentHeight() - top) / tileHeight) + OVERSCAN_ROWS);
        int first = firstRow * columns;
        int last = Math.min(entries.size() - 1, (lastRow + 1) * columns - 1);
        if (first == this.first && last == this.last) {
            return;
        }
        for (Iterator<Map.Entry<Integer, UIElement>> it = built.entrySet().iterator(); it.hasNext(); ) {
            var made = it.next();
            if (made.getKey() < first || made.getKey() > last) {
                removeChild(made.getValue());
                it.remove();
            }
        }
        for (int index = first; index <= last; index++) {
            if (!built.containsKey(index)) {
                built.put(index, build(index));
            }
        }
        this.first = first;
        this.last = last;
    }

    private UIElement build(int index) {
        float left = list ? 0 : (index % columns) * tileWidth;
        float top = (index / columns) * tileHeight;
        UIElement made = tile.apply(entries.get(index));
        made.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.left(left);
            layout.top(top);
            if (list) {
                layout.widthPercent(100);
            } else {
                layout.width(tileWidth);
            }
            layout.height(tileHeight);
        });
        addChild(made);
        return made;
    }
}
