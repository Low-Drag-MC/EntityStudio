package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.google.common.util.concurrent.Runnables;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.DocumentSave;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

/**
 * A state tree node graph's editor — Unreal's Blueprint editor on a StateTree task, condition, evaluator or
 * consideration, in two panes (doc 52 §4.5):
 *
 * <pre>
 * ┌────────────────────────────────────┬──────────────┐
 * │  Node graph                        │   Details    │
 * │  (its entries, its variables —     │   (class     │
 * │   each saying what it is to a tree)│    settings) │
 * └────────────────────────────────────┴──────────────┘
 * </pre>
 *
 * <p>One Save for both halves — see {@link StateTreeGraphNodeGraphView#serializeGraph()}.
 */
public class StateTreeGraphNodeEditorView extends View implements DocumentSave {

    private static final String VIEW_NAME = "es.view.state_tree_node";

    private final StateTreeGraphNodeDocument document;
    private final StateTreeGraphNodeGraphView graphEditor;
    private final Inspector inspector = new Inspector();
    /** Our own panes, so nothing from the surrounding editor can be docked in here. */
    private final Set<View> panes = new HashSet<>();

    @Nullable
    private IResourcePath assetPath;

    public StateTreeGraphNodeEditorView(StateTreeGraphNodeDocument document, Consumer<CompoundTag> onSaved) {
        super(VIEW_NAME, Icons.NODE);
        this.document = document;
        this.graphEditor = new StateTreeGraphNodeGraphView(document);
        setDynamicName(this::tabName);
        setId("es_st_node_editor");

        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        inspector.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        inspector.setId("es_st_node_details");

        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        rootWindow.setViewFilter(panes::contains);
        var columns = rootWindow
                .splitStyle(style -> style.percentage(74).minPercentage(30).maxPercentage(92))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow graphWindow = columns.getFirst().setImmortal(true);
        SplittableWindow detailsWindow = columns.getSecond().setImmortal(true);

        graphEditor.setDynamicName(graphEditor::tabName);
        dock(graphWindow, graphEditor);
        dock(detailsWindow, pane("es.state_tree_node.details.title", Icons.SETTINGS, inspector));
        addChild(rootWindow);

        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view && panes.contains(view)) {
                e.stopPropagation();
            }
        });

        document.setOnChanged(graphEditor::markAsDirty);
        graphEditor.loadGraph(document.graph(), onSaved);
        addEventListener(UIEvents.ADDED, e -> inspector.inspect(document, null, () -> {}));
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

    @Override
    public boolean saveDocument() {
        graphEditor.notifySaved();
        return true;
    }

    /** Closing a clean one asks nothing; {@code View.onClose()} would ask unconditionally. */
    @Override
    protected void onClose() {
        if (!graphEditor.isDirty()) {
            graphEditor.clear();
            removeSelf();
            return;
        }
        Dialog.showCancelableCheck(
                        "Dialog.notify",
                        "view.save_before_close.info",
                        save -> {
                            if (save) {
                                graphEditor.notifySaved();
                            }
                            graphEditor.clear();
                            removeSelf();
                        },
                        Runnables.doNothing())
                .show(getModularUI());
    }

    /** The asset's name, as the other document editors' tabs say it, with the unsaved marker. */
    private Component tabName() {
        String name =
                assetPath == null ? Component.translatable(VIEW_NAME).getString() : AssetLookup.displayName(assetPath);
        return Component.literal(graphEditor.isDirty() ? name + " *" : name);
    }

    /** Where it was opened from — and, renamed, where it is now; the tab follows. */
    public void setAssetPath(@Nullable IResourcePath path) {
        assetPath = path;
        graphEditor.setRootPath(path);
    }

    public StateTreeGraphNodeDocument document() {
        return document;
    }

    public StateTreeGraphNodeGraphView graphEditor() {
        return graphEditor;
    }
}
