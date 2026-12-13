package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.DocumentFocus;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESEditorActions;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLink;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLinkBar;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLinks;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.simulation.ShortcutTips;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.editor.keymap.EditorActions;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.CommandEvents;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The sequence editor's window (doc 69 §6): a toolbar over the level picture ({@link SequenceScenePanel}) and the
 * timeline, with Details on the right. The preview is the game itself ({@link SequenceEditorPreview}).
 *
 * <p>Same layout and undo bracket as the montage editor, so an author moving between the two finds nothing moved.
 */
public class SequenceEditorView extends View implements TimelineHost {

    private static final String VIEW_NAME = "es.sequence.view";

    private final SequenceEditorState state;

    /** True when the sequence reached disk: a failed save must not clear the dirty flag. */
    private final Predicate<SequenceDocument> onSave;

    private final SequenceEditorPreview preview;
    private final SequenceScenePanel scene;
    private final SequenceTimelineView timeline;
    private final SequenceDetailsPanel details;
    private final SequenceAssetWatch assetWatch = new SequenceAssetWatch();

    /** The line under the toolbar while the sequence is linked to a clip, and what was last done with it. */
    private final ClipLinkBar linkBar;

    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private IResourcePath assetPath;

    private int savedVersion;

    public SequenceEditorView(SequenceEditorState state, Predicate<SequenceDocument> onSave) {
        super(VIEW_NAME, Icons.FILE);
        this.state = state;
        this.onSave = onSave;
        // before savedVersion: the unkeyed post-effect, control and material channels this adds are not an edit
        SequencePostEffects.syncAll(state.document);
        SequenceControlRigs.syncAll(state.document);
        SequenceMaterialRows.syncAll(state.document);
        this.savedVersion = state.document.version();
        this.preview = new SequenceEditorPreview(state);
        preview.editsWith(this::edit);
        BooleanSupplier editorShown =
                () -> getEditor() instanceof ESEditor editor ? editor.isShown() : getEditor() != null;
        preview.editorShownBy(editorShown);
        this.scene = new SequenceScenePanel(preview, this::timeline, this::gizmoTools, editorShown);
        this.timeline = new SequenceTimelineView(state, this);
        this.details = new SequenceDetailsPanel(state, this);
        setId("es_sequence_view");

        addChild(buildToolbar());
        this.linkBar = ClipLinkBar.forSequence(this);
        addChild(linkBar);
        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        // flex(1), not the 100% height a SplittableWindow gives itself: the toolbar is above it
        rootWindow.layout(l -> l.heightAuto().flex(1));
        rootWindow.setViewFilter(panes::contains);
        var columns = rootWindow
                .splitStyle(style -> style.percentage(76).minPercentage(35).maxPercentage(95))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow centreColumn = columns.getFirst().setImmortal(true);
        SplittableWindow detailsWindow = columns.getSecond().setImmortal(true);
        // picture over timeline as in the montage editor; the timeline the larger, since a sequence has many rows and
        // a row opened onto its curves takes four of them
        var centreRows = centreColumn
                .splitStyle(style -> style.percentage(42).minPercentage(15).maxPercentage(85))
                .splitNew(YogaEdge.TOP);
        SplittableWindow sceneWindow = centreRows.getFirst().setImmortal(true);
        SplittableWindow timelineWindow = centreRows.getSecond().setImmortal(true);
        dock(sceneWindow, pane("es.sequence.pane.preview", Icons.MESH, scene));
        dock(timelineWindow, pane("es.sequence.pane.timeline", Icons.NODE, timeline));
        dock(detailsWindow, pane("editor.view.inspector", Icons.SETTINGS, details));
        addChild(rootWindow);
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view && panes.contains(view)) {
                e.stopPropagation();
            }
        });
        addEventListener(UIEvents.TICK, e -> {
            ViewContainer host = getViewContainer();
            if (host != null && host.isViewSelected(this) && lastShown.get() != this) {
                lastShown = new WeakReference<>(this);
            }
            if (assetWatch.poll(state.document)) {
                timeline.requestRebuild();
            }
            preview.tick();
        });
        // Esc cancels casting or placing. Heard here, not in the picture: either is begun from the timeline or Details,
        // and the keys of whichever pane has focus come up through this view
        addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == GLFW.GLFW_KEY_ESCAPE && (preview.casting() != null || preview.isPlacing())) {
                preview.stopCasting();
                preview.stopPlacing();
                e.stopPropagation();
            }
        });
        // Ctrl+S from the picture or Details too, not only the timeline: the editor's save goes to the focus first, and
        // otherwise saves the prefab project instead
        addEventListener(UIEvents.EXECUTE_COMMAND, e -> {
            if (CommandEvents.SAVE.equals(e.command)) {
                saveDocument();
                e.stopPropagation();
            }
        });
        // No REMOVED listener ends the preview: a tab dragged to another pane or out to its own window is removed and
        // added again in the same breath. One removed for good is in no editor, which the preview's own watch
        // (editorShownBy) takes for put away.
        // so the editor's transport shortcuts can tell this tab is the one being worked in
        DocumentFocus.claimFor(this);
        setDynamicName(this::tabName);
    }

    /**
     * The sequence tab last in front, in whichever editor. While it is open, the scene its sequence is previewed in is
     * the world its editor shows (doc 69 §31): taken there, and left there while another tab is in front, so going
     * back and forth between tabs makes no trip.
     */
    private static WeakReference<SequenceEditorView> lastShown = new WeakReference<>(null);

    /** The scene a sequence tab of {@code editor} wants its world to be; empty for none. */
    public static Optional<ResourceLocation> sceneWanted(ESEditor editor) {
        SequenceEditorView tab = scenePreviewTab(editor);
        return tab == null
                ? Optional.empty()
                : Optional.ofNullable(tab.state.document.previewScene().sceneId());
    }

    /** The tab {@link #sceneWanted} is for; null when no tab of {@code editor} wants a scene. */
    @Nullable
    public static SequenceEditorView scenePreviewTab(ESEditor editor) {
        SequenceEditorView tab = lastShown.get();
        return tab != null
                        && tab.getEditor() == editor
                        && tab.getViewContainer() != null
                        && tab.state.document.previewScene().sceneId() != null
                ? tab
                : null;
    }

    /** Used until the tab is in an editor: move, along the world's axes. */
    private final TransformGizmo ownTools = new TransformGizmo();

    /**
     * The editor's gizmo, as the Game view uses: a tool chosen in one view is the tool in every other, and the keys that
     * choose one in the Scene choose it here.
     */
    private TransformGizmo gizmoTools() {
        return getEditor() instanceof ESEditor editor ? editor.gizmoTools() : ownTools;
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

    private final Button addSlot = new Button();

    private UIElement buildToolbar() {
        UIElement row = new UIElement();
        row.addClass("es-clip-toolbar");
        row.layout(l -> {
            l.widthPercent(100);
            l.height(18);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(3);
            l.paddingHorizontal(3);
        });
        Button save = new Button();
        save.setText("es.sequence.save").setOnClick(e -> saveDocument()).setId("es_sequence_save");
        ShortcutTips.onHover(save, this::getEditor, "es.sequence.save.tips", EditorActions.SAVE);
        row.addEventListener(UIEvents.TICK, e -> save.setActive(state.writable && (isDirty() || saveOwesWriteBack())));

        addSlot.setText("es.sequence.add_slot")
                .setOnClick(e -> openAddMenu(e.x, e.y))
                .setId("es_sequence_add_slot");
        ShortcutTips.onHover(
                addSlot, this::getEditor, "es.sequence.add_slot.tips", ESEditorActions.SEQUENCE_ADD_OBJECT);
        addSlot.setActive(state.writable);

        Button show = new Button();
        show.setOnClick(e -> togglePreview()).setId("es_sequence_preview");
        ShortcutTips.onHover(show, this::getEditor, "es.sequence.preview.tips", ESEditorActions.SEQUENCE_PREVIEW);
        row.addEventListener(
                UIEvents.TICK,
                e -> show.setText(preview.isOn() ? "es.sequence.preview.on" : "es.sequence.preview.off"));
        show.setText("es.sequence.preview.off");

        Button free = new Button();
        free.setOnClick(e -> toggleFreeView()).setId("es_sequence_free_view");
        ShortcutTips.onHover(free, this::getEditor, "es.sequence.free_view.tips", ESEditorActions.SEQUENCE_FREE_VIEW);
        free.setText("es.sequence.free_view.off");
        row.addEventListener(UIEvents.TICK, e -> {
            free.setActive(preview.isOn());
            free.setText(preview.isFreeView() ? "es.sequence.free_view.on" : "es.sequence.free_view.off");
        });

        Label status = new Label();
        status.setId("es_sequence_status");
        status.bindDataSource(SupplierDataSource.of(() -> Component.translatable(
                preview.wasRefused()
                        ? "es.sequence.status.preview_refused"
                        : state.writable
                                ? (isDirty() ? "es.sequence.status.unsaved" : "es.sequence.status.saved")
                                : "es.sequence.status.read_only")));
        status.textStyle(
                style -> style.textColor(state.writable ? ColorPattern.LIGHT_GRAY.color : ColorPattern.YELLOW.color)
                        .textAlignVertical(Vertical.CENTER));
        status.layout(l -> l.flex(1).heightPercent(100));
        row.addChildren(save, addSlot, show, free, status);
        return row;
    }

    private void openAddMenu(float x, float y) {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        for (SequenceBinding.Kind kind : SequenceBinding.Kind.values()) {
            menu.leaf(
                    SequenceIcons.of(kind),
                    SequenceHeaderEditor.kindName(kind),
                    () -> edit("es.sequence.edit.add_slot", () -> state.document.addSlot(kind, nameFor(kind))));
        }
        Editor editor = getEditor();
        if (editor != null) {
            editor.openMenu(this, x, y, menu);
        }
    }

    // What the sequence shortcuts do (ESEditor#initKeymap): each the same as its button, and false — the key passed on
    // — where the button would be greyed out or not there.

    public boolean togglePreview() {
        preview.setOn(!preview.isOn());
        return true;
    }

    public boolean toggleFreeView() {
        if (!preview.isOn()) {
            return false;
        }
        preview.setFreeView(!preview.isFreeView());
        return true;
    }

    /** Opened under its button, as a click there would. */
    public boolean addObject() {
        if (!state.writable) {
            return false;
        }
        openAddMenu(addSlot.getPositionX(), addSlot.getPositionY() + addSlot.getSizeHeight());
        return true;
    }

    public boolean placeHere() {
        if (!preview.mayMoveOrigin()) {
            return false;
        }
        preview.layOutHere();
        return true;
    }

    public boolean placeByPicking() {
        if (!preview.mayMoveOrigin()) {
            return false;
        }
        preview.beginPlacing();
        return true;
    }

    public boolean placeInFront() {
        if (!preview.mayMoveOrigin() || !preview.isLaidOutElsewhere()) {
            return false;
        }
        preview.layOutInFront();
        return true;
    }

    /** The K of the object last picked in the timeline or the picture. */
    public boolean keyPicked() {
        SequenceDocument.Slot slot = timeline.selectedSlot();
        if (slot == null || !state.writable) {
            return false;
        }
        SequenceHeaderEditor.keyFromView(timeline, slot);
        return true;
    }

    /** Flying as the camera or light last picked; again to land. */
    public boolean pilotPicked() {
        SequenceDocument.Slot slot = timeline.selectedSlot();
        if (slot == null || !slot.kind.isBuiltIn() || !state.writable) {
            return false;
        }
        preview.togglePilot(slot);
        return true;
    }

    /** Picking a body in the picture for the role last picked; again to stop picking. */
    public boolean castPicked() {
        SequenceDocument.Slot slot = timeline.selectedSlot();
        if (slot == null || slot.kind != SequenceBinding.Kind.ROLE) {
            return false;
        }
        preview.toggleCasting(slot);
        return true;
    }

    /** Only an object picked itself: not the camera a picked camera-cuts row stands for, which has no such button. */
    public boolean disablePicked() {
        SequenceDocument.Slot slot = timeline.pickedObject();
        if (slot == null || !state.writable) {
            return false;
        }
        SequenceHeaderEditor.toggleDisabled(timeline, slot);
        return true;
    }

    private static String nameFor(SequenceBinding.Kind kind) {
        return switch (kind) {
            case ROLE -> "Role";
            case SPAWN -> "Prop";
            case CAMERA -> "Camera";
            case LIGHT -> "Light";
        };
    }

    public SequenceEditorState state() {
        return state;
    }

    public boolean isDirty() {
        return state.document.version() != savedVersion;
    }

    public void setAssetPath(@Nullable IResourcePath assetPath) {
        this.assetPath = assetPath;
        linkBar.refresh();
    }

    public ClipLinkBar linkBar() {
        return linkBar;
    }

    /**
     * Whether a write back into the linked clip was refused (the clip had unsaved edits in its own tab) and is still
     * owed ({@link ClipLink.OnSequence#writeBackOwed}): Write Back Now makes it, and so does the next Save when the link
     * writes on save, whether or not anything changed here.
     */
    public boolean writeBackPending() {
        ClipLink.OnSequence link = state.document.clipLink();
        return link != null && link.writeBackOwed();
    }

    /** Whether Save with nothing changed still has something to do: the owed write back, when the link writes on save. */
    private boolean saveOwesWriteBack() {
        ClipLink.OnSequence link = state.document.clipLink();
        return link != null && link.writeBackOwed() && link.settings().writeOnSave();
    }

    /** See {@link ClipLinks#setWriteBackOwed}. */
    public void setWriteBackPending(boolean pending) {
        ClipLinks.setWriteBackOwed(this, pending);
    }

    @Nullable
    public IResourcePath assetPath() {
        return assetPath;
    }

    private Component tabName() {
        String name =
                assetPath == null ? Component.translatable(VIEW_NAME).getString() : AssetLookup.displayName(assetPath);
        if (!state.writable) {
            return Component.literal(name);
        }
        return Component.literal(isDirty() ? name + " *" : name);
    }

    @Override
    public boolean saveDocument() {
        if (!state.writable) {
            return false;
        }
        if (!isDirty()) {
            // a file is not rewritten for having been looked at; a write back still owed to the linked clip is made
            if (saveOwesWriteBack() && assetPath != null) {
                ClipLinks.sequenceSaved(this, assetPath);
            }
            return true;
        }
        if (!onSave.test(state.document)) {
            Editor editor = getEditor();
            if (editor != null) {
                Dialog.showNotification("es.sequence.save.failed", "es.sequence.save.write_error", null)
                        .show(editor);
            }
            return false;
        }
        savedVersion = state.document.version();
        return true;
    }

    /**
     * One History step for a change made outside the timeline's rows (toolbar, the sequence's own settings); none when
     * nothing changed or the sequence is read-only.
     */
    public void edit(String nameKey, Runnable mutation) {
        edit(nameKey, null, mutation, () -> {}, () -> {});
    }

    /**
     * As {@link #edit(String, Runnable)}, one step with the step before it when that came from the same {@code source}:
     * a field dragged or wheeled is one step, not one a mouse move.
     */
    public void edit(String nameKey, @Nullable Object source, Runnable mutation) {
        edit(nameKey, source, mutation, () -> {}, () -> {});
    }

    /**
     * As {@link #edit(String, Runnable)}, with what else a redo and an undo of it do once the sequence is put back: the
     * timeline's view state of rows that moved, kept by where a row is.
     */
    public void edit(String nameKey, Runnable mutation, Runnable redone, Runnable undone) {
        edit(nameKey, null, mutation, redone, undone);
    }

    private void edit(String nameKey, @Nullable Object source, Runnable mutation, Runnable redone, Runnable undone) {
        if (!state.writable) {
            return;
        }
        CompoundTag before = state.document.snapshot();
        int version = state.document.version();
        mutation.run();
        if (state.document.version() == version) {
            return;
        }
        CompoundTag after = state.document.snapshot();
        Editor editor = getEditor();
        if (editor != null) {
            editor.historyView.pushHistory(
                    Component.translatable(nameKey),
                    EditAction.of(
                            () -> {
                                applySnapshot(after);
                                redone.run();
                            },
                            () -> {
                                applySnapshot(before);
                                undone.run();
                            }),
                    source,
                    false);
        }
        timeline.requestRebuild();
        state.notifyChanged();
    }

    private void applySnapshot(CompoundTag snapshot) {
        state.document.restore(snapshot);
        SequencePostEffects.syncAll(state.document);
        SequenceControlRigs.syncAll(state.document);
        SequenceMaterialRows.syncAll(state.document);
        state.setFrameRate(Math.round(state.document.frameRate()));
        // before the panels are told: selections and Details rows still hold the objects the restore replaced
        timeline.dropSelections();
        state.notifyReloaded();
        timeline.requestRebuild();
    }

    @Override
    protected void onClose() {
        if (isDirty()) {
            Dialog.showCancelableCheck(
                            "Dialog.notify",
                            "view.save_before_close.info",
                            save -> {
                                if (save && !saveDocument()) {
                                    return;
                                }
                                close();
                            },
                            () -> {})
                    .show(this);
        } else if (state.writable && saveOwesWriteBack()) {
            // as unsaved work is: Save would make it, and closing does not
            ClipLinks.askBeforeClosing(this, this::close);
        } else {
            close();
        }
    }

    private void close() {
        preview.detach();
        removeSelf();
    }

    @Override
    public SequenceEditorPreview preview() {
        return preview;
    }

    @Override
    public SequenceDetailsPanel details() {
        return details;
    }

    public SequenceTimelineView timeline() {
        return timeline;
    }
}
