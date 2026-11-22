package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * A track dragged by its header to another place among its object's tracks, or among the sequence's own: dropped on
 * another track's header, it takes that one's place. An object is dragged the same way by its title
 * ({@link SequenceSlotDrag}), onto another object's header.
 */
record SequenceRowDrag(Row row) {

    /**
     * Makes {@code header} a place {@code row} is dragged from: pressed, then left with the button still down. The
     * press selects the row as ever; a press on a button or a fold of the header is that control's.
     */
    static void from(UIElement header, Row row, Supplier<String> name) {
        boolean[] pressed = {false};
        header.addEventListener(UIEvents.MOUSE_DOWN, e -> pressed[0] = e.button == 0 && !onControl(e.target, header));
        header.addEventListener(UIEvents.MOUSE_UP, e -> pressed[0] = false);
        // heard for every part of the header the pointer leaves: a drag only once it has left the whole header
        header.addEventListener(
                UIEvents.MOUSE_LEAVE,
                e -> {
                    if (pressed[0] && !header.isSelfOrChildHover()) {
                        pressed[0] = false;
                        if (header.isMouseDown(0)) {
                            header.startDrag(new SequenceRowDrag(row), TextTexture.raw(name.get()));
                        }
                    }
                },
                true);
    }

    /**
     * Makes {@code header} take what it {@code accepts} dropped on it: lit while that is over it, and handed to
     * {@code dropped}.
     */
    static void into(UIElement header, Predicate<@Nullable Object> accepts, Consumer<Object> dropped) {
        header.addEventListener(UIEvents.DRAG_PERFORM, e -> {
            Object dragging = draggingOf(e);
            if (dragging != null && accepts.test(dragging) && header.isActiveInHierarchy()) {
                dropped.accept(dragging);
            }
            header.style(style -> style.overlayTexture(IGuiTexture.EMPTY));
        });
        header.addEventListener(
                UIEvents.DRAG_ENTER,
                e -> {
                    if (accepts.test(draggingOf(e))) {
                        header.style(style -> style.overlayTexture(ColorPattern.T_BLUE.rectTexture()));
                    }
                },
                true);
        header.addEventListener(
                UIEvents.DRAG_LEAVE, e -> header.style(style -> style.overlayTexture(IGuiTexture.EMPTY)), true);
    }

    @Nullable
    private static Object draggingOf(UIEvent e) {
        return e.dragHandler == null ? null : e.dragHandler.getDraggingObject();
    }

    /** Whether {@code target} is a button or a fold, or inside one, under {@code header}. */
    private static boolean onControl(@Nullable UIElement target, UIElement header) {
        for (UIElement at = target; at != null && at != header; at = at.getParent()) {
            if (at instanceof Button || at instanceof Toggle) {
                return true;
            }
        }
        return false;
    }
}
