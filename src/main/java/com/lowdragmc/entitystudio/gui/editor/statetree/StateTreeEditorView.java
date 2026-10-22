package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDataHandle;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorStructs;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorValidation;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.configurator.StepwiseEdits;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourcePages;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeGraphNodeResource;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphCondition;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphConsideration;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphTask;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * <b>The State Tree editor</b> — Unreal's StateTree asset editor ({@code StateTreeEditor.cpp}, research {@code ue-editor.md}
 * §1), its default layout kept:
 *
 * <pre>
 * ┌───────────────┬──────────────────────────────┬────────────────┐
 * │ Asset Details │  States                      │  Details       │
 * │ schema,       │  (the tree of states)        │  (the selected │
 * │ parameters,   ├──────────────────────────────┤   state)       │
 * │ global nodes  │  Compiler Results            │                │
 * └───────────────┴──────────────────────────────┴────────────────┘
 * </pre>
 *
 * <p>The toolbar's Compile (F7) shows Unreal's status — edited since the last compile, failed, or good — and opens the
 * Compiler Results when a compile fails; Save on Compile is Unreal's setting (Never / On Success / Always). Saving does not
 * compile: the game compiles the saved tree when it reads it.
 *
 * <h2>Undo</h2>
 *
 * <p>Document snapshots, as the skeleton and clip editors: one edit is one step, whatever it touched, and the selection is
 * no step (Unreal's is not transacted either).
 */
public class StateTreeEditorView extends View {

    private static final String VIEW_NAME = "es.state_tree.editor.title";
    /** Unreal's Save on Compile: 0 never, 1 on success only, 2 always ({@code StateTreeEditorSettings.h:38-40}). */
    static final String SAVE_ON_COMPILE = "state_tree.save_on_compile";

    private final StateTreeDocument document;
    /** @return true when the tree reached its file — a failed save must not clear the dirty flag. */
    private final Predicate<CompoundTag> onSave;
    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    private final StateTreeStatesPanel states;
    private final StateTreeDetailsPanel details;
    private final StateTreeAssetDetailsPanel assetDetails;
    private final StateTreeCompilerResultsPanel results;
    private final View resultsPane;

    @Nullable
    private IResourcePath assetPath;
    private int savedVersion;
    @Nullable
    private CompoundTag pendingBefore;
    /** The tree after the last recorded step — what {@link #recordChange} goes back to. */
    @Nullable
    private CompoundTag lastSnapshot;
    /** What the tree's nodes were made from as the tree last took them — {@link #followSavedAssets}. */
    private Map<UUID, Object> sourceAssets;
    private int ticks;

    public StateTreeEditorView(StateTreeDocument document, Predicate<CompoundTag> onSave) {
        super(VIEW_NAME, Icons.WIDGET_GROUP);
        this.document = document;
        this.onSave = onSave;
        this.savedVersion = document.version();
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });

        this.states = new StateTreeStatesPanel(this);
        this.details = new StateTreeDetailsPanel(this);
        this.assetDetails = new StateTreeAssetDetailsPanel(this);
        this.results = new StateTreeCompilerResultsPanel(this);

        addChild(buildToolbar());

        SplittableWindow root = new SplittableWindow().setImmortal(true);
        // ⚠️ flex(1), not the 100% height a SplittableWindow gives itself: the toolbar row is above it
        root.layout(l -> l.heightAuto().flex(1));
        root.setViewFilter(panes::contains);
        var columns = root.splitStyle(style -> style.percentage(20).minPercentage(10).maxPercentage(45))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow left = columns.getFirst().setImmortal(true);
        var rest = columns.getSecond().setImmortal(true)
                .splitStyle(style -> style.percentage(63).minPercentage(30).maxPercentage(90))
                .splitNew(YogaEdge.LEFT);
        var centre = rest.getFirst().setImmortal(true)
                .splitStyle(style -> style.percentage(78).minPercentage(30).maxPercentage(95))
                .splitNew(YogaEdge.TOP);
        SplittableWindow right = rest.getSecond().setImmortal(true);

        View assetPane = pane("es.state_tree.editor.pane.asset_details", Icons.SETTINGS, assetDetails);
        dock(left, assetPane);
        // Unreal's left stack: Asset Details in front, Outliner and Statistics behind it (StateTreeEditor.cpp:184-190);
        // its Outliner shares the States tab's icon
        dock(left, pane("es.state_tree.editor.pane.outliner", Icons.WIDGET_GROUP, new StateTreeOutlinerPanel(this, states)));
        dock(left, pane("es.state_tree.editor.pane.statistics", Icons.SORT, new StateTreeStatisticsPanel(this)));
        dock(centre.getFirst().setImmortal(true), pane("es.state_tree.editor.pane.states", Icons.WIDGET_GROUP, states));
        resultsPane = pane("es.state_tree.editor.pane.compiler_results", Icons.INFORMATION, results);
        dock(centre.getSecond().setImmortal(true), resultsPane);
        // Unreal's bottom stack: Compiler Results, Find, Debugger, Bindings (:204-210)
        dock(centre.getSecond(), pane("es.state_tree.editor.pane.find", Icons.FILTER, new StateTreeFindPanel(this)));
        dock(centre.getSecond(), pane("es.state_tree.editor.pane.bindings", Icons.LINK, new StateTreeBindingsPanel(this)));
        dock(right, pane("es.state_tree.editor.pane.details", Icons.SETTINGS, details));
        // the tabs Unreal keeps closed until its Window menu opens them are here behind the ones it shows (doc 52 §3.9)
        if (assetPane.getViewContainer() != null) {
            assetPane.getViewContainer().selectView(assetPane);
        }
        if (resultsPane.getViewContainer() != null) {
            resultsPane.getViewContainer().selectView(resultsPane);
        }
        addChild(root);

        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view && panes.contains(view)) {
                e.stopPropagation();
            }
        });
        // focusable, so a click anywhere in the document brings F7 and Ctrl+S here
        setFocusable(true);
        addEventListener(UIEvents.KEY_DOWN, this::onKeyDown);
        setDynamicName(this::tabName);
        lastSnapshot = document.snapshot();
        document.onReloaded(() -> lastSnapshot = document.snapshot());
        sourceAssets = StateTreeEditorValidation.sourceAssets(document.data());
        // a few times a second, as the panels poll what they show: shown, an asset saved meanwhile is followed then
        addEventListener(UIEvents.TICK, e -> {
            if (++ticks % 10 == 0) {
                followSavedAssets();
            }
        });

        // Unreal compiles a tree on opening when it has no good compile to show (StateTreeEditorModule.cpp:341-350)
        document.compile();
    }

    // ------------------------------------------------------------------ construction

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
        row.layout(l -> {
            l.widthPercent(100);
            l.height(18);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(3);
            l.paddingHorizontal(3);
        });

        UIElement status = new UIElement();
        status.setId("es_state_tree_compile_status");
        status.layout(l -> {
            l.width(8);
            l.height(8);
        });
        status.style(style -> style.backgroundTexture(DynamicTexture.of(() -> switch (document.compileStatus()) {
            case UNKNOWN -> new ColorRectTexture(0xFFB0A040);
            case ERROR -> new ColorRectTexture(0xFFD04040);
            case GOOD -> new ColorRectTexture(0xFF40B050);
        })));
        status.style(style -> style.tooltips(Component.translatable("es.state_tree.editor.compile.status.tips")));

        Button compile = new Button();
        compile.setText("es.state_tree.editor.compile").setOnClick(e -> compile()).setId("es_state_tree_compile");
        compile.style(style -> style.tooltips(Component.translatable("es.state_tree.editor.compile.tips")));

        Button options = new Button();
        options.setText("▾").setOnClick(e -> openCompileOptions(e)).setId("es_state_tree_compile_options");
        options.style(style -> style.tooltips(Component.translatable("es.state_tree.editor.save_on_compile")));

        // Unreal's New Task / New Condition / New Consideration, after the compile section (StateTreeEditorModeToolkit.cpp:326-438)
        Button newTask = newNodeButton(StateTreeNodeTypes.Kind.TASK, "es_state_tree_new_task",
                "es.state_tree.editor.new_task", "es.state_tree.editor.new_task.tips");
        Button newCondition = newNodeButton(StateTreeNodeTypes.Kind.CONDITION, "es_state_tree_new_condition",
                "es.state_tree.editor.new_condition", "es.state_tree.editor.new_condition.tips");
        Button newConsideration = newNodeButton(StateTreeNodeTypes.Kind.CONSIDERATION, "es_state_tree_new_consideration",
                "es.state_tree.editor.new_consideration", "es.state_tree.editor.new_consideration.tips");

        Button save = new Button();
        save.setText("es.state_tree.editor.save").setOnClick(e -> saveDocument()).setId("es_state_tree_save");
        save.style(style -> style.tooltips(Component.translatable(document.writable
                ? "es.state_tree.editor.save.tips" : "es.state_tree.editor.read_only")));
        row.addEventListener(UIEvents.TICK, e -> {
            save.setActive(document.writable && isDirty());
            // each while the schema allows a node of its kind written as a graph (:336-353)
            newTask.setDisplay(allows(StateTreeGraphTask.class));
            newCondition.setDisplay(allows(StateTreeGraphCondition.class));
            newConsideration.setDisplay(allows(StateTreeGraphConsideration.class));
        });

        Label label = new Label();
        label.setId("es_state_tree_status");
        label.bindDataSource(SupplierDataSource.of(() -> Component.translatable(document.writable
                ? (isDirty() ? "es.state_tree.editor.status.unsaved" : "es.state_tree.editor.status.saved")
                : "es.state_tree.editor.read_only")));
        label.textStyle(style -> style.textColor(document.writable ? ColorPattern.LIGHT_GRAY.color
                : ColorPattern.YELLOW.color).textAlignVertical(Vertical.CENTER));
        label.layout(l -> l.flex(1).heightPercent(100));

        row.addChildren(status, compile, options, newTask, newCondition, newConsideration, save, label);
        return row;
    }

    private Button newNodeButton(StateTreeNodeTypes.Kind kind, String id, String nameKey, String tipsKey) {
        Button button = new Button();
        button.setText(nameKey).setOnClick(e -> newNodeGraph(kind)).setId(id);
        button.style(style -> style.tooltips(Component.translatable(tipsKey)));
        return button;
    }

    private boolean allows(Class<? extends StateTreeNodeBase> node) {
        return document.data().schema == null || document.data().schema.isNodeAllowed(node);
    }

    /**
     * Unreal's New Task / Condition / Consideration picked ({@code StateTreeEditorModeToolkit.cpp:537-587}): saved where the
     * author says — the tree's folder and "{@code <base>_New}" to begin with, a name already taken refused — and opened in
     * its editor; the tree is left as it is. ⚠️ Unreal first picks the parent class among the base and its Blueprint
     * children; a graph has no parent but its kind, so there is nothing to pick.
     */
    private void newNodeGraph(StateTreeNodeTypes.Kind kind) {
        Editor editor = getEditor();
        if (editor == null) {
            return;
        }
        String suffix = StateTreeGraphNodeResource.INSTANCE.getFileExtension();
        // the asset's name alone, as Unreal's dialog offers it: the file's type is put on as it is saved
        File first = new File(treeFolder(), switch (kind) {
            case TASK -> "StateTreeTask";
            case CONDITION -> "StateTreeCondition";
            case EVALUATOR -> "StateTreeEvaluator";
            case CONSIDERATION -> "StateTreeConsideration";
            // Unreal has no Blueprint property function
            case PROPERTY_FUNCTION -> throw new IllegalArgumentException("a property function is not written as a graph");
        } + "_New");
        Dialog.showFileDialog("es.state_tree.editor.new_node.title", LDLib2.getAssetsDir(), false, first,
                Dialog.suffixFilter(suffix), picked -> {
                    if (picked == null || picked.isDirectory()) {
                        return;
                    }
                    File file = picked.getName().endsWith(suffix) ? picked
                            : new File(picked.getParentFile(), picked.getName() + suffix);
                    if (file.exists()) {
                        Dialog.showNotification("es.state_tree.editor.new_node.title", "es.state_tree.editor.new_node.taken",
                                null).show(editor);
                        return;
                    }
                    var listed = ResourceFolders.find(StateTreeGraphNodeResource.INSTANCE, file.getParentFile());
                    if (listed != null) {
                        createNodeGraph(editor, listed, file, kind);
                        return;
                    }
                    // a folder no page lists: only a listed one's graphs are offered to a tree, so the folder is listed or
                    // nothing is made — asked first, as an import asks (doc 45)
                    Dialog.showCheckBox("es.state_tree.editor.new_node.title", "es.state_tree.editor.new_node.list_folder",
                            list -> {
                                if (list) {
                                    createNodeGraph(editor, ResourceFolders.at(StateTreeGraphNodeResource.INSTANCE,
                                            file.getParentFile()), file, kind);
                                }
                            }).show(editor);
                }).show(editor);
    }

    /**
     * The new graph written, the pages that list its folder told (Unreal's {@code AssetCreated}), and opened in its editor.
     */
    private static void createNodeGraph(Editor editor, FileResourceProvider<CompoundTag> provider, File file,
                                        StateTreeNodeTypes.Kind kind) {
        IResourcePath path = new FilePath(file);
        if (!provider.addResource(path, StateTreeGraphNodeDocument.newPayload(kind))) {
            Dialog.showNotification("es.state_tree.editor.new_node.title", "es.state_tree.editor.new_node.write_error",
                    null).show(editor);
            return;
        }
        ResourcePages.refresh(editor, StateTreeGraphNodeResource.INSTANCE, provider);
        var container = StateTreeGraphNodeResource.INSTANCE.createResourceProviderContainer(provider);
        container.setEditor(editor);
        container.editResource(path);
    }

    /** Where the tree's file is — the library's own folder for a tree with none. */
    private File treeFolder() {
        if (assetPath instanceof FilePath path && path.file.getParentFile() != null) {
            return path.file.getParentFile();
        }
        var library = ResourceFolders.library(StateTreeGraphNodeResource.INSTANCE);
        return library != null ? library.resourceLocation : new File(ResourceFolders.root(), ResourceFolders.LIBRARY);
    }

    /**
     * An asset a node is made from was saved — Unreal reinstancing a Blueprint node's objects as its Blueprint compiles
     * ({@code FCompilerManagerImpl::HandleObjectsReinstanced}, research {@code ue-blueprint-nodes.md} §10): the tree validated
     * again — a bag node's data made its node's new layout, what no author changed at its new defaults, bindings following
     * renamed properties — every panel shown again and the compile out of date. No step of its own, as reinstancing is no
     * transaction; unsaved only when the tree itself changed: its file, which keeps a node's values only where they differ
     * from the defaults, says something else now. Compared node by node: one that came or went is the tree's own edit, and one made from another object that
     * says the same — its file read again, nobody having changed it — no save; an edit between a save and its follow takes
     * nothing down, so it cannot swallow the follow.
     */
    private void followSavedAssets() {
        Map<UUID, Object> now = StateTreeEditorValidation.sourceAssets(document.data());
        boolean changed = false;
        for (var entry : now.entrySet()) {
            Object was = sourceAssets.get(entry.getKey());
            changed |= was != null && was != entry.getValue() && !was.equals(entry.getValue());
        }
        sourceAssets = now;
        if (!changed) {
            return;
        }
        boolean saved = !isDirty();
        CompoundTag before = document.snapshot();
        // the history goes on from the tree as it is now: the view's reload listener takes the snapshot
        document.reload();
        if (saved && before.equals(lastSnapshot)) {
            savedVersion = document.version();
        }
    }

    private void openCompileOptions(UIEvent event) {
        Editor editor = getEditor();
        if (editor == null) {
            return;
        }
        int current = (int) EditorPrefs.number(SAVE_ON_COMPILE, 0);
        var menu = TreeBuilder.Menu.start();
        String[] keys = {"es.state_tree.editor.save_on_compile.never", "es.state_tree.editor.save_on_compile.success",
                "es.state_tree.editor.save_on_compile.always"};
        for (int i = 0; i < keys.length; i++) {
            int choice = i;
            menu.leaf(choice == current ? Icons.RADIOBOX_MARKED : Icons.RADIOBOX_BLANK, keys[i],
                    () -> EditorPrefs.setNumber(SAVE_ON_COMPILE, choice));
        }
        menu.crossLine();
        // Unreal's File ▸ Developer ▸ Settings ▸ Display Nodes IDs (StateTreeEditor.cpp:401-462): the asset editor's own menu,
        // here its compile menu; always there (Unreal's only with an IDE installed)
        menu.branch("es.state_tree.editor.developer", sub -> sub.leaf(StateTreeEditorSettings.displayIds()
                        ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK, "es.state_tree.editor.display_ids",
                () -> StateTreeEditorSettings.setDisplayIds(!StateTreeEditorSettings.displayIds())));
        editor.openMenu(event.x, event.y, menu);
    }

    // ------------------------------------------------------------------ keys

    /** F7 compiles and Ctrl+S saves, wherever in the editor the focus is. */
    private void onKeyDown(UIEvent event) {
        if (event.keyCode == GLFW.GLFW_KEY_F7) {
            compile();
            event.stopPropagation();
        } else if (event.keyCode == GLFW.GLFW_KEY_S && event.isCtrlDown()) {
            saveDocument();
            event.stopPropagation();
        }
    }

    // ------------------------------------------------------------------ the document

    public StateTreeDocument document() {
        return document;
    }

    /**
     * Unreal's {@code BringNodeToFocus} ({@code StateTreeViewModel.cpp:1538-1542}): {@code stateId} the one state selected, its
     * node or transition {@code itemId} brought into view in Details and lit.
     */
    void focusItem(UUID stateId, UUID itemId) {
        document.select(List.of(stateId));
        details.focus(itemId);
    }

    /**
     * Find's double-click — Unreal's {@code BringNodeToFocus} ({@code SStateTreeFind.cpp:570-599}): the state selected — none
     * for what is global, which clears the selection — and the node, if there is one, lit in Details (a global one in Asset
     * Details).
     */
    void focusFound(@Nullable UUID stateId, @Nullable UUID nodeId) {
        details.clearLight();
        assetDetails.clearLight();
        document.select(stateId == null ? List.of() : List.of(stateId));
        if (nodeId == null) {
            return;
        }
        if (stateId != null) {
            details.focus(nodeId);
        } else {
            assetDetails.focusPath(PropertyBindingPath.empty(nodeId), "es_st_node_" + nodeId);
        }
    }

    /**
     * Unreal's {@code BringBindingPathToFocus} ({@code StateTreeViewModel.cpp:1544-1556}; the handler
     * {@code StateTreeEditorMode.cpp:544-973}): a struct of a state selects that state and brings the property into view in
     * Details; a global one leaves the selection as it is and brings it into view in Asset Details; a context's gets nothing.
     * A new request puts out the last one's light in both panels first.
     */
    void focusBindingPath(PropertyBindingPath path) {
        details.clearLight();
        assetDetails.clearLight();
        StateTreeEditorStructs.Struct struct = path.structId() == null ? null
                : StateTreeEditorStructs.find(document.data(), path.structId());
        if (struct == null || struct.kind() == StateTreeDataHandle.Source.CONTEXT) {
            return;
        }
        String first = path.isEmpty() ? null : path.segments().getFirst().name();
        String fallback = switch (struct.kind()) {
            case STATE_PARAMETER -> first == null ? "es_st_category_state_parameters" : "es_st_parameter_value_state_" + first;
            case GLOBAL_PARAMETER -> first == null ? "es_st_category_root_parameters" : "es_st_parameter_value_root_" + first;
            case STATE_EVENT -> "es_st_payload_state";
            case TRANSITION_EVENT, NONE -> struct.transition() == null ? null : "es_st_transition_" + struct.transition().id;
            default -> struct.node() == null ? null : "es_st_node_" + struct.node().id;
        };
        if (struct.state() != null) {
            document.select(List.of(struct.state().id));
            details.focusPath(path, fallback);
        } else {
            assetDetails.focusPath(path, fallback);
        }
    }

    public boolean isDirty() {
        return document.version() != savedVersion;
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
                : AssetLookup.displayName(assetPath);
        return Component.literal(document.writable && isDirty() ? name + " *" : name);
    }

    /** Writes the tree back — its rows' open or closed state with it, as Unreal's Save does. */
    public boolean saveDocument() {
        if (!document.writable) {
            return false;
        }
        if (!onSave.test(document.toPayload())) {
            Editor editor = getEditor();
            if (editor != null) {
                Dialog.showNotification("es.state_tree.editor.save.failed", "es.state_tree.editor.save.write_error",
                        null).show(editor);
            }
            return false;
        }
        savedVersion = document.version();
        return true;
    }

    /**
     * Unreal's Compile ({@code StateTreeEditorMode.cpp:421-474}): the results listed, their pane brought forward when the
     * compile failed, then Save on Compile.
     */
    public boolean compile() {
        boolean ok = document.compile();
        if (!ok) {
            ViewContainer container = resultsPane.getViewContainer();
            if (container != null) {
                container.selectView(resultsPane);
            }
        }
        int saveOn = (int) EditorPrefs.number(SAVE_ON_COMPILE, 0);
        if (document.writable && isDirty() && (saveOn == 2 || saveOn == 1 && ok)) {
            saveDocument();
        }
        return ok;
    }

    // ------------------------------------------------------------------ undo-aware editing

    private void beginEdit() {
        if (pendingBefore == null) {
            pendingBefore = document.snapshot();
        }
    }

    /**
     * Ends the edit begun by {@link #beginEdit()}: the tree validated, one history entry for all of it — made through
     * {@code source} right after another of the same source's under the same name, the two are one entry: a row edited again
     * and again (a number typed digit by digit, a wheel turned notch by notch) is one step, as Unreal's drag of a number is
     * one transaction.
     */
    private void commitEdit(Component name, @Nullable Object source) {
        CompoundTag before = pendingBefore;
        pendingBefore = null;
        if (before == null) {
            return;
        }
        document.changed();
        CompoundTag after = document.snapshot();
        lastSnapshot = after;
        if (!before.equals(after)) {
            record(name, before, after, source);
        }
    }

    /** One self-contained edit: snapshot, change, record. Nothing when the tree cannot be written. */
    public void edit(String nameKey, Runnable mutation) {
        edit(nameKey, null, mutation);
    }

    /** {@link #edit(String, Runnable)} made through {@code source} — see {@link #commitEdit(Component, Object)}. */
    public void edit(String nameKey, @Nullable Object source, Runnable mutation) {
        edit(Component.translatable(nameKey), source, mutation);
    }

    /**
     * {@link #edit(String, Object, Runnable)} under a name that says more than a key — Unreal's "Deleted property: Speed".
     */
    public void edit(Component name, @Nullable Object source, Runnable mutation) {
        if (!document.writable) {
            return;
        }
        beginEdit();
        try {
            mutation.run();
        } finally {
            // a mutation that throws still ends its edit: what it did is one step, and the next edit starts afresh
            commitEdit(name, source);
        }
    }

    private void record(Component name, CompoundTag before, CompoundTag after, @Nullable Object source) {
        Editor editor = getEditor();
        if (editor != null) {
            editor.historyView.pushHistory(name,
                    EditAction.of(() -> document.restore(after), () -> document.restore(before)), source, false);
        }
    }

    /**
     * Something about how the tree is shown changed in it — a row opened or closed — which is no edit: the next recorded step
     * starts from the tree as it is now, so it does not carry the change.
     */
    void viewStateChanged() {
        lastSnapshot = document.snapshot();
    }

    /**
     * An edit that already happened — a row LDLib2 built from an object's fields writes the field itself — recorded as one
     * step from the tree as it was after the last step; made through {@code source} (the row), it merges as
     * {@link #commitEdit(Component, Object)} says.
     */
    public void recordChange(String nameKey, @Nullable Object source) {
        if (!document.writable) {
            return;
        }
        CompoundTag before = lastSnapshot;
        document.changed();
        CompoundTag after = document.snapshot();
        lastSnapshot = after;
        if (before != null && !before.equals(after)) {
            record(Component.translatable(nameKey), before, after, source);
        }
    }

    /**
     * {@link #recordChange} for a Details row that wrote a field: "Set Property", the row's run of changes one step — or, for
     * a row that is an editor of its own ({@link StepwiseEdits}, a curve drawn in place), each of its gestures one step.
     */
    public void recordRowChange(Configurator row) {
        recordChange("es.state_tree.editor.undo.set_property", row instanceof StepwiseEdits stepwise ? stepwise.editStep() : row);
    }

    // ------------------------------------------------------------------ closing

    @Override
    protected void onClose() {
        if (!document.writable || !isDirty()) {
            releasePanes();
            closeImmediately();
            return;
        }
        Dialog.showCancelableCheck("Dialog.notify", "view.save_before_close.info", save -> {
            if (save && !saveDocument()) {
                return;
            }
            releasePanes();
            closeImmediately();
        }, () -> {
        }).show(this);
    }

    private void releasePanes() {
        for (View pane : panes) {
            DocumentPanes.release(pane);
        }
    }
}
