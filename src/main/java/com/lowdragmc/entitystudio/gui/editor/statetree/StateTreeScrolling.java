package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;

/**
 * <b>Scrolling something deep in a scroller into view</b> — Slate's {@code ScrollPropertyIntoView} /
 * {@code RequestScrollIntoView} for an element anywhere under a {@link ScrollerView}, where LDLib2's {@code scrollToChild}
 * takes only its direct children: as little as it takes, nothing when it is in view already.
 */
final class StateTreeScrolling {

    private StateTreeScrolling() {}

    /** Whether all of {@code element} is in the scroller's view — false for one not laid out yet. */
    static boolean inView(ScrollerView scroller, UIElement element) {
        float top = scroller.viewPort.getPositionY();
        float bottom = top + scroller.viewPort.getSizeHeight();
        return element.getSizeHeight() > 0
                && element.getPositionY() >= top - 0.5f
                && element.getPositionY() + element.getSizeHeight() <= bottom + 0.5f;
    }

    /** False when it cannot be done yet — nothing laid out. */
    static boolean intoView(ScrollerView scroller, UIElement element) {
        float port = scroller.viewPort.getContentHeight();
        if (port <= 0 || element.getSizeHeight() <= 0) {
            return false;
        }
        float range = scroller.getContainerHeight() - port;
        if (range <= 0) {
            return true;
        }
        float scrolled = scroller.verticalScroller.getNormalizedValue() * range;
        if (Float.isNaN(scrolled)) {
            scrolled = 0;
        }
        float offset = element.getPositionY() - scroller.viewContainer.getPositionY();
        float target = scrolled;
        if (offset < scrolled) {
            target = offset;
        } else if (offset + element.getSizeHeight() > scrolled + port) {
            target = offset + element.getSizeHeight() - port;
        }
        scroller.verticalScroller.setNormalizedValue(Math.max(0f, Math.min(1f, target / range)));
        return true;
    }
}
