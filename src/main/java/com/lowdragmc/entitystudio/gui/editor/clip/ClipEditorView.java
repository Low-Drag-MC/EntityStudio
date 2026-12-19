package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.gui.editor.DocumentFocus;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineView;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLinkBar;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLinkMenu;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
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
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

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
 * <p>The same shape as the blueprint editor one directory over, for the same reason: these are real {@link View}s in
 * a real {@link SplittableWindow}, so every pane can be re-docked, maximised and floated without this class knowing
 * how.
 *
 * <p>Edits are wrapped in {@link #beginEdit()} / {@link #commitEdit} and recorded as document snapshots, not inverse
 * operations (see {@link ClipDocument#snapshot}). The pair also makes one drag one history entry rather than one per
 * mouse-move frame.
 */
public class ClipEditorView extends View implements TimelineHost {

    private static final String VIEW_NAME = "es.clip.view";

    private final ClipEditorState state;
    /** @return true when the clip reached disk — a failed save must not clear the dirty flag. */
    private final Predicate<ClipDocument> onSave;

    private final Runnable onCreateCopy;

    private final ClipPreviewPanel preview;
    private final ClipTimelineView timeline;
    private final ClipBasicSettingsPanel basicSettings;
    private final ClipSkeletonTreePanel skeletonTree;
    private final ClipDetailsPanel details;

    @Nullable
    private final ClipRecorder recorder;

    private final ClipLinkBar linkBar;

    /** The panes this editor owns, for the drag guard below. */
    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private IResourcePath assetPath;
    /** Document version at the last successful save; anything else means unsaved edits. */
    private int savedVersion;
    /** The import's two flags at the last save, for a clip of an import: all Save keeps of it. */
    private boolean savedRootMotion;

    private boolean savedRootLock;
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
        markSaved();

        this.preview = new ClipPreviewPanel(state);
        this.timeline = new ClipTimelineView(state, this);
        this.basicSettings = new ClipBasicSettingsPanel(state, this);
        this.skeletonTree = new ClipSkeletonTreePanel(state, this, preview);
        this.details = new ClipDetailsPanel(state, this);
        this.recorder = ClipRecorder.attach(state, preview);
        // a pose is not in the document snapshot, so it needs its own kind of history entry
        this.recorder.setPoseHistory(this::pushPoseEdit);
        // a notify that borrows the gizmo hands it back to the focused bone
        preview.setGizmoFallback(recorder::handle, recorder.dragListener());
        // the viewport's Key / Reset, wired once the recorder exists
        preview.setPoseActions(this::keyPosedBones, () -> {
            if (recorder != null) {
                recorder.resetPosed();
            }
        });

        addChild(buildToolbar());
        this.linkBar = ClipLinkBar.forClip(this);
        addChild(linkBar);

        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        // flex(1), not the 100% height a SplittableWindow gives itself: the toolbar row is above it, so 100% made
        // the two 16px taller than the view and the bottom of the timeline fell outside the editor (the sibling
        // editors' window is their only child). The flex shorthand alone is enough (taffy: flex >= 0 sets grow,
        // shrink and basis, and the basis is what the percentage fed); the height is cleared too so nothing reads
        // as if it still had an opinion.
        rootWindow.layout(l -> l.heightAuto().flex(1));
        // Only our own panes may dock in here — without the gate a pane from the surrounding editor
        // could be dropped in and would then be destroyed with this document. Set before splitting:
        // the filter is inherited by every window split out of this one.
        rootWindow.setViewFilter(panes::contains);
        var columns = rootWindow
                .splitStyle(style -> style.percentage(20).minPercentage(10).maxPercentage(50))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow leftColumn = columns.getFirst().setImmortal(true);
        var mainArea = columns.getSecond()
                .setImmortal(true)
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
        // Selected by name, not "whichever pane comes out of the set first": `panes` iterates in identity-hash
        // order, so which left tab opened selected changed from run to run.
        ViewContainer leftContainer = leftColumn.getViewContainer();
        if (leftContainer != null) {
            leftContainer.selectView(basicSettingsPane);
        }
        addChild(rootWindow);

        // Belt and braces on top of the viewFilter: a drop no inner window claims (over a tab
        // header, say) keeps bubbling, and the shell's centre window would happily take our pane.
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view && panes.contains(view)) {
                e.stopPropagation();
            }
        });

        // So the editor's transport shortcuts can tell this tab is the one being worked in.
        DocumentFocus.claimFor(this);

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
            DocumentPanes.confine(view); // and tell the shell to refuse it, so it holds both ways
        }
    }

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

        // No layout override on any button here: `Button`'s constructor already sets height 14, padding 2 and
        // `adaptiveWidth` on its text, so a bare Button is 14 tall and as wide as its label. Sizes passed here
        // fought that and cramped the text against the edges.
        Button save = new Button();
        save.setText("es.clip.save").setOnClick(e -> saveDocument()).setId("es_clip_save");
        save.style(style -> style.tooltips(Component.translatable(
                state.writable
                        ? "es.clip.save.tips"
                        : state.importFlagsWritable ? "es.clip.save.import.tips" : "es.clip.save.read_only")));
        // Follows the dirty flag on the row's tick (the row is always present, the button not always active). Set
        // once at build time, a saved document still offered a live Save, which reads as "my save did nothing".
        row.addEventListener(UIEvents.TICK, e -> save.setActive(state.savable() && isDirty()));

        Button copy = new Button();
        copy.setText(state.writable ? "es.editor.duplicate_asset" : "es.clip.make_copy")
                .setOnClick(e -> onCreateCopy.run())
                .setId("es_clip_make_copy");
        copy.style(style -> style.tooltips(Component.translatable("es.clip.make_copy.tips")));

        Label status = new Label();
        status.setId("es_clip_status");
        status.bindDataSource(SupplierDataSource.of(() -> Component.translatable(
                state.writable
                        ? (isDirty() ? "es.clip.status.unsaved" : "es.clip.status.saved")
                        : state.importFlagsWritable
                                ? (isDirty() ? "es.clip.status.unsaved" : "es.clip.status.import")
                                : "es.clip.status.read_only")));
        status.textStyle(
                style -> style.textColor(state.writable ? ColorPattern.LIGHT_GRAY.color : ColorPattern.YELLOW.color)
                        .textAlignVertical(Vertical.CENTER));
        status.layout(l -> l.flex(1).heightPercent(100));

        row.addChildren(save, copy, ClipLinkMenu.button(this), status);
        return row;
    }

    // ------------------------------------------------------------------ document lifecycle

    public ClipEditorState state() {
        return state;
    }

    /**
     * Whether Save would keep something it has not. Of a clip of an import it keeps only the two root motion flags, so
     * a preview chosen there is not asked about, and nothing is of a read-only clip.
     */
    public boolean isDirty() {
        if (state.writable) {
            return state.document.version() != savedVersion;
        }
        if (state.importFlagsWritable) {
            return state.document.enableRootMotion() != savedRootMotion
                    || state.document.forceRootLock() != savedRootLock;
        }
        return false;
    }

    private void markSaved() {
        savedVersion = state.document.version();
        savedRootMotion = state.document.enableRootMotion();
        savedRootLock = state.document.forceRootLock();
    }

    /** The library path this document was opened from; also the title of its tab. */
    public void setAssetPath(@Nullable IResourcePath assetPath) {
        this.assetPath = assetPath;
        linkBar.refresh();
    }

    @Nullable
    public IResourcePath assetPath() {
        return assetPath;
    }

    private Component tabName() {
        String name =
                assetPath == null ? Component.translatable(VIEW_NAME).getString() : AssetLookup.displayName(assetPath);
        if (!state.savable()) {
            return Component.literal(name);
        }
        return Component.literal(isDirty() ? name + " *" : name);
    }

    /**
     * Writes the document back to wherever it came from: the whole clip to its own file, or for a clip of an import
     * its root motion to the import ({@link ClipEditorState#importFlagsWritable}). No-op for a read-only clip.
     */
    public boolean saveDocument() {
        if (!state.savable()) {
            return false;
        }
        if (!onSave.test(state.document)) {
            Editor editor = getEditor();
            if (editor != null) {
                Dialog.showNotification("es.clip.save.failed", "es.clip.save.write_error", null)
                        .show(editor);
            }
            return false;
        }
        markSaved();
        return true;
    }

    /**
     * Fires on every state change, including the playhead moving once a frame during playback, so it may only do
     * cheap, idempotent work: each panel decides for itself whether anything it draws moved. The two
     * configurator-row panels also ignore changes their own rows made — see {@link #editRow}.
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
            return; // a drag that ended where it started is not an edit
        }
        Editor editor = getEditor();
        if (editor != null) {
            // execute = false: the mutation already happened, this only records how to get back
            editor.historyView.pushHistory(
                    Component.translatable(nameKey),
                    EditAction.of(() -> applySnapshot(after), () -> applySnapshot(before)),
                    null,
                    false);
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
     * An edit made by a configurator row in one of this editor's panels, rather than by the timeline, the viewport
     * or an undo.
     *
     * <p>Configurator rows read their supplier once, at build time ({@code NumberConfigurator} never re-reads it or
     * rewrites its text field), so a panel of them has to rebuild when the document changes behind its back, or
     * after a keyframe drag the Details pane would still show the key's old time. But it must not rebuild when the
     * change came from one of its own fields: those commit on every keystroke, and a rebuild mid-word tears down the
     * field being typed into (and leaves ModularUI's {@code focusedElement} on the detached one, silently swallowing
     * every later keystroke). Marking this editor's own row edits is the narrowest thing that tells the two apart.
     */
    public void editRow(String nameKey, Runnable mutation) {
        beginEdit();
        mutation.run();
        // marked before the commit, because committing is what notifies the panels: set afterwards, every panel
        // has already asked and decided to rebuild
        lastRowEditVersion = state.document.version();
        commitEdit(nameKey);
    }

    /** Document version as of the last {@link #editRow}; see there. */
    public int lastRowEditVersion() {
        return lastRowEditVersion;
    }

    /**
     * Records an already-applied bone pose as one undo step. Not {@link #edit}: that snapshots the document, and an
     * un-keyed pose is deliberately not in it (it cannot be saved), so {@code commitEdit} would compare two identical
     * snapshots and push nothing (a user once found a bone transform could not be undone at all). This restores the
     * pose object instead.
     */
    private void pushPoseEdit(String nameKey, String joint, BonePose before, BonePose after) {
        Editor editor = getEditor();
        if (editor == null) {
            return;
        }
        editor.historyView.pushHistory(
                Component.translatable(nameKey),
                EditAction.of(() -> applyPose(joint, after), () -> applyPose(joint, before)),
                null,
                false); // execute = false: the pose already happened
    }

    private void applyPose(String joint, BonePose value) {
        state.document.posedBone(joint).set(value);
        state.document.posesChanged();
        state.notifyChanged();
        preview.refresh();
    }

    private void applySnapshot(CompoundTag snapshot) {
        state.document.restore(snapshot);
        // a restore hands out new Notify and Marker objects, and a row still selecting an old one edits nothing
        timeline.dropSelections();
        // reloaded, not merely changed: every value in every configurator row moved behind its back, so the panels
        // built out of them have to be rebuilt rather than redrawn
        state.notifyReloaded();
    }

    /**
     * The clip as it was just written by something else (its linked sequence), taken in as saved. Bones moved and not
     * keyed are let go of: they were posed over keys that are gone. History is left as it is, so an undo can still take
     * the clip back to before, as an edit of its own.
     */
    public void reloadFrom(ClipDocument written) {
        pendingBefore = null;
        state.document.clearPosed();
        applySnapshot(written.snapshot());
        markSaved();
        linkBar.refresh();
    }

    /**
     * A clip of an import's two flags as something else just wrote them (its source's Inspector forgetting them), taken
     * in as saved: the tab would otherwise go on showing them as they were. Not over unsaved changes of its own, which
     * its Save keeps over what was written.
     */
    public void takeWrittenImportFlags(boolean enableRootMotion, boolean forceRootLock) {
        if (!state.importFlagsWritable || isDirty()) {
            return;
        }
        state.document.setEnableRootMotion(enableRootMotion);
        state.document.setForceRootLock(forceRootLock);
        markSaved();
        state.notifyReloaded();
    }

    public ClipLinkBar linkBar() {
        return linkBar;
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
        Dialog.showCancelableCheck(
                        "Dialog.notify",
                        "view.save_before_close.info",
                        save -> {
                            if (save && !saveDocument()) {
                                return; // the write failed and said so; keep the document open
                            }
                            detach();
                            removeSelf();
                        },
                        () -> {})
                .show(this);
    }

    /**
     * Hands the preview's rig back, then destroys the preview. The driver is bound to a supplier that reaches into
     * this document; left bound, a closed editor goes on being asked for a clip by a scene that outlives it.
     */
    private void detach() {
        if (recorder != null) {
            recorder.detach();
        }
        var driver = preview.driver();
        if (driver != null) {
            driver.setLiveClip(null);
        }
        preview.dispose();
    }

    // ------------------------------------------------------------------ panes

    /** The viewport. */
    public ClipPreviewPanel preview() {
        return preview;
    }

    /** The timeline. */
    public ClipTimelineView timeline() {
        return timeline;
    }

    /** The Details pane — the timeline pushes into it. */
    public ClipDetailsPanel details() {
        return details;
    }

    /** What turns a posed bone into a correction — see {@link ClipRecorder}. */
    @Nullable
    public ClipRecorder recorder() {
        return recorder;
    }

    /**
     * Key — turns every bone the author has moved into an additive keyframe at the playhead. One history entry per
     * press, however many bones, as in Unreal ({@code SetKeyImplementation} opens one transaction bracket around the
     * whole set): an author who moved a hand and a forearm together undoes them together.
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
