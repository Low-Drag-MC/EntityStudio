package com.lowdragmc.entitystudio.gui.editor.ability;

import com.google.common.util.concurrent.Runnables;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.appliedenergistics.yoga.YogaEdge;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * <b>The Gameplay Ability editor</b> — Unreal's ability Blueprint editor, in the two panes that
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
 * <p>⚠️⚠️ <b>The Details pane is the point of this view.</b> An ability's class defaults spent one
 * commit as options on the {@code Activate Ability} node, which was the cheap way and wrong twice:
 * they are the <b>asset's</b> properties, not a node's, and deleting the entry node took the only
 * place to edit them with it. Unreal shows them in a Details panel beside the graph; so does the
 * Animation Blueprint next door; so does this.
 *
 * <p>⚠️ One Save, for both halves. {@link AbilityGraphEditorView#serializeGraph()} writes the whole
 * document, so an edit on the right dirties the same button a moved node does and there is no way
 * to write half an ability.
 */
public class AbilityEditorView extends View {

    private static final String VIEW_NAME = "entitystudio.view.ability";

    private final AbilityDocument document;
    private final AbilityGraphEditorView graphEditor;
    private final Inspector inspector = new Inspector();
    /** Our own panes, so nothing from the surrounding editor can be docked in here and destroyed with it. */
    private final Set<View> panes = new HashSet<>();
    @Nullable
    private IResourcePath assetPath;

    public AbilityEditorView(AbilityDocument document, Consumer<CompoundTag> onSaved) {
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

        // Belt and braces on top of the view filter: a drop no inner window claims keeps bubbling,
        // and the editor's own centre window would happily take one of our panes.
        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view
                    && panes.contains(view)) {
                e.stopPropagation();
            }
        });

        // any edit in the Details pane dirties the document's one Save button
        document.setOnChanged(graphEditor::markAsDirty);
        graphEditor.loadGraph(document.graph(), onSaved);
        // ⚠️⚠️ The Details pane is shown from the start and never emptied: unlike the Animation
        // Blueprint's inspector, which follows a selection, this one always inspects the same thing —
        // the ability. There is nothing else it could show, and a pane that is blank until you click
        // the right node is how the class defaults got lost the first time.
        //
        // ⚠️ On ADDED rather than in the constructor, which is also what the ABP does: a pane that
        // is re-docked gets its contents back, and nothing here depends on construction order.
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

    /**
     * ⚠️⚠️ <b>Closing a clean ability asks nothing.</b>
     *
     * <p>{@code View.onClose()} — the base — shows a confirm dialog <b>unconditionally</b>, with no
     * idea whether anything was edited, so an ability opened and closed again asked "are you sure"
     * for nothing. Every other document editor in this project overrides it ({@code ABPEditorView},
     * {@code ClipEditorView}); this one did not, which is the whole of that bug.
     *
     * <p>Dirty, it asks the question worth asking — save first? — rather than "are you sure".
     */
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

    /**
     * The asset's name, as a montage's or a blueprint's tab says it — two abilities open at once were two tabs called
     * Ability — with the unsaved marker.
     */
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
    public AbilityDocument document() {
        return document;
    }

    public AbilityGraphEditorView graphEditor() {
        return graphEditor;
    }

    /** The Details pane — for the client autotest harness, which asserts what it is showing. */
    public Inspector inspector() {
        return inspector;
    }
}
