package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebugPanels;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.client.simulation.GameViewInput;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.gui.editor.simulation.EditorSimulation;
import com.lowdragmc.entitystudio.gui.editor.simulation.GameView;
import com.lowdragmc.entitystudio.gui.editor.simulation.MountDialog;
import com.lowdragmc.entitystudio.gui.editor.simulation.PlayButton;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeCopy;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeEntityInspector;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeMountInspector;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeSettingsView;
import com.lowdragmc.entitystudio.gui.editor.simulation.ServerObjectMissing;
import com.lowdragmc.entitystudio.gui.editor.simulation.ServerSide;
import com.lowdragmc.entitystudio.gui.editor.view.HierarchyView;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewSceneView;
import com.lowdragmc.entitystudio.gui.editor.view.TransportBar;
import com.lowdragmc.entitystudio.runtime.debug.ObjectAddress;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.keymap.EditorAction;
import com.lowdragmc.lowdraglib2.editor.keymap.EditorKeymapDispatcher;
import com.lowdragmc.lowdraglib2.editor.keymap.KeyChord;
import com.lowdragmc.lowdraglib2.editor.keymap.KeyContext;
import com.lowdragmc.lowdraglib2.editor.keymap.KeymapContext;
import com.lowdragmc.lowdraglib2.editor.project.IProject;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.editor.ui.browser.AssetBrowser;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.io.File;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.annotation.ParametersAreNonnullByDefault;
import net.minecraft.MethodsReturnNonnullByDefault;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The EntityStudio editor shell — Unity-like layout around a prefab document:
 * Hierarchy (object tree) | Scene (renders the prefab) | Inspector + resource panel.
 * LDLib2's {@link Editor} provides docking, menus, inspector/resource/history views.
 */
