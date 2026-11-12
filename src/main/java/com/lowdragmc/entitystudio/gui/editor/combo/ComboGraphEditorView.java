package com.lowdragmc.entitystudio.gui.editor.combo;

import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ComboGraphResource;
import com.lowdragmc.entitystudio.runtime.asset.ComboGraphCodec;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A combo graph's own tab</b> (doc 57 §11.6): the graph on a canvas ({@link ComboGraphCanvas} — moves as boxes, the
 * ways from one to the next as arrows, the entry's from the Entry pill), the selected move or way in the Details pane
 * beside it ({@link ComboGraphDetails}), and this project's document bar above — Save, whether it is saved, and for a
 * read-only graph <i>Create Editable Copy</i>.
 *
 * <p>Edits are the tab's until Save — a detached copy, as every asset tab here has — and each one is a step of the
 * editor's undo history: the graph as it was and as it is, written out ({@link #commit}), so an undo puts the whole graph
 * back however the edit was made. Closing with some unsaved asks first.
 */
public class ComboGraphEditorView extends View {

    private static final String VIEW_NAME = "es.combo_graph_editor";

    /** ⚠️ A detached copy, replaced whole by an undo: everything here reads it through {@link #graph()}. */
    private ComboGraph working;

    private final boolean writable;
    private final Predicate<ComboGraph> onSave;
    private final Runnable onCreateCopy;
    public final ComboGraphCanvas canvas;
    private final Inspector inspector = new Inspector();
    /** Our own panes, so nothing from the surrounding editor can be docked in here and destroyed with it. */
    private final Set<View> panes = new HashSet<>();

    /** The graph as the last edit left it — the "before" of the next one. */
    private CompoundTag last;
    /** The graph as the library has it — dirty is the two differing, so an undo back to it is clean again. */
    private CompoundTag saved;

    private boolean dirty;

    @Nullable
    private IResourcePath assetPath;

