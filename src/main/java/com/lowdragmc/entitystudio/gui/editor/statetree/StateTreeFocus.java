package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A row of a panel brought into view</b> — Unreal's {@code ScrollPropertyIntoView} and {@code HighlightProperty}
 * ({@code StateTreeEditorMode.cpp:546-584}): the categories and groups around it opened, scrolled to once laid out again, its
 * line lit for a second. A request waits while its panel is about to be made again (a new selection) and tries for a few
 * ticks — a row just opened is laid out a tick or two later.
 */
final class StateTreeFocus {

    private static final long HIGHLIGHT_MS = 1000;
    private static final int HIGHLIGHT = 0x60FFC800;
    private static final int TRIES = 20;

    private final Inspector inspector;

    @Nullable
    private Function<UIElement, UIElement> pending;

    private int tries;

    @Nullable
    private UIElement lit;

    private long litUntil;

    StateTreeFocus(Inspector inspector) {
        this.inspector = inspector;
    }

    /** {@code target} finds what to bring into view in the panel's rows, null while it is not there (yet). */
    void request(Function<UIElement, @Nullable UIElement> target) {
        pending = target;
        tries = 0;
    }

    /** Puts out the lit line. */
    void clearLight() {
        if (lit != null) {
            lit.style(style -> style.overlayTexture(IGuiTexture.EMPTY));
            lit.removeClass(LIT);
            lit = null;
        }
    }

    /** The lit line's class too, so what is lit can be told. */
    static final String LIT = "es-st-lit";

    /** A tick of the panel: {@code waiting} while it is about to be made again. */
    void tick(boolean waiting) {
        if (lit != null && System.currentTimeMillis() >= litUntil) {
            clearLight();
        }
        if (pending == null || waiting) {
            return;
        }
        UIElement target = pending.apply(inspector);
        if (target == null) {
            if (++tries > TRIES) {
                pending = null;
            }
            return;
        }
        // opened first — the folders it is in and itself — then scrolled to once laid out again
        boolean opened = false;
        for (UIElement at = target; at != null && at != inspector; at = at.getParent()) {
            if (at instanceof ConfiguratorGroup folder && folder.isCollapse() && folder.isCanCollapse()) {
                folder.setCollapse(false);
                opened = true;
            }
        }
        if (opened || target.getSizeHeight() <= 0) {
            return;
        }
        UIElement line = target instanceof Configurator row ? row.lineContainer : target;
        if (lit != line) {
            clearLight();
            lit = line;
            litUntil = System.currentTimeMillis() + HIGHLIGHT_MS;
            line.style(style -> style.overlayTexture(new ColorRectTexture(HIGHLIGHT)));
            line.addClass(LIT);
        }
        if (StateTreeScrolling.inView(inspector.scrollerView, line) || ++tries > TRIES) {
            pending = null;
            return;
        }
        StateTreeScrolling.intoView(inspector.scrollerView, line);
    }

    /**
     * The row of the property {@code path} names: its binding row (a row that can be bound carries the binding button),
     * else the nearest property above it with one ({@code Arr[2]} then {@code Arr}, {@code a.b} then {@code a}), else the
     * element {@code fallbackId} names — a node's group, a transition's, a parameter's row, a category.
     */
    @Nullable
    static UIElement rowFor(UIElement root, PropertyBindingPath path, @Nullable String fallbackId) {
        PropertyBindingPath at = path;
        while (!at.isEmpty()) {
            UIElement button = find(root, "es_st_bind_" + StateTreeBindingPicker.Entry.key(at));
            if (button != null
                    && button.getParent() != null
                    && button.getParent().getParent() != null) {
                return button.getParent().getParent();
            }
            List<PropertyBindingPath.Segment> segments = new ArrayList<>(at.segments());
            PropertyBindingPath.Segment last = segments.getLast();
            if (last.arrayIndex() >= 0) {
                segments.set(segments.size() - 1, new PropertyBindingPath.Segment(last.name(), -1));
            } else {
                segments.removeLast();
            }
            at = at.withSegments(segments);
        }
        return fallbackId == null ? null : find(root, fallbackId);
    }

    /** The element with this id under {@code root}, or null. */
    @Nullable
    static UIElement find(UIElement root, String id) {
        if (id.equals(root.getId())) {
            return root;
        }
        for (UIElement child : root.getChildren()) {
            UIElement found = find(child, id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
