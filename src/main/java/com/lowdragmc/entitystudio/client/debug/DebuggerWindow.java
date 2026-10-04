package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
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
import java.util.WeakHashMap;

/**
 * <b>The debugger, in a window of its own.</b>
 *
 * <pre>
 * ┌ EntityStudio Debugger ──────────────────────────────────────────────── 📌 ▣ ✕ ┐
 * │ Hierarchy             │ [Animation Blueprint · pig #12 ✕] [… · zombie #40 ✕]   │
 * │ ▾ World               │  pig  #12 › body › Root                                │
 * │   ▾ pig  #12          │  this client's copy                                    │
 * │     ▾ body · pig      │ ▾ Pose Source                                          │
 * │       ▾ Root          │ ▾ Animation Blueprint                                  │
 * │         Animation Bl… │     (the graph)                                        │
 * │   ▸ zombie  #40       │                                                        │
 * └───────────────────────┴────────────────────────────────────────────────────────┘
 * </pre>
 *
 * <p><b>A tab per component the author opened</b> — by double-clicking its row in the Hierarchy, as Unreal's
 * debug-object picker and Unity's Inspector are both driven by a choice and not by what is around. Tabs of
 * several bodies stand side by side (two zombies' blueprints at once); double-clicking one already open brings
 * it forward; its × closes it.
 *
 * <p>⚠️ <b>A tab closes itself when its component is gone</b> — the body killed or unloaded, the mount taken
 * off, the component removed — checked every tick ({@link ComponentTab#check}). A body replaced under the same
 * id (the player respawning, changing dimension) is followed rather than lost.
 *
 * <p>⚠️ Only the tabs <b>showing</b> are updated and subscribed: a tab behind another costs nothing, on this
 * side or the server's; and with no window open, nothing of this runs at all.
 *
 * <p>⚠️ <b>A second operating-system window</b> ({@link ModularUIWindow}), so it can sit on another monitor
 * above the game — watching a number change <i>while playing</i> is the use. It is undecorated (a decorated
 * window's move gesture runs a modal loop inside {@code glfwPollEvents}, freezing the game), so the title bar,
 * the move gesture ({@link #setDragArea}), the pin and the close are ours.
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

    /**
     * The debuggers open now, in the order they were opened. ⚠️ Kept here rather than found among the platform's
     * windows when asked: it is asked every client tick ({@link #quietTheUnseen}), and with none open that has to
     * cost nothing — not a list of every window built to find there are none.
     */
    private static final List<DebuggerWindow> OPEN = new ArrayList<>();

    private final UIElement titleBar = new UIElement();
    private final TreeList<DebugHierarchyNode> hierarchy = new TreeList<>(DebugHierarchyNode.root());
    /** The pane the Hierarchy is in. */
    private View hierarchyView;
    /** Our own panes, so nothing can be docked in or dragged out of this window. */
    private final Set<View> panes = Collections.newSetFromMap(new WeakHashMap<>());
    /** Where new tabs go — the right-hand pane, until the author has dragged tabs elsewhere. */
    private SplittableWindow tabPane;
    /** Shown in the tab pane while no tab is open — what to do, said rather than blank. */
    private final View emptyView = new View("es.debugger.no_components", Icons.INFORMATION);
    /** The open tabs, by the component each is of, in the order they were opened. */
    private final Map<ComponentAddress, ComponentTab> tabs = new LinkedHashMap<>();
    /** Whether the World row has been opened once — see {@link #keepWorldOpen}. */
    private boolean worldOpened;
    /** Rows unfolded, each with whether it was drawn at the last look — see {@link #keepUnfolded}. */
    private final Map<DebugHierarchyNode, Boolean> unfolded = new HashMap<>();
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
        int offset = CASCADE_STEP * OPEN.size();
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
        OPEN.add(window);
        window.setAlwaysOnTop(at.alwaysOnTop());
        return true;
    }

    /** {@code Integer.MIN_VALUE} means "let the platform choose", so it must not be offset. */
    private static int offsetBy(int coordinate, int offset) {
        return coordinate == Integer.MIN_VALUE ? coordinate : coordinate + offset;
    }

    /** Every debugger open right now, in the order they were opened. */
    public static List<DebuggerWindow> openDebuggers() {
        return List.copyOf(OPEN);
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

    /** The title bar: a name, the pin, maximise and close. */
    private UIElement buildTitleBar() {
        Label name = new Label();
        name.setValue(Component.literal(TITLE));
        name.layout(l -> l.paddingHorizontal(4));

        UIElement spacer = new UIElement();
        spacer.layout(l -> l.flex(1));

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
        titleBar.addChildren(name, spacer, pin, maximize, close);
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
        // a component's row opens its tab; any other row's double-click is the tree's own: fold or unfold
        hierarchy.setOnDoubleClickNode(node -> {
            if (node.kind() == DebugHierarchyNode.Kind.COMPONENT) {
                open(node);
            }
        });
        // and expanded by keepWorldOpen, on the first update that finds anything in it
        hierarchy.reloadList();
        ScrollerView scroller = new ScrollerView();
        scroller.layout(l -> l.widthPercent(100).heightPercent(100));
        scroller.addScrollViewChild(hierarchy);
        hierarchyView = pane("es.debugger.hierarchy", Icons.FILE, scroller);
        dock(columns.getFirst().setImmortal(true), hierarchyView);

        tabPane = columns.getSecond().setImmortal(true);
        Label hint = new Label();
        hint.layout(l -> l.height(DebugLinesView.ROW_HEIGHT).paddingAll(2));
        hint.textStyle(style -> style.textColor(DebugLine.DIM));
        hint.setValue(Component.translatable("es.debugger.open_hint"));
        emptyView.addChild(hint);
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
        Component label = liveLabelOf(node);
        return label == null ? Component.literal("?") : label;
    }

    /**
     * What a row says now, or null when what it names cannot be found this moment — a row still drawn for a frame
     * after its mount was dropped goes on saying what it said rather than "?".
     */
    @Nullable
    private static Component liveLabelOf(DebugHierarchyNode node) {
        if (node.kind() == DebugHierarchyNode.Kind.ROOT) {
            return Component.translatable("es.debugger.world");
        }
        String text = switch (node.kind()) {
            case ENTITY -> {
                Entity entity = node.resolveEntity();
                yield entity == null ? null : DebugNames.entity(entity) + "  #" + node.entityId();
            }
            case MOUNT -> {
                PrefabInstance tree = node.resolveMount();
                yield tree == null ? null : DebugNames.mount(node.mountId(), tree);
            }
            case OBJECT -> {
                ESObject object = node.resolveObject();
                yield object == null ? null : DebugNames.object(object);
            }
            case COMPONENT -> {
                ESComponent component = node.resolveComponent();
                yield component == null ? null : DebugNames.component(component);
            }
            case ROOT -> "";
        };
        return text == null ? null : Component.literal(text);
    }

    // ------------------------------------------------------------------------------------ the tabs

    /**
     * Opens the tab of the component a Hierarchy row stands for, or brings it forward if it is open — what
     * double-clicking the row does.
     */
    private void open(DebugHierarchyNode row) {
        ESComponent component = row.resolveComponent();
        DebugContext<ESComponent> context = component == null ? null : DebugContext.of(component);
        if (context == null) {
            return;
        }
        ComponentTab tab = tabs.get(context.address());
        if (tab == null) {
            ComponentAddress address = context.address();
            ComponentTab opened = new ComponentTab(context, () -> forget(address));
            tab = opened;
            tabs.put(address, opened);
            if (emptyView.getViewContainer() != null) {
                emptyView.removeSelf();
            }
            dock(targetPaneForNewTab(), opened);
            retitleTabs();
        }
        if (tab.getViewContainer() != null) {
            tab.getViewContainer().selectView(tab);
        }
        bringIntoSight(tab);
        update();
    }

    /**
     * Opens the pane a tab is in if it is folded away or hidden behind another pane maximised — a double-click that
     * opened a tab nobody could see, and that was not updated for it, looked like one that did nothing.
     */
    private static void bringIntoSight(View tab) {
        ViewContainer container = tab.getViewContainer();
        SplittableWindow pane = tab.getWindow();
        if (container == null || pane == null) {
            return;
        }
        if (container.isCollapse()) {
            container.expand();
        }
        SplittableWindow maximized = pane.getMaximizedWindow();
        if (maximized != null && !isWithin(pane, maximized)) {
            pane.restoreMaximized();
        }
    }

    private static boolean isWithin(SplittableWindow pane, SplittableWindow ancestor) {
        for (SplittableWindow at = pane; at != null; at = at.getParentWindow()) {
            if (at == ancestor) {
                return true;
            }
        }
        return false;
    }

    /**
     * A tab closed — by its ×, or because its component is gone: let go of everything it holds. Runs before it
     * leaves its pane ({@code View.closeImmediately}); the hint goes back in on the next update
     * ({@link #keepHint}).
     */
    private void forget(ComponentAddress address) {
        ComponentTab tab = tabs.remove(address);
        if (tab != null) {
            tab.dispose();
        }
        retitleTabs();
    }

    /**
     * Puts the hint back in the tab pane when the last tab has gone. ⚠️ Here, a tick later, rather than as the
     * last tab closes: that runs while the tab is still in its pane, and a pane split around it at that moment
     * has no container to take the hint — it then collapsed back into one, and the hint never came back.
     */
    private void keepHint() {
        if (tabs.isEmpty() && emptyView.getViewContainer() == null && tabPane.getViewContainer() != null) {
            dock(tabPane, emptyView);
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

    /**
     * Closes every tab whose component is gone, and follows the ones whose body was replaced under the same id.
     *
     * <p>⚠️ Before anything is shown or updated, so a section is never asked about a component that is not there.
     */
    private void closeTheGone() {
        List<ComponentTab> gone = null;
        for (ComponentTab tab : tabs.values()) {
            if (!tab.check()) {
                (gone == null ? gone = new ArrayList<>() : gone).add(tab);
            }
        }
        if (gone != null) {
            gone.forEach(ComponentTab::close);
        }
    }

    /**
     * Names each tab by its component, and — when another open tab would say the same — by as little of where
     * it sits as tells them apart: the body when they are on different ones, the mount when on one body, the
     * object within one mount. With a dozen tabs the whole path on every one did not fit the bar; the header of
     * the tab in front still says all of it. Two that still say the same — one object carrying two, or two
     * objects of one name — are numbered.
     */
    private void retitleTabs() {
        Map<String, List<ComponentTab>> byName = new LinkedHashMap<>();
        for (ComponentTab tab : tabs.values()) {
            byName.computeIfAbsent(tab.componentName(), k -> new ArrayList<>()).add(tab);
        }
        for (var group : byName.entrySet()) {
            List<ComponentTab> same = group.getValue();
            if (same.size() == 1) {
                same.getFirst().setTitle(group.getKey());
                continue;
            }
            // how many tabs of this name are on each body, mount and object
            Map<String, Integer> count = new HashMap<>();
            for (ComponentTab tab : same) {
                count.merge(bodyKey(tab), 1, Integer::sum);
                count.merge(mountKey(tab), 1, Integer::sum);
                count.merge(objectKey(tab), 1, Integer::sum);
            }
            boolean bodiesDiffer = same.stream().map(DebuggerWindow::bodyKey).distinct().count() > 1;
            List<String> titles = new ArrayList<>(same.size());
            Map<String, Integer> clashes = new HashMap<>();
            for (ComponentTab tab : same) {
                StringBuilder title = new StringBuilder(group.getKey());
                if (bodiesDiffer) {
                    Entity body = tab.entity();
                    title.append(" · ").append(DebugNames.entity(body)).append(" #").append(body.getId());
                }
                if (count.get(bodyKey(tab)) > 1 && count.get(mountKey(tab)) < count.get(bodyKey(tab))) {
                    title.append(" · ").append(tab.address().mountId());
                }
                // ⚠️ the name the tab kept, not looked up: while its mount is being built again there is nothing to
                // look it up on, and two tabs that differed only by it came to say the same
                if (count.get(mountKey(tab)) > 1 && count.get(objectKey(tab)) < count.get(mountKey(tab))) {
                    title.append(" · ").append(tab.objectName());
                }
                titles.add(title.toString());
                clashes.merge(title.toString(), 1, Integer::sum);
            }
            Map<String, Integer> numbered = new HashMap<>();
            for (int i = 0; i < same.size(); i++) {
                String title = titles.get(i);
                same.get(i).setTitle(clashes.get(title) > 1
                        ? title + " #" + numbered.merge(title, 1, Integer::sum) : title);
            }
        }
    }

    private static String bodyKey(ComponentTab tab) {
        return String.valueOf(tab.address().entityId());
    }

    private static String mountKey(ComponentTab tab) {
        return bodyKey(tab) + "/" + tab.address().mountId();
    }

    private static String objectKey(ComponentTab tab) {
        return mountKey(tab) + "/" + tab.address().object();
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
        OPEN.remove(this);
        var bounds = restoredBounds();
        if (bounds != null) {
            lastPlacement = new Placement(bounds.x(), bounds.y(),
                    Math.max(MIN_WIDTH, bounds.width()), Math.max(MIN_HEIGHT, bounds.height()),
                    lastPlacement.alwaysOnTop());
        }
        try {
            disposeTabs();
            if (OPEN.isEmpty()) {
                // the Hierarchy's memo holds bodies; with no window left to ask it, let them go
                DebugHierarchyNode.forgetAll();
            }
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
     * Once a tick, from outside every window: one that is minimised tells its tabs they are out of sight, and
     * closes the ones whose component is gone.
     *
     * <p>⚠️ From outside because a minimised window is not drawn, and the tick {@link #update} rides is part
     * of drawing it — so nothing in it ran: an animation blueprint's tab went on recording for as long as the
     * window sat in the taskbar, and a body that left while it was there stayed reachable from its tab.
     *
     * <p>⚠️ Nothing at all with no debugger open — this is on every client tick of every game.
     */
    static void quietTheUnseen() {
        if (OPEN.isEmpty()) {
            return;
        }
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
        if (Minecraft.getInstance().level != null) {
            closeTheGone();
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
        closeTheGone();
        keepHint();
        for (ComponentTab tab : tabs.values()) {
            boolean showing = tab.isShowing();
            tab.setShowing(showing);
            if (showing) {
                tab.update();
            }
        }
        keepWorldOpen();
        keepUnfolded();
        relabelRows();
    }

    /**
     * Unfolds again a row that went away and came back — what the tree list forgets: a row dropped from the model
     * is dropped with whether it was unfolded. ⚠️ And rows go away for a moment often: saving a prefab in the editor
     * drops every tree until the next tick, a respawned player has no mounts until they arrive — and every save
     * folded the Hierarchy shut, which is the only way to open a tab.
     *
     * <p>A row the author folds is let be: it was drawn and unfolded at the last look, and is drawn and folded now.
     * One that comes back folded was not drawn at the last look. Rows of a body that is gone are forgotten. And as
     * in Unity's Hierarchy, a row folded with its parent comes back unfolded when the parent is unfolded again —
     * the tree list drops the children of a folded row with whether they were unfolded, the same as rows that
     * went away.
     */
    private void keepUnfolded() {
        Map<DebugHierarchyNode, UIElement> drawn = hierarchy.getNodeUIs();
        for (var it = unfolded.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            DebugHierarchyNode row = entry.getKey();
            if (!drawn.containsKey(row)) {
                if (row.kind() != DebugHierarchyNode.Kind.ROOT && row.resolveEntity() == null) {
                    it.remove();
                } else {
                    entry.setValue(false);
                }
            } else if (hierarchy.isNodeExpanded(row)) {
                entry.setValue(true);
            } else if (entry.getValue()) {
                // folded by hand
                it.remove();
            } else {
                unfoldAgain(row);
            }
        }
        for (DebugHierarchyNode row : drawn.keySet()) {
            if (hierarchy.isNodeExpanded(row)) {
                unfolded.putIfAbsent(row, true);
            }
        }
    }

    /**
     * Unfolds a row that came back, and the rows under it that were unfolded, now — not one level a tick, as
     * meeting them in the map's order would. One that came back with nothing under it yet is tried again next time.
     */
    private void unfoldAgain(DebugHierarchyNode row) {
        hierarchy.expandNode(row);
        boolean open = hierarchy.isNodeExpanded(row);
        // replace, not put: this runs while the map is being walked
        unfolded.replace(row, open);
        if (!open) {
            return;
        }
        for (DebugHierarchyNode child : row.getChildren()) {
            if (Boolean.FALSE.equals(unfolded.get(child)) && hierarchy.getNodeUIs().containsKey(child)) {
                unfoldAgain(child);
            }
        }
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
     * Rewrites what the drawn rows and the tabs say, a few times a second. ⚠️ A row's text is set when the row is
     * made, and a row is remade only when its parent's children change — so a body given a name, a mount
     * repointed at another prefab, or a body whose prefab arrived after its row went on showing what they said
     * first. A tab naming its body is the same.
     */
    private void relabelRows() {
        long now = System.nanoTime();
        if (now - lastRelabel < RELABEL_NANOS) {
            return;
        }
        lastRelabel = now;
        for (var row : hierarchy.getNodeUIs().entrySet()) {
            TextElement label = rowLabel(row.getValue());
            Component text = label == null ? null : liveLabelOf(row.getKey());
            if (text != null) {
                label.setText(text);
            }
        }
        retitleTabs();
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

    // --------------------------------------------------------------------------------- for a test

    /** Pumps one update by hand. */
    public void refreshForTests() {
        update();
    }

    /** Rewrites the rows and the tab titles now, rather than at the next quarter second. */
    public void relabelForTests() {
        lastRelabel = 0;
        relabelRows();
    }

    /** One line per open tab: its title, as the tab bar shows it. */
    public List<String> tabsForTests() {
        List<String> names = new ArrayList<>();
        for (ComponentTab tab : tabs.values()) {
            // ⚠️ the title the tab carries, not one made up here: the first version of this composed its own
            // "component — path" and passed while two tabs on screen both said only "Ability System"
            names.add(tab.getViewNameComponent().getString());
        }
        return names;
    }

    /** The open tab of one component, or null. */
    @Nullable
    private ComponentTab tabOf(ComponentAddress address) {
        return tabs.get(address);
    }

    /** Whether a tab of this component is open. */
    public boolean isOpenForTests(ComponentAddress address) {
        return tabs.containsKey(address);
    }

    /**
     * Opens a component's tab the way double-clicking its Hierarchy row does, without the unfolding and the
     * click — for a scenario that opens every component a body has, after one opened by a real double-click.
     */
    public void openForTests(ESComponent component) {
        DebugHierarchyNode row = DebugHierarchyNode.of(component);
        if (row != null) {
            open(row);
        }
    }

    /**
     * How many component tabs are docked in this window's panes — counted off the panes, not off the map the window
     * keeps them in: a tab opened twice over would replace its entry there and still be docked, never let go of.
     */
    public int dockedTabsForTests() {
        return dockedTabs(getModularUI().ui.rootElement);
    }

    private static int dockedTabs(UIElement element) {
        int found = 0;
        if (element instanceof ViewContainer container) {
            for (View view : container.getAllViews()) {
                found += view instanceof ComponentTab ? 1 : 0;
            }
        }
        for (UIElement child : element.getChildren()) {
            found += dockedTabs(child);
        }
        return found;
    }

    /** Whether the tab pane is showing what to do — no tab open, and the hint in their place. */
    public boolean showsHintForTests() {
        return tabs.isEmpty() && emptyView.getViewContainer() != null && emptyView.getViewContainer().isViewSelected(emptyView);
    }

    /** The section titles of one component's tab, base class first. */
    public List<String> sectionTitlesForTests(ComponentAddress address) {
        ComponentTab tab = tabOf(address);
        return tab == null ? List.of() : tab.sectionTitlesForTests();
    }

    /** The sections of one component's tab, base class first. */
    public List<DebugSection> sectionsForTests(ComponentAddress address) {
        ComponentTab tab = tabOf(address);
        return tab == null ? List.of() : tab.sectionsForTests();
    }

    /** Whether one component's tab is the one its pane is showing. */
    public boolean isShowingForTests(ComponentAddress address) {
        ComponentTab tab = tabOf(address);
        return tab != null && tab.isShowing();
    }

    /** Why one component's tab is not showing, for a failing check to say; "" when it is. */
    public String notShowingBecauseForTests(ComponentAddress address) {
        ComponentTab tab = tabOf(address);
        return tab == null ? "no such tab" : tab.notShowingBecauseForTests();
    }

    /**
     * Brings one component's tab forward, as clicking it does — a tab behind another is not updated, so a
     * scenario reading a tab shows it first.
     */
    public void showForTests(ComponentAddress address) {
        ComponentTab tab = tabOf(address);
        if (tab != null && tab.getViewContainer() != null) {
            tab.getViewContainer().selectView(tab);
        }
        update();
    }

    /** One component's tab's × — what a test presses. */
    @Nullable
    public UIElement closeButtonForTests(ComponentAddress address) {
        ComponentTab tab = tabOf(address);
        ViewContainer container = tab == null ? null : tab.getViewContainer();
        if (container == null) {
            return null;
        }
        var header = container.tabView.getTabContents().inverse().get(tab);
        if (header == null) {
            return null;
        }
        for (UIElement child : header.getChildren()) {
            if (child instanceof Button button) {
                return button;
            }
        }
        return null;
    }

    /** The Hierarchy's tab header — what a test double-clicks to maximise it. */
    @Nullable
    public UIElement hierarchyHeaderForTests() {
        ViewContainer container = hierarchyView.getViewContainer();
        return container == null ? null : container.tabView.getTabContents().inverse().get(hierarchyView);
    }

    /** Whether the Hierarchy's pane is maximised, hiding the rest. */
    public boolean hierarchyMaximisedForTests() {
        SplittableWindow pane = hierarchyView.getWindow();
        return pane != null && pane.isMaximized();
    }

    /** The collapse button of the pane one component's tab is docked in — what a test presses. */
    @Nullable
    public UIElement paneCollapseForTests(ComponentAddress address) {
        ComponentTab tab = tabOf(address);
        return tab == null || tab.getViewContainer() == null ? null : tab.getViewContainer().collapseButton;
    }

    /** The title row of one debugger's foldout in one component's tab — what a click folds. */
    @Nullable
    public UIElement foldoutForTests(ComponentAddress address, String titleKey) {
        ComponentTab tab = tabOf(address);
        return tab == null ? null : tab.foldoutForTests(titleKey);
    }

    /**
     * What {@link #quietTheUnseen} does to a minimised window, done to this one — a minimised window cannot be
     * made in a headless run, which never shows one.
     */
    public void goQuietForTests() {
        goQuiet();
    }

    /** What is wrong with how one component's tab lays its sections out — empty when nothing is. */
    public List<String> layoutProblemsForTests(ComponentAddress address) {
        ComponentTab tab = tabOf(address);
        return tab == null ? List.of("no tab there") : tab.layoutProblemsForTests();
    }

    /** What one component's tab says — its header and every lines-section. */
    public String tabTextForTests(ComponentAddress address) {
        ComponentTab tab = tabOf(address);
        return tab == null ? "" : tab.textForTests();
    }

    /** Which object one component's tab is — the same one before and after its body is replaced, or not. */
    public int tabIdentityForTests(ComponentAddress address) {
        ComponentTab tab = tabOf(address);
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

    /** A drawn row of the Hierarchy — what a test double-clicks; null when it is not drawn. */
    @Nullable
    public UIElement rowForTests(DebugHierarchyNode node) {
        return hierarchy.getNodeUIs().get(node);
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
