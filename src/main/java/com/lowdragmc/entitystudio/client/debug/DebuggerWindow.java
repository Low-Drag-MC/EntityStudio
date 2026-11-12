package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.client.window.OsWindow;
import com.lowdragmc.lowdraglib2.client.window.OsWindowManager;
import com.lowdragmc.lowdraglib2.editor.settings.AppearanceSettings;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import com.lowdragmc.lowdraglib2.gui.ui.window.ModularUIWindow;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The debugger, in a window of its own</b> — the {@link DebugPanels}, with the Hierarchy on the left and the tabs
 * on the right.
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
 * <p>⚠️ <b>A second operating-system window</b> ({@link ModularUIWindow}), so it can sit on another monitor
 * above the game — watching a number change <i>while playing</i> is the use. It is undecorated (a decorated
 * window's move gesture runs a modal loop inside {@code glfwPollEvents}, freezing the game), so the title bar,
 * the move gesture ({@link #setDragArea}), the pin and the close are ours.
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
    private record Placement(int x, int y, int width, int height, boolean alwaysOnTop) {}

    /** A size of {@code 0} = not placed yet: sized from the game window, see {@link #open()}. */
    private static Placement lastPlacement = new Placement(Integer.MIN_VALUE, Integer.MIN_VALUE, 0, 0, false);
    /**
     * The first window's share of the game window, each way. ⚠️ A share, not pixels: the GUI scale is the
     * game window's, so a fixed 900×520 was 450×260 at scale 2 and a postage stamp at the 4 a 4K screen
     * picks — too small for a blueprint's graph beside its Live pane, whose floating Details and minimap
     * then covered the graph and took the presses meant for it. The editor's window opens at 0.8.
     */
    private static final double DEFAULT_SHARE = 0.6;

    /** The debuggers open now, in the order they were opened. */
    private static final List<DebuggerWindow> OPEN = new ArrayList<>();

    private final UIElement titleBar = new UIElement();
    /** Our own panes, so nothing can be docked in or dragged out of this window. */
    private final Set<View> panes = Collections.newSetFromMap(new WeakHashMap<>());
    /** Where the first tab goes — the right-hand pane. */
    private SplittableWindow tabPane;
    /** Shown in the tab pane while no tab is open — what to do, said rather than blank. */
    private final View emptyView = new View("es.debugger.no_components", Icons.INFORMATION);

    private final DebugPanels panels = new DebugPanels(new DebugPanels.Host() {
        @Nullable
        @Override
        public ViewContainer containerForFirstTab() {
            if (emptyView.getViewContainer() != null) {
                emptyView.removeSelf();
            }
            return tabPane.getViewContainer();
        }

        @Override
        public void docked(View tab) {
            panes.add(tab);
            DocumentPanes.confine(tab);
        }

        @Override
        public boolean onScreen() {
            OsWindow os = window();
            return os != null && !os.isIconified();
        }
    });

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
        if (!window.open(
                offsetBy(at.x(), offset),
                offsetBy(at.y(), offset),
                Math.max(MIN_WIDTH, width),
                Math.max(MIN_HEIGHT, height),
                false)) {
            window.panels.dispose();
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
                    style.unmarkTexture(Icons.MAGNET
                            .copy()
                            .setColor(ColorPattern.GRAY.color)
                            .scale(0.8f));
                    style.markTexture(Icons.MAGNET.copy().scale(0.8f));
                })
                .layout(l -> {
                    l.heightPercent(100);
                    l.setAspectRatio(1f);
                })
                .style(style -> style.tooltips("es.debugger.always_on_top"));
        // hidden, not disabled, where the platform will not honour it
        pin.setDisplay(OsWindow.supportsAlwaysOnTop());

        Button maximize = (Button) new Button()
                .setOnClick(e -> toggleMaximized())
                .noText()
                .addPreIcon(DynamicTexture.of(() -> isMaximized() ? Icons.WINDOW_RESTORE : Icons.WINDOW_MAXIMIZE))
                .addClass("__white_icon__")
                .layout(l -> l.height(12).setAspectRatio(1f));
        Button close = (Button) new Button()
                .setOnClick(e -> onCloseRequested())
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
        var columns = windows.splitStyle(
                        style -> style.percentage(26).minPercentage(10).maxPercentage(60))
                .splitNew(YogaEdge.LEFT);

        View hierarchyView = new View("es.debugger.hierarchy", Icons.FILE);
        hierarchyView.addChild(panels.hierarchyContent());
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

    private void dock(SplittableWindow window, View view) {
        ViewContainer container = window.getViewContainer();
        if (container != null) {
            container.addView(view);
            panes.add(view);
            DocumentPanes.confine(view);
        }
    }

    /**
     * Puts the hint back in the tab pane when the last tab has gone. ⚠️ Here, a tick later, rather than as the
     * last tab closes: that runs while the tab is still in its pane, and a pane split around it at that moment
     * has no container to take the hint — it then collapsed back into one, and the hint never came back.
     */
    private void keepHint() {
        if (!panels.hasTabs() && emptyView.getViewContainer() == null && tabPane.getViewContainer() != null) {
            dock(tabPane, emptyView);
        }
    }

    private void update() {
        panels.update();
        keepHint();
    }

    // ---------------------------------------------------------------------------- window bookkeeping

    /** Pins the window, and remembers the choice for the next one opened. */
    @Override
    public void setAlwaysOnTop(boolean onTop) {
        lastPlacement = new Placement(
                lastPlacement.x(), lastPlacement.y(), lastPlacement.width(), lastPlacement.height(), onTop);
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
            lastPlacement = new Placement(
                    bounds.x(),
                    bounds.y(),
                    Math.max(MIN_WIDTH, bounds.width()),
                    Math.max(MIN_HEIGHT, bounds.height()),
                    lastPlacement.alwaysOnTop());
        }
        try {
            panels.dispose();
        } finally {
            super.onDestroyed();
        }
    }

    // --------------------------------------------------------------------------------- for a test

    /** The debugger in it. */
    public DebugPanels panels() {
        return panels;
    }

    /** Pumps one update by hand. */
    public void refreshForTests() {
        update();
    }

    public void relabelForTests() {
        panels.relabelForTests();
    }

    public List<String> tabsForTests() {
        return panels.tabsForTests();
    }

    public boolean isOpenForTests(ComponentAddress address) {
        return panels.isOpenForTests(address);
    }

    public void openForTests(ESComponent component) {
        panels.openForTests(component);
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
        return !panels.hasTabs()
                && emptyView.getViewContainer() != null
                && emptyView.getViewContainer().isViewSelected(emptyView);
    }

    public List<String> sectionTitlesForTests(ComponentAddress address) {
        return panels.sectionTitlesForTests(address);
    }

    public List<DebugSection> sectionsForTests(ComponentAddress address) {
        return panels.sectionsForTests(address);
    }

    public boolean isShowingForTests(ComponentAddress address) {
        return panels.isShowingForTests(address);
    }

    public String notShowingBecauseForTests(ComponentAddress address) {
        return panels.notShowingBecauseForTests(address);
    }

    public void showForTests(ComponentAddress address) {
        panels.showForTests(address);
        update();
    }

    @Nullable
    public UIElement closeButtonForTests(ComponentAddress address) {
        return panels.closeButtonForTests(address);
    }

    public List<String> layoutProblemsForTests(ComponentAddress address) {
        return panels.layoutProblemsForTests(address);
    }

    public String tabTextForTests(ComponentAddress address) {
        return panels.tabTextForTests(address);
    }

    public int tabIdentityForTests(ComponentAddress address) {
        return panels.tabIdentityForTests(address);
    }

    public TreeList<DebugHierarchyNode> hierarchyForTests() {
        return panels.hierarchyForTests();
    }

    public boolean showsRowForTests(DebugHierarchyNode node) {
        return panels.showsRowForTests(node);
    }

    @Nullable
    public UIElement rowForTests(DebugHierarchyNode node) {
        return panels.rowForTests(node);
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
