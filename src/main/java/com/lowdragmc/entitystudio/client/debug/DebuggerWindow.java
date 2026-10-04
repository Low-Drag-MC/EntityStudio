package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.window.OsWindow;
import com.lowdragmc.lowdraglib2.client.window.OsWindowManager;
import com.lowdragmc.lowdraglib2.editor.settings.AppearanceSettings;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import com.lowdragmc.lowdraglib2.gui.ui.window.ModularUIWindow;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * <b>The debugger, in a window of its own.</b>
 *
 * <pre>
 * ┌ EntityStudio Debugger ─────────────────────────────────────────── 👁 📌 ▣ ✕ ┐
 * │ Hierarchy             │ [Character Movement] [Ability System]                │
 * │ ▾ Dev                 │  body › Root                                         │
 * │   ▾ body · gas_demo   │  server reading                                      │
 * │     ▾ Root            │ ▾ Mover                                              │
 * │       Character Mov…  │     Mode  es:walking …                               │
 * │       Ability System  │ ▾ Character Mover                                    │
 * │ ▸ Pig                 │     on ground  jump ready                            │
 * └───────────────────────┴──────────────────────────────────────────────────────┘
 * </pre>
 *
 * <p><b>The target is one body</b> — the crosshair's (👁, on by default; nothing under it means you), or
 * whichever was picked in the Hierarchy, which turns following off. Every component on it that has a
 * {@link ComponentDebugger} gets a <b>tab</b> — the way Unity's Inspector shows each component of the
 * selected object — and picking a component in the Hierarchy brings its tab forward. Several movers or
 * ability systems on one body are several tabs, each its own, each named by where it sits.
 *
 * <p>⚠️ <b>Tabs are kept by place, not rebuilt by body.</b> A tab is "the component at this mount, this
 * object, this id"; when the target moves to another body of the same prefab the tab follows in place
 * ({@link ComponentTab#retarget}), so a split the author dragged out survives looking from one pig to
 * the next. Only a place the new body does not have closes, and only a new one opens.
 *
 * <p>⚠️ Only the tabs <b>showing</b> are updated and subscribed: a tab behind another costs nothing, on
 * this side or the server's.
 *
 * <p>⚠️ <b>A second operating-system window</b> ({@link ModularUIWindow}), so it can sit on another monitor
 * above the game — watching a number change <i>while playing</i> is the use. It is undecorated (a
 * decorated window's move gesture runs a modal loop inside {@code glfwPollEvents}, freezing the game), so
 * the title bar, the move gesture ({@link #setDragArea}), the pin and the close are ours.
 *
 * <p>Read-only throughout: see {@link ComponentDebugger}.
 */
public final class DebuggerWindow extends ModularUIWindow {

    private static final String TITLE = "EntityStudio Debugger";
    private static final int TITLE_BAR_HEIGHT = 16;
    /** So a second window does not land exactly on the first. */
    private static final int CASCADE_STEP = 28;

    /**
     * Where the last one was put, and whether it was pinned — for the session, not on disk: a debugger
     * you re-place on your second monitor every time is one you stop opening.
     */
    private record Placement(int x, int y, int width, int height, boolean alwaysOnTop) {
    }

    /** A size of {@code 0} = not placed yet: sized from the game window, see {@link #open()}. */
    private static Placement lastPlacement = new Placement(Integer.MIN_VALUE, Integer.MIN_VALUE,
            0, 0, false);
    /**
     * The first window's share of the game window, each way. ⚠️ A share, not pixels: the GUI scale is the
     * game window's, so a fixed 900×520 was 450×260 at scale 2 and a postage stamp at the 4 a 4K screen
     * picks — too small for a blueprint's graph beside its Live pane, whose floating Details and minimap
     * then covered the graph and took the presses meant for it. The editor's window opens at 0.8.
     */
    private static final double DEFAULT_SHARE = 0.6;

    private final UIElement titleBar = new UIElement();
    private final TreeList<DebugHierarchyNode> hierarchy = new TreeList<>(DebugHierarchyNode.root());
    /** Our own panes, so nothing can be docked in or dragged out of this window. */
    private final Set<View> panes = Collections.newSetFromMap(new WeakHashMap<>());
    /** Where new tabs go — the right-hand pane, until the author has dragged tabs elsewhere. */
    private SplittableWindow tabPane;
    /** Shown in the tab pane while there is no tab — "nothing on this body", said rather than blank. */
    private final View emptyView = new View("es.debugger.no_components", Icons.INFORMATION);
    private final Label emptyText = new Label();
    /** The open tabs, by place, in the order they were opened. */
    private final Map<ComponentTab.Place, ComponentTab> tabs = new LinkedHashMap<>();

    private Toggle followToggle;
    private boolean followCrosshair = true;
    /** The picked body, while not following. */
    private int picked;
    /** The body the tabs are for. {@code 0} = none. */
    private int target;
    /** That body — what "has the target moved" compares, since an id can come back on a new object. */
    @Nullable
    private Entity targetEntity;
    /** A component to bring forward once its tab exists — what a Hierarchy click asks for. */
    @Nullable
    private ComponentTab.Place focusWanted;
    /** Set while the window itself moves the Hierarchy's selection, so it does not hear itself. */
    private boolean selecting;
    /** Whether the World row has been opened once — see {@link #keepWorldOpen}. */
    private boolean worldOpened;
    /** When the rows were last relabelled — see {@link #relabelRows}. */
    private long lastRelabel;
    private static final long RELABEL_NANOS = 250_000_000L;

    // ------------------------------------------------------------------------------------ opening

    /**
     * Opens one, or says it could not.
     *
     * @return false when the platform will not give us a second window
     */
    public static boolean open() {
        if (!OsWindowManager.isAvailable()) {
            return false;
        }
        int offset = CASCADE_STEP * openDebuggers().size();
        DebuggerWindow window = new DebuggerWindow();
        Placement at = lastPlacement;
        var game = Minecraft.getInstance().getWindow();
        int width = at.width() > 0 ? at.width() : (int) (game.getScreenWidth() * DEFAULT_SHARE);
        int height = at.height() > 0 ? at.height() : (int) (game.getScreenHeight() * DEFAULT_SHARE);
        if (!window.open(offsetBy(at.x(), offset), offsetBy(at.y(), offset),
                Math.max(MIN_WIDTH, width), Math.max(MIN_HEIGHT, height), false)) {
            window.disposeTabs();
            return false;
        }
        window.setAlwaysOnTop(at.alwaysOnTop());
        return true;
    }

    /** {@code Integer.MIN_VALUE} means "let the platform choose", so it must not be offset. */
    private static int offsetBy(int coordinate, int offset) {
        return coordinate == Integer.MIN_VALUE ? coordinate : coordinate + offset;
    }

    /** Every debugger open right now, in the order they were opened. */
    public static List<DebuggerWindow> openDebuggers() {
        List<DebuggerWindow> windows = new ArrayList<>();
        for (ModularUIWindow window : ModularUIWindow.openWindows()) {
            if (window instanceof DebuggerWindow debugger) {
                windows.add(debugger);
            }
        }
        return windows;
    }

    /** Closes them all — what leaving a world does. */
    public static void closeAll() {
        openDebuggers().forEach(ModularUIWindow::close);
    }

    /**
     * <b>The editor's theme</b> — whatever its {@code AppearanceSettings} say, or {@code ore} when no
     * editor is open. This window is ours and sits beside our editor; LDLib2's own UI debugger pins
     * itself to {@code MODERN} for a reason that does not transfer (it inspects other mods' UIs).
     */
    private static ResourceLocation theme() {
        ESEditor editor = ESEditor.current();
        if (editor != null) {
            var settings = editor.editorSettings.getSettings(AppearanceSettings.ID);
            if (settings.isPresent() && settings.get() instanceof AppearanceSettings appearance) {
                return appearance.getStylesheet();
            }
        }
        return StylesheetManager.ORE_MERGED;
    }

    // ------------------------------------------------------------------------------- construction

    private DebuggerWindow() {
        this(new UIElement().layout(l -> l.widthPercent(100).heightPercent(100)));
    }

    private DebuggerWindow(UIElement root) {
        super(ModularUI.of(UI.of(root, StylesheetManager.INSTANCE.getStylesheet(theme()))), TITLE);
        root.layout(l -> l.flexDirection(FlexDirection.COLUMN));
        root.addChild(buildTitleBar());
        // ⚠️ THE line that makes the window movable: an undecorated window has no platform title bar
        setDragArea(titleBar);
        root.addChild(buildPanes());

        // F3 in here would otherwise open LDLib2's UI debugger on this window — a debugger debugging a
        // debugger, never what anybody meant
        getModularUI().setAllowDebugMode(false);
        // follow the editor's UI if there is one, so a live theme change reaches this window too
        ESEditor editor = ESEditor.current();
        if (editor != null && editor.getModularUI() != null) {
            setStyleSource(editor.getModularUI());
        }

        // ⚠️ On TICK, which rides this window's frame (RenderFrameEvent.Post, low priority — after the
        // frame's animation is joined, so a section may read a client component's evaluated state).
        root.addEventListener(UIEvents.TICK, e -> update());
        // ⚠️⚠️ And once now: a window empty until its first tick flashes empty every time it opens, and
        // one that is never presented (headless, minimised) would stay empty for ever.
        update();
    }

    /** The title bar: a name, follow, the pin, maximise and close. */
    private UIElement buildTitleBar() {
        Label name = new Label();
        name.setValue(Component.literal(TITLE));
        name.layout(l -> l.paddingHorizontal(4));

        UIElement spacer = new UIElement();
        spacer.layout(l -> l.flex(1));

        followToggle = (Toggle) new Toggle()
                .setText("")
                .setOn(true, false)
                .setOnToggleChanged(this::setFollowCrosshair)
                .toggleStyle(style -> {
                    style.unmarkTexture(Icons.EYE.copy().setColor(ColorPattern.GRAY.color).scale(0.8f));
                    style.markTexture(Icons.EYE.copy().scale(0.8f));
                })
                .layout(l -> {
                    l.heightPercent(100);
                    l.setAspectRatio(1f);
                })
                .style(style -> style.tooltips("es.debugger.follow_crosshair"));

        Toggle pin = (Toggle) new Toggle()
                .setText("")
                .setOn(lastPlacement.alwaysOnTop(), false)
                .setOnToggleChanged(this::setAlwaysOnTop)
                .toggleStyle(style -> {
                    style.unmarkTexture(Icons.MAGNET.copy().setColor(ColorPattern.GRAY.color).scale(0.8f));
                    style.markTexture(Icons.MAGNET.copy().scale(0.8f));
                })
                .layout(l -> {
                    l.heightPercent(100);
                    l.setAspectRatio(1f);
                })
                .style(style -> style.tooltips("es.debugger.always_on_top"));
        // hidden, not disabled, where the platform will not honour it
        pin.setDisplay(OsWindow.supportsAlwaysOnTop());

        Button maximize = (Button) new Button().setOnClick(e -> toggleMaximized())
                .noText()
                .addPreIcon(DynamicTexture.of(() -> isMaximized() ? Icons.WINDOW_RESTORE : Icons.WINDOW_MAXIMIZE))
                .addClass("__white_icon__")
                .layout(l -> l.height(12).setAspectRatio(1f));
        Button close = (Button) new Button().setOnClick(e -> onCloseRequested())
                .noText()
                .addPreIcon(Icons.WINDOW_CLOSE)
                .addClass("__white_icon__")
                .layout(l -> l.height(12).setAspectRatio(1f));

        titleBar.layout(l -> {
            l.widthPercent(100);
            l.height(TITLE_BAR_HEIGHT);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
            l.paddingHorizontal(2);
        });
        titleBar.addChildren(name, spacer, followToggle, pin, maximize, close);
        return titleBar;
    }

    /** The Hierarchy on the left, the tabs on the right — a {@link SplittableWindow}, like every editor here. */
    private UIElement buildPanes() {
        SplittableWindow windows = new SplittableWindow().setImmortal(true);
        windows.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        // nothing from anywhere else may be docked in here, and these may not leave
        windows.setViewFilter(panes::contains);
        var columns = windows
                .splitStyle(style -> style.percentage(26).minPercentage(10).maxPercentage(60))
                .splitNew(YogaEdge.LEFT);

        // ⚠️ The root is a row of its own ("World"), expanded, rather than flattened away: TreeList
        // re-diffs the children of EXPANDED rows every tick, and a flattened root is never one — its
        // children were read once, when the window opened, so a body spawned afterwards never appeared.
        hierarchy.setFlattenRoot(false);
        hierarchy.setNodeUISupplier(TreeList.iconTextTemplate(DebuggerWindow::iconOf, DebuggerWindow::labelOf));
        hierarchy.setClickToExpand(false);
        hierarchy.setOnSelectedChanged(selected -> {
            if (!selecting && selected.size() == 1) {
                pick(selected.iterator().next());
            }
        });
        // and expanded by keepWorldOpen, on the first update that finds anything in it
        hierarchy.reloadList();
        ScrollerView scroller = new ScrollerView();
        scroller.layout(l -> l.widthPercent(100).heightPercent(100));
        scroller.addScrollViewChild(hierarchy);
        dock(columns.getFirst().setImmortal(true), pane("es.debugger.hierarchy", Icons.FILE, scroller));

        tabPane = columns.getSecond().setImmortal(true);
        emptyText.layout(l -> l.height(DebugLinesView.ROW_HEIGHT).paddingAll(2));
        emptyText.textStyle(style -> style.textColor(DebugLine.DIM));
        emptyText.setValue(Component.literal("no body selected"));
        emptyView.addChild(emptyText);
        dock(tabPane, emptyView);
        return windows;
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

    private static IGuiTexture iconOf(DebugHierarchyNode node) {
        return switch (node.kind()) {
            case ENTITY -> Icons.MESH;
            case MOUNT -> ESIcons.PREFAB;
            case OBJECT -> Icons.MODEL;
            case COMPONENT -> {
                ESComponent component = node.resolveComponent();
                yield component == null ? IGuiTexture.EMPTY : ComponentIcons.of(ESComponents.of(component.type()));
            }
            case ROOT -> Icons.GLOBAL;
        };
    }

    private static Component labelOf(DebugHierarchyNode node) {
        if (node.kind() == DebugHierarchyNode.Kind.ROOT) {
            return Component.translatable("es.debugger.world");
        }
        return Component.literal(switch (node.kind()) {
            case ENTITY -> {
                Entity entity = node.resolveEntity();
                yield entity == null ? "#" + node.entityId() : DebugNames.entity(entity) + "  #" + node.entityId();
            }
            case MOUNT -> DebugNames.mount(node.mountId(), node.resolveMount());
            case OBJECT -> {
                ESObject object = node.resolveObject();
                yield object == null ? "?" : DebugNames.object(object);
            }
            case COMPONENT -> {
                ESComponent component = node.resolveComponent();
                yield component == null ? "?" : DebugNames.component(component);
            }
            case ROOT -> "";
        });
    }

    // ---------------------------------------------------------------------------- window bookkeeping

    /** Pins the window, and remembers the choice for the next one opened. */
    @Override
    public void setAlwaysOnTop(boolean onTop) {
        lastPlacement = new Placement(lastPlacement.x(), lastPlacement.y(),
                lastPlacement.width(), lastPlacement.height(), onTop);
        super.setAlwaysOnTop(onTop);
    }

    /**
     * ⚠️ Remembered from {@link #restoredBounds()} rather than the live window: closing a maximised one
     * should reopen where it was before it was maximised. And every section let go of — an animation
     * blueprint's records its instance only while somebody watches.
     */
    @Override
    public void onDestroyed() {
        var bounds = restoredBounds();
        if (bounds != null) {
            lastPlacement = new Placement(bounds.x(), bounds.y(),
                    Math.max(MIN_WIDTH, bounds.width()), Math.max(MIN_HEIGHT, bounds.height()),
                    lastPlacement.alwaysOnTop());
        }
        try {
            disposeTabs();
        } finally {
            super.onDestroyed();
        }
    }

    /** Every tab let go of — each on its own, so one that fails cannot keep the rest holding on. */
    private void disposeTabs() {
        for (ComponentTab tab : tabs.values()) {
            tab.dispose();
        }
        tabs.clear();
    }

    // ------------------------------------------------------------------------------------- update

    /**
     * Once a tick, from outside every window: one that is minimised tells its tabs they are out of sight,
     * and lets go of a body that left this level.
     *
     * <p>⚠️ From outside because a minimised window is not drawn, and the tick {@link #update} rides is part
     * of drawing it — so nothing in it ran: an animation blueprint's tab went on recording for as long as the
     * window sat in the taskbar, and a respawn or a dimension change while it was there left the old level
     * reachable from its tabs.
     */
    static void quietTheUnseen() {
        for (DebuggerWindow debugger : openDebuggers()) {
            OsWindow os = debugger.window();
            if (os == null || os.isIconified()) {
                debugger.goQuiet();
            }
        }
    }

    private void goQuiet() {
        for (ComponentTab tab : tabs.values()) {
            tab.setShowing(false);
        }
        Entity body = targetEntity;
        if (body != null && (body.isRemoved() || body.level() != Minecraft.getInstance().level)) {
            syncTabs(null);
        }
    }

    private void update() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        // ⚠️ Joined before anything is read. The window's own tick is after the frame's join, but this is
        // also called by hand (a scenario, a click handled mid-frame), and a section reading a state
        // machine while a worker advances it reads a torn crossfade
        ESAnimParallel.await();
        Entity body = targetBody(minecraft);
        syncTabs(body);
        for (ComponentTab tab : tabs.values()) {
            boolean showing = tab.isShowing();
            tab.setShowing(showing);
            if (showing) {
                tab.update();
            }
        }
        syncHierarchySelection(body);
        keepWorldOpen();
        relabelRows();
    }

    /**
     * Opens the World row the first time it has anything under it. ⚠️ Not only when the window opens: a
     * window opened with no body in reach has a World with no children, which cannot be expanded — and a row
     * never expanded is never re-read, so the bodies that came afterwards never appeared. Once: a World the
     * author folds stays folded.
     */
    private void keepWorldOpen() {
        DebugHierarchyNode root = hierarchy.getRoot();
        if (!worldOpened && root != null && !root.isLeaf()) {
            hierarchy.expandNode(root);
            worldOpened = hierarchy.isNodeExpanded(root);
        }
    }

    /**
     * Rewrites what the drawn rows say, a few times a second. ⚠️ A row's text is set when the row is made, and
     * a row is remade only when its parent's children change — so a body given a name, a mount repointed at
     * another prefab, or a body whose prefab arrived after its row went on showing what they said first.
     */
    private void relabelRows() {
        long now = System.nanoTime();
        if (now - lastRelabel < RELABEL_NANOS) {
            return;
        }
        lastRelabel = now;
        for (var row : hierarchy.getNodeUIs().entrySet()) {
            TextElement label = rowLabel(row.getValue());
            if (label != null) {
                label.setText(labelOf(row.getKey()));
            }
        }
    }

    /**
     * The text in a drawn row. ⚠️ Searched for, not taken from a fixed place: what the Hierarchy holds per node
     * is its own row — the fold arrow, then the {@link TreeList#iconTextTemplate} row with the text inside —
     * and the first version of this looked one level down, found nothing, and relabelled nothing.
     */
    @Nullable
    private static TextElement rowLabel(UIElement row) {
        for (UIElement child : row.getChildren()) {
            if (child instanceof TextElement text) {
                return text;
            }
            TextElement deeper = rowLabel(child);
            if (deeper != null) {
                return deeper;
            }
        }
        return null;
    }

    /** The body the tabs are for: the crosshair's or yours while following, else the picked one. */
    @Nullable
    private Entity targetBody(Minecraft minecraft) {
        if (!followCrosshair) {
            return picked == 0 ? null : minecraft.level.getEntity(picked);
        }
        Entity looked = DebugOverlay.lookedAt(minecraft);
        if (looked != null && DebugHierarchyNode.hasDebugger(looked)) {
            return looked;
        }
        return minecraft.player;
    }

    /**
     * Brings the tabs in line with the target's components: carries the ones whose place the target
     * has, closes the others, opens the missing ones.
     */
    private void syncTabs(@Nullable Entity body) {
        List<ESComponent> components = body == null ? List.of() : DebugHierarchyNode.debuggableComponents(body);
        Map<ComponentTab.Place, ESComponent> wanted = new LinkedHashMap<>();
        for (ESComponent component : components) {
            DebugContext<ESComponent> probe = DebugContext.of(component);
            if (probe != null) {
                wanted.put(ComponentTab.Place.of(probe.address()), component);
            }
        }
        // ⚠️ The body itself, not its id: on respawn and on changing dimension the client makes a new
        // player with the same id, and tabs left on the old one read a body that is no longer there
        boolean moved = body != targetEntity;
        targetEntity = body;
        target = body == null ? 0 : body.getId();

        boolean changed = moved;
        var open = new ArrayList<>(tabs.entrySet());
        for (var entry : open) {
            ComponentTab tab = entry.getValue();
            boolean keep = wanted.containsKey(entry.getKey()) && (!moved || tab.retarget(body));
            if (!keep) {
                tab.dispose();
                tab.removeSelf();
                tabs.remove(entry.getKey());
                changed = true;
            }
        }
        for (var entry : wanted.entrySet()) {
            if (!tabs.containsKey(entry.getKey())) {
                DebugContext<ESComponent> context = DebugContext.of(entry.getValue());
                if (context != null) {
                    ComponentTab tab = new ComponentTab(context);
                    tabs.put(entry.getKey(), tab);
                    dock(targetPaneForNewTab(), tab);
                    changed = true;
                }
            }
        }
        if (changed) {
            retitleTabs();
            emptyText.setValue(Component.literal(body == null ? "no body selected"
                    : DebugNames.entity(body) + " has no component with a debugger"));
        }

        boolean empty = tabs.isEmpty();
        if (empty && emptyView.getViewContainer() == null) {
            dock(tabPane, emptyView);
        } else if (!empty && emptyView.getViewContainer() != null) {
            emptyView.removeSelf();
        }

        if (focusWanted != null) {
            ComponentTab tab = tabs.get(focusWanted);
            if (tab != null && tab.getViewContainer() != null) {
                tab.getViewContainer().selectView(tab);
            }
            focusWanted = null;
        }
    }

    /**
     * Names each tab by its component, and — when another tab would say the same — by as little of where it
     * sits as tells them apart: the mount when they are on different ones, the object within one, a number when
     * one object carries two. A body and its wings each with an ability system were two tabs that both said
     * "Ability System"; with the whole path on every one, a dozen of them did not fit the bar. The header of
     * the tab in front still says the whole path.
     */
    private void retitleTabs() {
        Map<String, List<ComponentTab>> byName = new LinkedHashMap<>();
        for (ComponentTab tab : tabs.values()) {
            ESComponent local = tab.local();
            byName.computeIfAbsent(local == null ? "?" : DebugNames.component(local), k -> new ArrayList<>()).add(tab);
        }
        for (var group : byName.entrySet()) {
            List<ComponentTab> same = group.getValue();
            if (same.size() == 1) {
                same.getFirst().setTitle(group.getKey());
                continue;
            }
            boolean mountsDiffer = same.stream().map(tab -> tab.address().mountId()).distinct().count() > 1;
            Map<String, Integer> perPlace = new HashMap<>();
            for (ComponentTab tab : same) {
                perPlace.merge(tab.address().mountId(), 1, Integer::sum);
                perPlace.merge(tab.address().mountId() + "/" + tab.address().object(), 1, Integer::sum);
            }
            Map<String, Integer> numbered = new HashMap<>();
            for (ComponentTab tab : same) {
                ESComponent local = tab.local();
                String mount = tab.address().mountId();
                String object = mount + "/" + tab.address().object();
                StringBuilder title = new StringBuilder(group.getKey());
                if (mountsDiffer) {
                    title.append(" · ").append(mount);
                }
                if (perPlace.get(mount) > 1 && local != null && local.owner() != null) {
                    title.append(" · ").append(DebugNames.object(local.owner()));
                }
                if (perPlace.get(object) > 1) {
                    title.append(" #").append(numbered.merge(object, 1, Integer::sum));
                }
                tab.setTitle(title.toString());
            }
        }
    }

    /** Next to the tabs already open, wherever the author has put them; else the tab pane. */
    private SplittableWindow targetPaneForNewTab() {
        for (ComponentTab tab : tabs.values()) {
            if (tab.getWindow() != null) {
                return tab.getWindow();
            }
        }
        return tabPane;
    }

    /** Keeps the Hierarchy's selection on the target while following. */
    private void syncHierarchySelection(@Nullable Entity body) {
        if (!followCrosshair || body == null) {
            return;
        }
        DebugHierarchyNode row = DebugHierarchyNode.root().entity(body.getId());
        if (!hierarchy.isNodeSelected(row)) {
            selecting = true;
            try {
                hierarchy.setSelected(List.of(row), false);
            } finally {
                selecting = false;
            }
        }
    }

    /**
     * What clicking a Hierarchy row does: that row's body becomes the target (following stops), and a
     * component's row brings its tab forward.
     *
     * <p>⚠️ Redrawn now rather than on the next tick: a click that changed nothing visible until a frame
     * later reads as a click that did not land.
     */
    private void pick(DebugHierarchyNode node) {
        if (node.kind() == DebugHierarchyNode.Kind.ROOT) {
            return;
        }
        picked = node.entityId();
        if (node.kind() == DebugHierarchyNode.Kind.COMPONENT) {
            ESComponent component = node.resolveComponent();
            DebugContext<ESComponent> context = component == null ? null : DebugContext.of(component);
            focusWanted = context == null ? null : ComponentTab.Place.of(context.address());
        }
        if (followCrosshair) {
            followCrosshair = false;
            if (followToggle != null) {
                followToggle.setOn(false, false);
            }
        }
        update();
    }

    private void setFollowCrosshair(boolean on) {
        followCrosshair = on;
        update();
    }

    // --------------------------------------------------------------------------------- for a test

    /** Pumps one update by hand — a headless run never presents a second window, so it never ticks. */
    public void refreshForTests() {
        update();
    }

    /** The body the tabs are for, or 0. */
    public int targetForTests() {
        return target;
    }

    /** One line per open tab: its name, then where it sits. */
    public List<String> tabsForTests() {
        List<String> names = new ArrayList<>();
        for (ComponentTab tab : tabs.values()) {
            // ⚠️ the title the tab carries, not one made up here: the first version of this composed its own
            // "component — path" and passed while two tabs on screen both said only "Ability System"
            names.add(tab.getViewNameComponent().getString());
        }
        return names;
    }

    /** The open tab at one place, or null. */
    @Nullable
    private ComponentTab tabAt(String mountId, UUID componentId) {
        for (var entry : tabs.entrySet()) {
            if (entry.getKey().mountId().equals(mountId) && entry.getKey().component().equals(componentId)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /** The section titles of the tab at one place, base class first. */
    public List<String> sectionTitlesForTests(String mountId, UUID componentId) {
        ComponentTab tab = tabAt(mountId, componentId);
        return tab == null ? List.of() : tab.sectionTitlesForTests();
    }

    /** The sections of the tab at one place, base class first. */
    public List<DebugSection> sectionsForTests(String mountId, UUID componentId) {
        ComponentTab tab = tabAt(mountId, componentId);
        return tab == null ? List.of() : tab.sectionsForTests();
    }

    /** Whether the tab at one place is the one its pane is showing. */
    public boolean isShowingForTests(String mountId, UUID componentId) {
        ComponentTab tab = tabAt(mountId, componentId);
        return tab != null && tab.isShowing();
    }

    /**
     * Brings the tab at one place forward, as clicking its tab does — a tab behind another is not
     * updated, so a scenario reading a tab shows it first.
     */
    public void showForTests(String mountId, UUID componentId) {
        ComponentTab tab = tabAt(mountId, componentId);
        if (tab != null && tab.getViewContainer() != null) {
            tab.getViewContainer().selectView(tab);
        }
        update();
    }

    /** The title row of one debugger's foldout in the tab at one place — what a click folds. */
    @Nullable
    public UIElement foldoutForTests(String mountId, UUID componentId, String titleKey) {
        ComponentTab tab = tabAt(mountId, componentId);
        return tab == null ? null : tab.foldoutForTests(titleKey);
    }

    /**
     * What {@link #quietTheUnseen} does to a minimised window, done to this one — a minimised window cannot be
     * made in a headless run, which never shows one.
     */
    public void goQuietForTests() {
        goQuiet();
    }

    /** What is wrong with how the tab at one place lays its sections out — empty when nothing is. */
    public List<String> layoutProblemsForTests(String mountId, UUID componentId) {
        ComponentTab tab = tabAt(mountId, componentId);
        return tab == null ? List.of("no tab there") : tab.layoutProblemsForTests();
    }

    /** What the tab at one place says — its header and every lines-section. */
    public String tabTextForTests(String mountId, UUID componentId) {
        ComponentTab tab = tabAt(mountId, componentId);
        return tab == null ? "" : tab.textForTests();
    }

    /** Which object the tab at one place is — the same one before and after a retarget, or not. */
    public int tabIdentityForTests(String mountId, UUID componentId) {
        ComponentTab tab = tabAt(mountId, componentId);
        return tab == null ? 0 : System.identityHashCode(tab);
    }

    /** The Hierarchy, so a scenario can walk and click it. */
    public TreeList<DebugHierarchyNode> hierarchyForTests() {
        return hierarchy;
    }

    /** What a Hierarchy row says. */
    public String rowTextForTests(DebugHierarchyNode node) {
        // ⚠️ the drawn row's text, not labelOf again: rows were labelled once and went stale while a check
        // of the model passed
        UIElement row = hierarchy.getNodeUIs().get(node);
        TextElement label = row == null ? null : rowLabel(row);
        return label == null ? "(not drawn)" : label.getText().getString();
    }

    /** Whether a row is on screen in the Hierarchy — drawn, not merely in the model. */
    public boolean showsRowForTests(DebugHierarchyNode node) {
        return hierarchy.getNodeUIs().containsKey(node);
    }

    /** Clicks a Hierarchy row. */
    public void pickForTests(DebugHierarchyNode node) {
        hierarchy.setSelected(List.of(node), true);
    }

    /** Turns following on or off, as the eye does. */
    public void setFollowForTests(boolean on) {
        if (followToggle != null) {
            followToggle.setOn(on, false);
        }
        setFollowCrosshair(on);
    }

    /**
     * What the title bar is made of — named rather than counted: the first version of this window had no
     * title bar at all and so could not be moved.
     */
    public String titleBarForTests() {
        if (titleBar.getParent() == null) {
            return "detached";
        }
        int toggles = 0;
        int buttons = 0;
        for (UIElement child : titleBar.getChildren()) {
            if (child instanceof Toggle) {
                toggles++;
            } else if (child instanceof Button) {
                buttons++;
            }
        }
        return "attached toggles=" + toggles + " buttons=" + buttons;
    }
}
