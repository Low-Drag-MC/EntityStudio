package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A list of rows that keeps <b>itself</b> in step with the document.
 *
 * <p>⚠️ It exists because the pane around it deliberately does not. A details pane rebuilt on every
 * document change destroys the field being typed into, so {@link SkeletonDetailsPanel} defers its
 * own rebuild while a field has the keyboard — and a list that could only be refreshed by that
 * rebuild therefore <b>stopped following the document while an author was typing</b>. Setting a
 * value on a bone with no entry created one and the entry list did not show it until the selection
 * was changed; renaming a profile left the old name in the profile list.
 *
 * <p>Rebuilding these rows is safe at any moment because <b>a row holds no editable state</b> — a
 * name, a number, and buttons. That is the same rule from the other direction: the pane cannot
 * rebuild freely because it owns fields, and this can because it does not.
 *
 * <p>Rebuilds when {@code signature} changes, which is one string comparison per tick.
 */
public class LiveRowList extends UIElement {

    private final Supplier<String> signature;
    private final Consumer<LiveRowList> build;
    /**
     * What the rows were last built from; {@code null} until the first build.
     *
     * <p>⚠️ <b>null, not a magic string.</b> A "no value can equal this" sentinel wants to be a
     * raw NUL, which compiles and runs perfectly and makes the whole file <b>binary to git</b> —
     * a trap this package has walked into four times. {@code null} cannot be typed wrong.
     */
    @org.jetbrains.annotations.Nullable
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
            return;   // equals(null) is false, so the first call always builds
        }
        built = now;
        clearAllChildren();
        build.accept(this);
    }

    /** What the rows were last built from — a test hook; see the class comment. */
    public String builtSignatureForTest() {
        return built;
    }
}
