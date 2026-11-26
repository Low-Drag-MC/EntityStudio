package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothConfig;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.cloth.ClothValueEdit;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.DocumentFocus;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClothResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeWidgets;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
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
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StyleOrigin;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The cloth editor (doc 72 §5), a cloth's own tab:
 *
 * <pre>
 * ┌ Save · Make a Copy · [Paint | Simulate] · Reset Cloth ······························ saved ┐
 * ├──────────────┬───────────────────────────────────────┬────────────────────┤
 * │ Parts        │  the viewport: the cloth on a body,   │ Parameters         │
 * ├──────────────┤  its values in paint mode, the debug  ├────────────────────┤
 * │ Layers       │  views while simulating               │ tabs: Paint,       │
 * │              │                                       │ Preview            │
 * └──────────────┴───────────────────────────────────────┴────────────────────┘
 *   status bar: the value under the cursor, what to do next, what an action did · the cloth's counts and cost
 * </pre>
 *
 * <p>The physics asset editor's frame: real {@link View}s in a {@link SplittableWindow}, the toolbar on top, Ctrl+S, the
 * dirty mark on the tab and a close that asks. Undo is finer than its whole-asset snapshots where it matters: a stroke
 * keeps the points it changed ({@link ClothValueEdit}), a parameter the parameters; the layers and the parts the whole
 * cloth.
 */
public class ClothEditorView extends View implements ClothEdits, ClothPainter.Edits {

    private static final String VIEW_NAME = "es.cloth.title";
    private static final int WARNING = 0xFFFFD040;

    private final ClothEditorState state;
    /** @return true when the cloth reached the library — a failed save keeps the unsaved mark */
    private final Predicate<ClothDocument> onSave;

    private final Runnable onCreateCopy;
    private final ClothPreviewPanel preview;
    private final ClothPartsPanel parts;
    private final ClothLayersPanel layers;
    private final ClothParametersPanel parameters;
    private final ClothBrushPanel brush;
    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private IResourcePath assetPath;

    private boolean rebuildPending;

