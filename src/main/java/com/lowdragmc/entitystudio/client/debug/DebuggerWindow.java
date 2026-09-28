package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.debug.DebugCategories;
import com.lowdragmc.entitystudio.runtime.debug.DebugCategory;
import com.lowdragmc.entitystudio.runtime.debug.DebugLine;
import com.lowdragmc.entitystudio.runtime.debug.DebugReading;
import com.lowdragmc.entitystudio.runtime.debug.DebugReceiver;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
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
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import com.lowdragmc.lowdraglib2.gui.ui.window.ModularUIWindow;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <b>The debugger, in a window of its own.</b>
 *
 * <pre>
 * ┌──────────────────────── EntityStudio Debugger ──────────────── 👁 🧲 ▣ ✕ ┐
 * │ Bodies     │ Ability System                │ Mover                        │
 * │  ▸ Dev     │  Attributes                   │  Mode  es:walking            │
 * │    Pig     │    es:max_health 25 (base 20) │  Motion                      │
 * │    Pig     │        add_base 5 ← GasBuff   │    speed 4.32  max 4.32      │
 * └────────────┴───────────────────────────────┴──────────────────────────────┘
 * </pre>
 *
 * <p>One pane per {@link DebugCategory}, grouped the way the {@code F3 + E} overlay groups them: the
 * left-hand categories share the middle pane as tabs, the right-hand ones the right pane. A category
 * a mod registers gets a pane here like the shipped ones, and says in it exactly what it says on the
 * overlay — both surfaces draw {@link DebugCategory#describe}'s lines.
 *
 * <p>⚠️ <b>A second operating-system window</b> — {@link ModularUIWindow}. It can be dragged to
 * another monitor and pinned above the game, which is the whole reason to have it rather than a
 * panel: watching a number change <i>while playing</i> is the use, and a panel over the game hides
 * the thing making it change.
 *
 * <h2>⚠️⚠️ What an undecorated window has to build for itself</h2>
 *
 * <p>The OS window is created <b>undecorated</b> on purpose — {@link ModularUIWindow}'s own note
 * explains why: a decorated window's move gesture runs a nested modal loop inside
 * {@code glfwPollEvents}, which Minecraft calls every frame, so dragging one would freeze the game
 * for as long as the mouse is held. The price is that the title bar, the move gesture, the maximise
 * button and the close button are <b>ours to provide</b>:
 *
 * <ul>
 *   <li>{@link #setDragArea} is what makes the window movable. Without it there is no way to move
 *       the window at all — which is what the first version of this class shipped.</li>
 *   <li>Resizing needs nothing: the host grabs its own edges ({@code RESIZE_BORDER}).</li>
 *   <li>The pin is {@link #setAlwaysOnTop}, and is hidden outright where the platform will not
 *       honour it ({@link OsWindow#supportsAlwaysOnTop()}) rather than left there doing nothing.</li>
 * </ul>
 *
 * <p>⚠️ The panes are a {@link SplittableWindow}, the same one every document editor in this project
 * uses — so the splits can be dragged, the panes carry tabs, and it behaves like the rest of the
 * application instead of like a thing bolted to the side of it.
 *
 * <p>⚠️ Everything shown is the <b>server's</b> reading and is read-only; see {@link DebugCategory}
 * for why it cannot be otherwise.
 */
@OnlyIn(Dist.CLIENT)
public final class DebuggerWindow extends ModularUIWindow {

    private static final String TITLE = "EntityStudio Debugger";
    private static final int ROW_HEIGHT = 12;
    private static final int TITLE_BAR_HEIGHT = 16;
    /** So a second window does not land exactly on the first. */
    private static final int CASCADE_STEP = 28;

    /**
     * Where the last one was put, and whether it was pinned.
     *
     * <p>⚠️ Remembered for the session rather than saved to disk: a debugger you have to re-place on
     * your second monitor every time you open it is a debugger you stop opening. Disk would need a
     * settings hook this has no other reason to want.
     */
    private record Placement(int x, int y, int width, int height, boolean alwaysOnTop) {
    }

    /** Wide enough by default for three panes, one of them a mover's. */
    private static Placement lastPlacement = new Placement(Integer.MIN_VALUE, Integer.MIN_VALUE,
            880, 500, false);

    private final UIElement root;
    private final UIElement titleBar = new UIElement();
    private final UIElement bodyRows = new UIElement();
    /** Each category's rows, in the order the categories were registered. */
    private final Map<DebugCategory<?>, UIElement> categoryRows = new LinkedHashMap<>();
    /** Our own panes, so nothing can be docked in or dragged out of this window. */
    private final Set<View> panes = new HashSet<>();

    /** Which body is shown. {@code 0} means "whatever the crosshair is on". */
    private int selected;
    private boolean followCrosshair = true;
    private Toggle followToggle;
    /** What the body list was last built from, so it is only rebuilt when the answer changes. */
    private List<Integer> listedIds = List.of();
    /** The reading the category panes were last built from — rebuilt only when a new one arrives. */
    @Nullable
    private DebugReading shown;
    /** Whether the category panes have ever been built — see {@link #update}. */
    private boolean built;
    /** Which body they were built for. */
    private int builtFor;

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
        if (!window.open(offsetBy(at.x(), offset), offsetBy(at.y(), offset),
                Math.max(MIN_WIDTH, at.width()), Math.max(MIN_HEIGHT, at.height()), false)) {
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
     * <b>The editor's theme, not the debugger's.</b>
     *
     * <p>⚠️ LDLib2's own UI debugger deliberately pins itself to {@code MODERN} — it inspects
     * arbitrary mods' UIs and must stay readable whatever theme they ship. That reasoning does not
     * transfer: this window is <b>ours</b>, it sits beside our editor, and a tool that does not look
     * like the rest of the application reads as something bolted on. Copying the debugger's theme
     * choice along with its window machinery was a mistake.
     *
     * <p>So: whatever the editor's {@code AppearanceSettings} says, and {@code ore} — this project
     * ships its own {@code assets/entitystudio/lss/ore.lss} — when no editor is open to ask.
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
        this.root = root;
        root.layout(l -> l.flexDirection(FlexDirection.COLUMN));

        root.addChild(buildTitleBar());
        // ⚠️ THE line that makes the window movable. An undecorated window has no platform title
        // bar, so without this there is no drag gesture at all — see the class note.
        setDragArea(titleBar);

        root.addChild(buildPanes());

        // F3 in here would otherwise open LDLib2's UI debugger on this window, which is a debugger
        // debugging a debugger and never what anybody meant.
        getModularUI().setAllowDebugMode(false);
        // ⚠️ Follow the editor's UI if there is one, so a live theme change reaches this window too —
        // the stylesheet handed to UI.of is only the starting point.
        ESEditor editor = ESEditor.current();
        if (editor != null && editor.getModularUI() != null) {
            setStyleSource(editor.getModularUI());
        }

        // ⚠️ On TICK and not on a frame: the reading only changes five times a second (the server
        // pushes on a slow tick), so rebuilding elements per frame would be twelve times the work
        // for no new information.
        root.addEventListener(UIEvents.TICK, e -> update());
        // ⚠️⚠️ And once now, before any tick. A window whose panes are empty until the first tick is
        // a window that flashes empty every time it opens — and {@code setTickWhileRending} means
        // the tick rides the frame, so a window that is not being presented (a headless run, a
        // minimised window) would stay empty for ever.
        update();
    }

    /**
     * The title bar: a name, the pin, maximise and close.
     *
     * <p>⚠️ Buttons inside the drag area keep working — {@link #isDragBlocker} recognises them — so
     * the whole row can be the drag handle without the controls becoming undraggable decoration.
     */
    private UIElement buildTitleBar() {
        Label name = new Label();
        name.setValue(Component.literal(TITLE));
        name.layout(l -> l.paddingHorizontal(4));

        UIElement spacer = new UIElement();
        spacer.layout(l -> l.flex(1));

        followToggle = (Toggle) new Toggle()
                .setText("")
                .setOn(true, false)
                .setOnToggleChanged(on -> {
                    followCrosshair = on;
                    if (on) {
                        selected = 0;
                    }
                    built = false;
                    update();
                })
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
        // ⚠️ Hidden, not disabled, where the platform will not honour it — a control that cannot do
        // anything is worse than no control.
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

    /**
     * The panes, as a {@link SplittableWindow} — the same thing every document editor here uses: the
     * body list, then the left-hand categories, then the right-hand ones.
     *
     * <p>⚠️ A hand-rolled row of elements is what the first version had, and it is not the same
     * thing: the split cannot be dragged, the panes have no tabs, and it looks nothing like the
     * editor a moment ago.
     */
    private UIElement buildPanes() {
        SplittableWindow windows = new SplittableWindow().setImmortal(true);
        windows.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        // nothing from anywhere else may be docked in here, and these may not leave
        windows.setViewFilter(panes::contains);
        var columns = windows
                .splitStyle(style -> style.percentage(22).minPercentage(10).maxPercentage(60))
                .splitNew(YogaEdge.LEFT);

        ScrollerView bodies = new ScrollerView();
        bodies.layout(l -> l.widthPercent(100).heightPercent(100));
        bodyRows.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN));
        bodies.addScrollViewChild(bodyRows);
        dock(columns.getFirst().setImmortal(true), pane("es.debugger.bodies", Icons.FILE, bodies));

        List<DebugCategory<?>> left = DebugCategories.on(DebugCategory.Side.LEFT);
        List<DebugCategory<?>> right = DebugCategories.on(DebugCategory.Side.RIGHT);
        SplittableWindow leftPanes = columns.getSecond().setImmortal(true);
        SplittableWindow rightPanes = leftPanes;
        if (!left.isEmpty() && !right.isEmpty()) {
            var sides = leftPanes
                    .splitStyle(style -> style.percentage(50).minPercentage(15).maxPercentage(85))
                    .splitNew(YogaEdge.LEFT);
            leftPanes = sides.getFirst().setImmortal(true);
            rightPanes = sides.getSecond().setImmortal(true);
        }
        for (DebugCategory<?> category : left) {
            dock(leftPanes, categoryPane(category));
        }
        for (DebugCategory<?> category : right) {
            dock(rightPanes, categoryPane(category));
        }
        return windows;
    }

    private View categoryPane(DebugCategory<?> category) {
        ScrollerView scroller = new ScrollerView();
        scroller.layout(l -> l.widthPercent(100).heightPercent(100));
        UIElement rows = new UIElement();
        rows.layout(l -> l.flexDirection(FlexDirection.COLUMN));
        scroller.addScrollViewChild(rows);
        categoryRows.put(category, rows);
        return pane(category.titleKey(), Icons.INFORMATION, scroller);
    }

    private static View pane(String name, com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture icon,
                             UIElement content) {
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

    // ---------------------------------------------------------------------------- window bookkeeping

    /** Pins the window, and remembers the choice for the next one opened. */
    @Override
    public void setAlwaysOnTop(boolean onTop) {
        lastPlacement = new Placement(lastPlacement.x(), lastPlacement.y(),
                lastPlacement.width(), lastPlacement.height(), onTop);
        super.setAlwaysOnTop(onTop);
    }

    /**
     * ⚠️ Remembered on the way out, and from {@link #restoredBounds()} rather than the live window:
     * closing a maximised one should reopen where it was before it was maximised, not full screen.
     */
    @Override
    public void onDestroyed() {
        var bounds = restoredBounds();
        if (bounds != null) {
            lastPlacement = new Placement(bounds.x(), bounds.y(),
                    Math.max(MIN_WIDTH, bounds.width()), Math.max(MIN_HEIGHT, bounds.height()),
                    lastPlacement.alwaysOnTop());
        }
        super.onDestroyed();
    }

    // ------------------------------------------------------------------------------------- update

    private void update() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        rebuildBodiesIfChanged(candidates(minecraft));

        int watching = watching(minecraft);
        if (watching != 0) {
            // ⚠️ Re-declared every tick. A window that stopped saying so is a window that has closed
            // or gone away, and the subscription expiring on its own is what makes that need no
            // bookkeeping — see DebugReceiver.
            DebugReceiver.want(watching);
        }
        DebugReading reading = watching == 0 ? null : DebugReceiver.latest(watching);
        // ⚠️⚠️ `built` is not belt and braces. Without it the first update does nothing whenever the
        // first reading has not arrived — `null != null` is false — so the panes stay empty until
        // one does, and if the body is never read at all they stay empty for ever.
        //
        // ⚠️ And the watched id, not just the reading: switching between two bodies neither of which
        // has a reading yet is a real change and compares equal on the reading alone.
        if (!built || reading != shown || watching != builtFor) {
            built = true;
            shown = reading;
            builtFor = watching;
            rebuildCategories(minecraft, watching, reading);
        }
    }

    /** Which body this window is showing: the crosshair's, or the one that was clicked. */
    private int watching(Minecraft minecraft) {
        if (!followCrosshair) {
            return selected;
        }
        Entity looked = DebugOverlay.lookedAt(minecraft);
        if (looked != null) {
            return looked.getId();
        }
        return minecraft.player == null ? 0 : minecraft.player.getId();
    }

    /**
     * What to offer in the list: the player, and every body with a prefab on it.
     *
     * <p>⚠️ Not every entity in the level. A debugger listing four hundred bats is a debugger nobody
     * scrolls; what has gameplay state is what has an EntityStudio runtime, and the client knows
     * that much without asking the server — it is which entities exist that replicates, not what is
     * on them.
     */
    private static List<Entity> candidates(Minecraft minecraft) {
        List<Entity> found = new ArrayList<>();
        if (minecraft.player != null) {
            found.add(minecraft.player);
        }
        for (var runtime : ESLevelRuntime.tracked(minecraft.level)) {
            Entity entity = runtime.entity();
            if (entity != null && entity.isAlive() && !found.contains(entity)) {
                found.add(entity);
            }
        }
        return found;
    }

    private void rebuildBodiesIfChanged(List<Entity> candidates) {
        List<Integer> ids = new ArrayList<>(candidates.size());
        candidates.forEach(entity -> ids.add(entity.getId()));
        if (ids.equals(listedIds)) {
            return;
        }
        listedIds = ids;
        bodyRows.clearAllChildren();
        for (Entity entity : candidates) {
            int id = entity.getId();
            Button row = (Button) new Button()
                    .setText(entity.getName().getString())
                    .setOnClick(e -> select(id))
                    .layout(l -> l.widthPercent(100).height(ROW_HEIGHT + 2));
            bodyRows.addChild(row);
        }
    }

    /** Every category's pane, from one reading — so the panes side by side show one moment. */
    private void rebuildCategories(Minecraft minecraft, int watching, @Nullable DebugReading reading) {
        Entity entity = watching == 0 || minecraft.level == null
                ? null : minecraft.level.getEntity(watching);
        for (Map.Entry<DebugCategory<?>, UIElement> pane : categoryRows.entrySet()) {
            UIElement rows = pane.getValue();
            rows.clearAllChildren();
            if (entity == null) {
                addLine(rows, new DebugLine("nothing selected", DebugLine.DIM));
                continue;
            }
            List<DebugLine> lines = new ArrayList<>();
            lines.add(new DebugLine(entity.getName().getString(), DebugLine.HEADING));
            if (reading == null) {
                lines.add(new DebugLine("  waiting for the server's reading…", DebugLine.DIM));
            } else {
                DebugCategories.describe(pane.getKey(), reading, entity, lines);
            }
            for (DebugLine line : lines) {
                addLine(rows, line);
            }
        }
    }

    private static void addLine(UIElement rows, DebugLine line) {
        Label label = new Label();
        label.setValue(Component.literal(line.text()));
        label.textStyle(style -> style.textColor(line.colour()));
        label.layout(l -> l.height(ROW_HEIGHT));
        rows.addChild(label);
    }

    /**
     * Points the window at one body — what clicking its row does.
     *
     * <p>⚠️ Redrawn <b>now</b> rather than on the next tick: a click that changed nothing visible
     * until a frame later reads as a click that did not land.
     */
    private void select(int entityId) {
        followCrosshair = false;
        selected = entityId;
        built = false;
        if (followToggle != null) {
            followToggle.setOn(false, false);
        }
        update();
    }

    // --------------------------------------------------------------------------------- for a test

    /**
     * Pumps one update by hand.
     *
     * <p>⚠️ Needed because {@link ModularUIWindow} ticks its UI <b>while rendering</b>, and a
     * headless run never presents a second window — so in the test rig nothing would ever refresh
     * this one. A property of the rig, not of the feature.
     */
    public void refreshForTests() {
        update();
    }

    /** The text of one category's pane, joined — so a scenario can assert what it says. */
    public String categoryTextForTests(DebugCategory<?> category) {
        UIElement rows = categoryRows.get(category);
        if (rows == null) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (UIElement child : rows.getChildren()) {
            if (child instanceof Label label && label.getValue() != null) {
                text.append(label.getValue().getString()).append('\n');
            }
        }
        return text.toString();
    }

    /** How many bodies the list is offering. */
    public int bodyCountForTests() {
        return bodyRows.getChildren().size();
    }

    /**
     * What the title bar is made of, as a string a scenario can assert on.
     *
     * <p>⚠️ Named rather than counted. The first version of this window had <b>no title bar at
     * all</b> and so could not be moved; a test that counted children would have been satisfied by
     * any four elements. What matters is that the pin, the maximise and the close are there, and
     * that the bar itself is attached — {@link #setDragArea} is what it is for.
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

    /** The panes: the body list and one per category. */
    public int paneCountForTests() {
        return panes.size();
    }

    /** Points the window at one body, as clicking its row does. */
    public void selectForTests(int entityId) {
        select(entityId);
    }
}
