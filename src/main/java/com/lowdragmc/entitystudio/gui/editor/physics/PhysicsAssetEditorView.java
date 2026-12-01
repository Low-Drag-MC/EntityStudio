package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.ConstraintEdits;
import com.lowdragmc.entitystudio.core.physics.Mirror;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.gen.Symmetry;
import com.lowdragmc.entitystudio.gui.editor.DocumentFocus;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.DocumentSave;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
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
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.CommandEvents;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The physics asset editor (doc 56 §17.6) — UE's PhAT layout:
 *
 * <pre>
 * ┌────────────┬─────────────────────────┬────────────┐
 * │ Skeleton   │   viewport: the model   │  Details   │
 * │ bones,     │   and its bodies        ├────────────┤
 * │ bodies,    │                         │  tabs:     │
 * │ shapes     │                         │  Tools,    │
 * │            │                         │  Profiles, │
 * │            │                         │  Chains,   │
 * │            │                         │  Asset     │
 * └────────────┴─────────────────────────┴────────────┘
 * </pre>
 *
 * <p>Real {@link View}s in a {@link SplittableWindow}, so each pane re-docks like the skeleton editor's. Undo is whole-asset
 * snapshots (that editor's contract); a run of changes on one Details row is one step (the state tree editor's).
 */
public class PhysicsAssetEditorView extends View implements DocumentSave {

    private static final String VIEW_NAME = "es.physics.title";

    private final PhysicsAssetEditorState state;
    /** @return true when the asset reached the library — a failed save keeps the dirty flag */
    private final Predicate<PhysicsAssetDocument> onSave;

    private final Runnable onCreateCopy;

    private final PhysicsPreviewPanel preview;
    private final PhysicsAssetCommands commands;
    private final PhysicsTreePanel tree;
    private final PhysicsDetailsPanel details;
    private final PhysicsToolsPanel tools;
    private final PhysicsProfilesPanel profiles;
    private final Button saveButton = new Button();
    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private IResourcePath assetPath;
    /** What was last saved, to tell an asset undone back to it from one still changed */
    private CompoundTag savedSnapshot;

    private int dirtyVersion = -1;
    private boolean dirty;
    /** Taken by {@link #beginEdit()}; null when no bracketed edit is open */
    @Nullable
    private CompoundTag pendingBefore;
    /** With symmetry on, the asset as a drag began and what the drag has made on the other side since */
    @Nullable
    private PhysicsAsset dragFrom;

    @Nullable
    private Symmetry.Written dragWritten;

