package com.lowdragmc.entitystudio.gui.editor.calculation;

import com.google.common.util.concurrent.Runnables;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.nbt.CompoundTag;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * <b>The damage-formula editor</b> — Unreal's Execution Calculation Blueprint editor, in the two
 * panes that matter (doc 33 §24):
 *
 * <pre>
 * ┌────────────────────────────────────┬──────────────┐
 * │  Calculation graph                 │   Details    │
 * │  (Event Calculate, Capture,        │   (what it   │
 * │   Set By Caller, Add Output …)     │    may read, │
 * │                                    │    scoped)   │
 * └────────────────────────────────────┴──────────────┘
 * </pre>
 *
 * <p>⚠️⚠️⚠️ <b>The Details pane is why this view exists.</b> A calculation was a bare
 * {@code GraphResource} — the stock graph editor and nothing else — which is <b>the same shape M4's
 * first ability had and was rejected for</b>, in the same milestone. Unreal's calculation classes
 * carry {@code EditDefaultsOnly} properties shown beside the Blueprint; a graph-only editor has
 * nowhere to put them, so they were simply missing.
 *
 * <p>⚠️ One Save, for both halves — see {@link CalculationGraphEditorView#serializeGraph()}.
 */
public class CalculationEditorView extends View {

    private static final String VIEW_NAME = "entitystudio.view.calculation";

    private final CalculationDocument document;
    private final CalculationGraphEditorView graphEditor;
    private final Inspector inspector = new Inspector();
    /** Our own panes, so nothing from the surrounding editor can be docked in here. */
    private final Set<View> panes = new HashSet<>();
    @Nullable
    private IResourcePath assetPath;

    public CalculationEditorView(CalculationDocument document, Consumer<CompoundTag> onSaved) {
        super(VIEW_NAME, Icons.NODE);
        this.document = document;
        this.graphEditor = new CalculationGraphEditorView(document);
        setDynamicName(this::tabName);

        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        inspector.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });

        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        rootWindow.setViewFilter(panes::contains);
        var columns = rootWindow
                .splitStyle(style -> style.percentage(74).minPercentage(30).maxPercentage(92))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow graphWindow = columns.getFirst().setImmortal(true);
        SplittableWindow detailsWindow = columns.getSecond().setImmortal(true);

        graphEditor.setDynamicName(graphEditor::tabName);
        dock(graphWindow, graphEditor);
        dock(detailsWindow, pane("es.calculation.details.title", Icons.SETTINGS, inspector));
        addChild(rootWindow);

        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view
                    && panes.contains(view)) {
                e.stopPropagation();
            }
        });

        document.setOnChanged(graphEditor::markAsDirty);
        graphEditor.loadGraph(document.graph(), onSaved);
        addEventListener(UIEvents.ADDED, e -> inspector.inspect(document, null, () -> { }));
    }

    private static View pane(String name, com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture icon,
                             com.lowdragmc.lowdraglib2.gui.ui.UIElement content) {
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

    /** ⚠️ Closing a clean formula asks nothing — {@code View.onClose()} would ask unconditionally. */
    @Override
    protected void onClose() {
        if (!graphEditor.isDirty()) {
            graphEditor.clear();
            removeSelf();
            return;
        }
        Dialog.showCancelableCheck("Dialog.notify", "view.save_before_close.info",
                save -> {
                    if (save) {
                        graphEditor.notifySaved();
                    }
                    graphEditor.clear();
                    removeSelf();
                }, Runnables.doNothing()).show(getModularUI());
    }

    /** The asset's name, as the other document editors' tabs say it, with the unsaved marker. */
    private net.minecraft.network.chat.Component tabName() {
        String name = assetPath == null ? net.minecraft.network.chat.Component.translatable(VIEW_NAME).getString()
                : com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.displayName(assetPath.getPathWithType());
        return net.minecraft.network.chat.Component.literal(graphEditor.isDirty() ? name + " *" : name);
    }

    /** Where it was opened from — and, renamed, where it is now; the tab follows. */
    public void setAssetPath(@Nullable IResourcePath path) {
        assetPath = path;
        graphEditor.setRootPath(path);
    }

    /** The document this view edits — used by the client autotest harness. */
    public CalculationDocument document() {
        return document;
    }

    public CalculationGraphEditorView graphEditor() {
        return graphEditor;
    }

    /** The Details pane — for the harness, which asserts what it is showing. */
    public Inspector inspector() {
        return inspector;
    }
}
