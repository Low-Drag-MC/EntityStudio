package com.lowdragmc.entitystudio.client.debug.builtin;

import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.debugger.UIDebugger;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A HUD's or a World UI's section: LDLib2's UI debugger on the interface this machine built for the component — its
 * element tree, and the properties, computed style and box of the element picked in it. Hovering a row outlines that
 * element where the interface is drawn, on the screen or on the World UI's picture. Like LDLib2's own it edits, which
 * debuggers otherwise do not: what changes is this machine's interface, nothing of the game's.
 *
 * <p>The debugger is the interface's own ({@code ModularUI.acquireDebugger}), the one that draws the outlines into the
 * interface's frame, so there is one per interface: a second tab on the same component takes it when it comes into
 * sight, and the first says where it went. Its title bar is hidden: its window toggle would carry it off into LDLib2's
 * window or onto a screen over the game, and focus mode picks with a pointer the interface never has.
 */
final class InterfaceDebugSection implements DebugSection {

    /** The interface, or null when none is built here; never builds one. */
    private final Supplier<ModularUI> live;

    private final UIElement root = new UIElement();
    private final Label status = new Label();
    private final UIElement holder = new UIElement();

    @Nullable
    private ModularUI attached;

    @Nullable
    private UIDebugger debugger;

    private boolean shown;

    InterfaceDebugSection(Supplier<ModularUI> live) {
        this.live = live;
        root.layout(l -> l.widthPercent(100).flex(1).flexDirection(FlexDirection.COLUMN));
        status.layout(l -> l.paddingAll(2));
        status.textStyle(style -> style.textColor(DebugLine.DIM));
        status.setDisplay(false);
        holder.layout(l -> l.widthPercent(100).flex(1));
        root.addChildren(status, holder);
    }

    @Override
    public UIElement element() {
        return root;
    }

    @Override
    public boolean fills() {
        return true;
    }

    @Override
    public void onShown() {
        shown = true;
        attach(live.get());
    }

    @Override
    public void onHidden() {
        shown = false;
        detach();
    }

    /**
     * Follows the interface being built again (a re-saved template, Set Widget) or let go of; takes the debugger back
     * once the tab that took it has let go of it.
     */
    @Override
    public void update() {
        if (!shown) {
            return;
        }
        ModularUI now = live.get();
        if (now != attached || (debugger != null && debugger.getParent() == null)) {
            detach();
            attach(now);
        }
        if (attached == null) {
            say("es.debugger.ui.not_built");
        } else if (debugger != null && debugger.getParent() != holder) {
            say("es.debugger.ui.elsewhere");
        } else {
            status.setDisplay(false);
        }
    }

    @Override
    public void dispose() {
        detach();
    }

    private void attach(@Nullable ModularUI modularUI) {
        attached = modularUI;
        if (modularUI == null) {
            return;
        }
        UIDebugger taken = modularUI.acquireDebugger();
        taken.setFloating(false);
        taken.titleBar.setDisplay(false);
        holder.addChild(taken);
        debugger = taken;
    }

    /** Lets go of the debugger, and switches it off, unless another tab has taken it since. */
    private void detach() {
        UIDebugger held = debugger;
        ModularUI modularUI = attached;
        debugger = null;
        attached = null;
        if (held == null || modularUI == null || held.getParent() != holder) {
            return;
        }
        holder.removeChild(held);
        held.titleBar.setDisplay(true);
        held.setFloating(true);
        modularUI.enableDebugger(false);
    }

    private void say(String key) {
        status.setValue(Component.translatable(key));
        status.setDisplay(true);
    }
}
