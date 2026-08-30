package com.lowdragmc.entitystudio.gui.editor.blendprofile;

import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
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
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The blend profile editor — Unreal's per-bone blend profile / blend mask authoring, which it does
 * inside the Skeleton editor and this project does in a document editor of its own (see
 * {@code BlendProfileResource} for why the skeleton asset cannot hold it).
 *
 * <pre>
 * ┌──────────────┬────────────────────────────┬──────────────┐
 * │  Bone Tree   │   Preview  (3D viewport)   │   Details    │
 * │  + weight    │   bones coloured by weight │  mode, rig,  │
 * │  per row     │                            │  entry list  │
 * └──────────────┴────────────────────────────┴──────────────┘
 * </pre>
 *
 * <p>Three real {@link View}s in a {@link SplittableWindow}, like the clip and blueprint editors, so
 * every pane can be re-docked, maximised and floated without this class knowing how.
 *
 * <h2>Undo</h2>
 *
 * <p>Document <i>snapshots</i>, not inverse operations — the clip editor's contract, for the same
 * reason: one click here can add an entry, change a mode and reorder the list, and hand-written
 * inverses for that are how an undo stack comes to disagree with the document it is undoing.
 */
public class BlendProfileEditorView extends View {

    private static final String VIEW_NAME = "es.blendprofile.title";

    private final BlendProfileEditorState state;
    /** @return true when the profile reached disk — a failed save must not clear the dirty flag. */
    private final Predicate<BlendProfileDocument> onSave;
    private final Runnable onCreateCopy;

    private final BlendProfilePreviewPanel preview;
    private final BoneWeightTreePanel boneTree;
    private final BlendProfileDetailsPanel details;
    private final Button saveButton = new Button();

    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private IResourcePath assetPath;
    /** Document version at the last successful save; anything else means unsaved edits. */
    private int savedVersion;
    /** Snapshot taken at {@link #beginEdit()}; null when no edit is in progress. */
    @Nullable
    private CompoundTag pendingBefore;

