package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.HDRColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.IGuiTextureConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.IRendererConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ValueConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ColorSelector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.SearchComponent;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Slider;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Switch;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextArea;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import java.util.function.Predicate;

/**
 * Configurator rows made read only: what would change the value is refused, what only shows it or goes to it still
 * works — a group opens and closes, a list's item is picked, a tag's hover says what it is, Show in Assets goes there.
 *
 * <p>LDLib2's own switch, {@code setActive(false)}, set on the widgets that write and on nothing around them: a widget
 * that sets a value asks {@code isActiveInHierarchy}, a group's fold does not. Not on a whole row or panel: LDLib2
 * ticks no inactive element, and a tag's description, a reference's Show in Assets and a curve's framing are all kept
 * up from a tick.
 *
 * <p>What it replaced, hit testing switched off over the whole tree, refused every fold along with the edits: a built-in
 * opened as a column of closed groups nothing could open.
 */
public final class ReadOnlyRows {

    /** A style class for a part that changes nothing in the asset, left live: a chain preset's test rope. */
    public static final String LIVE = "es-live-when-read-only";

    /** A row that knows which of its parts write: the walk leaves what is under it to the row. */
    public interface Row {
        void readOnly();
    }

    private ReadOnlyRows() {}

    /**
     * @param rows what an Inspector built; its writes go nowhere after this — the last line, for a write a refused
     *     widget still makes (an LDLib2 number field still takes a drag while inactive)
     */
    public static void apply(Configurator rows) {
        rows.setWriteExecutor(write -> {});
        walk(rows);
    }

    private static void walk(UIElement element) {
        if (element.hasClass(LIVE)) {
            return;
        }
        if (element instanceof Configurator configurator) {
            // its menu keeps Copy
            configurator.setPastable((Predicate<Class<?>>) null, null);
        }
        if (element instanceof ValueConfigurator<?> value) {
            value.setCanDropPredicate(object -> false);
        }
        if (element instanceof ArrayConfiguratorGroup<?> list) {
            list.setCanAdd(false).setCanRemove(false).setCanReorder(false);
        }
        if (element instanceof Row row) {
            row.readOnly();
            return;
        }
        if (writes(element)) {
            element.setActive(false);
            return;
        }
        for (UIElement child : element.getChildren()) {
            walk(child);
        }
    }

    /**
     * A button is taken to write: one that only goes somewhere belongs to a {@link Row} that says so. The colour, texture
     * and renderer rows open their pickers from the row itself, each asking its own {@code isActiveInHierarchy}.
     */
    private static boolean writes(UIElement element) {
        return element instanceof TextField
                || element instanceof TextArea
                || element instanceof Selector<?>
                || element instanceof SearchComponent<?>
                || element instanceof Switch
                || element instanceof Toggle
                || element instanceof Slider
                || element instanceof ColorSelector
                || element instanceof Button
                || element instanceof ColorConfigurator
                || element instanceof HDRColorConfigurator
                || element instanceof IGuiTextureConfigurator
                || element instanceof IRendererConfigurator;
    }
}