@ParametersAreNonnullByDefault
@MethodsReturnNonnullByDefault
public class ESEditor extends Editor {
    public static final ResourceLocation WINDOW_ID =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "editor");

    public final PreviewSceneView sceneView = new PreviewSceneView();
    public final HierarchyView hierarchyView = new HierarchyView();
    /** What Play starts, and starting it — before the views that show it. */
    public final EditorSimulation simulation = new EditorSimulation(this);

    public final GameView gameView = new GameView(this);
    /** The running world's Hierarchy, beside the document's (doc 63 §11.8). */
    public final View runtimeView = new View("es.view.runtime", ESIcons.RUNTIME);
    /** The simulation's player, world, speed and rules, beside the Runtime pane (doc 63 §11.20). */
    public final RuntimeSettingsView runtimeSettingsView = new RuntimeSettingsView();
    /** What the Runtime pane shows, and a live tab per component opened from it — beside the Inspector. */
    public final DebugPanels runtime = new DebugPanels(new DebugPanels.Host() {
        @Override
        public ViewContainer containerForFirstTab() {
            ViewContainer inspector = inspectorView.getViewContainer();
            return inspector != null ? inspector : rightWindow.getRightTop();
        }

        @Override
        public boolean onScreen() {
            return isShown();
        }

        @Override
        public DebugHierarchyNode.Listing listing() {
            return DebugHierarchyNode.Listing.EVERYTHING;
        }

        @Override
        public void selected(@Nullable DebugHierarchyNode row) {
            inspectRunning(row);
        }

        /**
         * A body's row: Delete, as its key does — not a player's. A mount's row: taken off — not a studio body's own,
         * which is the body, and on a player only on themselves (doc 63 §11.24).
         */
        @Override
        public boolean openMenu(DebugHierarchyNode row, UIEvent event) {
            Entity body = row.resolveEntity();
            if (body == null || !SimulationState.active() || !ClientSimulation.canRequest()) {
                return false;
            }
            int id = body.getId();
            var menu = TreeBuilder.Menu.start();
            if (row.kind() == DebugHierarchyNode.Kind.ENTITY && !(body instanceof Player)) {
                menu.leaf(Icons.REMOVE_FILE, "es.runtime.delete", () -> ClientSimulation.requestRemove(id));
            } else if (row.kind() == DebugHierarchyNode.Kind.MOUNT
                    && !Simulations.isOwnBody(body, row.mountId())
                    && (!(body instanceof Player) || body == Minecraft.getInstance().player)) {
                String mount = row.mountId();
                menu.leaf(Icons.REMOVE_FILE, "es.runtime.unmount", () -> ClientSimulation.requestUnmount(id, mount));
            } else {
                return false;
            }
            ESEditor.this.openMenu(runtime.hierarchyContent(), event.x, event.y, menu);
            return true;
        }

        /**
         * Prefabs dropped on a body's row, or a row under it: put on that body. Elsewhere in the pane: put down where
         * the camera looks, as the middle of the Game view's picture would take them (doc 63 §11.24).
         */
        @Override
        public boolean dropped(@Nullable DebugHierarchyNode row, UIEvent event) {
            List<ResourceLocation> prefabs = GameView.prefabsIn(event.dragHandler.getDraggingObject());
            if (prefabs.isEmpty() || !SimulationState.active() || !ClientSimulation.canRequest()) {
                return false;
            }
            Entity onto = row == null ? null : row.resolveEntity();
            if (onto instanceof Player && onto != Minecraft.getInstance().player) {
                return false;
            }
            Vec3 at = onto == null ? GameSelection.dropAt(0.5, 0.5) : null;
            if (onto == null && at == null) {
                return false;
            }
            MountDialog.show(
                    ESEditor.this,
                    runtime.hierarchyContent(),
                    prefabs.stream()
                            .map(prefab -> new MountDialog.Drop(prefab, onto, at))
                            .toList());
            return true;
        }
    });
    /** Nested prefabs: placing, reverting, applying, unpacking — each on the History stack (doc 42 §6). */
    public final NestedPrefabEditing prefabs = new NestedPrefabEditing(this);
    /** Ticks since the document's nested prefabs were last checked against their files. */
    private int sinceSourcesChecked;

    /** Last object shown in the inspector — what {@link InspectorRefresh} re-inspects. */
    @Nullable
    private ESObject lastSelected;
    /** The Runtime pane has the Inspector: given back to {@link #lastSelected} when the simulation ends. */
    private boolean inspectorOnRunning;

    private RuntimeCopy runtimeCopy = RuntimeCopy.CLIENT;
    /** Ticks till the server's object shown, or missing, is looked for again — a reload rebuilds its tree there. */
    private int serverCheck;

    private static final int SERVER_CHECK_TICKS = 10;

    /**
     * Every editor built this session, oldest first, held weakly: nothing in LDLib2 says when an editor is finished.
     * Leaving the element tree is also what popping out to a window of its own, docking back and a minimize look like,
     * and a closed tab never leaves the tree at all. Whoever is using an editor keeps it alive; this only enumerates.
     */
    private static final List<java.lang.ref.WeakReference<ESEditor>> OPEN = new CopyOnWriteArrayList<>();

    /** Every open editor — for the few things that have to look through all of them. */
    public static List<ESEditor> open() {
        var open = new ArrayList<ESEditor>(OPEN.size());
        for (var ref : OPEN) {
            ESEditor editor = ref.get();
            if (editor == null) {
                OPEN.remove(ref);
            } else {
                open.add(editor);
            }
        }
        return open;
    }

    /**
     * The editor on screen, or null when none is.
     *
     * <p>Not the most recently constructed editor, as it once was: LDLib2 can open a second project into the same
     * window ({@code EditorWindow#createNewEditor}), and everything reading this means the one being looked at. Meaning
     * the newest, the first editor's Inspector stopped rebuilding on an add or a remove, and its viewport's clicks
     * selected into the other editor.
     *
     * <p>Ask this only where there is no owner to ask instead.
     */
    @Nullable
    public static ESEditor current() {
        for (var ref : OPEN) {
            ESEditor editor = ref.get();
            if (editor == null) {
                OPEN.remove(ref);
            } else if (editor.isOnScreen()) {
                return editor;
            }
        }
        return null;
    }

    /**
     * Whether this is the editor the author is looking at: its UI is still being shown
     * ({@code ModularUI#isRemoved} — a minimized editor window is parked with its tree intact), its
     * element is displayed, and it is the one its window has on top (one window, several editors).
     */
    public boolean isOnScreen() {
        var mui = getModularUI();
        if (mui == null || mui.isRemoved() || !isDisplayed()) {
            return false;
        }
        var window = getWindow();
        return window == null || window.getCurrentEditor() == this;
    }

    /** On screen and not minimised: an editor of its own window minimised is neither drawn nor ticked, its UI kept. */
    public boolean isShown() {
        var window = getWindow();
        var os = window == null ? null : window.getOsWindow();
        return isOnScreen()
                && (os == null || os.window() == null || !os.window().isIconified());
    }

    /**
     * Its live tabs closed with it: a state tree's keeps the server recording for it, breakpoints and all. Here as
     * well as when it leaves the tree: closed beside another editor of its window, it stays there, hidden.
     */
    @Override
    public void exit(@Nullable Runnable onFinish) {
        super.exit(() -> {
            runtime.closeTabs();
            if (onFinish != null) {
                onFinish.run();
            }
        });
    }

    /** A live tab docked back from a window of its own goes beside the Inspector, not into the Scene's pane. */
    @Override
    public void redockView(View view) {
        ViewContainer home = runtime.homeOf(view, rootWindow);
        if (home != null) {
            home.addView(view);
            home.selectView(view);
        } else {
            super.redockView(view);
        }
    }

    /** Its window taken down for good: put away or moving to a window of its own, it is not told. */
    @Override
    protected void onRemoved() {
        runtime.closeTabs();
        super.onRemoved();
    }

    /** Whether {@link InspectorRefresh}'s handler has been installed — once, not once per editor. */
    private static boolean hooked;

    /**
     * The open document as a live tree, or null when no prefab is open.
     *
     * <p>The editor's counterpart of a mount on an entity: the same {@link PrefabInstance} an
     * entity's tree is, with the editor's library and the editor's transport instead of a host.
     * Built once in {@link #loadNewProject} — a tree has exactly one owner.
     */
    @Nullable
    private PrefabInstance documentTree;

    @Nullable
    public PrefabInstance documentTree() {
        return documentTree;
    }

    /**
     * The Game view and the Runtime pane brought forward in their panes; or the Scene, the Hierarchy and the
     * Inspector back (doc 63 §11).
     */
    public void showGameView(boolean game) {
        bringForward(game ? gameView : sceneView);
        bringForward(game ? runtimeView : hierarchyView);
        if (!game) {
            bringForward(inspectorView);
            letGoOfRunning();
        }
    }

    /**
     * What a Runtime pane row stands for, in the Inspector (doc 63 §11.14, §11.19): a body itself, which prefab a mount
     * is and how it is worn, an object, or a component as its owner opened at it. Nothing selected empties it, as
     * Unreal's Details panel.
     */
    private void inspectRunning(@Nullable DebugHierarchyNode row) {
        var shown = inspectorView.inspector.getInspectedConfigurable();
        if (row != null && row.kind() == DebugHierarchyNode.Kind.ENTITY && row.resolveEntity() != null) {
            inspectBody(row, shown);
            return;
        }
        ESMount mount = row != null && row.kind() == DebugHierarchyNode.Kind.MOUNT ? mountOf(row) : null;
        if (mount != null) {
            inspectorOnRunning = true;
            bringForward(inspectorView);
            inspectorView.inspect(new RuntimeMountInspector(row, mount));
            return;
        }
        ESObject object = row == null ? null : runningObject(row);
        DebugHierarchyNode objectRow = object == null ? null : DebugHierarchyNode.of(object, row.listing());
        if (objectRow == null) {
            // a rebuilt tree takes its rows and the selection away for a tick: keep showing it
            DebugHierarchyNode was = runningRow(shown);
            if (was != null && !was.awaitsItsTree()) {
                inspectorView.clear();
            }
            return;
        }
        ESComponent component = row.kind() == DebugHierarchyNode.Kind.COMPONENT ? row.resolveComponent() : null;
        inspectorOnRunning = true;
        bringForward(inspectorView);
        if (runtimeCopy == RuntimeCopy.SERVER) {
            inspectServerSide(objectRow, object, component, shown);
            return;
        }
        if (!(shown instanceof RuntimeObjectInspector running)
                || running.copy() != RuntimeCopy.CLIENT
                || running.object() != object) {
            showRunning(RuntimeObjectInspector.client(objectRow, object, component));
        } else {
            running.reveal(component);
        }
        revealing = component;
        revealTicks = 0;
    }

    @Nullable
    private static DebugHierarchyNode runningRow(@Nullable Object shown) {
        return shown instanceof RuntimeObjectInspector running
                ? running.row()
                : shown instanceof RuntimeEntityInspector body
                        ? body.row()
                        : shown instanceof RuntimeMountInspector mount
                                ? mount.row()
                                : shown instanceof ServerObjectMissing missing ? missing.row() : null;
    }

    private void inspectBody(DebugHierarchyNode row, @Nullable Object shown) {
        inspectorOnRunning = true;
        bringForward(inspectorView);
        if (shown instanceof RuntimeEntityInspector body
                && body.copy() == runtimeCopy
                && body.entity().getId() == row.entityId()
                && body.isCurrent()) {
            return;
        }
        if (runtimeCopy == RuntimeCopy.SERVER) {
            showServerBody(row, ServerSide.findEntity(row.entityId()));
        } else {
            inspectorView.inspect(new RuntimeEntityInspector(row, RuntimeCopy.CLIENT, row.resolveEntity()));
        }
    }

    /** @param found null when the server did not answer in time: shown as missing, and looked for again */
    private void showServerBody(DebugHierarchyNode row, @Nullable Optional<Entity> found) {
        serverCheck = SERVER_CHECK_TICKS;
        if (found == null || found.isEmpty()) {
            inspectorView.inspect(new ServerObjectMissing(row, null, null));
        } else {
            inspectorView.inspect(new RuntimeEntityInspector(row, RuntimeCopy.SERVER, found.get()));
        }
    }

    @Nullable
    private static ESMount mountOf(DebugHierarchyNode row) {
        Entity body = row.resolveEntity();
        if (body == null) {
            return null;
        }
        for (ESMount mount : IESEntity.of(body).esMounts()) {
            if (mount.id().equals(row.mountId())) {
                return mount;
            }
        }
        return null;
    }

    private void inspectServerSide(
            DebugHierarchyNode objectRow, ESObject object, @Nullable ESComponent component, @Nullable Object shown) {
        ObjectAddress address = ObjectAddress.of(object);
        if (address == null) {
            return;
        }
        UUID revealed = component == null ? null : component.id();
        if (shown instanceof RuntimeObjectInspector running && address.equals(running.address())) {
            ESComponent onServer = revealed == null ? null : running.object().componentById(revealed);
            running.reveal(onServer);
            revealing = onServer;
            revealTicks = 0;
            return;
        }
        showServerSide(objectRow, address, revealed);
    }

    private void showServerSide(DebugHierarchyNode row, ObjectAddress address, @Nullable UUID revealed) {
        showServerSide(row, address, revealed, ServerSide.find(address));
    }

    /** @param found null when the server did not answer in time: shown as missing, and looked for again */
    private void showServerSide(
            DebugHierarchyNode row, ObjectAddress address, @Nullable UUID revealed, @Nullable ServerSide.Found found) {
        serverCheck = SERVER_CHECK_TICKS;
        if (found == null || found.object() == null) {
            inspectorView.inspect(new ServerObjectMissing(row, address, revealed));
            return;
        }
        RuntimeObjectInspector built = RuntimeObjectInspector.server(row, address, found, revealed);
        showRunning(built);
        revealing = revealed == null ? null : built.object().componentById(revealed);
        revealTicks = 0;
    }

    private void showRunning(RuntimeObjectInspector inspector) {
        inspectorView.inspect(inspector);
    }

    @Nullable
    private static ESObject runningObject(DebugHierarchyNode row) {
        return switch (row.kind()) {
            case ROOT, ENTITY, MOUNT -> null;
            case OBJECT -> row.resolveObject();
            case COMPONENT -> {
                ESComponent component = row.resolveComponent();
                yield component == null ? null : component.owner();
            }
        };
    }

    /** Rebuilt when its tree is (a reload) or its components change, dropped when it is gone. */
    private void followRunning() {
        var shown = inspectorView.inspector.getInspectedConfigurable();
        if (shown instanceof ServerObjectMissing missing) {
            takeBackRow(missing.row(), missing.revealed());
            if (--serverCheck <= 0) {
                followMissing(missing);
            }
            return;
        }
        if (shown instanceof RuntimeEntityInspector body) {
            followBody(body);
            return;
        }
        if (shown instanceof RuntimeMountInspector mount) {
            takeBackRow(mount.row(), null);
            ESMount now = mountOf(mount.row());
            if (now == null) {
                inspectorView.clear();
            } else if (!now.equals(mount.mount())) {
                inspectorView.inspect(new RuntimeMountInspector(mount.row(), now));
            }
            return;
        }
        if (shown instanceof RuntimeObjectInspector server && server.address() != null) {
            followServerSide(server, server.address());
            return;
        }
        if (!(shown instanceof RuntimeObjectInspector running) || running.isCurrent()) {
            return;
        }
        ESObject now = running.row().resolveObject();
        if (now == null) {
            if (!running.row().awaitsItsTree()) {
                inspectorView.clear();
            }
            return;
        }
        ESComponent revealed = running.revealed() == null ? null : now.componentById(running.revealed());
        DebugHierarchyNode objectRow = DebugHierarchyNode.of(now, running.row().listing());
        if (objectRow == null) {
            return;
        }
        showRunning(RuntimeObjectInspector.client(objectRow, now, revealed));
        // quietly: the Inspector shows it already, and must not come in front of a live tab for it
        if (runtime.selectedRow() == null) {
            DebugHierarchyNode row = revealed == null
                    ? objectRow
                    : DebugHierarchyNode.of(revealed, running.row().listing());
            runtime.reselect(row == null ? objectRow : row);
        }
    }

    /**
     * Looked for again now and then on the server's thread: rebuilt on a new object there, or said to be gone. A server
     * that did not answer in time leaves what is shown as it is.
     */
    private void followServerSide(RuntimeObjectInspector shown, ObjectAddress address) {
        takeBackRow(shown.row(), shown.revealed());
        if (--serverCheck > 0) {
            return;
        }
        serverCheck = SERVER_CHECK_TICKS;
        ServerSide.Found now = ServerSide.find(address);
        if (now != null && !shown.isCurrent(now)) {
            showServerSide(shown.row(), address, shown.revealed(), now);
        }
    }

    /**
     * The server's again, now and then: a body's found once it is there, given up on once this client's is gone too;
     * an object's as {@link #followServerSide}.
     */
    private void followMissing(ServerObjectMissing missing) {
        serverCheck = SERVER_CHECK_TICKS;
        if (missing.address() == null) {
            Optional<Entity> found = ServerSide.findEntity(missing.row().entityId());
            if (found != null && found.isPresent()) {
                showServerBody(missing.row(), found);
            } else if (missing.row().resolveEntity() == null) {
                inspectorView.clear();
            }
            return;
        }
        ServerSide.Found found = ServerSide.find(missing.address());
        if (found != null && found.object() != null) {
            showServerSide(missing.row(), missing.address(), missing.revealed(), found);
        }
    }

    /** Dropped when it is gone; the server's looked for again now and then, as it may only have been missed. */
    private void followBody(RuntimeEntityInspector shown) {
        takeBackRow(shown.row(), null);
        if (shown.isCurrent()) {
            return;
        }
        if (shown.copy() == RuntimeCopy.SERVER && shown.row().resolveEntity() != null) {
            if (--serverCheck <= 0) {
                showServerBody(shown.row(), ServerSide.findEntity(shown.row().entityId()));
            }
        } else if (!shown.row().awaitsItsTree()) {
            inspectorView.clear();
        }
    }

    /** Quietly selects the shown row again if a tree rebuilt on this client took the selection away. */
    private void takeBackRow(DebugHierarchyNode row, @Nullable UUID revealed) {
        if (runtime.selectedRow() != null) {
            return;
        }
        if (row.kind() == DebugHierarchyNode.Kind.ENTITY || row.kind() == DebugHierarchyNode.Kind.MOUNT) {
            if (row.resolveEntity() != null) {
                runtime.reselect(row);
            }
            return;
        }
        ESObject now = row.resolveObject();
        if (now == null) {
            return;
        }
        ESComponent component = revealed == null ? null : now.componentById(revealed);
        DebugHierarchyNode take = component != null
                ? DebugHierarchyNode.of(component, row.listing())
                : DebugHierarchyNode.of(now, row.listing());
        if (take != null) {
            runtime.reselect(take);
        }
    }

    /**
     * Gives the Inspector back to the document even if it shows nothing running any more: a stop the server makes
     * takes the bodies away a tick before it says so. Also on logging out, parked editors too: held, the running
     * world's objects and bodies keep its whole client level alive.
     */
    public void letGoOfRunning() {
        gameView.letGo();
        runtimeSettingsView.letGo();
        if (!inspectorOnRunning) {
            return;
        }
        inspectorOnRunning = false;
        if (lastSelected != null) {
            onObjectSelected(lastSelected);
        } else {
            inspectorView.clear();
        }
    }

    public static void bringForward(View view) {
        if (view.getViewContainer() != null) {
            view.getViewContainer().selectView(view);
        }
    }

    /** The root of the tree being edited, or null when no prefab is open. */
    @Nullable
    public ESObject prefabRoot() {
        return getCurrentProject() instanceof ESPrefabProject prefab ? prefab.getPrefabRoot() : null;
    }

    /**
     * Makes {@code newRoot} the document's root (a variant's root placed again, or its undo). Selection,
     * folds and eye toggles are carried over by id; the old root is kept whole for the undo.
     */
    public void swapDocumentRoot(ESObject newRoot) {
        if (!(getCurrentProject() instanceof ESPrefabProject prefab)
                || documentTree == null
                || prefab.getPrefabRoot() == newRoot) {
            return;
        }
        ESObject old = prefab.getPrefabRoot();
        prefab.setPrefabRoot(newRoot);
        documentTree.swapRoot(newRoot);
        old.forEachInSubtree(object -> {
            ESObject now = EditorVisibility.isHidden(object) ? newRoot.findByUuid(object.uuid()) : null;
            if (now != null) {
                EditorVisibility.setHidden(now, true);
            }
        });
        // the old tree is only kept for an undo, which carries the toggles back the same way
        EditorVisibility.forget(old);
        ESObject selected =
                lastSelected != null && (lastSelected == old || lastSelected.isDescendantOf(old)) ? lastSelected : null;
        Set<UUID> unfolded = hierarchyView.unfoldedIds();
        sceneView.showPrefab(documentTree);
        hierarchyView.showPrefab(newRoot);
        hierarchyView.unfold(unfolded);
        if (selected != null) {
            ESObject now = newRoot.findByUuid(selected.uuid());
            hierarchyView.select(now != null ? now : newRoot);
        }
    }

    public ESEditor() {
        OPEN.add(new java.lang.ref.WeakReference<>(this));
        // Configurators that change the inspector's shape (mesh slots, component add/remove) ask for a rebuild instead
        // of waiting for a re-select, and the editor on screen answers. Installed once, not per editor: setHandler
        // overwrites, so a handler per editor left every editor but the newest wired to nothing. In a constructor
        // rather than a static initialiser so the thread it is pinned to is the one that builds editors.
        if (!hooked) {
            hooked = true;
            InspectorRefresh.setHandler(() -> {
                ESEditor editor = current();
                if (editor == null) {
                    return;
                }
                var shown = editor.inspectorView.inspector.getInspectedConfigurable();
                if (shown instanceof RuntimeObjectInspector running) {
                    editor.showRunning(running.rebuilt());
                } else if (runningRow(shown) != null) {
                    return;
                } else if (editor.lastSelected != null) {
                    editor.onObjectSelected(editor.lastSelected);
                }
            });
        }
        // The outward half of document-pane confinement (DocumentPanes): a document editor filters what may come into
        // its own window tree, and without this nothing filtered what may leave, so its preview or outliner could be
        // dropped into the shell — out of the document for good, leaving an undismissable drop highlight behind.
        this.rootWindow.setViewFilter(view -> !DocumentPanes.isConfined(view));
        this.leftWindow.getLeftTop().addView(hierarchyView);
        var copy = new Selector<RuntimeCopy>()
                .setCandidates(List.of(RuntimeCopy.values()))
                .setValue(runtimeCopy, false)
                .setOnValueChanged(picked -> {
                    if (picked != null && picked != runtimeCopy) {
                        runtimeCopy = picked;
                        inspectRunning(runtime.selectedRow());
                    }
                })
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style ->
                                style.textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER))
                        .setText(
                                candidate == null
                                        ? Component.literal("---")
                                        : Component.translatable(candidate.translationKey())));
        copy.setId("es_runtime_copy");
        copy.layout(l -> l.height(14).flexShrink(0));
        copy.style(style -> style.tooltips(Component.translatable("es.simulation.copy.tips")))
                .moveInlineAsDefault();
        var search = new TextField();
        search.setId("es_runtime_search");
        search.setTextResponder(text -> runtime.setFilter(text == null ? "" : text));
        search.textFieldStyle(style -> style.placeholder(Component.translatable("es.runtime.search")));
        search.layout(l -> l.height(14).flexShrink(0));
        search.style(style -> style.tooltips(Component.translatable("es.runtime.search.tips")))
                .moveInlineAsDefault();
        runtime.hierarchyContent().layout(l -> l.heightAuto().flex(1).minHeight(0));
        runtimeView.addChildren(copy, search, runtime.hierarchyContent());
        this.leftWindow.getLeftTop().addView(runtimeView);
        this.leftWindow.getLeftTop().addView(runtimeSettingsView);
        this.leftWindow.getLeftTop().selectView(hierarchyView);
        // a hidden pane does not tick, nor its Hierarchy; the tabs beside the Inspector want their updates either way
        addEventListener(UIEvents.TICK, e -> {
            if (runtime.hasTabs() || runtimeView.isDisplayed()) {
                runtime.update();
            }
            followRunning();
        });
        this.centerWindow.getLeftTop().addView(sceneView);
        this.centerWindow.getLeftTop().addView(gameView);
        this.centerWindow.getLeftTop().selectView(sceneView);
        // Play alone on the Scene's bar, in its middle as Unreal's and Unity's toolbars have it; what it starts is
        // set on the Game view's
        var play = PlayButton.create(this, "es_simulation_play");
        play.layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.leftPercent(50);
            l.topPercent(50);
            l.marginLeft(-PlayButton.SIZE / 2f);
            l.marginTop(-PlayButton.SIZE / 2f);
        });
        sceneView.sceneEditor.topBar.addChild(play);
        hierarchyView.setEditor(this);
        // the library current with its files the moment a person is about to work in it
        SourceCache.checkAll();
        // A click in the viewport selects in THIS editor — through the adapter that owns the proxies,
        // because a proxy belongs to one document and the preview panels build adapters of their own.
        sceneView.adapter.setOnSelect(this::onObjectSelected);
        sceneView.adapter.setInspectorFocus(
                component -> inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                        ? shown.focusOf(component)
                        : null);
        // Unity's Create Prefab: a Hierarchy row dragged onto a folder of the asset browser
        resourceView.getAssetBrowser().addDropHandler(new AssetBrowser.DropHandler() {
            @Override
            public boolean accepts(Object payload, File directory) {
                return payload instanceof ESObject object && prefabs.canCreatePrefab(object, directory);
            }

            @Override
            public void drop(Object payload, File directory) {
                prefabs.createPrefab((ESObject) payload, directory);
            }
        });
    }

    /**
     * The pane follows the shape of what it shows: a component whose set of rows has changed under it — a script
     * saved over with a new exposed variable — is rebuilt without anybody re-selecting. Polled here rather than pushed
     * from the component, because the component that changed may have had no rows at all to notice from.
     */
    @Override
    public void screenTick() {
        super.screenTick();
        if (lastSelected != null
                && isOnScreen()
                && inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                && shown.object() == lastSelected
                && shown.detailsChanged()) {
            InspectorRefresh.request();
        }
        bringRevealedIntoView();
        // nested prefabs saved elsewhere, and this document's own file, once a second while on screen
        if (++sinceSourcesChecked >= 20 && isOnScreen()) {
            sinceSourcesChecked = 0;
            checkDocumentOnDisk();
            prefabs.refreshFromSources();
        }
    }

    /** The file's stamp and content when this editor last agreed with it. */
    private long diskStamp;

    @Nullable
    private CompoundTag diskTag;

    private boolean askingReload;

    private void rememberDisk() {
        File file = getCurrentProjectFile();
        ESObject root = prefabRoot();
        diskStamp = file == null ? 0 : file.lastModified();
        diskTag = root == null ? null : PrefabFile.toTag(root);
    }

    /** This editor wrote {@code tag} to {@code file}: an edit made right after is not a change on disk. */
    void saved(File file, CompoundTag tag) {
        diskStamp = file.lastModified();
        diskTag = tag;
    }

    /** The file changed on disk (an Apply from another document): reloads, asking first if this one has edits too. */
    private void checkDocumentOnDisk() {
        File file = getCurrentProjectFile();
        ESObject root = prefabRoot();
        if (file == null || root == null || askingReload || !file.isFile() || file.lastModified() == diskStamp) {
            return;
        }
        diskStamp = file.lastModified();
        CompoundTag onDisk = new PrefabFile(file).readTag();
        CompoundTag mine = PrefabFile.toTag(root);
        if (onDisk == null || onDisk.equals(mine)) {
            diskTag = mine; // this editor's own save
            return;
        }
        if (mine.equals(diskTag)) {
            reloadDocument(file);
            return;
        }
        askingReload = true;
        Dialog.showCheckBox("es.prefab.changed_on_disk", "es.prefab.changed_on_disk.ask", reload -> {
                    askingReload = false;
                    if (reload) {
                        reloadDocument(file);
                    } else {
                        diskTag = onDisk;
                    }
                })
                .show(getModularUI());
    }

    private void reloadDocument(File file) {
        try {
            var project = ESPrefabProject.TYPE.loadProjectFromFile(file);
            closeCurrentProject(false, () -> loadNewProject(project, file));
        } catch (Exception e) {
            EntityStudio.LOGGER.error("could not reload the prefab {}", file, e);
        }
    }

    /** Shows the editor in {@code window} that already has {@code file} open; false when there is none. */
    static boolean showIfOpen(@Nullable EditorWindow window, File file) {
        if (window == null) {
            return false;
        }
        for (ESEditor editor : open()) {
            if (editor.getWindow() == window && file.equals(editor.getCurrentProjectFile())) {
                window.showEditor(editor);
                return true;
            }
        }
        return false;
    }

    /**
     * Unity's Open Prefab: a new editor in this window, or the one that already has it open.
     */
    public void openPrefab(ResourceLocation prefab) {
        File file = PrefabLoader.fileFor(prefab);
        if (!file.isFile()) {
            return;
        }
        if (showIfOpen(getWindow(), file)) {
            return;
        }
        try {
            var project = ESPrefabProject.TYPE.loadProjectFromFile(file);
            var window = getWindow();
            if (window != null) {
                window.createNewEditor(ESEditor::new).loadProject(project, file);
            } else {
                loadProject(project, file);
            }
        } catch (Exception e) {
            EntityStudio.LOGGER.error("could not open the prefab {}", file, e);
        }
    }

    /**
     * What the Hierarchy, the Inspector and the transform gizmo are all on, or null.
     *
     * <p>One field, read in several places, rather than each of them keeping its own idea of the
     * selection — which is how two of them come to disagree.
     */
    @Nullable
    public ESObject selectedObject() {
        return lastSelected;
    }

    /** The component {@link #reveal} is bringing into view in the Inspector, and the ticks it has waited. */
    @Nullable
    private ESComponent revealing;

    private int revealTicks;

    /**
     * Selects {@code object}, as a click on its Hierarchy row does — and with {@code component}, opens that component's
     * group in the Inspector and scrolls its bar to the top once the Inspector is laid out for it.
     */
    public void reveal(ESObject object, @Nullable ESComponent component) {
        if (component != null) {
            ESObjectInspector.unfold(component);
        }
        hierarchyView.select(object);
        revealing = component;
        revealTicks = 0;
    }

    private void bringRevealedIntoView() {
        if (revealing == null) {
            return;
        }
        var inspected = inspectorView.inspector.getInspectedConfigurable();
        ConfiguratorGroup group = inspected instanceof ESObjectInspector shown
                ? shown.groupOf(revealing)
                : inspected instanceof RuntimeObjectInspector running ? running.groupOf(revealing) : null;
        if (++revealTicks > 40) {
            revealing = null;
            return;
        }
        if (group == null) {
            return;
        }
        // already selected, the Inspector is not built again, so the group the fold was remembered for stays shut
        if (group.isCollapse()) {
            group.setCollapse(false);
            return;
        }
        ScrollerView scroller = inspectorView.inspector.scrollerView;
        float port = scroller.viewPort.getContentHeight();
        if (port <= 0 || group.getSizeHeight() <= 0) {
            return;
        }
        float range = scroller.getContainerHeight() - port;
        if (range > 0) {
            float offset = group.getPositionY() - scroller.viewContainer.getPositionY();
            scroller.verticalScroller.setNormalizedValue(Math.max(0f, Math.min(1f, offset / range)));
        }
        revealing = null;
    }

    /** Hierarchy selection -> inspector shows the object (name/transform/components) + gizmo. */
    public void onObjectSelected(ESObject object) {
        lastSelected = object;
        inspectorOnRunning = false;
        sceneView.adapter.setSelected(object);
        var proxy = sceneView.adapter.proxyFor(object);
        // the object's OWN transform, not the proxy's — ESTransform is an ITransform, so the gizmo
        // drags the data directly and there is nothing to copy back
        sceneView.sceneEditor.setTransformGizmoTarget(
                proxy == null ? null : proxy.data().transform());
        inspectorView.inspect(new ESObjectInspector(object, proxy, this));
    }

    @Override
    protected void initMenus() {
        super.initMenus();
        fileMenu.addProjectProvider(ESPrefabProject.TYPE);
        // no Import menu: importing is resource management, from the Resources panel (a create menu, or a model file
        // dropped on a panel, opens the import dialog), which either keeps the file as a source (copied into sources/,
        // parsed into a read-only cache/<uuid>/) or writes that kind as separate editable assets where the panel looks
    }

    @Override
    protected Editor createNewEditorInstance() {
        return new ESEditor();
    }

    /**
     * The editor's shortcuts: the transport on Persona's keys, the gizmo tools on Unity's Q/W/E/R, the simulation on
     * Unreal's Play In Editor keys.
     *
     * <p>The transport and gizmo keys act on whatever the author is in, resolved from the focus chain, rather than on
     * one fixed panel: the clip editor, the montage editor and the blueprint preview each bring their own transport and
     * viewport, and Space has to mean the one being looked at. Unreal's asset editors work the same way: the transport
     * belongs to the window, not to a panel.
     *
     * <p>Bare keys, so the {@code when} clauses carry the weight: not while typing (a bare W must not refuse to type
     * itself into a name field), and for the gizmo not while the camera is flying, since the scene's fly controls poll
     * those very keys with the right button held.
     */
    @Override
    protected void initKeymap() {
        super.initKeymap();
        var notTyping = KeyContext.notTyping();
        var gizmoUsable = notTyping.and(KeyContext.of(
                context -> !activeScene().isCameraMoving() && !gameView.isCameraMoving(),
                KeyContext.SPECIFICITY_STATE));

        keymap.registerAll(
                transportAction(
                        ESEditorActions.PLAY_PAUSE,
                        KeyChord.key(GLFW.GLFW_KEY_SPACE),
                        KeyChord.UNBOUND,
                        notTyping,
                        target -> {
                            if (target.isPlaying()) {
                                target.pause();
                            } else {
                                target.play();
                            }
                            return true;
                        }),
                transportAction(
                        ESEditorActions.TO_START,
                        KeyChord.key(GLFW.GLFW_KEY_HOME),
                        KeyChord.UNBOUND,
                        notTyping,
                        target -> {
                            target.toStart();
                            return true;
                        }),
                transportAction(
                        ESEditorActions.TO_END,
                        KeyChord.key(GLFW.GLFW_KEY_END),
                        KeyChord.UNBOUND,
                        notTyping,
                        scrub(TransportBar.Target::toEnd)),
                transportAction(
                        ESEditorActions.STEP_BACK,
                        KeyChord.key(GLFW.GLFW_KEY_LEFT),
                        KeyChord.key(GLFW.GLFW_KEY_COMMA),
                        notTyping,
                        scrub(TransportBar.Target::stepBackward)),
                transportAction(
                        ESEditorActions.STEP_FORWARD,
                        KeyChord.key(GLFW.GLFW_KEY_RIGHT),
                        KeyChord.key(GLFW.GLFW_KEY_PERIOD),
                        notTyping,
                        scrub(TransportBar.Target::stepForward)),
                transportAction(
                        ESEditorActions.TOGGLE_LOOP,
                        KeyChord.key(GLFW.GLFW_KEY_L),
                        KeyChord.UNBOUND,
                        notTyping,
                        target -> {
                            if (!target.canLoop()) return false;
                            target.setLooping(!target.isLooping());
                            return true;
                        }),
                transportAction(
                        ESEditorActions.SLOWER,
                        KeyChord.key(GLFW.GLFW_KEY_LEFT_BRACKET),
                        KeyChord.UNBOUND,
                        notTyping,
                        target -> stepRate(target, -1)),
                transportAction(
                        ESEditorActions.FASTER,
                        KeyChord.key(GLFW.GLFW_KEY_RIGHT_BRACKET),
                        KeyChord.UNBOUND,
                        notTyping,
                        target -> stepRate(target, 1)),
                gizmoAction(ESEditorActions.GIZMO_NONE, TransformGizmo.Mode.NONE, GLFW.GLFW_KEY_Q, gizmoUsable),
                gizmoAction(
                        ESEditorActions.GIZMO_TRANSLATE, TransformGizmo.Mode.TRANSLATE, GLFW.GLFW_KEY_W, gizmoUsable),
                gizmoAction(ESEditorActions.GIZMO_ROTATE, TransformGizmo.Mode.ROTATE, GLFW.GLFW_KEY_E, gizmoUsable),
                gizmoAction(ESEditorActions.GIZMO_SCALE, TransformGizmo.Mode.SCALE, GLFW.GLFW_KEY_R, gizmoUsable),
                EditorAction.builder(ESEditorActions.GIZMO_SPACE)
                        .category(ESEditorActions.CATEGORY_SCENE)
                        .defaultChord(KeyChord.key(GLFW.GLFW_KEY_X))
                        .when(gizmoUsable)
                        .onAction(context -> withScene(scene -> {
                            var gizmo = scene.getTransformGizmo();
                            gizmo.setSpace(
                                    gizmo.getSpace() == TransformGizmo.Space.LOCAL
                                            ? TransformGizmo.Space.GLOBAL
                                            : TransformGizmo.Space.LOCAL);
                        }))
                        .build(),

                // Unreal's Alt+P; its F11 is Minecraft's own fullscreen before any screen hears it. Edit Mode is its F8
                EditorAction.builder(ESEditorActions.SIMULATION_PLAY)
                        .category(ESEditorActions.CATEGORY_SIMULATION)
                        .defaultChord(KeyChord.alt(GLFW.GLFW_KEY_P))
                        .when(notTyping)
                        .onAction(context -> {
                            simulation.playOrStop();
                            return heldForSimulation(context);
                        })
                        .build(),
                EditorAction.builder(ESEditorActions.SIMULATION_SELECT)
                        .category(ESEditorActions.CATEGORY_SIMULATION)
                        .defaultChord(KeyChord.alt(GLFW.GLFW_KEY_E))
                        .when(notTyping)
                        .onAction(context -> gameView.toggleEditMode() && heldForSimulation(context))
                        .build(),
                EditorAction.builder(ESEditorActions.SIMULATION_FULLSCREEN)
                        .category(ESEditorActions.CATEGORY_SIMULATION)
                        .defaultChord(KeyChord.alt(GLFW.GLFW_KEY_ENTER))
                        .when(notTyping)
                        .onAction(context -> {
                            if (!SimulationState.active()) {
                                return false;
                            }
                            ClientSimulation.playFullscreen(this);
                            return heldForSimulation(context);
                        })
                        .build(),
                // Unreal's Pause key toggles; its Frame Skip has no key
                EditorAction.builder(ESEditorActions.SIMULATION_PAUSE)
                        .category(ESEditorActions.CATEGORY_SIMULATION)
                        .defaultChord(KeyChord.key(GLFW.GLFW_KEY_PAUSE))
                        .when(notTyping)
                        .onAction(context -> ClientSimulation.togglePause() && heldForSimulation(context))
                        .build(),
                EditorAction.builder(ESEditorActions.SIMULATION_STEP)
                        .category(ESEditorActions.CATEGORY_SIMULATION)
                        .when(notTyping)
                        .onAction(context -> ClientSimulation.requestStep() && heldForSimulation(context))
                        .build(),
                // Unreal's Delete on what is selected in the running world, from its Runtime pane or its Game view
                EditorAction.builder(ESEditorActions.SIMULATION_DELETE)
                        .category(ESEditorActions.CATEGORY_SIMULATION)
                        .defaultChord(KeyChord.key(GLFW.GLFW_KEY_DELETE))
                        .when(notTyping.and(KeyContext.of(this::inRunningWorld, KeyContext.SPECIFICITY_FOCUS)))
                        .onAction(context -> {
                            Entity selected = runtime.selectedEntity();
                            if (!SimulationState.active() || selected == null || selected instanceof Player) {
                                return false;
                            }
                            ClientSimulation.requestRemove(selected.getId());
                            return true;
                        })
                        .build(),
                // Unreal's F and End there: the camera framing it, and it put down on the floor under it
                EditorAction.builder(ESEditorActions.SIMULATION_FOCUS)
                        .category(ESEditorActions.CATEGORY_SIMULATION)
                        .defaultChord(KeyChord.key(GLFW.GLFW_KEY_F))
                        .when(notTyping.and(KeyContext.of(this::inRunningWorld, KeyContext.SPECIFICITY_FOCUS)))
                        .onAction(context -> gameView.frameSelected())
                        .build(),
                EditorAction.builder(ESEditorActions.SIMULATION_TO_FLOOR)
                        .category(ESEditorActions.CATEGORY_SIMULATION)
                        .defaultChord(KeyChord.key(GLFW.GLFW_KEY_END))
                        .when(notTyping.and(KeyContext.of(this::inRunningWorld, KeyContext.SPECIFICITY_FOCUS)))
                        .onAction(context -> gameView.dropSelectedToFloor())
                        .build(),
                // heard by the Game view while the game has the input (GameView#shortcut); otherwise it passes on
                EditorAction.builder(ESEditorActions.SIMULATION_RELEASE)
                        .category(ESEditorActions.CATEGORY_SIMULATION)
                        .defaultChord(KeyChord.key(GLFW.GLFW_KEY_ESCAPE))
                        .onAction(context -> false)
                        .build());
    }

    /**
     * An action on the transport of the pane the focus is in.
     *
     * <p>{@code action} reports whether it did anything, and a false — no transport here, or one that
     * cannot do this — passes the chord on instead of swallowing it.
     */
    private EditorAction transportAction(
            ResourceLocation id,
            KeyChord chord,
            KeyChord alternative,
            KeyContext when,
            Predicate<TransportBar.Target> action) {
        return EditorAction.builder(id)
                .category(ESEditorActions.CATEGORY_PLAYBACK)
                .defaultChord(chord)
                .defaultAlternative(alternative)
                .when(when)
                .onAction(context -> {
                    var transport = activeTransport();
                    return transport != null && action.test(transport);
                })
                .build();
    }

    /** The focus in the Game view or the Runtime pane: what is selected in the running world is what a key acts on. */
    private boolean inRunningWorld(KeymapContext context) {
        UIElement focused =
                context instanceof EditorKeymapDispatcher dispatcher ? dispatcher.getFocusedElement() : null;
        return focused != null && (holds(focused, gameView) || holds(focused, runtimeView));
    }

    /**
     * The focus inside {@code view}, or on the pane showing it in front. A click on what cannot take the focus — a row
     * of the Runtime pane — gives it to the nearest that can: the pane, not the view.
     */
    private boolean holds(UIElement focused, View view) {
        if (!view.isDisplayed()) {
            return false;
        }
        for (UIElement at = focused; at != null && at != this; at = at.getParent()) {
            if (at == view) {
                return true;
            }
        }
        for (UIElement at = view; at != null && at != this; at = at.getParent()) {
            if (at == focused) {
                return true;
            }
        }
        return false;
    }

    /**
     * A simulation key is the editor's until it comes up: held, its repeats would do it again — put the editor away
     * that it just brought back — or, with the editor put away, reach the game.
     */
    private static boolean heldForSimulation(KeymapContext context) {
        GameViewInput.swallow(context.chord().keyCode());
        return true;
    }

    /** Wraps a timeline-only operation: a graph preview has no frames to step along. */
    private static Predicate<TransportBar.Target> scrub(Consumer<TransportBar.Target> action) {
        return target -> {
            if (!target.canScrub()) return false;
            action.accept(target);
            return true;
        };
    }

    /**
     * Switching to the mode it already has still counts as handled — see Photon's editor. The Game view has no gizmo of
     * its own to set: it uses the Scene's tools (doc 63 §11.19).
     */
    private EditorAction gizmoAction(ResourceLocation id, TransformGizmo.Mode mode, int key, KeyContext when) {
        return EditorAction.builder(id)
                .category(ESEditorActions.CATEGORY_SCENE)
                .defaultChord(KeyChord.key(key))
                .when(when)
                .onAction(
                        context -> withScene(scene -> scene.getTransformGizmo().setMode(mode)))
                .build();
    }

    /** Persona's speed selector, one step at a time. */
    private static boolean stepRate(TransportBar.Target target, int direction) {
        target.setPlayRate(TransportBar.steppedRate(target.playRate(), direction));
        return true;
    }

    private boolean withScene(Consumer<SceneEditor> action) {
        action.accept(activeScene());
        return true;
    }

    /**
     * The viewport the author is in, or the prefab scene when the focus is nowhere in particular — or in the Game view,
     * whose tools are the prefab scene's.
     *
     * <p>The fallback is deliberate: clicking a viewport focuses the nearest focusable ancestor, which for the shell's
     * own Scene pane is the editor root, so requiring a focused viewport would make the gizmo keys work in documents
     * and not in the thing the editor is mostly used for.
     */
    private SceneEditor activeScene() {
        var ui = getModularUI();
        var focused = ui == null ? null : ui.getFocusedElement();
        if (focused != null && holds(focused, gameView)) {
            return sceneView.sceneEditor;
        }
        var scene = findInFocusChain(SceneEditor.class);
        return scene != null ? scene : sceneView.sceneEditor;
    }

    @Nullable
    private TransportBar.Target activeTransport() {
        var bar = findInFocusChain(TransportBar.class);
        return bar == null ? null : bar.target();
    }

    /**
     * The nearest {@code type} to the focus: on the way up from the focused element, and inside each
     * ancestor's own subtree.
     *
     * <p>Up and down, because neither alone finds it: a transport bar is a sibling of the thing that has the focus, not
     * an ancestor (nobody focuses a play button), and searching only downward from the root would find the first
     * pane's, not this one's.
     */
    @Nullable
    private <T> T findInFocusChain(Class<T> type) {
        var ui = getModularUI();
        var focused = ui == null ? null : ui.getFocusedElement();
        for (var element = focused; element != null; element = element.getParent()) {
            var found = findInSubtree(element, type);
            if (found != null) return found;
            if (element == this) break;
        }
        return null;
    }

    @Nullable
    private static <T> T findInSubtree(UIElement root, Class<T> type) {
        if (!root.isDisplayed()) return null;
        if (type.isInstance(root)) return type.cast(root);
        for (var child : root.getChildren()) {
            var found = findInSubtree(child, type);
            if (found != null) return found;
        }
        return null;
    }

    @Override
    protected void loadNewProject(IProject project, @Nullable File projectFile) {
        super.loadNewProject(project, projectFile);
        lastSelected = null;
        // the panel still shows an object of the tree being replaced, wired to a proxy about to be evicted: edits made
        // in it would land on a tree nothing reads any more
        inspectorView.clear();
        // the tree that was open is finished with: its components are told, and the session's eye toggles and folds
        // for its objects forgotten. Its objects only: this editor may not be the only one open, and those two sets are
        // process-wide.
        ESObject closing = documentTree == null ? null : documentTree.root();
        if (documentTree != null) {
            documentTree.destroy();
        }
        EditorVisibility.forget(closing);
        ESObjectInspector.forgetFolds(closing);
        ESObject root = project instanceof ESPrefabProject prefab ? prefab.getPrefabRoot() : null;
        // The document is a tree with an owner, like a mount on an entity. Built here and nowhere else: a tree has one
        // owner, so a view that adopted the root it was handed would take it from whichever view adopted it first, and
        // the loser's components would go on resolving against a library nothing else was using.
        // beingEdited: the document is edited, not simulated. No animation runs and, above all, no pose source takes
        // the bone objects over: a bound joint reads its matrix out of the live pose and ignores its own TRS, so with a
        // blueprint on the rig every Hierarchy transform was read-only and the gizmo did nothing. A Play Scene button
        // and a global gate to turn the running half off were removed: showing the asset and letting it be edited is
        // not a mode. A viewport that plays animation is a preview, with its own tree (PreviewRig) and transport.
        documentTree = root == null
                ? null
                : PrefabInstance.forEditor(() -> false)
                        .beingEdited(true)
                        .adopt(ESPrefabProject.idOf(projectFile), root);
        sceneView.showPrefab(documentTree);
        hierarchyView.showPrefab(root);
        prefabs.reset();
        rememberDisk();
    }

    /**
     * Writes the open prefab back to its file: the ordinary project save, as {@code File → Save} does, with nothing
     * prefab-specific left in it. Kept as a named method for its callers (Play saving first, the UI tests).
     */
    public boolean savePrefab() {
        if (getCurrentProject() == null || getCurrentProjectFile() == null) {
            return false;
        }
        saveProject(null, false);
        return true;
    }

    /**
     * The save dialog, with the one rule a prefab name has to obey.
     *
     * <p>Overridden rather than left to {@code ProjectType.saveProjectToFile} because LDLib2's {@code saveAsProject}
     * swallows the exception, so a refusal there is a dialog that closes and a file that never appears. The author
     * needs to be told which rule they broke, when they broke it, and put back in the dialog.
     */
    @Override
    public void saveAsProject(@Nullable File defaultSaveFile, @Nullable Runnable onFinish) {
        if (!(getCurrentProject() instanceof ESPrefabProject)) {
            super.saveAsProject(defaultSaveFile, onFinish);
            return;
        }
        var type = ESPrefabProject.TYPE;
        File root = type.getRootSavePath(getCurrentProject(), LDLib2.getAssetsDir());
        File initial = defaultSaveFile != null
                ? defaultSaveFile
                : type.getDefaultSaveFile(getCurrentProject(), LDLib2.getAssetsDir());
        Dialog.showFileDialog(
                        "ldlib.gui.editor.tips.save_as",
                        root,
                        false,
                        initial,
                        Dialog.suffixFilter(PrefabFile.EXTENSION),
                        file -> {
                            if (file == null || file.isDirectory()) {
                                if (onFinish != null) {
                                    onFinish.run();
                                }
                                return;
                            }
                            File target = file.getName().endsWith(PrefabFile.EXTENSION)
                                    ? file
                                    : new File(file.getParentFile(), file.getName() + PrefabFile.EXTENSION);
                            ResourceLocation id = PrefabLoader.idFor(target);
                            if (id == null) {
                                Dialog.showNotification(
                                                "es.prefab.bad_name",
                                                PrefabLoader.NAMING_RULE,
                                                () -> saveAsProject(initial, onFinish))
                                        .show(getModularUI());
                                return;
                            }
                            if (prefabs.wouldHoldItselfAs(id)) {
                                Dialog.showNotification(
                                                "es.prefab.nesting",
                                                "es.prefab.save_as.cyclic",
                                                () -> saveAsProject(initial, onFinish))
                                        .show(getModularUI());
                                return;
                            }
                            try {
                                type.saveProjectToFile(getCurrentProject(), target);
                                currentProjectFile = target;
                            } catch (Exception e) {
                                EntityStudio.LOGGER.error("could not save the prefab {}", target, e);
                            }
                            if (onFinish != null) {
                                onFinish.run();
                            }
                        })
                .show(getModularUI());
    }

    @Override
    protected void closeCurrentProject() {
        super.closeCurrentProject();
        lastSelected = null;
        ESObject closing = documentTree == null ? null : documentTree.root();
        if (documentTree != null) {
            documentTree.destroy();
        }
        documentTree = null;
        EditorVisibility.forget(closing);
        ESObjectInspector.forgetFolds(closing);
        sceneView.showPrefab(null);
        hierarchyView.showPrefab(null);
        prefabs.reset();
        diskTag = null;
    }
}
