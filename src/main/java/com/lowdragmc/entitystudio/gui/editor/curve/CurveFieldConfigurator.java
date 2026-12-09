package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.gui.editor.configurator.ReadOnlyRows;
import com.lowdragmc.entitystudio.gui.editor.configurator.StepwiseEdits;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.CurveResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourcePages;
import com.lowdragmc.entitystudio.runtime.curve.CurveFloat;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinPath;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.EditorHost;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEventDispatcher;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.io.File;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A curve field's row (doc 53) — what every {@link RichCurve} shows in Details: the curve held right here, edited in
 * place in the row's plot ({@link InlineCurveEditor}, Unreal's legacy curve editor), and Photon's curve library for the rest
 * ({@code CurveConfigurator}):
 * <ul>
 *   <li>Load: a menu of the library's curves — the built-in presets, then the saved ones — each beside its shape; one picked
 *       is copied in;</li>
 *   <li>Save: the curve saved into the library as a new curve;</li>
 *   <li>Curve Editor, or a double-click on the plot: the curve asset editor's panel ({@link CurveEditorPanel}) over this same
 *       curve, in a window of its own;</li>
 *   <li>a library curve dragged from the Resources panel onto the row is copied in.</li>
 * </ul>
 * Nothing is linked: a curve copied in stays as it is when the library's changes, and the field needs no library curve to
 * exist (the user's ruling, doc 53 §2). Each gesture in the plot or the window, each load or drop, is one undo step.
 *
 * <p>Laid out below the name, the whole row wide, rather than in the value column beside it as in Unreal: a plot in this panel's
 * value slot is too narrow to drag in, and a fixed-size one overflows it.
 */
public class CurveFieldConfigurator extends Configurator implements StepwiseEdits, ReadOnlyRows.Row {

    /** Unreal's {@code DEFAULT_WINDOW_SIZE}, the pop-out's. */
    private static final float WINDOW_WIDTH = 800;

    private static final float WINDOW_HEIGHT = 500;

    /** One gesture of this row's editors: its changes are one undo step. */
    private record EditStep(CurveFieldConfigurator row, int gesture) {}

    /** Counts the gestures of the row's editors — the plot, the window, a load or a drop. */
    private int gesture;

    private final Supplier<RichCurve> getter;
    private final Consumer<RichCurve> setter;
    private final String displayName;
    public final InlineCurveEditor curveEditor;
    public final Button loadButton = new Button();
    public final Button saveButton = new Button();
    public final Button editorButton = new Button();

    @Nullable
    private Dialog window;

    private boolean droppable;

    /** See {@link #readOnly()}. */
    private boolean readOnly;

    public CurveFieldConfigurator(String name, Supplier<RichCurve> getter, Consumer<RichCurve> setter) {
        super(name);
        this.getter = getter;
        this.setter = setter;
        this.displayName = Component.translatable(name).getString();

        iconButton(loadButton, "es_curve_field_load", Icons.IMPORT, "es.curve.load.tips", this::openLoadMenu);
        iconButton(saveButton, "es_curve_field_save", Icons.SAVE, "es.curve.save.tips", e -> saveToLibrary());
        iconButton(
                editorButton,
                "es_curve_field_open",
                Icons.WINDOW_MAXIMIZE,
                "es.curve.open_editor.tips",
                e -> openEditorWindow(e.x, e.y));
        UIElement buttons = new UIElement();
        buttons.layout(layout -> layout.flexDirection(FlexDirection.ROW).gapAll(2));
        buttons.addChildren(loadButton, saveButton, editorButton);
        inlineContainer.addChild(buttons);

        // Unreal's ViewMinInput / ViewMaxInput 0 → 5, HideUI false; its desired 300 × 150 kept as a shape —
        // half as tall as wide, at most 150 — and not its min width 200: a transition's Inspector is narrower
        // than that, and a plot wider than its panel hid its own right end, a blend's last key
        curveEditor = new InlineCurveEditor(owner(), 0.0f, 5.0f, false, null, null);
        curveEditor.setId("es_curve_field_editor");
        curveEditor.layout(layout -> layout.widthPercent(100).aspectRatio(2f).maxHeight(150));
        curveEditor.addEventListener(UIEvents.DOUBLE_CLICK, this::onCurveDoubleClick);
        addChild(curveEditor);
        addChild(curveEditor.keyFields);

        // from the row's tick: LDLib2 ticks no element that is not active, so a button could not turn itself back on
        addEventListener(UIEvents.TICK, e -> {
            loadButton.setActive(canEdit());
            saveButton.setActive(held() != null && isActiveInHierarchy());
            editorButton.setActive(held() != null && isActiveInHierarchy());
        });
        addEventListener(UIEvents.REMOVED, e -> {
            // a typing under way in the plot ends as it stands: LDLib2 takes the keyboard from nothing it removes
            curveEditor.endTyping();
            closeWindow();
        });
        // capturing: LDLib2 sends a drag's enter and leave to the hovered element alone, with no bubbling — a listener
        // on the row itself would hear only its few pixels of padding, never the plot or the name
        addEventListener(UIEvents.DRAG_ENTER, this::onDragEnter, true);
        addEventListener(
                UIEvents.DRAG_LEAVE,
                e -> {
                    if (e.relatedTarget != this && !isAncestorOf(e.relatedTarget)) {
                        showDroppable(false);
                    }
                },
                true);
        addEventListener(UIEvents.DRAG_PERFORM, this::onDragPerform);
    }

    private static void iconButton(
            Button button, String id, IGuiTexture icon, String tipsKey, Consumer<UIEvent> onClick) {
        button.setId(id);
        button.noText().buttonStyle(style -> {
            style.baseTexture(icon);
            style.hoverTexture(icon.copy().setColor(ColorPattern.LIGHT_GRAY.color));
            style.pressedTexture(icon.copy().setColor(ColorPattern.LIGHT_GRAY.color));
        });
        button.layout(layout -> layout.width(12).height(12));
        button.style(style -> style.tooltips(Component.translatable(tipsKey)));
        button.setOnClick(onClick::accept);
    }

    @Nullable
    private RichCurve held() {
        return getter.get();
    }

    private boolean canEdit() {
        return !readOnly && held() != null && isActiveInHierarchy();
    }

    /**
     * The plot takes no edit, nor Load nor a drop; it still pans and zooms, and Save and the Curve Editor still go out of
     * it. Not by switching the row off: its plot frames the curve from a tick, and an inactive row is not ticked.
     */
    @Override
    public void readOnly() {
        readOnly = true;
    }

    /** What the plot edits: this field's curve, looked up afresh each time it is drawn or edited. */
    private InlineCurveEditor.Owner owner() {
        return new InlineCurveEditor.Owner() {
            @Nullable
            @Override
            public RichCurve curve() {
                return held();
            }

            @Override
            public String curveName() {
                return displayName;
            }

            @Override
            public boolean canEdit() {
                return CurveFieldConfigurator.this.canEdit();
            }

            @Override
            public void curveChanged() {
                written();
            }

            @Override
            public void gestureStarted() {
                gesture++;
            }
        };
    }

    /** Each press, key, menu entry, value typed, load or drop is its own step, as each is a transaction in Unreal. */
    @Override
    public Object editStep() {
        return new EditStep(this, gesture);
    }

    /** The value written back and the change heard — Unreal's {@code NotifyPostChange}. */
    private void written() {
        RichCurve held = held();
        if (held != null) {
            setter.accept(held);
        }
        notifyChanges();
    }

    /** {@code source} copied in — keys, default value, extrapolation — as one step; the library's curve stays as it was. */
    public void copyIn(RichCurve source) {
        RichCurve held = held();
        if (held == null || !canEdit()) {
            return;
        }
        gesture++;
        held.set(source);
        written();
    }

    // ------------------------------------------------------------------------------------------------------------ load

    /** The library's curves under the Load button: the presets in their own menu, then the saved curves. */
    private void openLoadMenu(UIEvent event) {
        List<ResourceInstance.ResourceEntry<CurveFloat>> entries =
                AssetLookup.listResourceEntries(CurveResource.INSTANCE);
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.branch(Icons.CURVE, Component.translatable("es.curve.presets"), presets -> {
            for (ResourceInstance.ResourceEntry<CurveFloat> entry : entries) {
                if (entry.path() instanceof BuiltinPath) {
                    loadEntry(presets, entry);
                }
            }
        });
        menu.crossLine();
        boolean any = false;
        for (ResourceInstance.ResourceEntry<CurveFloat> entry : entries) {
            if (!(entry.path() instanceof BuiltinPath)) {
                any |= loadEntry(menu, entry);
            }
        }
        if (!any) {
            menu.disabledLeaf(Component.translatable("es.curve.library_empty"));
        }
        CurveEditorPanel.openMenuUnder(loadButton, menu, "es_curve_field_menu");
    }

    /** One library curve as a menu entry — its shape and the name the Resources panel gives it; false for none to read. */
    private boolean loadEntry(TreeBuilder.Menu menu, ResourceInstance.ResourceEntry<CurveFloat> entry) {
        CurveFloat curve = entry.getResource();
        if (curve == null) {
            return false;
        }
        RichCurve shape = curve.floatCurve;
        menu.leaf(new CurveThumbnail(() -> shape), Component.literal(entry.getResourceName()), () -> copyIn(shape));
        return true;
    }

    // ------------------------------------------------------------------------------------------------------------ drop

    private void onDragEnter(UIEvent event) {
        if (event.dragHandler != null && event.dragHandler.draggingObject instanceof CurveFloat && canEdit()) {
            showDroppable(true);
        }
    }

    /** A library curve dropped on the row — the Resources panel drags the asset itself: copied in. */
    private void onDragPerform(UIEvent event) {
        showDroppable(false);
        if (event.dragHandler != null && event.dragHandler.draggingObject instanceof CurveFloat dropped) {
            copyIn(dropped.floatCurve);
        }
    }

    /** The plot tinted while a library curve can be dropped on the row. */
    private void showDroppable(boolean on) {
        droppable = on;
        curveEditor.style(style -> style.overlayTexture(on ? ColorPattern.T_BLUE.rectTexture() : IGuiTexture.EMPTY));
    }

    /** Whether the plot is tinted for a drop now. */
    public boolean isDroppable() {
        return droppable;
    }

    // ------------------------------------------------------------------------------------------------------------ save

    /**
     * The curve saved into the library: where asked (the curve library's folder and the field's name to begin with, a name
     * already taken refused), a new library curve of a copy of it written there, and the pages listing the folder told. The
     * field keeps its own curve — nothing links them.
     */
    public void saveToLibrary() {
        Editor editor = editor();
        RichCurve held = held();
        if (editor == null || held == null) {
            return;
        }
        String suffix = CurveResource.INSTANCE.getFileExtension();
        FileResourceProvider<CurveFloat> library = ResourceFolders.library(CurveResource.INSTANCE);
        File first = new File(
                library != null ? library.resourceLocation : ResourceFolders.root(), displayName.replace(' ', '_'));
        Dialog.showFileDialog(
                        "es.curve.save.title",
                        LDLib2.getAssetsDir(),
                        false,
                        first,
                        Dialog.suffixFilter(suffix),
                        picked -> {
                            if (picked == null || picked.isDirectory()) {
                                return;
                            }
                            File file = picked.getName().endsWith(suffix)
                                    ? picked
                                    : new File(picked.getParentFile(), picked.getName() + suffix);
                            if (AssetFiles.exists(file)) {
                                Dialog.showNotification("es.curve.save.title", "es.curve.save.taken", null)
                                        .show(editor);
                                return;
                            }
                            var listed = ResourceFolders.find(CurveResource.INSTANCE, file.getParentFile());
                            if (listed != null) {
                                writeLibraryCurve(editor, listed, file, held);
                                return;
                            }
                            // a folder no page lists: what is saved there would not show in the library, so it
                            // is listed or nothing is written — asked first, as a new state tree node is
                            Dialog.showCheckBox("es.curve.save.title", "es.curve.save.list_folder", list -> {
                                        if (list) {
                                            writeLibraryCurve(
                                                    editor,
                                                    ResourceFolders.at(CurveResource.INSTANCE, file.getParentFile()),
                                                    file,
                                                    held);
                                        }
                                    })
                                    .show(editor);
                        })
                .show(editor);
    }

    private void writeLibraryCurve(
            Editor editor, FileResourceProvider<CurveFloat> provider, File file, RichCurve held) {
        CurveFloat asset = new CurveFloat();
        asset.floatCurve.set(held);
        IResourcePath path = new FilePath(file);
        if (!provider.addResource(path, asset)) {
            Dialog.showNotification("es.curve.save.title", "es.curve.save.write_error", null)
                    .show(editor);
            return;
        }
        ResourcePages.refresh(editor, CurveResource.INSTANCE, provider);
        AssetLookup.invalidate();
    }

    // ------------------------------------------------------------------------------------------------------------
    // window

    /** A double-click on the plot, not on its Fit buttons or key fields (they take one as two presses, as Unreal's do). */
    private void onCurveDoubleClick(UIEvent event) {
        if (event.button != 0 || curveEditor.isOverlayEvent(event)) {
            return;
        }
        event.stopPropagation();
        openEditorWindow(event.x, event.y);
    }

    /**
     * The curve asset editor's panel over this field's curve, in a window near the mouse — "{field} - Curve Editor", 800 × 500,
     * one per row, (re)opened. Its gestures are this row's undo steps. It goes with the row: a Details panel built again (an
     * undo does that) closes it, as Unreal's pop-out goes with its customization ({@code FCurveStructCustomization}).
     */
    public void openEditorWindow(float x, float y) {
        closeWindow();
        RichCurve held = held();
        var mui = getModularUI();
        if (held == null || mui == null) {
            return;
        }
        CurveEditorPanel panel = new CurveEditorPanel(held, new CurveEditor.Host() {
            /** The curve as it was when the change began: a change that leaves it so is no step. */
            @Nullable
            private RichCurve before;

            @Override
            public String curveName() {
                return displayName;
            }

            @Override
            public boolean canEdit() {
                return CurveFieldConfigurator.this.canEdit();
            }

            @Override
            public void beginChange() {
                gesture++;
                RichCurve now = held();
                before = now == null ? null : now.copy();
            }

            @Override
            public void endChange(Component name) {
                RichCurve now = held();
                if (now == null || !now.equals(before)) {
                    written();
                }
                before = null;
            }
        });
        panel.setId("es_curve_field_panel");
        panel.layout(layout -> layout.widthPercent(100).flex(1));
        Dialog dialog = new Dialog();
        dialog.setId("es_curve_field_window");
        dialog.setTitle(
                Component.translatable("es.curve.editor_window", displayName).getString());
        CurveEditorPanel.addCloseButton(dialog, dialog::close).setId("es_curve_field_window_close");
        dialog.setAutoClose(false);
        dialog.allowInteraction();
        dialog.windowMode(x, y, WINDOW_WIDTH, WINDOW_HEIGHT);
        dialog.setClickOutsideClose(false);
        dialog.addContent(panel);
        // inside the editor, not over the whole screen, so that its commands (Ctrl+Z) reach the editor at all;
        // and a key the panel does not take goes on from this row, as if pressed in it — the view the row is in
        // hears it first, so Ctrl+S saves that view's document (the tree) and not the editor's project
        dialog.addEventListener(UIEvents.KEY_DOWN, e -> {
            UIEvent forwarded = UIEvent.create(UIEvents.KEY_DOWN);
            forwarded.keyCode = e.keyCode;
            forwarded.scanCode = e.scanCode;
            forwarded.modifiers = e.modifiers;
            forwarded.target = this;
            UIEventDispatcher.dispatchEvent(forwarded);
            e.stopPropagation();
        });
        Editor editor = editor();
        if (editor != null) {
            dialog.show(editor);
        } else {
            dialog.show(mui);
        }
        window = dialog;
    }

    private void closeWindow() {
        if (window != null) {
            window.close();
            window = null;
        }
    }

    /** The editor this row is shown in — the nearest host up the tree — or null. */
    @Nullable
    private Editor editor() {
        for (UIElement element = getParent(); element != null; element = element.getParent()) {
            if (element instanceof EditorHost host) {
                return host.getHostedEditor();
            }
        }
        return null;
    }
}