    public ClothEditorView(ClothEditorState state, Predicate<ClothDocument> onSave, Runnable onCreateCopy) {
        super(VIEW_NAME, ClothResource.INSTANCE.getIcon());
        this.state = state;
        this.onSave = onSave;
        this.onCreateCopy = onCreateCopy;
        preview = new ClothPreviewPanel(state, this);
        parts = new ClothPartsPanel(state, this);
        layers = new ClothLayersPanel(state, this);
        parameters = new ClothParametersPanel(state, this);
        brush = new ClothBrushPanel(state, preview.painter());
        ClothPreviewSettingsPanel previewSettings = new ClothPreviewSettingsPanel(state, preview, this::assetPath);

        layout(l -> l.flexDirection(FlexDirection.COLUMN));
        addChild(buildToolbar());

        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        rootWindow.layout(l -> l.heightAuto().flex(1));
        rootWindow.setViewFilter(panes::contains);
        var columns = rootWindow
                // a quarter: at the default size a part's name and vertex count fit in its selector, and a layer's
                // use in its dropdown
                .splitStyle(style -> style.percentage(25).minPercentage(12).maxPercentage(40))
                .splitNew(YogaEdge.LEFT);
        var left = columns.getFirst()
                .setImmortal(true)
                .splitStyle(style -> style.percentage(45).minPercentage(15).maxPercentage(85))
                .splitNew(YogaEdge.TOP);
        var main = columns.getSecond()
                .setImmortal(true)
                // the right column a quarter of the tab, as wide as the parameters' names need
                .splitStyle(style -> style.percentage(67).minPercentage(35).maxPercentage(88))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow previewWindow = main.getFirst().setImmortal(true);
        var right = main.getSecond()
                .setImmortal(true)
                .splitStyle(style -> style.percentage(50).minPercentage(15).maxPercentage(85))
                .splitNew(YogaEdge.TOP);

        dock(left.getFirst().setImmortal(true), pane("es.cloth.pane.parts", Icons.MESH, parts));
        dock(left.getSecond().setImmortal(true), pane("es.cloth.pane.layers", Icons.WIDGET_GROUP, layers));
        dock(previewWindow, pane("es.cloth.pane.preview", Icons.MESH, preview));
        dock(right.getFirst().setImmortal(true), pane("es.cloth.pane.parameters", Icons.SETTINGS, parameters));
        SplittableWindow tools = right.getSecond().setImmortal(true);
        View paint = pane("es.cloth.pane.paint", Icons.WIDGET_SETTING, brush);
        dock(tools, paint);
        View previewPane = pane("es.cloth.pane.preview_settings", Icons.MESH, previewSettings);
        dock(tools, previewPane);
        ViewContainer toolTabs = tools.getViewContainer();
        if (toolTabs != null) {
            // the mode's own tab in front on every switch — painting's tools, or the preview's wind, gravity and
            // Reset — the other still a click away
            ClothEditorState.Mode[] shownFor = {null};
            rootWindow.addEventListener(UIEvents.TICK, e -> {
                if (shownFor[0] != state.mode()) {
                    shownFor[0] = state.mode();
                    toolTabs.selectView(state.painting() ? paint : previewPane);
                }
            });
        }
        addChild(rootWindow);
        addChild(buildStatusBar());

        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view && panes.contains(view)) {
                e.stopPropagation();
            }
        });
        setDynamicName(this::tabName);
        state.addReloadListener(() -> rebuildPending = true);
        DocumentFocus.claimFor(this);
        addEventListener(UIEvents.KEY_DOWN, this::onKeyDown);
        addEventListener(UIEvents.TICK, e -> {
            if (rebuildPending) {
                rebuildPending = false;
                parts.rebuild();
                parameters.rebuild();
                layers.rebuild();
            }
        });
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

    // ------------------------------------------------------------------ toolbar and status bar

    private UIElement buildToolbar() {
        UIElement row = new UIElement();
        row.addClass("es-cloth-toolbar");
        row.layout(l -> l.widthPercent(100)
                .height(18)
                .flexDirection(FlexDirection.ROW)
                .alignItems(AlignItems.CENTER)
                .gapAll(3)
                .paddingHorizontal(3)
                .flexShrink(0));
        Button save = new Button();
        save.setText("es.cloth.save").setOnClick(e -> saveDocument()).setId("es_cloth_save");
        save.style(style ->
                style.tooltips(Component.translatable(state.writable ? "es.cloth.save.tips" : "es.cloth.read_only")));
        row.addEventListener(UIEvents.TICK, e -> save.setActive(state.writable && state.document.isDirty()));
        Button copy = new Button();
        copy.setText("es.cloth.make_copy").setOnClick(e -> onCreateCopy.run()).setId("es_cloth_make_copy");
        copy.style(style -> style.tooltips(Component.translatable("es.cloth.make_copy.tips")));

        Button paint = modeButton(ClothEditorState.Mode.PAINT, "es_cloth_mode_paint");
        Button simulate = modeButton(ClothEditorState.Mode.SIMULATE, "es_cloth_mode_simulate");
        Button reset = new Button();
        reset.setText("es.cloth.reset")
                .setOnClick(e -> preview.resetSimulation())
                .setId("es_cloth_reset");
        reset.style(style -> style.tooltips(Component.translatable("es.cloth.reset.tips")));
        row.addEventListener(UIEvents.TICK, e -> {
            paint.setActive(state.writable);
            reset.setActive(!state.painting());
        });

        Label saved = new Label();
        saved.setId("es_cloth_saved");
        saved.bindDataSource(SupplierDataSource.of(() -> Component.translatable(
                !state.writable
                        ? "es.cloth.status.read_only"
                        : state.document.isDirty() ? "es.cloth.status.unsaved" : "es.cloth.status.saved")));
        saved.textStyle(
                style -> style.textColor(state.writable ? ColorPattern.LIGHT_GRAY.color : ColorPattern.YELLOW.color)
                        .textAlignVertical(Vertical.CENTER));
        saved.layout(l -> l.flex(1).heightPercent(100));
        row.addChildren(save, copy, paint, simulate, reset, saved);
        return row;
    }

    /** One half of the Paint | Simulate switch: the mode it is in, in yellow. */
    private Button modeButton(ClothEditorState.Mode mode, String id) {
        String key = "es.cloth.mode." + (mode == ClothEditorState.Mode.PAINT ? "paint" : "simulate");
        Button button = new Button();
        button.setText(key).setOnClick(e -> setMode(mode)).setId(id);
        button.style(style -> style.tooltips(Component.translatable(key + ".tips")));
        ClothEditorState.Mode[] shown = {null};
        button.addEventListener(UIEvents.TICK, e -> {
            if (shown[0] != state.mode()) {
                shown[0] = state.mode();
                showOn(button, state.mode() == mode);
            }
        });
        return button;
    }

    /**
     * A button marked as the one in use: green in the editor's theme (the {@code es-cloth-on} class), yellow words as
     * the default a theme without the rule keeps.
     */
    static void showOn(Button button, boolean on) {
        if (on) {
            button.addClass("es-cloth-on");
        } else {
            button.removeClass("es-cloth-on");
        }
        button.textStyle(style -> {
            style.setPipelineState(StyleOrigin.DEFAULT);
            style.textColor(on ? ColorPattern.YELLOW.color : ColorPattern.WHITE.color);
            style.setPipelineState(StyleOrigin.INLINE);
        });
    }

    private UIElement buildStatusBar() {
        UIElement bar = new UIElement();
        bar.addClass("es-cloth-status-bar");
        // One line, always the same height: the message changes as the cursor crosses the cloth, and a message that
        // wrapped onto a second line resized the viewport above it, which shook under the cursor. A long one is cut
        // and rolls on hover instead.
        bar.layout(l -> l.widthPercent(100)
                .height(14)
                .flexDirection(FlexDirection.ROW)
                .alignItems(AlignItems.CENTER)
                .gapAll(4)
                .paddingHorizontal(3)
                .flexShrink(0));
        Label message = new Label();
        message.setId("es_cloth_status");
        message.bindDataSource(SupplierDataSource.of(this::statusText));
        StateTreeWidgets.fit(message);
        message.textStyle(style -> style.textAlignVertical(Vertical.CENTER));
        message.layout(l -> l.height(12));
        int[] colour = {0};
        message.addEventListener(UIEvents.TICK, e -> {
            int wanted = statusIsWarning() ? WARNING : ColorPattern.LIGHT_GRAY.color;
            if (wanted != colour[0]) {
                colour[0] = wanted;
                message.textStyle(style -> style.textColor(wanted));
            }
        });
        Button remap = new Button();
        remap.setText("es.cloth.remap").setOnClick(e -> remap()).setId("es_cloth_remap");
        remap.style(style -> style.tooltips(Component.translatable("es.cloth.remap.tips")));
        remap.layout(l -> l.height(14).flexShrink(0));
        bar.addEventListener(UIEvents.TICK, e -> remap.setDisplay(state.writable && stale()));
        Label stats = new Label();
        stats.setId("es_cloth_stats");
        stats.bindDataSource(SupplierDataSource.of(this::statsText));
        // never more than part of the line: in a narrow window the message on the left is the one that says what to do
        stats.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color)
                .textAlignVertical(Vertical.CENTER)
                .adaptiveWidth(true)
                .textWrap(TextWrap.HOVER_ROLL));
        stats.setOverflowVisible(false);
        stats.layout(l -> l.height(12).flexShrink(0).maxWidthPercent(45));
        bar.addChildren(message, remap, stats);
        return bar;
    }

    /** Whether the mesh has changed since the cloth was painted: its paint no longer lines up with it. */
    public boolean stale() {
        follow();
        return meshStale;
    }

    /** The cloth's mesh as the library has it, looked at again after an edit and once a second for a reimport. */
    @Nullable
    private Mesh mesh() {
        follow();
        return mesh;
    }

    @Nullable
    private Mesh mesh;

    private boolean meshStale;
    private int meshFor = -1;
    private long meshAt;

    private void follow() {
        long now = System.currentTimeMillis();
        if (meshFor == state.document.version() && now - meshAt < 1000) {
            return;
        }
        meshFor = state.document.version();
        meshAt = now;
        mesh = ClothParts.mesh(state.asset().mesh);
        meshStale = mesh != null && state.asset().isStale(mesh);
    }

    private boolean statusIsWarning() {
        Component told = state.message();
        if (told != null) {
            return state.messageIsWarning();
        }
        return stale() || ClothEditorState.allPinned(state.asset()) || mesh() == null;
    }

    /** The part the cloth names that the mesh no longer has, the drawn one first; -1 when it has both. */
    private int missingPart() {
        Mesh mesh = mesh();
        ClothAsset asset = state.asset();
        if (mesh == null) {
            return -1;
        }
        for (int part : new int[] {asset.renderSubmesh, asset.simSubmeshIndex()}) {
            if (ClothAsset.partProblem(mesh, part) == ClothAsset.PartProblem.MISSING) {
                return part;
            }
        }
        return -1;
    }

    /**
     * What the status bar says, the most pressing first: what an action just did (for a few seconds — a Remap Paint
     * that found nothing says so over the mesh it could not fit), a mesh that changed, the value under the cursor, a
     * cloth that cannot move yet, then what the mode's keys do.
     */
    public Component statusText() {
        ClothAsset asset = state.asset();
        if (mesh() == null) {
            return Component.translatable("es.cloth.status.no_mesh");
        }
        Component told = state.message();
        if (told != null) {
            return told;
        }
        if (stale()) {
            int missing = missingPart();
            return missing >= 0
                    ? Component.translatable("es.cloth.status.part_missing", missing + 1)
                    : Component.translatable("es.cloth.status.stale");
        }
        ClothPainter painter = preview.painter();
        if (state.painting()) {
            ClothMask layer = state.layer();
            float value = painter.valueUnderCursor();
            if (!Float.isNaN(value) && state.hasPaintTarget()) {
                return Component.translatable(
                        "es.cloth.status.value", String.format("%.3f", value), painter.targetName());
            }
            if (ClothEditorState.allPinned(asset)) {
                return Component.translatable("es.cloth.status.all_pinned");
            }
            if (!state.hasPaintTarget()) {
                return Component.translatable("es.cloth.status.no_layer");
            }
            if (layer != null && !layer.enabled) {
                return Component.translatable("es.cloth.status.layer_off", layer.name);
            }
            if (painter.picking()) {
                return Component.translatable("es.cloth.status.picking");
            }
            return Component.translatable(
                    "es.cloth.status.tool." + state.tool().name().toLowerCase(java.util.Locale.ROOT));
        }
        if (ClothEditorState.allPinned(asset)) {
            return Component.translatable("es.cloth.status.all_pinned");
        }
        ClothInstance instance = preview.instance();
        if (instance == null || !instance.hasResult()) {
            return Component.translatable(
                    preview.renderers().isEmpty() ? "es.cloth.status.no_body" : "es.cloth.status.building");
        }
        return Component.translatable("es.cloth.status.simulating");
    }

    /** The right of the status bar: the brush while painting, the cloth's counts and cost while simulating. */
    public Component statsText() {
        if (state.painting()) {
            ClothPainter painter = preview.painter();
            return Component.translatable(
                    "es.cloth.stats.brush",
                    String.format("%.3f", ClothViewOptions.radius()),
                    String.format("%.2f", painter.radius()),
                    String.format("%.2f", ClothViewOptions.strength()),
                    String.format("%.2f", ClothViewOptions.hardness()));
        }
        ClothInstance instance = preview.instance();
        ClothBuild build = instance == null ? null : instance.build();
        ClothSimulation simulation = instance == null ? null : instance.simulation();
        if (build == null || simulation == null) {
            return Component.empty();
        }
        int pinned = build.kinematicCount();
        return Component.translatable(
                "es.cloth.stats.simulation",
                build.particleCount() - pinned,
                pinned,
                simulation.lastIterations(),
                String.format("%.2f", instance.lastStepNanos() / 1.0e6));
    }

    // ------------------------------------------------------------------ keys

    /**
     * Ctrl+S saves; H switches between painting and simulating; F frames the body; while painting {@code [} and
     * {@code ]} size the brush, with Ctrl its strength, and Shift+G takes the value under the cursor (off the cloth it
     * presses or lets go of Pick). A text field being typed in keeps its keys.
     */
    private void onKeyDown(UIEvent event) {
        boolean ctrl = event.isCtrlDown(), shift = event.isShiftDown();
        if (event.keyCode == GLFW.GLFW_KEY_S && ctrl) {
            saveDocument();
        } else if (typing(event)) {
            return;
        } else if (event.keyCode == GLFW.GLFW_KEY_H && !ctrl && state.writable) {
            setMode(state.painting() ? ClothEditorState.Mode.SIMULATE : ClothEditorState.Mode.PAINT);
        } else if (event.keyCode == GLFW.GLFW_KEY_F && !ctrl) {
            preview.frame();
        } else if (state.painting()
                && (event.keyCode == GLFW.GLFW_KEY_LEFT_BRACKET || event.keyCode == GLFW.GLFW_KEY_RIGHT_BRACKET)) {
            boolean up = event.keyCode == GLFW.GLFW_KEY_RIGHT_BRACKET;
            if (ctrl) {
                ClothViewOptions.setStrength(ClothViewOptions.strength() + (up ? 0.05f : -0.05f));
            } else {
                ClothViewOptions.setRadius(ClothViewOptions.radius() * (up ? 1.1f : 1 / 1.1f));
            }
        } else if (state.painting() && event.keyCode == GLFW.GLFW_KEY_G && shift && !ctrl) {
            ClothPainter painter = preview.painter();
            // on the cloth it takes the value there at once; off it, it presses or lets go of Pick
            if (Float.isNaN(painter.valueUnderCursor())) {
                painter.setPicking(!painter.picking());
            } else {
                painter.pickValue();
            }
        } else {
            return;
        }
        event.stopPropagation();
    }

    private static boolean typing(UIEvent event) {
        return event.target instanceof TextField
                || event.target != null && event.target.getParent() instanceof TextField;
    }

    public void setMode(ClothEditorState.Mode mode) {
        if (mode == ClothEditorState.Mode.PAINT && !state.writable) {
            return;
        }
        preview.painter().release();
        state.setMode(mode);
        if (mode == ClothEditorState.Mode.SIMULATE) {
            preview.resetSimulation();
        }
    }

    // ------------------------------------------------------------------ edits and undo

    @Override
    public void values(ClothValueEdit edit, Component name) {
        if (!state.writable) {
            edit.undo(state.asset());
            return;
        }
        changed(true);
        Editor editor = getEditor();
        if (editor != null) {
            editor.historyView.pushHistory(
                    name,
                    EditAction.of(
                            () -> {
                                edit.redo(state.asset());
                                changed(true);
                            },
                            () -> {
                                edit.undo(state.asset());
                                changed(true);
                            }),
                    null,
                    false);
        }
    }

    @Override
    public void config(Component name, Object source, boolean built, Runnable mutation) {
        if (!state.writable) {
            return;
        }
        ClothConfig before = state.asset().config.copy();
        mutation.run();
        ClothConfig after = state.asset().config.copy();
        if (before.equals(after)) {
            return;
        }
        configChanged(built);
        Editor editor = getEditor();
        if (editor != null) {
            editor.historyView.pushHistory(
                    name,
                    EditAction.of(
                            () -> {
                                state.asset().config.set(after);
                                configChanged(built);
                            },
                            () -> {
                                state.asset().config.set(before);
                                configChanged(built);
                            }),
                    source,
                    false);
        }
    }

    private void configChanged(boolean built) {
        if (built) {
            state.asset().changed();
        } else {
            preview.configChanged();
        }
        state.document.changed();
        state.notifyChanged();
    }

    @Override
    public void asset(Component name, @Nullable Object source, Runnable mutation) {
        if (!state.writable) {
            return;
        }
        ClothAsset before = state.asset().copy();
        mutation.run();
        if (before.equals(state.asset())) {
            return;
        }
        ClothAsset after = state.asset().copy();
        changed(true);
        Editor editor = getEditor();
        if (editor != null) {
            editor.historyView.pushHistory(
                    name,
                    EditAction.of(
                            () -> {
                                state.asset().set(after);
                                reloaded();
                            },
                            () -> {
                                state.asset().set(before);
                                reloaded();
                            }),
                    source,
                    false);
        }
    }

    private void changed(boolean rebuild) {
        if (rebuild) {
            state.asset().changed();
        }
        state.document.changed();
        state.notifyChanged();
    }

    private void reloaded() {
        preview.painter().release();
        state.document.changed();
        state.notifyReloaded();
    }

    /**
     * The paint carried over to the mesh as it is now — onto the parts it was painted on, found again, by where it was
     * on them — one undo step; the status bar says which parts and how far the paint moved.
     */
    public void remap() {
        Mesh mesh = ClothParts.mesh(state.asset().mesh);
        if (mesh == null) {
            return;
        }
        meshFor = -1;
        ClothAsset.Remap[] done = {null};
        asset(
                Component.translatable("es.cloth.edit.remap"),
                null,
                () -> done[0] = state.asset().remap(mesh));
        ClothAsset.Remap remap = done[0];
        if (remap == null) {
            state.tell(Component.translatable("es.cloth.status.remap_none"), true);
            return;
        }
        String meshRef = state.asset().mesh;
        String moved = String.format("%.3f", remap.moved());
        Component cloth = ClothParts.label(meshRef, mesh, remap.renderSubmesh());
        state.tell(
                remap.simSubmesh() == remap.renderSubmesh()
                        ? Component.translatable("es.cloth.status.remapped", cloth, moved)
                        : Component.translatable(
                                "es.cloth.status.remapped_sim",
                                cloth,
                                ClothParts.label(meshRef, mesh, remap.simSubmesh()),
                                moved),
                false);
        state.notifyReloaded();
    }

    // ------------------------------------------------------------------ document

    public ClothEditorState state() {
        return state;
    }

    public ClothPreviewPanel preview() {
        return preview;
    }

    public void setAssetPath(@Nullable IResourcePath assetPath) {
        this.assetPath = assetPath;
    }

    @Nullable
    public IResourcePath assetPath() {
        return assetPath;
    }

    private Component tabName() {
        String name =
                assetPath == null ? Component.translatable(VIEW_NAME).getString() : AssetLookup.displayName(assetPath);
        MutableComponent text = Component.literal(state.writable && state.document.isDirty() ? name + " *" : name);
        return text;
    }

    public boolean saveDocument() {
        if (!state.writable) {
            return false;
        }
        if (!onSave.test(state.document)) {
            Editor editor = getEditor();
            if (editor != null) {
                Dialog.showNotification("es.cloth.save.failed", "es.cloth.save.write_error", null)
                        .show(editor);
            }
            return false;
        }
        state.document.markSaved();
        return true;
    }

    private void releasePanes() {
        preview.dispose();
        for (View pane : panes) {
            DocumentPanes.release(pane);
        }
    }

    @Override
    protected void onClose() {
        if (!state.document.isDirty() || !state.writable) {
            releasePanes();
            closeImmediately();
            return;
        }
        Dialog.showCancelableCheck(
                        "Dialog.notify",
                        "view.save_before_close.info",
                        save -> {
                            if (save && !saveDocument()) {
                                return;
                            }
                            releasePanes();
                            closeImmediately();
                        },
                        () -> {})
                .show(this);
    }
}
