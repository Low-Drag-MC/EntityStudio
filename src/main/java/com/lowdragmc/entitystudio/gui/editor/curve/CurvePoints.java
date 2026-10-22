package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.TaffyPosition;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * <b>The keys and tangent handles of a curve plot, as elements of their own</b> — as Photon's curve graph has them — so that the
 * mouse being over one, a press on one and a double-click on one are LDLib2's to find: a double-click on a point is kept off the
 * plot (where it opens the curve editor window), and a field drawn over the plot takes what is under it.
 *
 * <p>Each element is a key's or a handle's for as long as that is drawn, never handed to another. Of the points under the mouse
 * the one taken is the nearest centre (Unreal's {@code HitPoint}), the later drawn of two as near, so that a padded hit area does
 * not take a neighbour from a point the mouse is plainly on.
 *
 * <p>The plot still draws them, at where they are the frame they are drawn; an element follows a frame later, which only the hit
 * test sees — a point is placed where it was drawn, and read back from there.
 */
final class CurvePoints {

    /** Hidden elements kept for points to come; past this they are let go. */
    private static final int SPARE = 16;

    /** One key's part: the key ({@link CurveEditorSelection#KEY}) or one of its handles ({@code ARRIVE}, {@code LEAVE}). */
    static final class Point extends UIElement {

        @Nullable
        private RichCurveKey key;
        private int type;
        private float centerX;
        private float centerY;
        private float size;
        private int frame = -1;
        private int order;
        private float left = Float.NaN;
        private float top = Float.NaN;
        private float laidSize = Float.NaN;

        private Point() {
            addClass("es-curve-point");
            layout(layout -> layout.positionType(TaffyPosition.ABSOLUTE));
            // a double-click on a point is two clicks on it, not the plot's — which opens the curve editor window
            addEventListener(UIEvents.DOUBLE_CLICK, UIEvent::stopPropagation);
        }

        @Nullable
        RichCurveKey key() {
            return key;
        }

        /** {@link CurveEditorSelection#KEY}, {@code ARRIVE} or {@code LEAVE}. */
        int type() {
            return type;
        }

        boolean isKey() {
            return type == CurveEditorSelection.KEY;
        }

        private boolean holds(float x, float y) {
            float half = size / 2;
            return Math.abs(x - centerX) <= half && Math.abs(y - centerY) <= half;
        }
    }

    private final UIElement plot;
    private final Map<RichCurveKey, Point[]> placed = new IdentityHashMap<>();
    private final List<Point> spare = new ArrayList<>();
    private int frame;
    private int order;

    CurvePoints(UIElement plot) {
        this.plot = plot;
    }

    /** Starts this frame's points. */
    void begin() {
        frame++;
        order = 0;
    }

    /** {@code key}'s part {@code type}, centred at plot-local {@code (x, y)}, hit across {@code size}; drawn after the last. */
    void add(RichCurveKey key, int type, float x, float y, float size) {
        if (x < -size || y < -size || x > plot.getContentWidth() + size || y > plot.getContentHeight() + size) {
            return;
        }
        Point[] parts = placed.computeIfAbsent(key, k -> new Point[3]);
        int slot = type == CurveEditorSelection.KEY ? 0 : type == CurveEditorSelection.ARRIVE ? 1 : 2;
        Point point = parts[slot];
        if (point == null) {
            point = spare.isEmpty() ? newPoint() : spare.removeLast();
            parts[slot] = point;
        }
        point.key = key;
        point.type = type;
        point.centerX = x;
        point.centerY = y;
        point.size = size;
        point.frame = frame;
        point.order = order++;
        if (!point.isDisplayed()) {
            point.setDisplay(true);
        }
        // absolute insets run from the padding edge; only a move dirties the layout, so a still plot lays out nothing
        float left = plot.getContentX() - plot.getPaddingX() + x - size / 2;
        float top = plot.getContentY() - plot.getPaddingY() + y - size / 2;
        if (left != point.left || top != point.top || size != point.laidSize) {
            point.left = left;
            point.top = top;
            point.laidSize = size;
            point.layout(layout -> layout.left(left).top(top).width(size).height(size));
        }
    }

    /** Ends this frame's points: a point not drawn this frame is gone. */
    void end() {
        for (Iterator<Point[]> it = placed.values().iterator(); it.hasNext(); ) {
            Point[] parts = it.next();
            boolean kept = false;
            for (int i = 0; i < parts.length; i++) {
                Point point = parts[i];
                if (point == null) {
                    continue;
                }
                if (point.frame == frame) {
                    kept = true;
                } else {
                    parts[i] = null;
                    retire(point);
                }
            }
            if (!kept) {
                it.remove();
            }
        }
    }

    /** No point at all this frame — nothing drawn. */
    void clear() {
        begin();
        end();
    }

    private Point newPoint() {
        Point point = new Point();
        plot.addChild(point);
        return point;
    }

    private void retire(Point point) {
        point.key = null;
        point.frame = -1;
        if (spare.size() < SPARE) {
            if (point.isDisplayed()) {
                point.setDisplay(false);
            }
            spare.add(point);
        } else {
            plot.removeChild(point);
        }
    }

    /**
     * The point at plot-local {@code (x, y)} as last drawn: of those whose hit square holds it, the nearest centre, the later
     * drawn of two as near; null for none.
     */
    @Nullable
    Point at(float x, float y) {
        Point best = null;
        float closest = Float.MAX_VALUE;
        for (Point[] parts : placed.values()) {
            for (Point point : parts) {
                if (point == null || point.frame != frame || !point.holds(x, y)) {
                    continue;
                }
                float dx = point.centerX - x;
                float dy = point.centerY - y;
                float distance = dx * dx + dy * dy;
                if (best == null || distance < closest || (distance == closest && point.order > best.order)) {
                    best = point;
                    closest = distance;
                }
            }
        }
        return best;
    }

    /** The point the mouse, at plot-local {@code (x, y)}, is over — {@link #at} — or null when it is over none. */
    @Nullable
    Point hovered(float x, float y) {
        for (Point[] parts : placed.values()) {
            for (Point point : parts) {
                if (point != null && point.frame == frame && point.isHover()) {
                    return at(x, y);
                }
            }
        }
        return null;
    }

    /** The point a press on {@code target} at plot-local {@code (x, y)} is on — {@link #at} — or null for none. */
    @Nullable
    Point pressed(@Nullable UIElement target, float x, float y) {
        return target instanceof Point ? at(x, y) : null;
    }
}
