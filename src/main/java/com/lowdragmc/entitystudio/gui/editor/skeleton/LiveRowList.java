package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * A list of rows that keeps itself in step with the document, because the pane around it deliberately does not:
 * {@link SkeletonDetailsPanel} defers its rebuild while a field has the keyboard (a rebuild would destroy the field
 * being typed into), so a list refreshed only by that rebuild stopped following the document while the author typed
 * (a new entry or a renamed profile did not show until the selection changed).
 *
 * <p>Rebuilding these rows is safe at any moment because a row holds no editable state: a name, a number, buttons.
 * Rebuilds when {@code signature} changes, one string comparison per tick.
 */
public class LiveRowList extends UIElement {

    private final Supplier<String> signature;
    private final Consumer<LiveRowList> build;
    /**
     * What the rows were last built from; {@code null} until the first build. Null rather than a "nothing equals this"
     * sentinel string: that wants to be a raw NUL character, which compiles fine and makes the file binary to git (this
     * package has done it four times).
     */
    @Nullable
    private String built;

    public LiveRowList(Supplier<String> signature, Consumer<LiveRowList> build) {
        this.signature = signature;
        this.build = build;
        addClass("es-skeleton-list");
        layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN));
        addEventListener(UIEvents.TICK, e -> refresh());
        refresh();
    }

    public void refresh() {
        String now = signature.get();
        if (now.equals(built)) {
            return; // equals(null) is false, so the first call always builds
        }
        built = now;
        clearAllChildren();
        build.accept(this);
    }
}