    public PhysicsAssetEditorView(
            PhysicsAssetEditorState state, Predicate<PhysicsAssetDocument> onSave, Runnable onCreateCopy) {
        super(VIEW_NAME, PhysicsAssetResource.INSTANCE.getIcon());
        this.state = state;
        this.onSave = onSave;
        this.onCreateCopy = onCreateCopy;
        this.savedSnapshot = state.document.snapshot();

        preview = new PhysicsPreviewPanel(state);
        commands = new PhysicsAssetCommands(state, preview, this::edit);
        preview.setEditBracket(this::beginEdit, this::commitEdit)
                .setOnContextMenu(at -> openMenu(at[0], at[1]))
                .setFollowing(commands::following)
                .setAssetPath(this::assetPath);
        tree = new PhysicsTreePanel(state, preview::previewedSkeleton)
                .setOnFocus(preview::focusSelection)
                .setOnContextMenu(at -> openMenu(at[0], at[1]));
        details = new PhysicsDetailsPanel(state, preview)
                .setEdits(this::edit)
                .setAssetPath(this::assetPath)
                .setCommands(commands);
        tools = new PhysicsToolsPanel(state, preview).setEdits(this::edit);
        profiles = new PhysicsProfilesPanel(state, commands);
        PhysicsChainsPanel chains = new PhysicsChainsPanel(state, commands);
        PhysicsDetailsPanel assetPage = new PhysicsDetailsPanel(state, preview)
                .setEdits(this::edit)
                .setAssetPath(this::assetPath)
                .setCommands(commands)
                .showingTheAsset();

        addChild(buildToolbar());

        SplittableWindow rootWindow = new SplittableWindow().setImmortal(true);
        // flex(1), not 100%: the toolbar is above it (the skeleton editor's note)
        rootWindow.layout(l -> l.heightAuto().flex(1));
        rootWindow.setViewFilter(panes::contains);
        var columns = rootWindow
                .splitStyle(style -> style.percentage(20).minPercentage(10).maxPercentage(45))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow treeWindow = columns.getFirst().setImmortal(true);
        var main = columns.getSecond()
                .setImmortal(true)
                .splitStyle(style -> style.percentage(70).minPercentage(30).maxPercentage(90))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow previewWindow = main.getFirst().setImmortal(true);
        var side = main.getSecond()
                .setImmortal(true)
                .splitStyle(style -> style.percentage(62).minPercentage(15).maxPercentage(90))
                .splitNew(YogaEdge.TOP);
        SplittableWindow detailsWindow = side.getFirst().setImmortal(true);
        SplittableWindow toolsWindow = side.getSecond().setImmortal(true);

        dock(treeWindow, pane("es.physics.pane.skeleton", Icons.MODEL, tree));
        dock(previewWindow, pane("es.physics.pane.preview", Icons.MESH, preview));
        dock(detailsWindow, pane("editor.view.inspector", Icons.SETTINGS, details));
        View toolsPane = pane("es.physics.pane.tools", Icons.WIDGET_SETTING, tools);
        dock(toolsWindow, toolsPane);
        // UE's: Profiles a tab beside Tools, Tools in front; the asset's own settings a tab there too, never behind a
        // click on nothing (UE shows them in its Profiles tab)
        dock(toolsWindow, pane("es.physics.pane.profiles", Icons.WIDGET_GROUP, profiles));
        // ours (doc 56 §17.14): a strip of hair or cloth made and tuned as one
        dock(toolsWindow, pane("es.physics.pane.chains", ESIcons.CHAIN_PRESET, chains));
        dock(toolsWindow, pane("es.physics.pane.asset", PhysicsAssetResource.INSTANCE.getIcon(), assetPage));
        if (toolsWindow.getViewContainer() != null) {
            toolsWindow.getViewContainer().selectView(toolsPane);
        }
        addChild(rootWindow);

        addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (e.dragHandler != null && e.dragHandler.draggingObject instanceof View view && panes.contains(view)) {
                e.stopPropagation();
            }
        });
        setDynamicName(this::tabName);
        state.addReloadListener(details::reload);
        state.addReloadListener(assetPage::reload);
        state.addReloadListener(chains::reload);
        // a document editor holds the keyboard, so its keys reach it wherever in it the author clicked
        DocumentFocus.claimFor(this);
        addEventListener(UIEvents.KEY_DOWN, this::onKeyDown);
        addEventListener(UIEvents.TICK, e -> followDrag());
        addEventListener(UIEvents.VALIDATE_COMMAND, e -> {
            if (commandFor(e) != null) {
                e.stopPropagation();
            }
        });
        addEventListener(UIEvents.EXECUTE_COMMAND, e -> {
            Runnable command = commandFor(e);
            if (command != null) {
                command.run();
                e.stopPropagation();
            }
        });
    }

    /** The editor's own commands — Ctrl+A, Ctrl+C, Ctrl+V, Ctrl+D — as UE's physics asset editor has them. */
    @Nullable
    private Runnable commandFor(UIEvent event) {
        if (CommandEvents.SELECT_ALL.equals(event.command)) {
            return commands::selectAllBodies;
        }
        if (CommandEvents.COPY.equals(event.command) && state.selectedBodies().size() == 1) {
            return commands::copyProperties;
        }
        if (CommandEvents.COPY.equals(event.command)
                && state.selectedBodies().isEmpty()
                && state.selectedConstraints().size() == 1) {
            return commands::copyConstraint;
        }
        if (!state.writable) {
            return null;
        }
        if (CommandEvents.PASTE.equals(event.command) && !state.selectedBodies().isEmpty()) {
            return commands::pasteProperties;
        }
        if (CommandEvents.PASTE.equals(event.command)
                && !state.selectedConstraints().isEmpty()) {
            return commands::pasteConstraint;
        }
        if (CommandEvents.DUPLICATE.equals(event.command)
                && !state.selectedShapes().isEmpty()) {
            return commands::duplicateSelectedShapes;
        }
        return null;
    }

    private void openMenu(float x, float y) {
        Editor editor = getEditor();
        if (editor != null) {
            editor.openMenu(x, y, commands.menu());
        }
    }

    public PhysicsAssetCommands commands() {
        return commands;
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

    private void releasePanes() {
        preview.dispose();
        for (View pane : panes) {
            DocumentPanes.release(pane);
        }
    }

    private UIElement buildToolbar() {
        UIElement row = new UIElement();
        row.addClass("es-physics-toolbar");
        row.layout(l -> l.widthPercent(100)
                .height(18)
                .flexDirection(FlexDirection.ROW)
                .alignItems(AlignItems.CENTER)
                .gapAll(3)
                .paddingHorizontal(3));
        saveButton.setText("es.physics.save").setOnClick(e -> saveDocument()).setId("es_physics_save");
        saveButton.style(style -> style.tooltips(
                Component.translatable(state.writable ? "es.physics.save.tips" : "es.physics.read_only")));
        row.addEventListener(UIEvents.TICK, e -> saveButton.setActive(state.writable && isDirty()));

        Button copy = new Button();
        copy.setText(state.writable ? "es.editor.duplicate_asset" : "es.physics.make_copy")
                .setOnClick(e -> onCreateCopy.run())
                .setId("es_physics_make_copy");
        copy.style(style -> style.tooltips(Component.translatable("es.physics.make_copy.tips")));

        // UE's Simulate: the button runs the kind last chosen, the menu beside it chooses
        PhysicsSimulation simulation = preview.simulation();
        Button simulate = new Button();
        simulate.setOnClick(e -> simulation.toggle(PhysicsSimulation.lastScope()))
                .setId("es_physics_simulate");
        simulate.style(style -> style.tooltips(Component.translatable("es.physics.simulate.tips")));
        boolean[] shownRunning = {false};
        simulate.setText("es.physics.simulate");
        row.addEventListener(UIEvents.TICK, e -> {
            if (simulation.isRunning() != shownRunning[0]) {
                shownRunning[0] = simulation.isRunning();
                simulate.setText(shownRunning[0] ? "es.physics.simulate.stop" : "es.physics.simulate");
            }
        });
        UIElement options = PreviewOptionsMenu.groupedButton(
                "es_physics_simulate_options",
                "es.physics.simulate.options",
                List.of(
                        new PreviewOptionsMenu.Group(
                                "es.physics.simulate.scope",
                                List.of(
                                        new PreviewOptionsMenu.Option(
                                                "es.physics.simulate.all",
                                                () -> PhysicsSimulation.lastScope() == PhysicsSimulation.Scope.ALL,
                                                on -> PhysicsSimulation.setLastScope(PhysicsSimulation.Scope.ALL)),
                                        new PreviewOptionsMenu.Option(
                                                "es.physics.simulate.selected",
                                                () -> PhysicsSimulation.lastScope() == PhysicsSimulation.Scope.SELECTED,
                                                on -> PhysicsSimulation.setLastScope(
                                                        PhysicsSimulation.Scope.SELECTED)))),
                        new PreviewOptionsMenu.Group(
                                "es.physics.simulate.world",
                                List.of(
                                        new PreviewOptionsMenu.Option(
                                                "es.physics.simulate.no_gravity",
                                                () -> !PhysicsSimulation.gravity(),
                                                on -> simulation.setGravity(!on)),
                                        new PreviewOptionsMenu.Option(
                                                "es.physics.simulate.floor",
                                                PhysicsSimulation::floor,
                                                simulation::setFloor))),
                        new PreviewOptionsMenu.Group("es.physics.simulate.motion", motionOptions(simulation))));

        Label status = new Label();
        status.setId("es_physics_status");
        status.bindDataSource(SupplierDataSource.of(() -> simulation.failure() != null && !simulation.isRunning()
                ? Component.translatable("es.physics.status.simulation_failed", simulation.failure())
                : Component.translatable(
                        simulation.isRunning()
                                ? "es.physics.status.simulating"
                                : !state.writable
                                        ? "es.physics.status.read_only"
                                        : isDirty() ? "es.physics.status.unsaved" : "es.physics.status.saved")));
        status.textStyle(
                style -> style.textColor(state.writable ? ColorPattern.LIGHT_GRAY.color : ColorPattern.YELLOW.color)
                        .textAlignVertical(Vertical.CENTER));
        status.layout(l -> l.flex(1).heightPercent(100));

        // ours (doc 56 §17.14.3): Blender's X-axis mirror, its state on the button — yellow while on, as the
        // viewport's corner says too; nothing to mirror across without a model shown
        Button symmetry = new Button();
        symmetry.setOnClick(e -> PhysicsViewOptions.setSymmetry(!PhysicsViewOptions.symmetry()))
                .setId("es_physics_symmetry");
        symmetry.style(style -> style.tooltips(Component.translatable("es.physics.symmetry.tips")));
        boolean[] shownOn = {!PhysicsViewOptions.symmetry()};
        row.addEventListener(UIEvents.TICK, e -> {
            if (PhysicsViewOptions.symmetry() != shownOn[0]) {
                shownOn[0] = PhysicsViewOptions.symmetry();
                symmetry.setText(shownOn[0] ? "es.physics.symmetry.on" : "es.physics.symmetry.off");
                symmetry.textStyle(
                        style -> style.textColor(shownOn[0] ? ColorPattern.YELLOW.color : ColorPattern.WHITE.color));
            }
            symmetry.setActive(state.writable && preview.previewedSkeleton() != null);
        });
        row.addChildren(saveButton, copy, simulate, options, symmetry, status);
        return row;
    }

    /**
     * UE's keys: Ctrl+S saves, F frames, Esc lets go; W / E / R move, turn, resize; Ctrl+1 / 2 / 3 add a sphere, capsule,
     * box; Delete deletes; Ctrl+J / K select the simulated / kinematic bodies, Ctrl+Shift+A every constraint, Ctrl+T turns a
     * selection of constraints into their child bodies and back; Ctrl+Y joins the selected bodies to the last; on joints
     * Ctrl+P snaps, Alt+P resets, Q turns the axes round, 1 / 2 / 3 lock or limit swing 1 / swing 2 / twist and 4 limits one
     * at a time; [ / ] turn collision on / off between the selected bodies, with Ctrl between them and every body; H,
     * Shift+H, Ctrl+H hide and show the selected; G isolates them, Shift+G shows all, Ctrl+G hides all and again shows
     * them (ours: UE's hides only); Alt+I and Alt+Shift+I simulate, and B held while simulating pulls every body back to
     * the animation (ours); F1 lists them in the viewport (ours). A text field being typed in gets its keys first, and the
     * camera's W / E keep theirs while it flies.
     */
    private void onKeyDown(UIEvent event) {
        boolean ctrl = event.isCtrlDown(), shift = event.isShiftDown();
        if (event.keyCode == GLFW.GLFW_KEY_S && ctrl) {
            saveDocument();
        } else if (preview.isCameraMoving() || typing(event)) {
            // the view hears its fields' keys too: Delete in a name being typed must not delete the shape
            return;
        } else if (event.keyCode == GLFW.GLFW_KEY_F1) {
            preview.toggleHelp();
        } else if (event.keyCode == GLFW.GLFW_KEY_F && !ctrl) {
            preview.focusSelection();
        } else if (event.keyCode == GLFW.GLFW_KEY_ESCAPE && !state.selection().isEmpty()) {
            state.clearSelection();
        } else if (!ctrl && !shift && gizmoMode(event.keyCode) != null) {
            preview.setGizmoMode(gizmoMode(event.keyCode));
        } else if (ctrl && event.keyCode >= GLFW.GLFW_KEY_1 && event.keyCode <= GLFW.GLFW_KEY_4 && state.writable) {
            // UE's AddSphere / AddSphyl / AddBox / AddTaperedCapsule chords (PhysicsAssetEditorActions.cpp:79-82)
            commands.addShape(new PhysicsShape.Kind[] {
                        PhysicsShape.Kind.SPHERE,
                        PhysicsShape.Kind.CAPSULE,
                        PhysicsShape.Kind.BOX,
                        PhysicsShape.Kind.TAPERED_CAPSULE
                    }
                    [event.keyCode - GLFW.GLFW_KEY_1]);
        } else if (event.keyCode == GLFW.GLFW_KEY_DELETE && state.writable) {
            commands.deleteSelection();
        } else if (ctrl && event.keyCode == GLFW.GLFW_KEY_J) {
            commands.selectBodiesOfType(PhysicsType.SIMULATED);
        } else if (ctrl && event.keyCode == GLFW.GLFW_KEY_K) {
            commands.selectBodiesOfType(PhysicsType.KINEMATIC);
        } else if (ctrl && shift && event.keyCode == GLFW.GLFW_KEY_A) {
            // plain Ctrl+A arrives as the editor's Select All command
            commands.selectAllConstraints();
        } else if (ctrl && event.keyCode == GLFW.GLFW_KEY_T) {
            commands.toggleSelectionType();
        } else if (ctrl
                && event.keyCode == GLFW.GLFW_KEY_Y
                && state.writable
                && state.selectedBodies().size() >= 2) {
            // UE's CanExecute: with fewer bodies the chord stays Redo
            commands.makeConstraints();
        } else if (event.keyCode == GLFW.GLFW_KEY_P && (ctrl || event.isAltDown()) && state.writable) {
            if (ctrl) {
                commands.snap(ConstraintEdits.SNAP_ALL);
            } else {
                commands.reset();
            }
        } else if (!ctrl
                && !shift
                && event.keyCode == GLFW.GLFW_KEY_Q
                && !state.selectedConstraints().isEmpty()) {
            commands.cycleOrientation();
        } else if (!ctrl
                && !shift
                && event.keyCode >= GLFW.GLFW_KEY_1
                && event.keyCode <= GLFW.GLFW_KEY_3
                && !state.selectedConstraints().isEmpty()) {
            commands.toggleLock(ConstraintEdits.Angle.values()[event.keyCode - GLFW.GLFW_KEY_1]);
        } else if (!ctrl
                && !shift
                && event.keyCode == GLFW.GLFW_KEY_4
                && !state.selectedConstraints().isEmpty()) {
            commands.cycleActive();
        } else if ((event.keyCode == GLFW.GLFW_KEY_LEFT_BRACKET || event.keyCode == GLFW.GLFW_KEY_RIGHT_BRACKET)
                && !state.selectedBodies().isEmpty()
                && state.writable) {
            commands.setCollision(event.keyCode == GLFW.GLFW_KEY_LEFT_BRACKET, ctrl);
        } else if (event.keyCode == GLFW.GLFW_KEY_I && event.isAltDown() && !ctrl) {
            // UE's Alt+I simulates everything, Alt+Shift+I the selected; again stops
            PhysicsSimulation.Scope scope = shift ? PhysicsSimulation.Scope.SELECTED : PhysicsSimulation.Scope.ALL;
            PhysicsSimulation.setLastScope(scope);
            preview.simulation().toggle(scope);
        } else if (event.keyCode == GLFW.GLFW_KEY_B
                && !ctrl
                && preview.simulation().isRunning()) {
            // held: every body pulled back to the animation, until the key is up
            preview.simulation().setPullingBack(true);
        } else if (event.keyCode == GLFW.GLFW_KEY_H && !event.isAltDown()) {
            // with Alt the viewport's Front / Back view (the editor's keymap), not hiding
            if (ctrl) {
                commands.hideSelected();
            } else if (shift) {
                commands.showSelected();
            } else {
                commands.toggleSelectedShown();
            }
        } else if (event.keyCode == GLFW.GLFW_KEY_G && !event.isAltDown()) {
            // with Alt the viewport's perspective view (the editor's keymap), not isolating
            if (ctrl) {
                commands.toggleAllShown();
            } else if (shift) {
                commands.showAll();
            } else {
                commands.toggleIsolateSelected();
            }
        } else {
            return;
        }
        event.stopPropagation();
    }

    /** Ours: the test motions, one at a time — what the model does while it simulates. */
    private static List<PreviewOptionsMenu.Option> motionOptions(PhysicsSimulation simulation) {
        List<PreviewOptionsMenu.Option> options = new ArrayList<>();
        for (PhysicsSimulation.Motion motion : PhysicsSimulation.Motion.values()) {
            options.add(new PreviewOptionsMenu.Option(
                    "es.physics.simulate.motion." + motion.name().toLowerCase(Locale.ROOT),
                    () -> simulation.motion() == motion,
                    on -> simulation.setMotion(motion)));
        }
        return options;
    }

    /** A key that reached the view from a text field — the curve editor's test. */
    private static boolean typing(UIEvent event) {
        return event.target instanceof TextField
                || event.target != null && event.target.getParent() instanceof TextField;
    }

    @Nullable
    private static TransformGizmo.Mode gizmoMode(int key) {
        return switch (key) {
            case GLFW.GLFW_KEY_W -> TransformGizmo.Mode.TRANSLATE;
            case GLFW.GLFW_KEY_E -> TransformGizmo.Mode.ROTATE;
            case GLFW.GLFW_KEY_R -> TransformGizmo.Mode.SCALE;
            default -> null;
        };
    }

    // ------------------------------------------------------------------ document

    public PhysicsAssetEditorState state() {
        return state;
    }

    public PhysicsPreviewPanel preview() {
        return preview;
    }

    public PhysicsTreePanel tree() {
        return tree;
    }

    public PhysicsToolsPanel tools() {
        return tools;
    }

    public PhysicsProfilesPanel profiles() {
        return profiles;
    }

    /** Unsaved when it differs from what was saved — an edit undone back to it is not one. */
    public boolean isDirty() {
        if (dirtyVersion != state.document.version()) {
            dirtyVersion = state.document.version();
            dirty = !savedSnapshot.equals(state.document.snapshot());
        }
        return dirty;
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
        return Component.literal(state.writable && isDirty() ? name + " *" : name);
    }

    public boolean saveDocument() {
        if (!state.writable) {
            return false;
        }
        if (!onSave.test(state.document)) {
            Editor editor = getEditor();
            if (editor != null) {
                Dialog.showNotification("es.physics.save.failed", "es.physics.save.write_error", null)
                        .show(editor);
            }
            return false;
        }
        savedSnapshot = state.document.snapshot();
        dirtyVersion = -1;
        return true;
    }

    // ------------------------------------------------------------------ undo

    /**
     * One change, one undo step under {@code name}; changes through one {@code source} in a row are one step (a Details row
     * being typed in). Nothing on a read-only asset; nothing recorded for a change that changed nothing.
     */
    public void edit(Component name, @Nullable Object source, Runnable mutation) {
        if (!state.writable) {
            return;
        }
        // a viewport press let go of outside the viewport never closed its bracket: closed here, it is its own step and
        // cannot carry this edit along with it (undoing that drag would undo this too)
        if (pendingBefore != null) {
            commitEdit(Component.translatable("es.physics.edit.transform"));
        }
        CompoundTag before = state.document.snapshot();
        PhysicsAsset symmetric = PhysicsViewOptions.symmetry() && !(source instanceof Symmetry.BothSides)
                ? state.asset().copy()
                : null;
        try {
            mutation.run();
            if (symmetric != null) {
                follow(symmetric, new Symmetry.Written());
            }
        } finally {
            record(name, source, before);
        }
    }

    /** Opens an edit that goes on until {@link #commitEdit} — a gizmo drag. Re-entrant: the first snapshot is the one kept. */
    public void beginEdit() {
        if (pendingBefore == null && state.writable) {
            pendingBefore = state.document.snapshot();
            if (PhysicsViewOptions.symmetry()) {
                dragFrom = state.asset().copy();
                dragWritten = new Symmetry.Written();
            }
        }
    }

    public void commitEdit(Component name) {
        CompoundTag before = pendingBefore;
        pendingBefore = null;
        followDrag();
        dragFrom = null;
        dragWritten = null;
        if (before != null) {
            record(name, null, before);
        }
    }

    /** With symmetry on, a drag's other side made each tick from where the drag began — and once more as it ends. */
    private void followDrag() {
        if (dragFrom != null && dragWritten != null) {
            follow(dragFrom, dragWritten);
        }
    }

    private void follow(PhysicsAsset from, Symmetry.Written written) {
        Mirror.Opposites opposites = commands.opposites();
        if (opposites != null) {
            Symmetry.follow(from, state.asset(), opposites, written, commands.fits());
        }
    }

    private void record(Component name, @Nullable Object source, CompoundTag before) {
        CompoundTag after = state.document.snapshot();
        if (before.equals(after)) {
            return;
        }
        state.document.changed();
        Editor editor = getEditor();
        if (editor != null) {
            editor.historyView.pushHistory(
                    name, EditAction.of(() -> applySnapshot(after), () -> applySnapshot(before)), source, false);
        }
        state.pruneSelection();
        state.notifyChanged();
    }

    private void applySnapshot(CompoundTag snapshot) {
        // a bracket left open is measured from an asset that is no longer there
        pendingBefore = null;
        dragFrom = null;
        dragWritten = null;
        state.document.restore(snapshot);
        state.notifyReloaded();
    }

    // ------------------------------------------------------------------ closing

    @Override
    protected void onClose() {
        if (!isDirty() || !state.writable) {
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
