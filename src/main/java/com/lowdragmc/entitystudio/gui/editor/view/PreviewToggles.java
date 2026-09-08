package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A switch for a preview viewport's own top bar — what the scene editor already holds the projection
 * selector in, rather than a second strip of our own above it.
 *
 * <p>⚠️ <b>Read back every tick.</b> A toggle that only ever writes shows its own last click rather
 * than the value, so a second control over the same setting — a row in Basic Settings, an undo —
 * leaves the two disagreeing. That is a bug this project has already had twice.
 */
public final class PreviewToggles {

    private PreviewToggles() {
    }

    /**
     * @param id      element id, so a UI test can press the real switch
     * @param nameKey the label's lang key; its {@code .tips} is the tooltip
     */
    public static UIElement toggle(String id, String nameKey, BooleanSupplier on, Consumer<Boolean> set) {
        Toggle toggle = new Toggle();
        toggle.setText(nameKey).setOn(on.getAsBoolean(), false)
                .setOnToggleChanged(set::accept)
                .setId(id)
                .layout(l -> l.height(14));
        toggle.addEventListener(UIEvents.TICK, e -> toggle.setOn(on.getAsBoolean(), false));
        toggle.style(style -> style.tooltips(Component.translatable(nameKey + ".tips")));
        return toggle;
    }
}
