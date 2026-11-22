package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * One of the sequence's objects, dragged by its title out of the timeline — onto a field that takes an object (an
 * event key's body parameter, {@link SequenceEventFields}).
 */
record SequenceSlotDrag(UUID id) {

    /**
     * Makes {@code title} a place an object is dragged from: pressed, then left with the button still down — the
     * resource list's way.
     *
     * <p>The row is selected as the button comes up over it, not as it goes down: selected, the row shows its own
     * Details, and the field the object was to be dropped on would be gone before the drag reached it. A press that
     * leaves the title is a drag and selects nothing.
     *
     * @param select what a click on the title does: the row's selection
     */
    static void from(UIElement title, UUID id, Supplier<String> name, Runnable select) {
        boolean[] pressed = {false};
        title.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            // a button on the title is pressed as a button, and selects as it always did
            if (e.button == 0 && !onButton(e.target, title)) {
                pressed[0] = true;
                // the timeline's row selects on the way down: held back until the button comes up
                e.stopPropagation();
            }
        });
        title.addEventListener(UIEvents.MOUSE_UP, e -> {
            if (e.button == 0 && pressed[0]) {
                pressed[0] = false;
                select.run();
            }
        });
        // heard for every part of the title the pointer leaves: a drag only once it has left the whole title
        title.addEventListener(
                UIEvents.MOUSE_LEAVE,
                e -> {
                    if (pressed[0] && !title.isSelfOrChildHover()) {
                        pressed[0] = false;
                        if (title.isMouseDown(0)) {
                            title.startDrag(new SequenceSlotDrag(id), TextTexture.raw(name.get()));
                        }
                    }
                },
                true);
    }

    /** Whether {@code target} is a button, or inside one, under {@code title}. */
    private static boolean onButton(@Nullable UIElement target, UIElement title) {
        for (UIElement at = target; at != null && at != title; at = at.getParent()) {
            if (at instanceof Button) {
                return true;
            }
        }
        return false;
    }

    /** The object being dragged, when it is one of a sequence's. */
    @Nullable
    static UUID idOf(@Nullable Object dragging) {
        return dragging instanceof SequenceSlotDrag drag ? drag.id : null;
    }

    /**
     * Makes {@code row} take an object's title dropped on it: lit while one it {@code accepts} is over it, and that one
     * handed to {@code dropped}.
     */
    static void into(UIElement row, SequenceDocument document, Predicate<Slot> accepts, Consumer<Slot> dropped) {
        row.addEventListener(UIEvents.DRAG_PERFORM, e -> {
            Slot to = slotOf(e.dragHandler == null ? null : e.dragHandler.getDraggingObject(), document);
            if (to != null && accepts.test(to) && row.isActiveInHierarchy()) {
                dropped.accept(to);
            }
            row.style(style -> style.overlayTexture(IGuiTexture.EMPTY));
        });
        row.addEventListener(
                UIEvents.DRAG_ENTER,
                e -> {
                    Slot over = slotOf(e.dragHandler == null ? null : e.dragHandler.getDraggingObject(), document);
                    if (over != null && accepts.test(over)) {
                        row.style(style -> style.overlayTexture(ColorPattern.T_BLUE.rectTexture()));
                    }
                },
                true);
        row.addEventListener(
                UIEvents.DRAG_LEAVE, e -> row.style(style -> style.overlayTexture(IGuiTexture.EMPTY)), true);
    }

    @Nullable
    private static Slot slotOf(@Nullable Object dragging, SequenceDocument document) {
        UUID id = idOf(dragging);
        return id == null ? null : document.slot(id);
    }
}