    public ComboGraphEditorView(
            ComboGraph working, boolean writable, Predicate<ComboGraph> onSave, Runnable onCreateCopy) {
        super(VIEW_NAME, ComboGraphResource.INSTANCE.getIcon());
        this.working = working;
        this.writable = writable;
        this.onSave = onSave;
        this.onCreateCopy = onCreateCopy;
        this.last = ComboGraphCodec.write(working);
        this.saved = last;
        setDynamicName(this::tabName);
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        addChild(buildToolbar());

        canvas = new ComboGraphCanvas(this);
        canvas.setId("es_combo_canvas");
        inspector.setId("es_combo_details");
        inspector.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        rootWindow.setViewFilter(panes::contains);
        rootWindow.layout(l -> l.widthPercent(100).flex(1));
        var columns = rootWindow
                .splitStyle(style -> style.percentage(70).minPercentage(30).maxPercentage(90))
                .splitNew(YogaEdge.LEFT);
        dock(
                columns.getFirst().setImmortal(true),
                pane("es.combo.canvas.title", ComboGraphResource.INSTANCE.getIcon(), canvas));
        dock(columns.getSecond().setImmortal(true), pane("es.combo.details.title", Icons.SETTINGS, inspector));
        addChild(rootWindow);
        // a drop no inner window claims keeps bubbling, and the editor's own centre window would take one of our panes
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view && panes.contains(view)) {
                e.stopPropagation();
            }
        });
        canvas.load();
    }

    private static View pane(String name, IGuiTexture icon, UIElement content) {
        View view = new View(name, icon);
        view.addChild(content);
        return view;
    }

    private void dock(SplittableWindow window, View view) {
        ViewContainer container = window.getViewContainer();
        if (container != null) {
            container.addView(view);
            panes.add(view);
            DocumentPanes.confine(view);
        }
    }

    // ---- the graph ----

    /** The graph the tab edits — a different object after an undo. */
    public ComboGraph graph() {
        return working;
    }

    public boolean writable() {
        return writable;
    }

    /** {@link #commit(String, Object)} for a gesture on the canvas — each its own step. */
    public void commit(String nameKey) {
        commit(nameKey, null);
    }

    /**
     * <b>An edit was made</b> — one step of the editor's undo history, named {@code nameKey}: the graph as the last edit
     * left it and as it is now. Nothing when nothing changed, so an edit that is asked to say so twice records once.
     *
     * @param source what made it — a Details row: its run of changes is one step (the history merges a step with the one
     *               before it from the same source), so typing a number or browsing a picker is not a step a key
     */
    public void commit(String nameKey, @Nullable Object source) {
        if (!writable) {
            return;
        }
        CompoundTag before = last;
        CompoundTag after = ComboGraphCodec.write(working);
        if (before.equals(after)) {
            return;
        }
        moveTo(after);
        Editor editor = getEditor();
        if (editor != null) {
            // execute = false: the change already happened, this only records how to get back
            editor.historyView.pushHistory(
                    Component.translatable(nameKey),
                    EditAction.of(() -> restore(after), () -> restore(before)),
                    source,
                    false);
        }
    }

    /** An undo or a redo: the graph read back whole, the canvas and the Details pane following it. */
    private void restore(CompoundTag state) {
        working = ComboGraphCodec.read(state);
        moveTo(state);
        canvas.refreshSelection();
    }

    /** The graph is now {@code state}: dirty while that is not what the library has. */
    private void moveTo(CompoundTag state) {
        last = state;
        dirty = !state.equals(saved);
    }

    /** Shows {@code configurable} in the Details pane — none clears it; a read-only graph's rows take no clicks. */
    void inspect(@Nullable IConfigurable configurable) {
        inspector.clear();
        if (configurable == null) {
            return;
        }
        var rows = inspector.inspect(configurable, null, () -> {});
        if (!writable && rows != null) {
            refuseClicks(rows);
        }
    }

    /**
     * Switches an element and everything under it out of hit testing — recursive, as {@code InputAssetEditorView}'s is:
     * hit testing descends into children before it asks whether the element itself may be hit.
     */
    private static void refuseClicks(UIElement element) {
        element.setAllowHitTest(false);
        for (UIElement child : element.getChildren()) {
            refuseClicks(child);
        }
    }

    /** What the Details pane shows now — what a test reads. */
    @Nullable
    public IConfigurable inspected() {
        return inspector.getInspectedConfigurable();
    }

    // ---- the document bar ----

    private UIElement buildToolbar() {
        UIElement row = new UIElement();
        row.addClass("es-combo-toolbar");
        row.layout(layout -> {
            layout.widthPercent(100);
            layout.height(18);
            layout.flexDirection(FlexDirection.ROW);
            layout.alignItems(AlignItems.CENTER);
            layout.gapAll(3);
            layout.paddingHorizontal(3);
        });
        Button save = new Button();
        save.setText("es.input.save").setOnClick(e -> save()).setId("es_combo_save");
        save.style(style ->
                style.tooltips(Component.translatable(writable ? "es.input.save.tips" : "es.input.save.read_only")));
        row.addEventListener(UIEvents.TICK, e -> save.setActive(writable && isDirty()));
        Label status = new Label();
        status.setId("es_combo_status");
        status.bindDataSource(SupplierDataSource.of(() -> Component.translatable(
                writable
                        ? (isDirty() ? "es.input.status.unsaved" : "es.input.status.saved")
                        : "es.input.status.read_only")));
        status.textStyle(style -> style.textColor(writable ? ColorPattern.LIGHT_GRAY.color : ColorPattern.YELLOW.color)
                .textAlignVertical(Vertical.CENTER));
        status.layout(layout -> layout.flex(1).heightPercent(100));
        row.addChild(save);
        if (!writable) {
            Button copy = new Button();
            copy.setText("es.input.make_copy")
                    .setOnClick(e -> onCreateCopy.run())
                    .setId("es_combo_make_copy");
            copy.style(style -> style.tooltips(Component.translatable("es.input.make_copy.tips")));
            row.addChild(copy);
        }
        row.addChild(status);
        return row;
    }

    // ---- the document ----

    public boolean isDirty() {
        return dirty;
    }

    /** The library path it was opened from; the tab's title. */
    public void setAssetPath(@Nullable IResourcePath assetPath) {
        this.assetPath = assetPath;
    }

    private Component tabName() {
        String name =
                assetPath == null ? Component.translatable(VIEW_NAME).getString() : AssetLookup.displayName(assetPath);
        return Component.literal(writable && isDirty() ? name + " *" : name);
    }

    /** Puts the copy into the library; false — and a notice — when that did not happen. No-op for a read-only graph. */
    public boolean save() {
        if (!writable) {
            return false;
        }
        if (!onSave.test(working)) {
            Editor editor = getEditor();
            if (editor != null) {
                Dialog.showNotification("es.input.save.failed", "es.input.save.write_error", null)
                        .show(editor);
            }
            return false;
        }
        saved = last;
        dirty = false;
        return true;
    }

    /** Unsaved edits are the author's to keep — the prompt every document editor here shows. */
    @Override
    protected void onClose() {
        if (!isDirty()) {
            removeSelf();
            return;
        }
        Dialog.showCancelableCheck(
                        "Dialog.notify",
                        "view.save_before_close.info",
                        shouldSave -> {
                            if (shouldSave && !save()) {
                                return;
                            }
                            removeSelf();
                        },
                        () -> {})
                .show(this);
    }
}
