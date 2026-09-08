package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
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
 * The animation clip editor — Unreal Persona's Animation asset editor, in this project's docking
 * primitives:
 *
 * <pre>
 * ┌──────────────┬────────────────────────────┬──────────────┐
 * │ Basic        │   Preview  (3D viewport)   │              │
 * │ Settings     │                            │   Details    │
 * ├──────────────┼────────────────────────────┤  (selected   │
 * │ Skeleton     │   Timeline                 │   key /      │
 * │ Tree         │   (notifies + dope sheet)  │   notify)    │
 * └──────────────┴────────────────────────────┴──────────────┘
 * </pre>
 *
 * <p>Left column tabs, viewport over timeline, details on the right — the same shape the blueprint
 * editor uses one directory over, for the same reason: these are real {@link View}s in a real
 * {@link SplittableWindow}, so every pane can be re-docked, maximised and floated without this
 * class knowing how.
 *
 * <h2>Undo</h2>
 *
 * <p>Edits are wrapped in {@link #beginEdit()} / {@link #commitEdit} and recorded as document
 * <i>snapshots</i>, not as inverse operations. A keyframe drag reorders a channel, can re-tangent
 * its neighbours and can move a whole selection past each other; hand-written inverses for that are
 * how an undo stack comes to disagree with the document it is undoing. The pair also lets one drag
 * be one history entry rather than one per mouse-move frame.
 */
public class ClipEditorView extends View
        implements com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost {

    private static final String VIEW_NAME = "es.clip.view";

    private final ClipEditorState state;
    /** @return true when the clip reached disk — a failed save must not clear the dirty flag. */
    private final Predicate<ClipDocument> onSave;
    private final Runnable onCreateCopy;

    private final ClipPreviewPanel preview;
    private final com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineView timeline;
    private final ClipBasicSettingsPanel basicSettings;
    private final ClipSkeletonTreePanel skeletonTree;
    private final ClipDetailsPanel details;
    @Nullable
    private final ClipRecorder recorder;

    /** The panes this editor owns, for the drag guard below. */
    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private IResourcePath assetPath;
    /** Document version at the last successful save; anything else means unsaved edits. */
    private int savedVersion;
    /** Snapshot taken at {@link #beginEdit()}; null when no edit is in progress. */
    @Nullable
    private CompoundTag pendingBefore;
    /** See {@link #editRow}. -1 so the first external change always counts as external. */
    private int lastRowEditVersion = -1;

    public ClipEditorView(ClipEditorState state, Predicate<ClipDocument> onSave, Runnable onCreateCopy) {
        super(VIEW_NAME, Icons.FILE);
        this.state = state;
        this.onSave = onSave;
        this.onCreateCopy = onCreateCopy;
        this.savedVersion = state.document.version();

        this.preview = new ClipPreviewPanel(state);
        this.timeline = new com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineView(state, this);
        this.basicSettings = new ClipBasicSettingsPanel(state, this);
        this.skeletonTree = new ClipSkeletonTreePanel(state, this, preview);
        this.details = new ClipDetailsPanel(state, this);
        this.recorder = ClipRecorder.attach(state, preview);
        // a pose is not in the document snapshot, so it needs its own kind of history entry
        this.recorder.setPoseHistory(this::pushPoseEdit);
        // a notify that borrows the gizmo hands it back to the focused bone
        preview.setGizmoFallback(recorder::handle);
        // the viewport's Key / Reset, wired once the recorder exists
        preview.setPoseActions(this::keyPosedBones,
                () -> {
                    if (recorder != null) {
                        recorder.resetPosed();
                    }
                });

        addChild(buildToolbar());

        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        // ⚠️ flex(1), not the 100% height a SplittableWindow gives itself. It is not this view's only
        // child — the toolbar row is above it — so "as tall as the whole view" makes the two of them
        // 16px taller than the space they are in, and the bottom of the timeline falls off the
        // outside of the editor. The sibling editors get away with the default because their window
        // IS their only child. Setting the flex shorthand is enough on its own (taffy: flex >= 0 sets
        // grow, shrink AND basis, and the basis is what the percentage height was feeding), but the
        // height is cleared too so nothing reads as if it still had an opinion.
        rootWindow.layout(l -> l.heightAuto().flex(1));
        // Only our own panes may dock in here — without the gate a pane from the surrounding editor
        // could be dropped in and would then be destroyed with this document. Set before splitting:
        // the filter is inherited by every window split out of this one.
        rootWindow.setViewFilter(panes::contains);
        var columns = rootWindow
                .splitStyle(style -> style.percentage(20).minPercentage(10).maxPercentage(50))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow leftColumn = columns.getFirst().setImmortal(true);
        var mainArea = columns.getSecond().setImmortal(true)
                .splitStyle(style -> style.percentage(76).minPercentage(35).maxPercentage(95))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow centreColumn = mainArea.getFirst().setImmortal(true);
        SplittableWindow detailsWindow = mainArea.getSecond().setImmortal(true);
        var centreRows = centreColumn
                .splitStyle(style -> style.percentage(58).minPercentage(20).maxPercentage(90))
                .splitNew(YogaEdge.TOP);
        SplittableWindow previewWindow = centreRows.getFirst().setImmortal(true);
        SplittableWindow timelineWindow = centreRows.getSecond().setImmortal(true);

        // two tabs in one window: same ViewContainer, so they are siblings the way UE's left column is
        View basicSettingsPane = pane("es.clip.pane.basic", Icons.SETTINGS, basicSettings);
        dock(leftColumn, basicSettingsPane);
        dock(leftColumn, pane("es.clip.pane.skeleton", Icons.MODEL, skeletonTree));
        dock(previewWindow, pane("es.clip.pane.preview", Icons.MESH, preview));
        dock(timelineWindow, pane("es.clip.pane.timeline", Icons.NODE, timeline));
        dock(detailsWindow, pane("editor.view.inspector", Icons.SETTINGS, details));
        // ⚠️ Named, not "whichever pane comes out of the set first". `panes` is backed by an
        // IdentityHashMap, whose iteration order follows identity hash codes — so which of the two
        // left tabs opened selected was decided afresh by the JVM on every run. It was Basic
        // Settings most of the time and Skeleton Tree sometimes, which is the kind of difference
        // nobody reports and every test intermittently trips over.
        ViewContainer leftContainer = leftColumn.getViewContainer();
        if (leftContainer != null) {
            leftContainer.selectView(basicSettingsPane);
        }
        addChild(rootWindow);

        // Belt and braces on top of the viewFilter: a drop no inner window claims (over a tab
        // header, say) keeps bubbling, and the shell's centre window would happily take our pane.
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view
                    && panes.contains(view)) {
                e.stopPropagation();
            }
        });

        // Space plays wherever the author is in this tab, not only while the timeline widget itself
        // is focused. Text fields keep their own keys — see TimelineShortcuts.
        com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineShortcuts.bind(this, () -> timeline);

        setDynamicName(this::tabName);
        state.addListener(this::onStateChanged);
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

    private UIElement buildToolbar() {
        UIElement row = new UIElement();
        row.addClass("es-clip-toolbar");
        row.layout(l -> {
            l.widthPercent(100);
            l.height(18);
            l.flexDirection(dev.vfyjxf.taffy.style.FlexDirection.ROW);
            l.alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER);
            l.gapAll(3);
            l.paddingHorizontal(3);
        });

        // ⚠️ No layout override on any button here. `Button`'s constructor already sets height 14,
        // padding 2 and `adaptiveWidth` on its text, so a bare Button is "14 tall, as wide as its
        // label". Every width/height this editor used to pass was fighting that, which is what made
        // the text sit cramped against the edges.
        Button save = new Button();
        save.setText("es.clip.save")
                .setOnClick(e -> saveDocument())
                .setId("es_clip_save");
        save.style(style -> style.tooltips(Component.translatable(
                state.writable ? "es.clip.save.tips" : "es.clip.save.read_only")));
        // ⚠️ Follows the dirty flag, on the ROW's tick. It used to be set once at build time, so a
        // saved document still offered a live Save button — which reads as "it is still dirty, my
        // save did nothing". The row is always present; the button is not always active.
        row.addEventListener(UIEvents.TICK, e -> save.setActive(state.writable && isDirty()));

        Button copy = new Button();
        copy.setText("es.clip.make_copy")
                .setOnClick(e -> onCreateCopy.run())
                .setId("es_clip_make_copy");
        copy.style(style -> style.tooltips(Component.translatable("es.clip.make_copy.tips")));

        Label status = new Label();
        status.setId("es_clip_status");
        status.bindDataSource(com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource.of(
                () -> Component.translatable(state.writable
                        ? (isDirty() ? "es.clip.status.unsaved" : "es.clip.status.saved")
                        : "es.clip.status.read_only")));
        status.textStyle(style -> style.textColor(state.writable
                ? ColorPattern.LIGHT_GRAY.color : ColorPattern.YELLOW.color)
                .textAlignVertical(com.lowdragmc.lowdraglib2.gui.ui.data.Vertical.CENTER));
        status.layout(l -> l.flex(1).heightPercent(100));

        row.addChildren(save, copy, status);
        return row;
    }

    // ------------------------------------------------------------------ document lifecycle

    public ClipEditorState state() {
        return state;
    }

    public boolean isDirty() {
        return state.document.version() != savedVersion;
    }

    /** Document version and the version at the last save — a test hook; see the dirty-flag check. */
    public int documentVersion() {
        return state.document.version();
    }

    public int savedVersion() {
        return savedVersion;
    }

    /** The library path this document was opened from; also the title of its tab. */
    public void setAssetPath(@Nullable IResourcePath assetPath) {
        this.assetPath = assetPath;
    }

    @Nullable
    public IResourcePath assetPath() {
        return assetPath;
    }

    private Component tabName() {
        String name = assetPath == null ? Component.translatable(VIEW_NAME).getString()
                : com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.displayName(
                        assetPath.getPathWithType());
        if (!state.writable) {
            return Component.literal(name);
        }
        return Component.literal(isDirty() ? name + " *" : name);
    }

    /** Writes the document back to wherever it came from. No-op for a read-only clip. */
    public boolean saveDocument() {
        if (!state.writable) {
            return false;
        }
        if (!onSave.test(state.document)) {
            Editor editor = getEditor();
            if (editor != null) {
                Dialog.showNotification("es.clip.save.failed", "es.clip.save.write_error", null).show(editor);
            }
            return false;
        }
        savedVersion = state.document.version();
        return true;
    }

    /**
     * Fires on <b>every</b> state change, including the playhead moving once a frame during
     * playback. So this may only ever do work that is cheap and idempotent — each panel decides for
     * itself whether anything it draws actually moved.
     *
     * <p>The two configurator-row panels decide for themselves whether anything they show actually
     * moved, and both ignore changes their own rows made — see {@link #editRow}.
     */
    private void onStateChanged() {
        details.refresh();
        basicSettings.refresh();
        skeletonTree.refresh();
        // the timeline is not here: it redraws from state every frame, and the only thing that
        // needs a rebuild is a structural change, which asks for one itself
    }

    // ------------------------------------------------------------------ undo-aware editing

    /**
     * Starts an undoable edit. Re-entrant on purpose: a drag calls this on mouse-down and each
     * mutation on the way may call it again, and the snapshot that matters is the first one.
     */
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
            return;   // a drag that ended where it started is not an edit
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

    /**
     * An edit made by a configurator row in one of this editor's panels, rather than by the
     * timeline, the viewport or an undo.
     *
     * <p>The distinction is what lets a panel built out of configurator rows show values that move
     * behind its back. Those rows read their supplier once, at build time — {@code NumberConfigurator}
     * never re-reads it and never rewrites its text field — so after a keyframe drag the Details
     * panel would still be showing the time the key used to be at. The panel therefore has to
     * rebuild when the document changes.
     *
     * <p>But it must <b>not</b> rebuild when the change came from one of its own fields: those
     * commit on every keystroke, and a rebuild mid-word tears down the text field the user is
     * typing into (and leaves ModularUI's {@code focusedElement} pointing at the detached one,
     * swallowing every later keystroke silently). Marking this editor's own row edits is the
     * narrowest thing that tells the two apart.
     */
    public void editRow(String nameKey, Runnable mutation) {
        beginEdit();
        mutation.run();
        // marked BEFORE the commit, because committing is what notifies the panels — set it
        // afterwards and every panel has already asked and already decided to rebuild
        lastRowEditVersion = state.document.version();
        commitEdit(nameKey);
    }

    /** Document version as of the last {@link #editRow}; see there. */
    public int lastRowEditVersion() {
        return lastRowEditVersion;
    }

    /**
     * Records an already-applied bone pose as one undo step.
     *
     * <p>⚠️ Not {@link #edit}: that snapshots the <b>document</b>, and an un-keyed pose is
     * deliberately not in a document snapshot (it cannot be saved). {@code commitEdit} would compare
     * two identical snapshots and push nothing, which is exactly what "改 transform 根本没法 ctrl+z"
     * was. This restores the pose object instead.
     */
    private void pushPoseEdit(String nameKey, String joint, BonePose before, BonePose after) {
        Editor editor = getEditor();
        if (editor == null) {
            return;
        }
        editor.historyView.pushHistory(Component.translatable(nameKey),
                EditAction.of(() -> applyPose(joint, after), () -> applyPose(joint, before)),
                null, false);   // execute = false: the pose already happened
    }

    private void applyPose(String joint, BonePose value) {
        state.document.posedBone(joint).set(value);
        state.document.posesChanged();
        state.notifyChanged();
        preview.refresh();
    }

    private void applySnapshot(CompoundTag snapshot) {
        state.document.restore(snapshot);
        // the same reason as the montage editor's: a restore hands out new Notify and Marker
        // objects, and a row still selecting an old one edits nothing
        timeline.dropSelections();
        // reloaded, not merely changed: every value in every configurator row moved behind its
        // back, so the panels built out of them have to be rebuilt rather than redrawn
        state.notifyReloaded();
    }

    // ------------------------------------------------------------------ closing

    /** Unsaved edits are the author's to keep — the same prompt every document editor here shows. */
    @Override
    protected void onClose() {
        if (!isDirty()) {
            detach();
            removeSelf();
            return;
        }
        Dialog.showCancelableCheck("Dialog.notify", "view.save_before_close.info",
                save -> {
                    if (save && !saveDocument()) {
                        return;   // the write failed and said so; keep the document open
                    }
                    detach();
                    removeSelf();
                }, () -> {
                }).show(this);
    }

    /**
     * Hands the preview's rig back before the tree goes away.
     *
     * <p>The driver is bound to a supplier that reaches into this document. Leaving it bound is how
     * a closed editor goes on being asked for a clip by a scene that outlives it.
     */
    private void detach() {
        if (recorder != null) {
            recorder.detach();
        }
        var driver = preview.driver();
        if (driver != null) {
            driver.setLiveClip(null);
        }
    }

    // ------------------------------------------------------------------ test hooks

    /** The viewport — used by the client autotest harness. */
    public ClipPreviewPanel preview() {
        return preview;
    }

    /** The timeline — used by the client autotest harness. */
    public com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineView timeline() {
        return timeline;
    }

    /** The Details pane — the timeline pushes into it, and the autotest harness reads it. */
    public ClipDetailsPanel details() {
        return details;
    }

    /** The Skeleton Tree pane — used by the client autotest harness to click a bone the way a person does. */
    public ClipSkeletonTreePanel skeletonTree() {
        return skeletonTree;
    }

    /** The Basic Settings pane — used by the client autotest harness. */
    public ClipBasicSettingsPanel basicSettings() {
        return basicSettings;
    }

    /** What turns a posed bone into a correction — see {@link ClipRecorder}. */
    @Nullable
    public ClipRecorder recorder() {
        return recorder;
    }

    /**
     * Key — turns every bone the author has moved into an additive keyframe at the playhead.
     *
     * <p>One history entry for one press, however many bones it took, because {@link #edit} is
     * snapshot-based. Unreal keys the same way ({@code SetKeyImplementation} opens one transaction
     * bracket around the whole set), and for the same reason: an author who moved a hand and a
     * forearm together undoes them together.
     *
     * @return how many joints were keyed, so a caller can tell "nothing was posed" from "done"
     */
    public int keyPosedBones() {
        ClipRecorder current = recorder;
        if (current == null) {
            return 0;
        }
        int[] keyed = {0};
        edit("es.clip.edit.key_joint", () -> keyed[0] = current.keySelected());
        return keyed[0];
    }
}
