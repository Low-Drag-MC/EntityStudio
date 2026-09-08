package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import java.util.function.Supplier;

/**
 * <b>The transport keys belong to the whole editor, not to the timeline widget</b> — Space plays
 * wherever the author happens to be, as it does in every asset editor Unreal ships.
 *
 * <p>ModularUI sends {@code KEY_DOWN} to the focused element and lets it bubble to the root
 * ({@code ModularUI.keyPressed} → {@code UIEventDispatcher}), so a listener on the editor's own root
 * hears every key that whatever is focused did not consume. That is the whole mechanism: nothing
 * here takes focus away from anything, which is the point — a text field still gets focused, still
 * gets its keys first, and still gets the space bar.
 *
 * <h2>⚠️ Why the text-field guard is not optional</h2>
 *
 * <p>LDLib2's {@link TextField} does <b>not</b> stop propagation on {@code KEY_DOWN} — it does not
 * even handle Space there, since typed characters arrive as {@code CHAR_TYPED}. So without this
 * guard, typing a space into a notify's name would type the space <i>and</i> start playback, and the
 * arrow keys would move the cursor <i>and</i> step the playhead. The guard walks from whatever is
 * focused up to the root: any editable text field on the way means the author is typing.
 */
public final class TimelineShortcuts {

    private TimelineShortcuts() {
    }

    /**
     * Makes {@code root} — an editor tab's own element — answer the transport keys.
     *
     * <p>{@code root} is made focusable so that clicking a part of the editor that focuses nothing
     * (a pane's background, the viewport) still leaves the keyboard somewhere this can hear: with no
     * focused element at all, ModularUI dispatches only command events and no {@code KEY_DOWN}
     * reaches anyone.
     */
    public static void bind(UIElement root, Supplier<@org.jetbrains.annotations.Nullable TimelineView> timeline) {
        root.setFocusable(true);
        root.addEventListener(UIEvents.KEY_DOWN, event -> {
            if (isTyping(event.target, root)) {
                return;
            }
            TimelineView view = timeline.get();
            if (view != null) {
                view.handleTransportKey(event);
            }
        });
    }

    /** Whether the focused element is an editable text field at or below {@code root}. */
    private static boolean isTyping(@org.jetbrains.annotations.Nullable UIElement focused, UIElement root) {
        for (UIElement element = focused; element != null; element = element.getParent()) {
            if (element instanceof TextField field && field.isEditable()) {
                return true;
            }
            if (element == root) {
                return false;
            }
        }
        return false;
    }
}
