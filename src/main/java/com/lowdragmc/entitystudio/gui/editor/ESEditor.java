package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebugPanels;
import com.lowdragmc.entitystudio.client.scene.ClientSceneEditing;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.client.simulation.GameViewInput;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.scene.ESSceneProject;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceEditorView;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceScenePanel;
import com.lowdragmc.entitystudio.gui.editor.simulation.AddEntityDialog;
import com.lowdragmc.entitystudio.gui.editor.simulation.EditorSimulation;
import com.lowdragmc.entitystudio.gui.editor.simulation.GameView;
import com.lowdragmc.entitystudio.gui.editor.simulation.MountAuthoring;
import com.lowdragmc.entitystudio.gui.editor.simulation.MountDialog;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeCopy;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeEntityInspector;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeMountInspector;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeSettingsView;
import com.lowdragmc.entitystudio.gui.editor.simulation.ServerObjectMissing;
import com.lowdragmc.entitystudio.gui.editor.simulation.ServerSide;
import com.lowdragmc.entitystudio.gui.editor.tool.ToolsMenu;
import com.lowdragmc.entitystudio.gui.editor.view.HierarchyView;
import com.lowdragmc.entitystudio.gui.editor.view.TransportBar;
import com.lowdragmc.entitystudio.gui.editor.view.ViewportNavigation;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.entitystudio.runtime.debug.ObjectAddress;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.keymap.EditorAction;
import com.lowdragmc.lowdraglib2.editor.keymap.EditorKeymapDispatcher;
import com.lowdragmc.lowdraglib2.editor.keymap.KeyChord;
import com.lowdragmc.lowdraglib2.editor.keymap.KeyContext;
import com.lowdragmc.lowdraglib2.editor.keymap.KeymapCategories;
import com.lowdragmc.lowdraglib2.editor.keymap.KeymapContext;
import com.lowdragmc.lowdraglib2.editor.project.IProject;
import com.lowdragmc.lowdraglib2.editor.project.ProjectType;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.CommandEvents;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import com.lowdragmc.lowdraglib2.utils.AssetMounts;
import com.lowdragmc.photon.gui.editor.FXDocuments;
import com.lowdragmc.photon.gui.editor.FXFileType;
import com.lowdragmc.photon.gui.editor.FXProject;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.annotation.ParametersAreNonnullByDefault;
import net.minecraft.MethodsReturnNonnullByDefault;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The EntityStudio editor shell, a Unity-like layout around the open document. The document brings its own views (a
 * prefab's Hierarchy and Scene: {@link PrefabSession}); the shell keeps what every document shares: the Inspector,
 * resources, history, the Game view and the simulation. LDLib2's {@link Editor} provides docking, menus and the
 * inspector, resource and history views.
 */
@ParametersAreNonnullByDefault
@MethodsReturnNonnullByDefault
public class ESEditor extends Editor {
    public static final ResourceLocation WINDOW_ID =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "editor");
    public static final SpriteTexture ICON = SpriteTexture.of("es:textures/gui/icon.png");

    /**
     * The gizmo tool and space while no prefab is open: the Game view's. Its space goes to a prefab's Scene when one
     * opens and comes back when it closes, so it carries from document to document as it did when the editor had one
     * Scene; the tool is none after either, nothing being selected. Declared before the Game view, which reads it as it
     * is built.
     */
    private final TransformGizmo ownTools = new TransformGizmo();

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
         * A body's row: Delete, as its key does — not a player's. A mount's row: taken off, any — on a player only on
         * themselves (doc 63 §11.24). In a scene's edit level, a prefab's object row: a child added, or taken out; a
         * component's: taken off. Each is the scene's own change, as the Inspector's are (doc 65 §10.19).
         */
        @Override
        public boolean openMenu(DebugHierarchyNode row, UIEvent event) {
            Entity body = row.resolveEntity();
            if (body == null || !ClientSimulation.editsWorld()) {
                return false;
            }
            int id = body.getId();
            var menu = TreeBuilder.Menu.start();
            ESObject object = row.resolveObject();
            if (row.kind() == DebugHierarchyNode.Kind.ENTITY && !(body instanceof Player)) {
                menu.leaf(Icons.REMOVE_FILE, "es.runtime.delete", () -> ClientSimulation.requestRemove(id));
            } else if (row.kind() == DebugHierarchyNode.Kind.MOUNT
                    && (!(body instanceof Player) || body == Minecraft.getInstance().player)) {
                String mount = row.mountId();
                menu.leaf(Icons.REMOVE_FILE, "es.runtime.unmount", () -> ClientSimulation.requestUnmount(id, mount));
            } else if (row.kind() == DebugHierarchyNode.Kind.OBJECT
                    && object != null
                    && MountAuthoring.authors(object)) {
                menu.leaf(
                        Icons.ADD_FILE,
                        "es.hierarchy.add_child",
                        () -> MountAuthoring.addChild(object, ESEditor.this::refusedInScene));
                if (MountAuthoring.removable(object)) {
                    menu.leaf(
                            Icons.REMOVE_FILE,
                            "es.hierarchy.remove",
                            () -> MountAuthoring.removeObject(object, ESEditor.this::refusedInScene));
                }
            } else if (row.kind() == DebugHierarchyNode.Kind.COMPONENT
                    && object != null
                    && row.resolveComponent() != null
                    && MountAuthoring.authors(object)) {
                ESComponent component = row.resolveComponent();
                menu.leaf(
                        Icons.REMOVE_FILE,
                        "es.inspector.remove_component",
                        () -> MountAuthoring.removeComponent(object, component, ESEditor.this::refusedInScene));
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
            if (prefabs.isEmpty() || !ClientSimulation.editsWorld()) {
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

        /** The Game view's camera onto it, as F does. */
        @Override
        public boolean frame(DebugHierarchyNode row) {
            Entity body = row.resolveEntity();
            return body != null && gameView.frame(body);
        }
    });
    /** The Runtime pane has the Inspector: given back to the document's selection when the simulation ends. */
    private boolean inspectorOnRunning;

    private RuntimeCopy runtimeCopy = RuntimeCopy.CLIENT;
    /** Ticks the body shown has been gone: one made again under its UUID soon after is shown in its place. */
    private int bodyGoneTicks;

    private static final int BODY_AGAIN_TICKS = 10;
    /**
     * Ticks the body shown may take to come again once the level changed under it while a scene is edited (a
     * simulation of the scene begun or ended; the copy or the edit level has the same bodies by UUID). It stays
     * selected, as a simulation keeps the editor's selection (doc 65 §10.20); the new level's chunks bring the bodies
     * in their own time.
     */
    private static final int TRIP_AGAIN_TICKS = 200;
    /**
     * The level the body shown was last followed in, held weakly: an editor put away across a logout is ticked no
     * more, and a strong reference would keep the left world's whole client level.
     */
    private java.lang.ref.WeakReference<Level> followedLevel = new java.lang.ref.WeakReference<>(null);
    /** Ticks left of {@link #TRIP_AGAIN_TICKS} since the level changed. */
    private int tripTicks;
    /** Ticks till the server's object shown, or missing, is looked for again — a reload rebuilds its tree there. */
    private int serverCheck;

    private static final int SERVER_CHECK_TICKS = 10;

    /**
     * Every editor built this session, oldest first, held weakly: nothing in LDLib2 says when an editor is finished.
     * Leaving the element tree is also what popping out to a window of its own, docking back and a minimize look like.
     * An exited one stays listed till it is collected, with no window and no project. Whoever is using an editor keeps
     * it alive; this only enumerates.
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

    /** The editor last ticked on screen: which of several is behind a tab that is not one of ours. */
    private static WeakReference<ESEditor> lastOnScreen = new WeakReference<>(null);

    /** {@link #current}, or the editor it was before a tab of another kind came in front of it: see {@link #isInUse}. */
    @Nullable
    public static ESEditor inUse() {
        ESEditor current = current();
        if (current != null) {
            return current;
        }
        ESEditor last = lastOnScreen.get();
        return last != null && last.isInUse() ? last : null;
    }

    /**
     * On screen, or right behind a tab of another kind in the window on screen: an effect opened from this editor. The
     * author has not left it, so a scene shown in the world for it stays shown, and a screen the game opens puts the
     * window away rather than closing it.
     */
    public boolean isInUse() {
        if (isOnScreen()) {
            return true;
        }
        var window = getWindow();
        var mui = getModularUI();
        return window != null
                && mui != null
                && !mui.isRemoved()
                && lastOnScreen.get() == this
                && !(window.getCurrentEditor() instanceof ESEditor);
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
     * well as when it leaves the tree.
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
        gone = true;
        runtime.closeTabs();
        super.onRemoved();
    }

    private boolean gone;

    /** Its window taken down for good, and it with it; not when put away or moved to a window of its own. */
    public boolean isGone() {
        return gone;
    }

    /** Whether {@link InspectorRefresh}'s handler has been installed — once, not once per editor. */
    private static boolean hooked;

    /**
     * The Game view and the Runtime pane brought forward in their panes (for a scene, its settings instead of the
     * Runtime pane: its edit level is what the Game view shows). Or, the simulation over, the open document's Hierarchy
     * and the Inspector back, the Game view left in front as Unreal leaves its viewport (doc 63 §11, doc 65 §10.24).
     * Back from a trip into a sequence's preview scene, that sequence's tab instead: its own picture shows the scene.
     */
    public void showGameView(boolean game) {
        if (game) {
            // only into that tab's own scene: a trip anywhere else (a scene's edit level) is the Game view's
            SequenceEditorView sequence = SequenceEditorView.scenePreviewTab(this);
            if (sequence != null
                    && !SimulationState.active()
                    && SimulationState.previewing().equals(SequenceEditorView.sceneWanted(this))) {
                bringForward(sequence);
                return;
            }
            bringForward(gameView);
            SceneSession scene = sceneSession();
            bringForward(scene != null ? scene.view : runtimeView);
            return;
        }
        PrefabSession session = prefabSession();
        if (session != null) {
            bringForward(session.hierarchyView);
        }
        bringForward(inspectorView);
        letGoOfRunning();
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
            // a rebuilt tree takes its rows and the selection away for a tick: keep showing it. Likewise a body taken
            // out that may be made again under its UUID (a scene's undo; followBody waits a moment for it), or made
            // again already with its new row still being unfolded to: the selection lost is the old row's. And a body
            // whose level this client left (a scene's simulation begun or ended), the same bodies being in the next
            Level now = Minecraft.getInstance().level;
            DebugHierarchyNode was = runningRow(shown);
            boolean bodyGone = shown instanceof RuntimeEntityInspector body
                            && (body.entity().isRemoved()
                                    || body.entity().level() != now
                                    || runtime.reveals(body.row()))
                    || shown instanceof RuntimeObjectInspector part && (part.bodyGone() || revealsRowOf(part));
            if (was != null && !was.awaitsItsTree() && !bodyGone) {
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

    /**
     * Whether the Runtime pane is still unfolding to the row {@code part} was quietly selected at again (a body made
     * again under another id, its new row not drawn yet), so the old row's selection, lost on the way, is no reason to
     * empty the Inspector.
     */
    private boolean revealsRowOf(RuntimeObjectInspector part) {
        if (runtime.reveals(part.row())) {
            return true;
        }
        ESComponent revealed = part.revealed() == null ? null : part.object().componentById(part.revealed());
        DebugHierarchyNode row = revealed == null
                ? null
                : DebugHierarchyNode.of(revealed, part.row().listing());
        return row != null && runtime.reveals(row);
    }

    /** Rebuilt when its tree is (a reload) or its components change, dropped when it is gone. */
    private void followRunning() {
        Level level = Minecraft.getInstance().level;
        if (level != followedLevel.get()) {
            followedLevel = new java.lang.ref.WeakReference<>(level);
            tripTicks = SceneEditState.editing() ? TRIP_AGAIN_TICKS : 0;
        } else if (tripTicks > 0) {
            tripTicks--;
        }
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
            bodyGoneTicks = 0;
            return;
        }
        ESObject now = running.row().resolveObject();
        if (now == null && running.bodyGone()) {
            // a scene's undo and redo make a body again from its save: the same UUID, another id. The object is
            // looked for on it, its tree given a moment
            Entity again = bodyAgain(running.body());
            PrefabInstance tree = again == null
                    ? null
                    : ESEntityRuntime.instance(again, running.row().mountId());
            now = tree == null ? null : tree.root().findByUuid(running.object().uuid());
            if (now == null) {
                if (++bodyGoneTicks > Math.max(BODY_AGAIN_TICKS, tripTicks)) {
                    bodyGoneTicks = 0;
                    inspectorView.clear();
                }
                return;
            }
            bodyGoneTicks = 0;
        }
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
        // quietly: the Inspector shows it already, and must not come in front of a live tab for it. Not its owner
        // for a component taken off: a Delete pressed again would take that, or the body, next
        boolean revealedGone = running.revealed() != null && revealed == null;
        // the row selected may still be the old body's, made again under another id: that row goes in a moment, and
        // the selection with it, which would clear what is shown now (the new body's)
        DebugHierarchyNode selected = runtime.selectedRow();
        Entity selectedBody = selected == null ? null : selected.resolveEntity();
        boolean stale = selected != null && (selectedBody == null || selectedBody.isRemoved());
        if ((selected == null || stale) && !revealedGone) {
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
            bodyGoneTicks = 0;
            return;
        }
        if (shown.copy() == RuntimeCopy.SERVER && shown.row().resolveEntity() != null) {
            if (--serverCheck <= 0) {
                showServerBody(shown.row(), ServerSide.findEntity(shown.row().entityId()));
            }
            return;
        }
        if (shown.row().awaitsItsTree()) {
            return;
        }
        // a scene's undo and redo make an object again from its save: the same UUID, a body of another id. Shown
        // straight away, its row quietly selected once the Runtime pane has drawn it
        Entity again = bodyAgain(shown.entity().getUUID());
        if (again != null) {
            bodyGoneTicks = 0;
            DebugHierarchyNode row = DebugHierarchyNode.root(DebugHierarchyNode.Listing.EVERYTHING)
                    .entity(again.getId());
            inspectorView.inspect(new RuntimeEntityInspector(row, RuntimeCopy.CLIENT, again));
            runtime.reselect(row);
        } else if (++bodyGoneTicks > Math.max(BODY_AGAIN_TICKS, tripTicks)) {
            bodyGoneTicks = 0;
            inspectorView.clear();
        }
    }

    /** A live body here with {@code id}; null for none. */
    @Nullable
    private static Entity bodyAgain(UUID id) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return null;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity.isAlive() && entity.getUUID().equals(id)) {
                return entity;
            }
        }
        return null;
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
        // a scene's objects are what Runtime lists in its edit level too: what it shows is followed back into it by
        // UUID, as a simulation keeps the editor's selection (doc 65 §10.20). On logout, ClientSceneEditing lets go
        // again once it has forgotten the editing
        if (sceneSession() != null && SceneEditState.editing()) {
            return;
        }
        inspectorOnRunning = false;
        PrefabSession session = prefabSession();
        if (session == null || !session.inspectSelected()) {
            inspectorView.clear();
        }
    }

    /** The document put something in the Inspector: the Runtime pane no longer has it. */
    void documentHasTheInspector() {
        inspectorOnRunning = false;
    }

    public static void bringForward(View view) {
        if (view.getViewContainer() != null) {
            view.getViewContainer().selectView(view);
        }
    }

    /**
     * The open document when it is a prefab; null when nothing is open or the document is of another type (doc 65).
     * Everything that only makes sense for a prefab asks this, not the file's name or whether a tree happens to be
     * there.
     */
    @Nullable
    public ESPrefabProject prefabProject() {
        return getCurrentProject() instanceof ESPrefabProject prefab ? prefab : null;
    }

    /** The root of the tree being edited, or null when the open document is not a prefab. */
    @Nullable
    public ESObject prefabRoot() {
        ESPrefabProject prefab = prefabProject();
        return prefab == null ? null : prefab.getPrefabRoot();
    }

    /** The id the open prefab loads by; null when the document is not a prefab or has never been saved. */
    @Nullable
    public ResourceLocation prefabId() {
        return prefabProject() == null ? null : ESPrefabProject.idOf(getCurrentProjectFile());
    }

    /** The open prefab's views, tree and selection in this editor; null when the open document is not a prefab. */
    @Nullable
    public PrefabSession prefabSession() {
        ESPrefabProject prefab = prefabProject();
        PrefabSession session = prefab == null ? null : prefab.session();
        return session != null && session.editor == this ? session : null;
    }

    /** The open scene's settings view and edit level in this editor; null when the open document is not a scene. */
    @Nullable
    public SceneSession sceneSession() {
        SceneSession session = getCurrentProject() instanceof ESSceneProject scene ? scene.session() : null;
        return session != null && session.editor == this ? session : null;
    }

    /**
     * The gizmo tool and space the Game view uses and a gizmo key sets when no viewport has the focus: the open
     * prefab's Scene's (doc 63 §11.19, one toolbar for both), or the editor's own while none is open.
     */
    public TransformGizmo gizmoTools() {
        PrefabSession session = prefabSession();
        return session != null ? session.tools() : ownTools;
    }

    /** A prefab's Scene opening takes up the space the author had. */
    void handToolsTo(TransformGizmo scene) {
        scene.setSpace(ownTools.getSpace());
    }

    /** And its closing leaves its tool and space with the editor. */
    void takeToolsBack(TransformGizmo scene) {
        ownTools.setMode(scene.getMode());
        ownTools.setSpace(scene.getSpace());
    }

    /** How many steps the History keeps. */
    public static final int HISTORY_STEPS = 100;

    public ESEditor() {
        this.icon.style(style -> style.backgroundTexture(ICON));
        // LDLib2 keeps 20 steps; a scene put together object by object went past that in minutes
        historyView.setMaxHistoryCount(HISTORY_STEPS);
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
                } else if (runningRow(shown) == null) {
                    PrefabSession session = editor.prefabSession();
                    if (session != null) {
                        session.inspectSelected();
                    }
                }
            });
        }
        // The outward half of document-pane confinement (DocumentPanes): a document editor filters what may come into
        // its own window tree, and without this nothing filtered what may leave, so its preview or outliner could be
        // dropped into the shell — out of the document for good, leaving an undismissable drop highlight behind.
        this.rootWindow.setViewFilter(view -> !DocumentPanes.isConfined(view));
        var copy = new Selector<RuntimeCopy>()
                .setCandidates(List.of(RuntimeCopy.values()))
                .setValue(runtimeCopy, false)
                .setOnValueChanged(picked -> {
                    if (picked != null && picked != runtimeCopy) {
                        runtimeCopy = picked;
                        inspectRunning(runtime.selectedRow());
                    }
                })
                .setCandidateUIProvider(UIElementProvider.text(candidate -> candidate == null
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
        search.layout(l -> l.height(14).flexGrow(1).flexShrink(1).minWidth(0));
        search.style(style -> style.tooltips(Component.translatable("es.runtime.search.tips")))
                .moveInlineAsDefault();
        var add = new Button();
        add.noText().addPreIcon(Icons.ADD).setOnClick(e -> {
            if (ClientSceneEditing.editing() == null) {
                AddEntityDialog.show(runtimeView);
                return;
            }
            // a scene's objects are anchors too (doc 65 §10.20)
            var menu = TreeBuilder.Menu.start()
                    .leaf(Icons.ADD_FILE, "es.runtime.add_entity.menu", () -> AddEntityDialog.show(runtimeView))
                    .leaf(Icons.ADD_FILE, "es.runtime.add_anchor", () -> {
                        Vec3 at = GameSelection.dropAt(0.5, 0.5);
                        if (at != null) {
                            ClientSimulation.requestSpawn(ESEntities.SCENE_ANCHOR.get(), at);
                        }
                    });
            openMenu(runtime.hierarchyContent(), e.x, e.y, menu);
        });
        add.addClass("__white_icon__");
        add.setId("es_runtime_add_entity");
        add.layout(l -> l.width(14).height(14).paddingAll(1).flexShrink(0));
        add.style(style -> style.tooltips(Component.translatable("es.runtime.add_entity.tips")))
                .moveInlineAsDefault();
        var searchRow = new UIElement();
        searchRow.layout(
                l -> l.flexDirection(FlexDirection.ROW).height(14).flexShrink(0).gapAll(1));
        searchRow.addChildren(add, search);
        // only where the editor changes the world: a simulation's sandbox, or a scene's edit level. From the row's
        // tick: LDLib2 does not tick an element that is not active
        searchRow.addEventListener(UIEvents.TICK, e -> add.setActive(ClientSimulation.editsWorld()));
        runtime.hierarchyContent().layout(l -> l.heightAuto().flex(1).minHeight(0));
        runtimeView.addChildren(copy, searchRow, runtime.hierarchyContent());
        // a paste going into the scene is not on the History until it is all in: Undo and Redo wait for it, or they
        // would take back the step under it with it on top (doc 65 §10.20). Added after the History's own listener on
        // this editor, so heard before it (LDLib2 runs an element's later listeners first), which then hears nothing
        addEventListener(UIEvents.EXECUTE_COMMAND, e -> {
            SceneSession scene = sceneSession();
            if (scene != null
                    && scene.pasting()
                    && (CommandEvents.UNDO.equals(e.command) || CommandEvents.REDO.equals(e.command))) {
                e.stopImmediatePropagation();
            }
        });
        // a hidden pane does not tick, nor its Hierarchy; the tabs beside the Inspector want their updates either way
        addEventListener(UIEvents.TICK, e -> {
            if (runtime.hasTabs() || runtimeView.isDisplayed()) {
                runtime.update();
            }
            followRunning();
        });
        // the library current with its files the moment a person is about to work in it
        SourceCache.checkAll();
        // capture phase: which document the author is working in, before anything under the pointer takes the click
        addEventListener(UIEvents.MOUSE_DOWN, e -> noteDocument(e.target), true);
    }

    /** The document last clicked in, for Save Document from outside it; see {@link #documentToSave}. */
    @Nullable
    private WeakReference<DocumentSave> lastDocument;

    private void noteDocument(@Nullable UIElement target) {
        for (UIElement at = target; at != null && at != this; at = at.getParent()) {
            if (at instanceof DocumentSave document) {
                lastDocument = new WeakReference<>(document);
                return;
            }
        }
        // the prefab's own panes are its document, which the editor's Save writes
        PrefabSession session = prefabSession();
        if (target != null
                && session != null
                && (holds(target, session.sceneView) || holds(target, session.hierarchyView))) {
            lastDocument = null;
        }
    }

    /**
     * What Ctrl+S saves when it is not the prefab: the document editor holding the focus, its own Details pane
     * included; or, with the focus in the shared Inspector, nowhere, or on the pane showing it, the one last clicked
     * in, while it is on screen. Null inside a graph, which saves its own level by its own Save command, and anywhere
     * else.
     */
    @Nullable
    private DocumentSave documentToSave(KeymapContext context) {
        UIElement focused =
                context instanceof EditorKeymapDispatcher dispatcher ? dispatcher.getFocusedElement() : null;
        for (UIElement at = focused; at != null && at != this; at = at.getParent()) {
            if (at instanceof GraphView) {
                return null;
            }
            if (at instanceof DocumentSave document) {
                return document;
            }
        }
        DocumentSave last = lastDocument == null ? null : lastDocument.get();
        if (!(last instanceof UIElement element) || element.getModularUI() == null || !element.isDisplayed()) {
            return null;
        }
        // a click on what cannot take the focus (a toggle, a button, a gap) leaves it on the pane around the document
        if (focused == null || focused == this || holds(focused, inspectorView) || encloses(focused, element)) {
            return last;
        }
        return null;
    }

    private boolean encloses(UIElement outer, UIElement inner) {
        for (UIElement at = inner; at != null && at != this; at = at.getParent()) {
            if (at == outer) {
                return true;
            }
        }
        return false;
    }

    /**
     * The Game view and the Runtime panes are a document's to play or edit in: docked before it loads, so a layout
     * saved for its type finds them by name; taken down with it, so an editor with nothing open shows none of them.
     */
    @Override
    protected void loadNewProject(IProject project, @Nullable File projectFile) {
        if (gameView.getViewContainer() == null) {
            this.leftWindow.getLeftTop().addView(runtimeView);
            this.leftWindow.getLeftTop().addView(runtimeSettingsView);
            this.centerWindow.getLeftTop().addView(gameView);
        }
        super.loadNewProject(project, projectFile);
    }

    @Override
    protected void closeCurrentProject() {
        super.closeCurrentProject();
        letGoOfRunning();
        runtimeView.removeSelf();
        runtimeSettingsView.removeSelf();
        gameView.removeSelf();
    }

    @Override
    public void screenTick() {
        super.screenTick();
        if (isOnScreen()) {
            lastOnScreen = new WeakReference<>(this);
        }
        bringRevealedIntoView();
        PrefabSession session = prefabSession();
        if (session != null && isOnScreen()) {
            session.tick();
        }
    }

    /** A document read again from its file, put back in after the one it replaces was closed. */
    void reopen(IProject project, File file) {
        loadNewProject(project, file);
    }

    /** Shows the editor in {@code window} that already has {@code file} open; false when there is none. */
    public static boolean showIfOpen(@Nullable EditorWindow window, File file) {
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
        if (!AssetFiles.isFile(file)) {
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

    /** The component {@link #revealInInspector} is bringing into view in the Inspector, and the ticks it has waited. */
    @Nullable
    private ESComponent revealing;

    private int revealTicks;

    /** Scrolls {@code component}'s group to the top of the Inspector once the Inspector is laid out for it. */
    void revealInInspector(@Nullable ESComponent component) {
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

    /**
     * The Tools menu (doc 81 §3.5). Made in {@link #initMenus}, which the editor's constructor calls before this class's
     * fields are set, so no initializer: one would run after and replace it.
     */
    private ToolsMenu toolsMenu;

    public ToolsMenu toolsMenu() {
        return toolsMenu;
    }

    @Override
    protected void initMenus() {
        super.initMenus();
        toolsMenu = new ToolsMenu(this);
        menuContainer.addChild(toolsMenu.createMenuTab().setId("es_tools_menu"));
        fileMenu.addProjectProvider(ESPrefabProject.TYPE);
        fileMenu.addProjectProvider(ESSceneProject.TYPE);
        // Photon's: each opens its files in an FX editor, a tab beside this one
        fileMenu.addProjectProvider(FXProject.TYPE);
        fileMenu.addProjectProvider(FXFileType.INSTANCE);
        // a scene starts empty or as a copy of the world the player stands in (doc 65 §10.10), a prefab empty or as a
        // copy of a built-in to start from (the player, doc 71 §12): each entry is a branch in its place. The
        // separator before what creators add goes, nothing else being added
        fileMenu.registerNewMenuCreator((tab, menu) -> {
            menu.remove(ESPrefabProject.TYPE.name);
            menu.remove(ESSceneProject.TYPE.name);
            menu.remove(FXProject.TYPE.name);
            menu.remove(FXFileType.INSTANCE.name);
            menu.remove(TreeBuilder.Menu.CROSS_LINE);
            menu.branch(ESPrefabProject.TYPE.getIcon(), ESPrefabProject.TYPE.name, prefab -> prefab.leaf(
                            ESPrefabProject.TYPE.getIcon(),
                            "es.prefab.new.empty",
                            () -> loadProject(ESPrefabProject.TYPE.newEmptyProject(), null))
                    .leaf(
                            ESPrefabProject.TYPE.getIcon(),
                            "es.prefab.new.player",
                            () -> loadProject(ESPrefabProject.fromTemplate(PlayerPrefab.build()), null)));
            menu.branch(ESSceneProject.TYPE.getIcon(), ESSceneProject.TYPE.name, scene -> scene.leaf(
                            ESSceneProject.TYPE.getIcon(),
                            "es.scene.new.empty",
                            () -> loadProject(ESSceneProject.TYPE.newEmptyProject(), null))
                    .leaf(
                            ESSceneProject.TYPE.getIcon(),
                            "es.scene.new.from_world",
                            () -> loadProject(ESSceneProject.fromWorld(), null)));
            menu.leaf(FXProject.TYPE.getIcon(), FXProject.TYPE.name, () -> FXDocuments.openNew(this));
        });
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
                context ->
                        !viewportCameraMoving() && !gameView.isCameraMoving() && !SequenceScenePanel.isCameraMoving(),
                KeyContext.SPECIFICITY_STATE));
        // a preview viewport's, never the Game view's: its F is the simulation's frame-the-body
        var viewportKeys = gizmoUsable.and(
                KeyContext.of(context -> navigationInFocus(context) != null, KeyContext.SPECIFICITY_FOCUS));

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
                        .onAction(context -> withTools(gizmo -> {
                            gizmo.setSpace(
                                    gizmo.getSpace() == TransformGizmo.Space.LOCAL
                                            ? TransformGizmo.Space.GLOBAL
                                            : TransformGizmo.Space.LOCAL);
                        }))
                        .build(),
                EditorAction.builder(ESEditorActions.VIEW_FOCUS)
                        .category(ESEditorActions.CATEGORY_SCENE)
                        .defaultChord(KeyChord.key(GLFW.GLFW_KEY_F))
                        .when(viewportKeys)
                        .onAction(context -> {
                            ViewportNavigation navigation = navigationInFocus(context);
                            return navigation != null && navigation.frameFocus();
                        })
                        .build(),
                EditorAction.builder(ESEditorActions.VIEW_PERSPECTIVE)
                        .category(ESEditorActions.CATEGORY_SCENE)
                        .defaultChord(KeyChord.alt(GLFW.GLFW_KEY_G))
                        .when(viewportKeys)
                        .onAction(context -> {
                            ViewportNavigation navigation = navigationInFocus(context);
                            if (navigation == null) return false;
                            navigation.perspective();
                            return true;
                        })
                        .build(),
                viewAction(
                        ESEditorActions.VIEW_FRONT,
                        ViewportNavigation.View.FRONT,
                        GLFW.GLFW_KEY_H,
                        false,
                        viewportKeys),
                viewAction(
                        ESEditorActions.VIEW_BACK, ViewportNavigation.View.BACK, GLFW.GLFW_KEY_H, true, viewportKeys),
                viewAction(ESEditorActions.VIEW_TOP, ViewportNavigation.View.TOP, GLFW.GLFW_KEY_J, false, viewportKeys),
                viewAction(
                        ESEditorActions.VIEW_BOTTOM,
                        ViewportNavigation.View.BOTTOM,
                        GLFW.GLFW_KEY_J,
                        true,
                        viewportKeys),
                viewAction(
                        ESEditorActions.VIEW_LEFT, ViewportNavigation.View.LEFT, GLFW.GLFW_KEY_K, false, viewportKeys),
                viewAction(
                        ESEditorActions.VIEW_RIGHT, ViewportNavigation.View.RIGHT, GLFW.GLFW_KEY_K, true, viewportKeys),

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
                            DebugHierarchyNode row = runtime.selectedRow();
                            ESObject part = row == null ? null : row.resolveObject();
                            if (part != null
                                    && ClientSimulation.editsWorld()
                                    && MountAuthoring.authors(part)
                                    && (row.kind() == DebugHierarchyNode.Kind.OBJECT
                                            || row.kind() == DebugHierarchyNode.Kind.COMPONENT)) {
                                // a part of a prefab in the scene: that part alone, never the body it is on, not
                                // even from its top's row
                                return deleteSelectedPart(row, part);
                            }
                            Entity selected = runtime.selectedEntity();
                            if (!ClientSimulation.editsWorld() || selected == null || selected instanceof Player) {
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
                        .build(),
                // before the editor's own Save, which, sent from outside a document, writes the prefab
                EditorAction.builder(ESEditorActions.SAVE_DOCUMENT)
                        .category(KeymapCategories.FILE)
                        .defaultChord(KeyChord.ctrl(GLFW.GLFW_KEY_S))
                        .when(KeyContext.of(context -> documentToSave(context) != null, KeyContext.SPECIFICITY_FOCUS))
                        .onAction(context -> {
                            DocumentSave document = documentToSave(context);
                            if (document == null) {
                                return false;
                            }
                            // taken even when it could not save (read only): it is not the prefab's to save instead
                            document.saveDocument();
                            return true;
                        })
                        .build(),
                hierarchyAction(
                        ESEditorActions.HIERARCHY_RENAME,
                        KeyChord.key(GLFW.GLFW_KEY_F2),
                        notTyping,
                        HierarchyView::renameCommand),
                hierarchyAction(
                        ESEditorActions.HIERARCHY_DELETE,
                        KeyChord.key(GLFW.GLFW_KEY_DELETE),
                        notTyping,
                        HierarchyView::deleteCommand),
                hierarchyAction(
                        ESEditorActions.HIERARCHY_DUPLICATE,
                        KeyChord.ctrl(GLFW.GLFW_KEY_D),
                        notTyping,
                        HierarchyView::duplicateCommand),
                hierarchyAction(
                        ESEditorActions.HIERARCHY_COPY,
                        KeyChord.ctrl(GLFW.GLFW_KEY_C),
                        notTyping,
                        HierarchyView::copyCommand),
                hierarchyAction(
                        ESEditorActions.HIERARCHY_PASTE,
                        KeyChord.ctrl(GLFW.GLFW_KEY_V),
                        notTyping,
                        HierarchyView::pasteCommand),
                hierarchyAction(
                        ESEditorActions.HIERARCHY_SELECT_ALL,
                        KeyChord.ctrl(GLFW.GLFW_KEY_A),
                        notTyping,
                        HierarchyView::selectAllCommand),
                sequenceAction(
                        ESEditorActions.SEQUENCE_PREVIEW,
                        KeyChord.key(GLFW.GLFW_KEY_P),
                        SequenceEditorView::togglePreview),
                sequenceAction(
                        ESEditorActions.SEQUENCE_FREE_VIEW,
                        KeyChord.key(GLFW.GLFW_KEY_V),
                        SequenceEditorView::toggleFreeView),
                sequenceAction(
                        ESEditorActions.SEQUENCE_ADD_OBJECT,
                        KeyChord.shift(GLFW.GLFW_KEY_A),
                        SequenceEditorView::addObject),
                sequenceAction(ESEditorActions.SEQUENCE_PLACE_HERE, KeyChord.UNBOUND, SequenceEditorView::placeHere),
                sequenceAction(
                        ESEditorActions.SEQUENCE_PLACE_PICK, KeyChord.UNBOUND, SequenceEditorView::placeByPicking),
                sequenceAction(
                        ESEditorActions.SEQUENCE_PLACE_FRONT, KeyChord.UNBOUND, SequenceEditorView::placeInFront),
                sequenceAction(
                        ESEditorActions.SEQUENCE_KEY_FROM_VIEW,
                        KeyChord.key(GLFW.GLFW_KEY_K),
                        SequenceEditorView::keyPicked),
                sequenceAction(
                        ESEditorActions.SEQUENCE_PILOT, KeyChord.key(GLFW.GLFW_KEY_C), SequenceEditorView::pilotPicked),
                sequenceAction(
                        ESEditorActions.SEQUENCE_CAST, KeyChord.key(GLFW.GLFW_KEY_B), SequenceEditorView::castPicked),
                sequenceAction(
                        ESEditorActions.SEQUENCE_DISABLE,
                        KeyChord.key(GLFW.GLFW_KEY_H),
                        SequenceEditorView::disablePicked));
    }

    /**
     * A key of the sequence tab: its toolbar, and the buttons on the title of the object last picked. Heard with the
     * focus anywhere in that tab (its picture, timeline or Details), not while typing, and not while flying in its
     * picture: Shift and the letters there are the fly controls, and any of these keys can be rebound onto them.
     *
     * <p>{@code action} reports whether it did anything; false — where its button would be greyed out or missing —
     * passes the key on.
     */
    private static EditorAction sequenceAction(
            ResourceLocation id, KeyChord chord, Predicate<SequenceEditorView> action) {
        return EditorAction.builder(id)
                .category(ESEditorActions.CATEGORY_SEQUENCE)
                .defaultChord(chord)
                .when(KeyContext.notTyping()
                        .and(KeyContext.of(
                                context -> !SequenceScenePanel.isCameraMoving(), KeyContext.SPECIFICITY_STATE))
                        .and(KeyContext.focusWithin(SequenceEditorView.class)))
                .onAction(context -> {
                    SequenceEditorView view = focusedSequence(context);
                    return view != null && action.test(view);
                })
                .build();
    }

    /**
     * One of the Hierarchy's edits, on the open prefab's selected object. Through the keymap rather than the command
     * events alone: a click on a row hands the focus to the nearest focusable ancestor, the editor itself, and a
     * command sent there never reaches the Hierarchy. With the focus there, it is the Hierarchy's while the prefab's
     * Scene is in front, as the gizmo keys fall back to that viewport. Declines when it has nothing to do, so the
     * chord goes on to the editor's own Copy, Paste and Duplicate.
     */
    private EditorAction hierarchyAction(
            ResourceLocation id, KeyChord chord, KeyContext notTyping, Function<HierarchyView, Runnable> command) {
        return EditorAction.builder(id)
                .category(ESEditorActions.CATEGORY_HIERARCHY)
                .defaultChord(chord)
                .when(notTyping.and(KeyContext.of(this::inHierarchy, KeyContext.SPECIFICITY_FOCUS)))
                .onAction(context -> {
                    PrefabSession session = prefabSession();
                    Runnable run = session == null ? null : command.apply(session.hierarchyView);
                    if (run == null) {
                        return false;
                    }
                    run.run();
                    return true;
                })
                .build();
    }

    private boolean inHierarchy(KeymapContext context) {
        PrefabSession session = prefabSession();
        if (session == null || !session.hierarchyView.isDisplayed() || inRunningWorld(context)) {
            return false;
        }
        UIElement focused =
                context instanceof EditorKeymapDispatcher dispatcher ? dispatcher.getFocusedElement() : null;
        if (focused == null || focused == this) {
            return session.sceneView.isDisplayed();
        }
        return holds(focused, session.hierarchyView);
    }

    @Nullable
    private static SequenceEditorView focusedSequence(KeymapContext context) {
        UIElement focused =
                context instanceof EditorKeymapDispatcher dispatcher ? dispatcher.getFocusedElement() : null;
        for (UIElement at = focused; at != null; at = at.getParent()) {
            if (at instanceof SequenceEditorView view) {
                return view;
            }
        }
        return null;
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

    /**
     * In a scene's edit level, takes the prefab's object or component selected in the Runtime pane out of it, as Delete
     * does in the Hierarchy (doc 65 §10.19); never its top, which is the mount's.
     *
     * @return whether one was
     */
    private boolean deleteSelectedPart(DebugHierarchyNode row, ESObject object) {
        if (row.kind() == DebugHierarchyNode.Kind.COMPONENT) {
            ESComponent component = row.resolveComponent();
            if (component != null) {
                MountAuthoring.removeComponent(object, component, this::refusedInScene);
                return true;
            }
        } else if (row.kind() == DebugHierarchyNode.Kind.OBJECT && MountAuthoring.removable(object)) {
            MountAuthoring.removeObject(object, this::refusedInScene);
            return true;
        }
        return false;
    }

    /** Why the scene would not have a change made of a prefab in it from the Runtime pane. */
    private void refusedInScene(Component why) {
        var ui = getModularUI();
        if (ui != null) {
            Dialog.showNotification("es.scene.overrides.refused", why.getString(), null)
                    .show(ui);
        }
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
     * its own to set: it uses the shared tools (doc 63 §11.19).
     */
    private EditorAction gizmoAction(ResourceLocation id, TransformGizmo.Mode mode, int key, KeyContext when) {
        return EditorAction.builder(id)
                .category(ESEditorActions.CATEGORY_SCENE)
                .defaultChord(KeyChord.key(key))
                .when(when)
                .onAction(context -> withTools(gizmo -> gizmo.setMode(mode)))
                .build();
    }

    /** Unreal's Alt+H / J / K, Shift for the view from the other side. */
    private EditorAction viewAction(
            ResourceLocation id, ViewportNavigation.View view, int key, boolean shift, KeyContext when) {
        return EditorAction.builder(id)
                .category(ESEditorActions.CATEGORY_SCENE)
                .defaultChord(KeyChord.of(key, false, shift, true))
                .when(when)
                .onAction(context -> {
                    ViewportNavigation navigation = navigationInFocus(context);
                    if (navigation == null) return false;
                    navigation.look(view);
                    return true;
                })
                .build();
    }

    /**
     * The camera the viewport keys drive: the focused viewport's, else the open prefab's Scene while it shows, as the
     * gizmo keys fall back; none while the focus is in the Game view or the Runtime pane.
     */
    @Nullable
    private ViewportNavigation navigationInFocus(KeymapContext context) {
        if (inRunningWorld(context)) {
            return null;
        }
        SceneEditor scene = focusedScene();
        if (scene == null) {
            PrefabSession session = prefabSession();
            scene = session != null && session.sceneView.isDisplayed() ? session.sceneView.sceneEditor : null;
        }
        return ViewportNavigation.of(scene);
    }

    /** Persona's speed selector, one step at a time. */
    private static boolean stepRate(TransportBar.Target target, int direction) {
        target.setPlayRate(TransportBar.steppedRate(target.playRate(), direction));
        return true;
    }

    /**
     * On the gizmo of the viewport the author is in, or on {@link #gizmoTools} when the focus is nowhere in particular
     * or in the Game view, whose tools those are.
     *
     * <p>The fallback is deliberate: clicking a viewport focuses the nearest focusable ancestor, which for the shell's
     * own Scene pane is the editor root, so requiring a focused viewport would make the gizmo keys work in documents
     * and not in the thing the editor is mostly used for.
     */
    private boolean withTools(Consumer<TransformGizmo> action) {
        SceneEditor scene = focusedScene();
        action.accept(scene != null ? scene.getTransformGizmo() : gizmoTools());
        return true;
    }

    /** The viewport the focus is in, other than the Game view; null for none. */
    @Nullable
    private SceneEditor focusedScene() {
        var ui = getModularUI();
        var focused = ui == null ? null : ui.getFocusedElement();
        if (focused != null && holds(focused, gameView)) {
            return null;
        }
        return findInFocusChain(SceneEditor.class);
    }

    /** The scene's keys are the camera's while it flies: the focused viewport's, or the open prefab's Scene. */
    private boolean viewportCameraMoving() {
        SceneEditor scene = focusedScene();
        if (scene == null) {
            PrefabSession session = prefabSession();
            scene = session == null ? null : session.sceneView.sceneEditor;
        }
        return scene != null && scene.isCameraMoving();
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

    /**
     * Writes the open document back to its file, whatever its type: the ordinary project save, as {@code File → Save}
     * does. Kept as a named method for its callers (Play saving first, the UI tests).
     */
    public boolean saveDocument() {
        if (getCurrentProject() == null || getCurrentProjectFile() == null) {
            return false;
        }
        saveProject(null, false);
        return true;
    }

    /**
     * The save dialog, with the rule a prefab's or a scene's name has to obey: each is loaded by an id.
     *
     * <p>Overridden rather than left to {@code ProjectType.saveProjectToFile} because LDLib2's {@code saveAsProject}
     * swallows the exception, so a refusal there is a dialog that closes and a file that never appears. The author
     * needs to be told which rule they broke, when they broke it, and put back in the dialog.
     */
    @Override
    public void saveAsProject(@Nullable File defaultSaveFile, @Nullable Runnable onFinish) {
        PrefabSession session = prefabSession();
        if (session != null) {
            saveAsNamed(
                    ESPrefabProject.TYPE,
                    PrefabFile.EXTENSION,
                    PrefabLoader::folderFor,
                    PrefabLoader::idFor,
                    new Refusal("es.prefab.bad_name", PrefabLoader.NAMING_RULE),
                    id -> session.prefabs.wouldHoldItselfAs(id)
                            ? new Refusal("es.prefab.nesting", "es.prefab.save_as.cyclic")
                            : null,
                    defaultSaveFile,
                    onFinish);
        } else if (getCurrentProject() instanceof ESSceneProject) {
            saveAsNamed(
                    ESSceneProject.TYPE,
                    SceneFile.EXTENSION,
                    SceneLoader::folderFor,
                    SceneLoader::idFor,
                    new Refusal("es.scene.bad_name", SceneLoader.NAMING_RULE),
                    id -> null,
                    defaultSaveFile,
                    onFinish);
        } else {
            super.saveAsProject(defaultSaveFile, onFinish);
        }
    }

    private record Refusal(String title, String message) {}

    private void saveAsNamed(
            ProjectType type,
            String extension,
            Function<String, File> folderOf,
            Function<File, ResourceLocation> idFor,
            Refusal badName,
            Function<ResourceLocation, Refusal> otherwise,
            @Nullable File defaultSaveFile,
            @Nullable Runnable onFinish) {
        // es's folder, then the same folder of each mod whose files can be written here (its dev run), named by
        // namespace: where the loader finds it by an id in that namespace
        Map<File, String> roots = new LinkedHashMap<>();
        roots.put(type.getRootSavePath(getCurrentProject(), LDLib2.getAssetsDir()), AssetFolders.IMPORT_NAMESPACE);
        for (AssetMounts.Mount mount : AssetMounts.all()) {
            roots.putIfAbsent(folderOf.apply(mount.getNamespace()), mount.getNamespace());
        }
        File initial = defaultSaveFile != null
                ? defaultSaveFile
                : type.getDefaultSaveFile(getCurrentProject(), LDLib2.getAssetsDir());
        Dialog.showFileDialog(
                        "ldlib.gui.editor.tips.save_as",
                        List.copyOf(roots.keySet()),
                        roots::get,
                        false,
                        initial,
                        Dialog.suffixFilter(extension),
                        Dialog.FileFeature.ALL,
                        file -> {
                            if (file == null || file.isDirectory()) {
                                if (onFinish != null) {
                                    onFinish.run();
                                }
                                return;
                            }
                            File target = file.getName().endsWith(extension)
                                    ? file
                                    : new File(file.getParentFile(), file.getName() + extension);
                            ResourceLocation id = idFor.apply(target);
                            Refusal refusal = id == null ? badName : otherwise.apply(id);
                            if (refusal != null) {
                                Dialog.showNotification(
                                                refusal.title(),
                                                refusal.message(),
                                                () -> saveAsProject(initial, onFinish))
                                        .show(getModularUI());
                                return;
                            }
                            // a failed save says so, and what waits on it (a close) does not go on
                            if (!writeProject(target)) {
                                return;
                            }
                            currentProjectFile = target;
                            recordRecentProject();
                            if (onFinish != null) {
                                onFinish.run();
                            }
                        })
                .show(getModularUI());
    }
}