    public BlendProfileEditorView(BlendProfileEditorState state,
                                  Predicate<BlendProfileDocument> onSave, Runnable onCreateCopy) {
        super(VIEW_NAME, Icons.FILE);
        this.state = state;
        this.onSave = onSave;
        this.onCreateCopy = onCreateCopy;
        this.savedVersion = state.document.version();

        this.preview = new BlendProfilePreviewPanel(state);
        this.boneTree = new BoneWeightTreePanel(state, preview);
        this.details = new BlendProfileDetailsPanel(state, preview);
        boneTree.setEditor(this::edit).setOnBonePicked(details::refresh).setEditorHost(this::getEditor);
        details.setEditor(this::edit);

        addChild(buildToolbar());

        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        // ⚠️ flex(1), not the 100% height a SplittableWindow gives itself: the toolbar row is above
        // it, so "as tall as the whole view" makes the two of them 18px taller than the space they
        // are in and the bottom falls outside the editor. Same trap the clip editor documents.
        rootWindow.layout(l -> l.heightAuto().flex(1));
        // only our own panes may dock in here, or a pane of the surrounding editor could be dropped
        // in and would then be destroyed with this document
        rootWindow.setViewFilter(panes::contains);
        var columns = rootWindow
                .splitStyle(style -> style.percentage(24).minPercentage(12).maxPercentage(50))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow treeWindow = columns.getFirst().setImmortal(true);
        var mainArea = columns.getSecond().setImmortal(true)
                .splitStyle(style -> style.percentage(68).minPercentage(30).maxPercentage(90))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow previewWindow = mainArea.getFirst().setImmortal(true);
        SplittableWindow detailsWindow = mainArea.getSecond().setImmortal(true);

        dock(treeWindow, pane("es.blendprofile.pane.bones", Icons.MODEL, boneTree));
        dock(previewWindow, pane("es.blendprofile.pane.preview", Icons.MESH, preview));
        dock(detailsWindow, pane("editor.view.inspector", Icons.SETTINGS, details));
        addChild(rootWindow);

        // belt and braces on top of the viewFilter: a drop no inner window claims keeps bubbling,
        // and the shell's centre window would happily take our pane
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view
                    && panes.contains(view)) {
                e.stopPropagation();
            }
        });

        setDynamicName(this::tabName);
        state.addListener(this::onStateChanged);
        state.addReloadListener(details::reload);
    }

    // ------------------------------------------------------------------ construction helpers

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
            DocumentPanes.confine(view);   // and tell the shell to refuse it, so it holds both ways
        }
    }

    /** Hands this document's panes — and its viewport's rig — back once the document is gone. */
    private void releasePanes() {
        // told rather than dropped: an undestroyed tree gets no onDisable and no onDestroy, and its
        // pose source never hands its bones back. See AnimPreviewPanel.dispose.
        preview.dispose();
        for (View pane : panes) {
            DocumentPanes.release(pane);
        }
    }

    private UIElement buildToolbar() {
        UIElement row = new UIElement();
        row.addClass("es-blendprofile-toolbar");
        row.layout(l -> {
            l.widthPercent(100);
            l.height(18);
            l.flexDirection(dev.vfyjxf.taffy.style.FlexDirection.ROW);
            l.alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER);
            l.gapAll(3);
            l.paddingHorizontal(3);
        });

        // ⚠️ No layout override on any button. Button's constructor already sets height 14, padding
        // 2 and adaptiveWidth on its text, so a bare Button is "14 tall, as wide as its label".
        saveButton.setText("es.blendprofile.save")
                .setOnClick(e -> saveDocument())
                .setId("es_blendprofile_save");
        saveButton.style(style -> style.tooltips(Component.translatable(
                state.writable ? "es.blendprofile.save.tips" : "es.blendprofile.save.read_only")));
        // follows the dirty flag on the ROW's tick: a saved document offering a live Save button
        // reads as "it is still dirty, my save did nothing"
        row.addEventListener(UIEvents.TICK, e -> saveButton.setActive(state.writable && isDirty()));

        Button copy = new Button();
        copy.setText("es.blendprofile.make_copy")
                .setOnClick(e -> onCreateCopy.run())
                .setId("es_blendprofile_make_copy");
        copy.style(style -> style.tooltips(Component.translatable("es.blendprofile.make_copy.tips")));

        Label status = new Label();
        status.setId("es_blendprofile_status");
        status.bindDataSource(SupplierDataSource.of(
                () -> Component.translatable(state.writable
                        ? (isDirty() ? "es.blendprofile.status.unsaved" : "es.blendprofile.status.saved")
                        : "es.blendprofile.status.read_only")));
        status.textStyle(style -> style.textColor(state.writable
                        ? ColorPattern.LIGHT_GRAY.color : ColorPattern.YELLOW.color)
                .textAlignVertical(com.lowdragmc.lowdraglib2.gui.ui.data.Vertical.CENTER));
        status.layout(l -> l.flex(1).heightPercent(100));

        row.addChildren(saveButton, copy, status);
        row.addEventListener(UIEvents.KEY_DOWN, this::onKeyDown);
        return row;
    }

    /** Ctrl+S saves, matching every other document editor here. */
    private void onKeyDown(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent event) {
        if (event.keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_S
                && net.minecraft.client.gui.screens.Screen.hasControlDown()) {
            saveDocument();
            event.stopPropagation();
        }
    }

    // ------------------------------------------------------------------ document lifecycle

    public BlendProfileEditorState state() {
        return state;
    }

    public boolean isDirty() {
        return state.document.version() != savedVersion;
    }

    /** Document version and the version at the last save — test hooks; see the dirty-flag check. */
    public int documentVersion() {
        return state.document.version();
    }

    public int savedVersion() {
        return savedVersion;
    }

    /**
     * The library path this document was opened from; also the title of its tab.
     *
     * <p>⚠️ Taking the file's name into the document bumps its version, and renaming a file is not
     * an edit of its contents — so the saved version is moved with it, or a freshly opened document
     * would claim to have unsaved changes. But <b>only when there were none</b>: this is also the
     * rename path, and a document renamed while dirty would otherwise be marked clean, which throws
     * the author's edits away with no prompt at close.
     */
    public void setAssetPath(@Nullable IResourcePath assetPath) {
        this.assetPath = assetPath;
        if (assetPath != null) {
            boolean wasDirty = isDirty();
            state.document.setName(assetPath.getResourceName());
            if (!wasDirty) {
                savedVersion = state.document.version();
            }
        }
    }

    @Nullable
    public IResourcePath assetPath() {
        return assetPath;
    }

    private Component tabName() {
        String name = assetPath == null ? state.document.name()
                : com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.displayName(
                        assetPath.getPathWithType());
        if (!state.writable) {
            return Component.literal(name);
        }
        return Component.literal(isDirty() ? name + " *" : name);
    }

    /** Writes the document back to wherever it came from. No-op for a read-only profile. */
    public boolean saveDocument() {
        if (!state.writable) {
            return false;
        }
        if (!onSave.test(state.document)) {
            Editor editor = getEditor();
            if (editor != null) {
                Dialog.showNotification("es.blendprofile.save.failed",
                        "es.blendprofile.save.write_error", null).show(editor);
            }
            return false;
        }
        savedVersion = state.document.version();
        return true;
    }

    /**
     * ⚠️ The bone tree is <b>not</b> here. Its rows depend only on the rig and the document version,
     * and it already compares both on its own tick — so a refresh call would be a second way of
     * asking the same question, and the kind that goes stale when only one of them is updated. The
     * details pane is here because it also depends on the <i>selection</i>, which no version change
     * accompanies.
     */
    private void onStateChanged() {
        details.refresh();
    }

    // ------------------------------------------------------------------ undo-aware editing

    /** Starts an undoable edit. Re-entrant: the snapshot that matters is the first one. */
    public void beginEdit() {
        if (pendingBefore == null) {
            pendingBefore = state.document.snapshot();
        }
    }

    /** Ends the edit begun by {@link #beginEdit()} and pushes one history entry for all of it. */
    public void commitEdit(String nameKey) {
        CompoundTag before = pendingBefore;
        pendingBefore = null;
        if (before == null) {
            return;
        }
        CompoundTag after = state.document.snapshot();
        if (before.equals(after)) {
            return;   // an edit that ended where it started is not an edit
        }
        Editor editor = getEditor();
        if (editor != null) {
            // execute = false: the mutation already happened, this only records how to get back
            editor.historyView.pushHistory(Component.translatable(nameKey),
                    EditAction.of(() -> applySnapshot(after), () -> applySnapshot(before)), null, false);
        }
        state.notifyChanged();
    }

    /** One self-contained edit: snapshot, mutate, record. */
    public void edit(String nameKey, Runnable mutation) {
        beginEdit();
        mutation.run();
        commitEdit(nameKey);
    }

    private void applySnapshot(CompoundTag snapshot) {
        state.document.restore(snapshot);
        // reloaded, not merely changed: every value in every configurator row moved behind its back,
        // so the panes built out of them have to be rebuilt rather than redrawn
        state.notifyReloaded();
    }

    // ------------------------------------------------------------------ closing

    /** Unsaved edits are the author's to keep — the same prompt every document editor here shows. */
    @Override
    protected void onClose() {
        if (!isDirty()) {
            releasePanes();
            closeImmediately();
            return;
        }
        Dialog.showCancelableCheck("Dialog.notify", "view.save_before_close.info",
                save -> {
                    if (save && !saveDocument()) {
                        return;   // the write failed and said so; keep the document open
                    }
                    releasePanes();
                    closeImmediately();
                }, () -> {
                }).show(this);
    }

    /**
     * Closes this tab the way its × does — a test hook.
     *
     * <p>{@link #onClose()} and not {@code closeImmediately}, so a test exercises the release path
     * an author's click takes rather than a shortcut past it. That path is the only place the
     * viewport's rig is handed back, so a test that went round it could not notice it being missed.
     */
    public void closeForTest() {
        onClose();
    }

    // ------------------------------------------------------------------ test hooks

    /** The toolbar's Save button — used by the client autotest harness. */
    public Button saveButton() {
        return saveButton;
    }

    /** The bone tree pane — used by the client autotest harness to click a bone the way a person does. */
    public BoneWeightTreePanel boneTree() {
        return boneTree;
    }

    /** The viewport — used by the client autotest harness. */
    public BlendProfilePreviewPanel preview() {
        return preview;
    }

    /** The Details pane — used by the client autotest harness. */
    public BlendProfileDetailsPanel details() {
        return details;
    }
}
