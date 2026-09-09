package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * <b>The transport keys belong to the whole editor, not to the timeline widget</b> — Space plays
 * wherever the author happens to be, as it does in every asset editor Unreal ships.
 *
 * <p>ModularUI sends {@code KEY_DOWN} to the focused element and lets it bubble to the root
 * ({@code ModularUI.keyPressed} → {@code UIEventDispatcher}), so a listener on the editor's own root
 * hears every key that whatever is focused did not consume. That is the whole mechanism: nothing
 * here takes focus away from anything, which is the point — a text field still gets focused, and
 * still gets its keys first.
 *
 * <p>⚠️ <b>Typing does not reach this</b>, and that is the library's job rather than a guard here:
 * LDLib2's {@code TextField} and {@code TextArea} stop {@code KEY_DOWN} for the keys they own —
 * the ones they act on, and the ones about to type a character (see {@code TextField.ownsKey} and
 * {@code KeyState.isTextKey}, LDLib2 2.2.39.3). Before that they consumed nothing, so a space typed
 * into a notify's name typed the space <i>and</i> started playback; this class carried a guard that
 * walked the focus chain, which every other consumer of a shortcut would have had to carry too.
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
    public static void bind(UIElement root, Supplier<@Nullable TimelineView> timeline) {
        root.setFocusable(true);
        root.addEventListener(UIEvents.KEY_DOWN, event -> {
            TimelineView view = timeline.get();
            if (view != null) {
                view.handleTransportKey(event);
            }
        });
    }
}
