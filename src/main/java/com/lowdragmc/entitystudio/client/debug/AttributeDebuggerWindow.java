package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.debug.AbilityDebugReceiver;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.lowdraglib2.client.window.OsWindowManager;
import com.lowdragmc.lowdraglib2.editor.settings.AppearanceSettings;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import com.lowdragmc.lowdraglib2.gui.ui.window.ModularUIWindow;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The attribute debugger, in a window of its own.</b>
 *
 * <pre>
 * ┌──────────────┬────────────────────────────────────┐
 * │ Bodies       │  You: Dev                          │
 * │  ▸ Dev       │  Attributes                        │
 * │    Pig       │    es:max_health 25 (base 20)      │
 * │    Pig       │        add_base 5 ← GasDemoBuff    │
 * │  [crosshair] │  Effects  [server only]            │
 * └──────────────┴────────────────────────────────────┘
 * </pre>
 *
 * <p>⚠️ <b>A second operating-system window</b> — {@link ModularUIWindow}, the same machinery
 * LDLib2's own UI debugger uses. It can be dragged to another monitor and pinned above the game,
 * which is the whole reason to have it rather than a panel: watching a number change <i>while
 * playing</i> is the use, and a panel over the game hides the thing making it change.
 *
 * <p>⚠️⚠️ <b>A second window is not guaranteed.</b> {@link OsWindowManager#isAvailable()} can say no
 * — a headless run, a platform that refuses. {@link #open()} returns false and the caller is
 * expected to say so; silently doing nothing would be indistinguishable from a broken command.
 *
 * <p>⚠️ Everything shown is the <b>server's</b> reading and is read-only; see
 * {@link AbilityDebugSnapshot} for why it cannot be otherwise, and {@link AbilityDebugLines} for
 * what the lines say — shared with the {@code F3 + E} overlay so the two cannot disagree.
 */
@OnlyIn(Dist.CLIENT)
public final class AttributeDebuggerWindow extends ModularUIWindow {

    private static final String TITLE = "Attribute Debugger";
    private static final int ROW_HEIGHT = 12;
    /** So a second window does not land exactly on the first. */
    private static final int CASCADE_STEP = 28;

    private final UIElement root;
    private final ScrollerView bodies = new ScrollerView();
    private final UIElement bodyRows = new UIElement();
    private final ScrollerView detail = new ScrollerView();
    private final UIElement detailRows = new UIElement();
    private final Button followButton = new Button();

    /** Which body is shown. {@code 0} means "whatever the crosshair is on". */
    private int selected;
    private boolean followCrosshair = true;
    /** What the body list was last built from, so it is only rebuilt when the answer changes. */
    private List<Integer> listedIds = List.of();
    /** The reading the detail pane was last built from — rebuilt only when a new one arrives. */
    @Nullable
    private AbilityDebugSnapshot shown;
    /** Whether the detail pane has ever been built — see {@link #update}. */
    private boolean built;
    /** Which body it was built for. */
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
        AttributeDebuggerWindow window = new AttributeDebuggerWindow();
        return window.open(Integer.MIN_VALUE + offset, Integer.MIN_VALUE + offset, 560, 420, false);
    }

    /** Every attribute debugger open right now, in the order they were opened. */
    public static List<AttributeDebuggerWindow> openDebuggers() {
        List<AttributeDebuggerWindow> windows = new ArrayList<>();
        for (ModularUIWindow window : ModularUIWindow.openWindows()) {
            if (window instanceof AttributeDebuggerWindow debugger) {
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
     * like the rest of the application reads as something bolted on. Copying the debugger's choice
     * along with its window machinery was the mistake.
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

    private AttributeDebuggerWindow() {
        this(new UIElement().layout(l -> l.widthPercent(100).heightPercent(100)));
    }

    private AttributeDebuggerWindow(UIElement root) {
        super(ModularUI.of(UI.of(root, StylesheetManager.INSTANCE.getStylesheet(theme()))), TITLE);
        this.root = root;
        root.layout(l -> l.flexDirection(FlexDirection.ROW));

        UIElement left = new UIElement();
        left.layout(l -> {
            l.width(170);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });
        Label bodiesHeading = new Label();
        bodiesHeading.setValue(Component.literal("Bodies"));
        bodiesHeading.layout(l -> l.height(ROW_HEIGHT));
        left.addChild(bodiesHeading);

        followButton.setText("● follow crosshair")
                .setOnClick(e -> {
                    followCrosshair = !followCrosshair;
                    if (followCrosshair) {
                        selected = 0;
                    }
                    refreshFollowButton();
                });
        followButton.layout(l -> l.height(14));
        left.addChild(followButton);
        refreshFollowButton();

        bodies.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        bodyRows.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN));
        bodies.addScrollViewChild(bodyRows);
        left.addChild(bodies);
        root.addChild(left);

        detail.layout(l -> {
            l.flex(1);
            l.heightPercent(100);
        });
        detailRows.layout(l -> l.flexDirection(FlexDirection.COLUMN));
        detail.addScrollViewChild(detailRows);
        root.addChild(detail);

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

    private void refreshFollowButton() {
        followButton.setText((followCrosshair ? "● " : "○ ") + "follow crosshair");
    }

    // ------------------------------------------------------------------------------------- update

    private void update() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        List<Entity> candidates = candidates(minecraft);
        rebuildBodiesIfChanged(candidates);

        int watching = watching(minecraft);
        if (watching != 0) {
            // ⚠️ Re-declared every tick. A window that stopped saying so is a window that has closed
            // or gone away, and the subscription expiring on its own is what makes that need no
            // bookkeeping — see AbilityDebugReceiver.
            AbilityDebugReceiver.want(watching);
        }
        AbilityDebugSnapshot reading = watching == 0 ? null : AbilityDebugReceiver.latest(watching);
        // ⚠️⚠️ `built` is not belt and braces. Without it the first update does nothing whenever the
        // first reading has not arrived — `null != null` is false — so the pane stays empty until
        // one does, and if the body has no ability system at all it stays empty for ever. The pane
        // has something to say in both of those cases and this is what lets it say it.
        //
        // ⚠️ And the watched id, not just the reading: switching between two bodies neither of which
        // has a reading yet is a real change and compares equal on the reading alone.
        if (!built || reading != shown || watching != builtFor) {
            built = true;
            shown = reading;
            builtFor = watching;
            rebuildDetail(minecraft, watching, reading);
        }
    }

    /** Which body this window is showing: the crosshair's, or the one that was clicked. */
    private int watching(Minecraft minecraft) {
        if (!followCrosshair) {
            return selected;
        }
        Entity looked = AttributeOverlay.lookedAt(minecraft);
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
            Button row = new Button();
            row.setText(entity.getName().getString())
                    .setOnClick(e -> selectForTests(id));
            row.layout(l -> l.widthPercent(100).height(ROW_HEIGHT + 2));
            bodyRows.addChild(row);
        }
    }

    private void rebuildDetail(Minecraft minecraft, int watching, @Nullable AbilityDebugSnapshot reading) {
        detailRows.clearAllChildren();
        Entity entity = watching == 0 || minecraft.level == null
                ? null : minecraft.level.getEntity(watching);
        if (entity == null) {
            Label none = new Label();
            none.setValue(Component.literal("nothing selected"));
            none.layout(l -> l.height(ROW_HEIGHT));
            detailRows.addChild(none);
            return;
        }
        for (AbilityDebugLines.Line line : AbilityDebugLines.describe("",
                reading, entity.getName().getString())) {
            Label label = new Label();
            label.setValue(Component.literal(line.text()));
            label.textStyle(style -> style.textColor(line.colour()));
            label.layout(l -> l.height(ROW_HEIGHT));
            detailRows.addChild(label);
        }
    }

    // --------------------------------------------------------------------------------- for a test

    /** Which body this window is showing right now. */
    public int watchedForTests() {
        return watching(Minecraft.getInstance());
    }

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

    /** How many lines the detail pane is drawing — what a scenario asserts instead of reading pixels. */
    public int detailLineCountForTests() {
        return detailRows.getChildren().size();
    }

    /** The text of the detail pane, joined — so a scenario can assert what it says. */
    public String detailTextForTests() {
        StringBuilder text = new StringBuilder();
        for (UIElement child : detailRows.getChildren()) {
            if (child instanceof Label label && label.getValue() != null) {
                text.append(label.getValue().getString()).append('\n');
            }
        }
        return text.toString();
    }

    /**
     * Points the window at one body — what clicking its row does, and what a scenario calls.
     *
     * <p>⚠️ Redrawn <b>now</b> rather than on the next tick: a click that changed nothing visible
     * until a frame later reads as a click that did not land.
     */
    public void selectForTests(int entityId) {
        followCrosshair = false;
        selected = entityId;
        built = false;
        refreshFollowButton();
        update();
    }
}
