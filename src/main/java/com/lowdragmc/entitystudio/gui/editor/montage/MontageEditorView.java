package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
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
 * The montage editor's window: a toolbar over four docked panes — Basic Settings on the left, the
 * preview over the timeline in the middle, Details on the right. The same frame as the clip
 * editor's, with the same undo bracket, because an author moving between the two should find
 * nothing moved.
 */
public class MontageEditorView extends View implements TimelineHost {

    private static final String VIEW_NAME = "es.montage.view";

    private final MontageEditorState state;
    /** @return true when the montage reached disk — a failed save must not clear the dirty flag. */
    private final Predicate<MontageDocument> onSave;

    private final MontagePreviewPanel preview;
    private final MontageTimelineView timeline;
    private final MontageBasicSettingsPanel basicSettings;
    private final MontageSkeletonPanel skeleton;
    private final MontageDetailsPanel details;

    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private IResourcePath assetPath;
    private Button saveButton;
    private int savedVersion;
    @Nullable
    private CompoundTag pendingBefore;
    private int lastRowEditVersion = -1;

    public MontageEditorView(MontageEditorState state, Predicate<MontageDocument> onSave) {
        super(VIEW_NAME, Icons.FILE);
        this.state = state;
        this.onSave = onSave;
        this.savedVersion = state.document.version();

        this.preview = new MontagePreviewPanel(state);
        this.timeline = new MontageTimelineView(state, this);
        this.basicSettings = new MontageBasicSettingsPanel(state, this);
        this.skeleton = new MontageSkeletonPanel(state, preview);
        this.details = new MontageDetailsPanel(state);

        addChild(buildToolbar());

        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        // ⚠️ flex(1), not the 100% height a SplittableWindow gives itself — the toolbar is above it;
        // see ClipEditorView for the whole story
        rootWindow.layout(l -> l.heightAuto().flex(1));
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

        View basicSettingsPane = pane("es.montage.pane.basic", Icons.SETTINGS, basicSettings);
        dock(leftColumn, basicSettingsPane);
        // the previewed rig's bones, beside the settings: dragged onto a notify's Bone field
        dock(leftColumn, pane("es.montage.pane.skeleton",
                com.lowdragmc.entitystudio.gui.editor.ESIcons.SKELETON, skeleton));
        dock(previewWindow, pane("es.montage.pane.preview", Icons.MESH, preview));
        dock(timelineWindow, pane("es.montage.pane.timeline", Icons.NODE, timeline));
        dock(detailsWindow, pane("editor.view.inspector", Icons.SETTINGS, details));
        ViewContainer leftContainer = leftColumn.getViewContainer();
        if (leftContainer != null) {
            leftContainer.selectView(basicSettingsPane);
        }
        addChild(rootWindow);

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
        Button save = new Button();
        this.saveButton = save;
        save.setText("es.montage.save")
                .setOnClick(e -> saveDocument())
                .setId("es_montage_save");
        save.style(style -> style.tooltips(Component.translatable("es.montage.save.tips")));
        row.addEventListener(UIEvents.TICK, e -> save.setActive(state.writable && isDirty()));

        Label status = new Label();
        status.setId("es_montage_status");
        status.bindDataSource(com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource.of(
                () -> Component.translatable(state.writable
                        ? (isDirty() ? "es.montage.status.unsaved" : "es.montage.status.saved")
                        : "es.montage.status.read_only")));
        status.textStyle(style -> style.textColor(state.writable
                ? ColorPattern.LIGHT_GRAY.color : ColorPattern.YELLOW.color)
                .textAlignVertical(com.lowdragmc.lowdraglib2.gui.ui.data.Vertical.CENTER));
        status.layout(l -> l.flex(1).heightPercent(100));

        row.addChildren(save, status);
        return row;
    }

    // ------------------------------------------------------------------ document lifecycle

    public MontageEditorState state() {
        return state;
    }

    public boolean isDirty() {
        return state.document.version() != savedVersion;
    }

