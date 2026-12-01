package com.lowdragmc.entitystudio.gui.editor.ability;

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
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

/**
 * The Gameplay Ability editor — Unreal's ability Blueprint editor, in the two panes that
 * matter (doc 33 §13.8):
 *
 * <pre>
 * ┌────────────────────────────────────┬──────────────┐
 * │  Ability graph                     │   Details    │
 * │  (Activate / On End, the tasks,    │   (tags,     │
 * │   the whole script library)        │    costs,    │
 * │                                    │    cooldown) │
 * └────────────────────────────────────┴──────────────┘
 * </pre>
 *
 * <p>The Details pane holds the ability's class defaults — the asset's properties, not a node's —
 * beside the graph, as Unreal's does.
 *
 * <p>One Save, for both halves: {@link AbilityGraphEditorView#serializeGraph()} writes the whole
 * document, so an edit on the right dirties the same button a moved node does.
 */
public class AbilityEditorView extends View implements DocumentSave {

    private static final String VIEW_NAME = "es.view.ability";

    private final AbilityDocument document;
    private final AbilityGraphEditorView graphEditor;
    private final Inspector inspector = new Inspector();
    /** Our own panes, so nothing from the surrounding editor can be docked in here and destroyed with it. */
    private final Set<View> panes = new HashSet<>();

    @Nullable
    private IResourcePath assetPath;

    /** @param save writes the payload back; false when it did not reach the library, which leaves the tab dirty */
    public AbilityEditorView(AbilityDocument document, Predicate<CompoundTag> save) {
        super(VIEW_NAME, Icons.NODE);
        this.document = document;
        this.graphEditor = new AbilityGraphEditorView(document);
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
        dock(detailsWindow, pane("es.ability.details.title", Icons.SETTINGS, inspector));
        addChild(rootWindow);

        // on top of the view filter: a drop no inner window claims keeps bubbling, and the editor's own
        // centre window would take one of our panes
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view && panes.contains(view)) {
                e.stopPropagation();
            }
        });

        // any edit in the Details pane dirties the document's one Save button
        document.setOnChanged(graphEditor::markAsDirty);
        graphEditor.loadGraph(document.graph(), payload -> {
            if (!save.test(payload)) {
                graphEditor.saveFailed();
            }
        });
        // The Details pane always inspects the ability itself, never a selection. On ADDED rather
        // than in the constructor, as the ABP does, so a re-docked pane gets its contents back.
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

    /**
     * Closing a clean ability asks nothing; a dirty one asks "save first?". Overridden, as in
     * {@code ABPEditorView} and {@code ClipEditorView}, because the base {@code View.onClose()} shows
     * a confirm dialog unconditionally.
     */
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
                                if (graphEditor.isDirty()) {
                                    return; // the write failed and said so; closing would lose the edits
                                }
                            }
                            graphEditor.clear();
                            removeSelf();
                        },
                        Runnables.doNothing())
                .show(getModularUI());
    }

    /** The asset's name, as a montage's or a blueprint's tab says it, with the unsaved marker. */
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
}
