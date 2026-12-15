package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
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
 * and as tall as its tiles' rows, with tiles built only for the rows the panel's view shows and a few either side. A
 * scene of eleven thousand parts opened into a tile each took 0.3 s to open and a 0.8 s frame to lay out, as long
 * again to close, and a fifth of a second a frame while it was scrolled (doc 79 §6.18.4).
 *
 * <p>A row wide, rather than flowing on from its source's cell as a short drawer does: where each tile goes is then
 * arithmetic on this element's own width, not the grid's wrapping around whatever cells come before it.
 *
 * <p>Placed once a frame, before the frame's layout ({@link ModularUI#addFrameCallback}), so tiles scrolled into view
 * are laid out and drawn in the frame that shows them, from where the view was as the last frame left it.
 */
final class LargeDrawer<E> extends UIElement {
    /** The most tiles a drawer lays out one by one, as grid items after its source's cell. */
    static final int INLINE = 256;

    /** Rows built past either edge of the view: a scroll moves the view before the next placing catches up. */
    private static final int OVERSCAN_ROWS = 2;

    /** How tall a tile is in list mode, where it is a row wide. */
    private static final float LIST_ROW = 10;

    private final List<E> entries;
    /** The panel's scrolled view: what of this drawer shows. */
    private final UIElement view;

    private final Function<E, UIElement> tile;
    private final boolean list;
    private final float tileWidth;
    private final float tileHeight;
    private final Map<Integer, UIElement> built = new HashMap<>();
    private final LongConsumer onFrame = nanos -> place();
    private int columns;
    private int first = 0;
    private int last = -1;

    /**
     * @param uiWidth the panel's tile size, which a grid tile is as wide as
     * @param tile    builds the tile for an entry, laid out as a grid or list tile of the panel; placed here
     */
    LargeDrawer(List<E> entries, UIElement view, boolean list, int uiWidth, Function<E, UIElement> tile) {
        this.entries = List.copyOf(entries);
        this.view = view;
        this.tile = tile;
        this.list = list;
        // a grid tile is its icon box, the 2 between and its 14 tall name (SourceModelResource.createSubResourceTile)
        this.tileWidth = uiWidth;
        this.tileHeight = list ? LIST_ROW : uiWidth + 16;
        layout(layout -> {
            layout.widthPercent(100);
            layout.height(0);
        });
        addEventListener(UIEvents.MUI_CHANGED, e -> {
            if (e.customData instanceof ModularUI previous) {
                previous.removeFrameCallback(onFrame);
            }
            ModularUI now = getModularUI();
            if (now != null) {
                // told of every move, to the same UI too: one registration whatever the count
                now.removeFrameCallback(onFrame);
                now.addFrameCallback(onFrame);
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
            // every tile is somewhere else now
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