    public void setAssetPath(@Nullable IResourcePath assetPath) {
        this.assetPath = assetPath;
    }

    @Nullable
    public IResourcePath assetPath() {
        return assetPath;
    }

    private Component tabName() {
        String name = assetPath == null ? Component.translatable(VIEW_NAME).getString()
                : com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.displayName(assetPath.getPathWithType());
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
        if (!onSave.test(state.document)) {
            Editor editor = getEditor();
            if (editor != null) {
                Dialog.showNotification("es.montage.save.failed", "es.montage.save.write_error", null).show(editor);
            }
            return false;
        }
        savedVersion = state.document.version();
        return true;
    }

    private void onStateChanged() {
        details.refresh();
        basicSettings.refresh();
    }

    // ------------------------------------------------------------------ undo-aware editing

    public void beginEdit() {
        if (pendingBefore == null) {
            pendingBefore = state.document.snapshot();
        }
    }

    public void commitEdit(String nameKey) {
        CompoundTag before = pendingBefore;
        pendingBefore = null;
        if (before == null) {
            return;
        }
        CompoundTag after = state.document.snapshot();
        if (before.equals(after)) {
            return;
        }
        Editor editor = getEditor();
        if (editor != null) {
            editor.historyView.pushHistory(Component.translatable(nameKey),
                    EditAction.of(() -> applySnapshot(after), () -> applySnapshot(before)), null, false);
        }
        state.notifyChanged();
    }

    public void edit(String nameKey, Runnable mutation) {
        beginEdit();
        mutation.run();
        commitEdit(nameKey);
    }

    /**
     * An edit made by a configurator row — marked so the row's own panel does not rebuild under
     * it. ⚠️ Marked <b>during</b> the mutation as well as after: a setter that notifies from
     * inside (the preview rows do) reaches the panel before {@code lastRowEditVersion} could be
     * set, and the panel latched a rebuild it then carried out under the row.
     */
    public void editRow(String nameKey, Runnable mutation) {
        beginEdit();
        rowEditing = true;
        try {
            mutation.run();
        } finally {
            rowEditing = false;
        }
        lastRowEditVersion = state.document.version();
        commitEdit(nameKey);
    }

    private boolean rowEditing;

    /** Whether a row's own edit is running right now — a change heard then is that row's. */
    public boolean isRowEditing() {
        return rowEditing;
    }

    public int lastRowEditVersion() {
        return lastRowEditVersion;
    }

    private void applySnapshot(CompoundTag snapshot) {
        state.document.restore(snapshot);
        // ⚠️ Before the panels are told. The restore rebuilds every slot, segment and section from
        // a tag, so anything still pointing at the old objects — a row's selection, the Details
        // pane's rows — is now editing something the document does not contain. See
        // TimelineView.dropSelections.
        timeline.dropSelections();
        state.notifyReloaded();
    }

    // ------------------------------------------------------------------ closing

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
                        return;
                    }
                    detach();
                    removeSelf();
                }, () -> {
                }).show(this);
    }

    private void detach() {
        preview.detach();
    }

    // ------------------------------------------------------------------ TimelineHost / test hooks

    @Override
    public MontagePreviewPanel preview() {
        return preview;
    }

    @Override
    public MontageDetailsPanel details() {
        return details;
    }

    public MontageTimelineView timeline() {
        return timeline;
    }

    /** The Skeleton pane — a test drags a bone off it. */
    public MontageSkeletonPanel skeletonPanel() {
        return skeleton;
    }

    /** The Basic Settings pane — a test brings it back up after the Skeleton pane. */
    public MontageBasicSettingsPanel basicSettings() {
        return basicSettings;
    }

    /** The toolbar's Save — a test reads whether it is live. */
    public Button saveButton() {
        return saveButton;
    }

    /** Closes without the save prompt — a test's way out of a dirty tab. */
    public void closeForTest() {
        detach();
        removeSelf();
    }
}
