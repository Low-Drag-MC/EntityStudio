package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.view.TreeSearch;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The debugger itself (the Hierarchy of what can be debugged, and a tab per component opened from it) wherever it is
 * docked: a window of its own ({@link DebuggerWindow}), or the editor's Runtime pane while it simulates (doc 63
 * §11.8). The host says where the first tab goes, what docking one there means, and whether it is on screen.
 *
 * <p>A tab per component the author opened by double-clicking its row in the Hierarchy, as Unreal's debug-object
 * picker and Unity's Inspector are both driven by a choice and not by what is around. Tabs of several bodies stand
 * side by side (two zombies' blueprints at once); double-clicking one already open brings it forward; its × closes it.
 *
 * <p>A tab closes itself when its component is gone (the body killed or unloaded, the mount taken off, the component
 * removed), checked every tick ({@link ComponentTab#check}). A body replaced under the same id (the player
 * respawning, changing dimension) is followed rather than lost.
 *
 * <p>Only the tabs showing are updated and subscribed: a tab behind another costs nothing, on this side or the
 * server's; and with none of these alive, nothing of this runs at all.
 *
 * <p>Read-only throughout: see {@link ComponentDebugger}.
 */
public final class DebugPanels {

    /** Where the debugger is docked. */
    public interface Host {

        /** Where a tab goes when none is open. */
        @Nullable
        ViewContainer containerForFirstTab();

        /** A tab has just been docked. */
        default void docked(View tab) {}

        /** Whether it is drawn at all: the tabs of one that is not are told they are out of sight. */
        boolean onScreen();

        default DebugHierarchyNode.Listing listing() {
            return DebugHierarchyNode.Listing.DEBUGGABLE;
        }

        /** By a click or by {@link #select}, not by {@link #reselect}; null for none. */
        default void selected(@Nullable DebugHierarchyNode row) {}

        /** A row right-clicked: whether a menu was opened for it. */
        default boolean openMenu(DebugHierarchyNode row, UIEvent event) {
            return false;
        }

        /** Something dragged in and let go of on a row, or on no row; whether it was taken. */
        default boolean dropped(@Nullable DebugHierarchyNode row, UIEvent event) {
            return false;
        }

        /** A body's row double-clicked: whether a camera was put on the body. */
        default boolean frame(DebugHierarchyNode row) {
            return false;
        }
    }

    /**
     * Every one alive. Kept here rather than found when asked: it is asked every client tick
     * ({@link #quietTheUnseen}), and with none alive that has to cost nothing. Weakly: nothing says when an editor is
     * finished with its own, and held here it would hold the editor for good.
     */
    private static final Set<DebugPanels> LIVE = Collections.newSetFromMap(new WeakHashMap<>());

    private static final long RELABEL_NANOS = 250_000_000L;
    /** Whether any updated since the last client tick — see {@link #quietTheUnseen}. */
    private static boolean anyUpdated;

    private final Host host;
    private final TreeList<DebugHierarchyNode> hierarchy;
    private final ScrollerView hierarchyContent = new ScrollerView();
    /** The open tabs, by the component each is of, in the order they were opened. */
    private final Map<ComponentAddress, ComponentTab> tabs = new LinkedHashMap<>();
    /** Whether the World row has been opened once — see {@link #keepWorldOpen}. */
    private boolean worldOpened;
    /** Rows unfolded, each with whether it was drawn at the last look — see {@link #keepUnfolded}. */
    private final Map<DebugHierarchyNode, Boolean> unfolded = new HashMap<>();
    /** When the rows were last relabelled — see {@link #relabelRows}. */
    private long lastRelabel;
    /** A body's row being unfolded down to its components, until it is — see {@link #keepRevealing}. */
    @Nullable
    private DebugHierarchyNode revealing;

    private boolean revealNotifies = true;
    private long revealingSince;
    private boolean revealSelected;

    private static final long WEARS_WAIT_MILLIS = 1000;

    /** What the rows are filtered by, as typed; empty for none — see {@link #applyFilter}. */
    private String filter = "";
    /** {@link #filter} read as a search. */
    private TreeSearch query = TreeSearch.of("");
    /** Whether a row may be hidden by the filter now, so clearing it has rows to show again. */
    private boolean filtering;
    /** The rows the filter keeps, as last worked out. */
    private Set<DebugHierarchyNode> kept = Set.of();

    private int keptTicks;
    /** How many ticks the rows kept stand before they are worked out again, for bodies and trees that come and go. */
    private static final int KEPT_PERIOD = 10;

    public DebugPanels(Host host) {
        this.host = host;
        this.hierarchy = new TreeList<>(DebugHierarchyNode.root(host.listing()));
        // the root is a row of its own ("World"), expanded, rather than flattened away: TreeList re-diffs the
        // children of expanded rows every tick, and a flattened root is never one, so its children were read once
        // when the window opened and a body spawned afterwards never appeared
        hierarchy.setFlattenRoot(false);
        hierarchy.setNodeUISupplier(TreeList.iconTextTemplate(DebugPanels::iconOf, DebugPanels::labelOf));
        hierarchy.setClickToExpand(false);
        // a body's row frames the body where the host can, as Unity's Hierarchy does, folding left to the arrow;
        // other rows keep the tree's own double-click: fold or unfold
        hierarchy.setDoubleClickToExpand(false);
        hierarchy.setOnDoubleClickNode(node -> {
            if (node.kind() == DebugHierarchyNode.Kind.ENTITY && host.frame(node)) {
                return;
            }
            if (node.isBranch()) {
                hierarchy.toggleNodeExpanded(node);
            }
            ESComponent component = node.kind() == DebugHierarchyNode.Kind.COMPONENT ? node.resolveComponent() : null;
            if (component != null && ComponentDebuggers.has(component)) {
                open(node);
            }
        });
        hierarchy.setOnSelectedChanged(
                rows -> host.selected(rows.isEmpty() ? null : rows.iterator().next()));
        // and expanded by keepWorldOpen, on the first update that finds anything in it
        hierarchy.reloadList();
        hierarchyContent.layout(l -> l.widthPercent(100).heightPercent(100));
        hierarchyContent.addScrollViewChild(hierarchy);
        // capture phase: before the tree's own row handling
        hierarchyContent.addEventListener(
                UIEvents.MOUSE_DOWN,
                event -> {
                    DebugHierarchyNode row = event.button == 1 ? rowOf(event.target) : null;
                    if (row != null && host.openMenu(row, event)) {
                        event.stopPropagation();
                    }
                },
                true);
        hierarchyContent.addEventListener(UIEvents.DRAG_PERFORM, event -> {
            if (host.dropped(rowOf(event.target), event)) {
                event.stopPropagation();
            }
        });
        LIVE.add(this);
    }

    /**
     * The row an element clicked is in. Not the tree's hovered row: that changes only as the pointer moves, and rows
     * shift under a still one (a body arriving rebuilds them all, the search hides some), so a right-click there
     * named the body the row used to be.
     */
    @Nullable
    private DebugHierarchyNode rowOf(@Nullable UIElement clicked) {
        var rows = hierarchy.getNodeUIs().inverse();
        for (UIElement at = clicked; at != null && at != hierarchy; at = at.getParent()) {
            DebugHierarchyNode row = rows.get(at);
            if (row != null) {
                return row;
            }
        }
        return null;
    }

    /** The Hierarchy, in its scroller — for the host to put in a pane. */
    public UIElement hierarchyContent() {
        return hierarchyContent;
    }

    /** The body whose row, or a row under it, is selected in the Hierarchy; null for none, or the World row. */
    @Nullable
    public Entity selectedEntity() {
        for (DebugHierarchyNode node : hierarchy.getSelected()) {
            Entity entity = node.resolveEntity();
            if (entity != null) {
                return entity;
            }
        }
        return null;
    }

    /**
     * Selects a body's row, unfolded down to its components — what picking it does. Null, or a body the Hierarchy does
     * not list, deselects.
     */
    public void select(@Nullable Entity entity) {
        select(entity == null ? null : hierarchy.getRoot().entity(entity.getId()));
    }

    /** Every row above it unfolded, and a body's own row down to what is on it. */
    public void select(@Nullable DebugHierarchyNode row) {
        select(row, true);
    }

    /**
     * Without telling the host: for a row it already shows, lost for a tick while its tree was built again.
     */
    public void reselect(DebugHierarchyNode row) {
        select(row, false);
    }

    private void select(@Nullable DebugHierarchyNode row, boolean notify) {
        revealing = row;
        revealNotifies = notify;
        revealingSince = System.currentTimeMillis();
        revealSelected = false;
        if (revealing == null) {
            hierarchy.setSelected(List.of(), notify);
        } else {
            keepRevealing();
        }
    }

    /** Whether {@code row} is still being unfolded to and selected: a selection lost meanwhile is not the user's. */
    public boolean reveals(DebugHierarchyNode row) {
        return row.equals(revealing);
    }

    @Nullable
    public DebugHierarchyNode selectedRow() {
        var selected = hierarchy.getSelected();
        return selected.isEmpty() ? null : selected.iterator().next();
    }

    /**
     * Over as many ticks as it takes: a row's children are drawn only once it is unfolded, so a body's row is not
     * there to unfold until the World has been.
     */
    private void keepRevealing() {
        DebugHierarchyNode row = revealing;
        if (row == null) {
            return;
        }
        Entity entity = row.resolveEntity();
        if (entity == null || !entity.isAlive() || !DebugHierarchyNode.lists(entity, row.listing())) {
            // a row there will never be
            revealing = null;
            hierarchy.setSelected(List.of(), revealNotifies);
            return;
        }
        List<DebugHierarchyNode> above = new ArrayList<>();
        for (DebugHierarchyNode at = row.getParent(); at != null; at = at.getParent()) {
            above.addFirst(at);
        }
        for (DebugHierarchyNode at : above) {
            if (at.kind() != DebugHierarchyNode.Kind.ROOT
                    && !hierarchy.getNodeUIs().containsKey(at)) {
                return;
            }
            hierarchy.expandNode(at);
        }
        if (!hierarchy.getNodeUIs().containsKey(row)) {
            return;
        }
        boolean body = row.kind() == DebugHierarchyNode.Kind.ENTITY;
        if (body) {
            hierarchy.expandAllNodesIf(row, DebugPanels::unfoldedOnReveal);
        }
        boolean selectedAlone =
                hierarchy.isNodeSelected(row) && hierarchy.getSelected().size() == 1;
        if (revealSelected && !selectedAlone) {
            // selected once, and something else picked since: theirs, not taken back
            revealing = null;
            return;
        }
        if (!selectedAlone) {
            hierarchy.setSelected(List.of(row), revealNotifies);
        }
        revealSelected = true;
        if (!body || allUnfolded(row)) {
            // a studio body arrives before what it wears does: wearing nothing yet, it is waited for a moment, or
            // its rows come under it folded
            if (body
                    && entity instanceof StudioBodied
                    && row.isLeaf()
                    && System.currentTimeMillis() - revealingSince < WEARS_WAIT_MILLIS) {
                return;
            }
            revealing = null;
        }
    }

    /** Listing everything, only down to the mounts' roots: a skeleton is not unfolded bone by bone. */
    private static boolean unfoldedOnReveal(DebugHierarchyNode node) {
        if (node.listing() == DebugHierarchyNode.Listing.DEBUGGABLE) {
            return true;
        }
        return node.kind() != DebugHierarchyNode.Kind.OBJECT
                || node.getParent() != null && node.getParent().kind() == DebugHierarchyNode.Kind.MOUNT;
    }

    private boolean allUnfolded(DebugHierarchyNode row) {
        if (row.isLeaf() || !unfoldedOnReveal(row)) {
            return true;
        }
        if (!hierarchy.isNodeExpanded(row) || !hierarchy.getNodeUIs().containsKey(row)) {
            return false;
        }
        for (DebugHierarchyNode child : row.getChildren()) {
            if (!allUnfolded(child)) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------------------------ the rows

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
        if (node.kind() == DebugHierarchyNode.Kind.OBJECT) {
            ESObject object = node.resolveObject();
            return object == null
                    ? null
                    : Component.literal(DebugNames.object(object)).append(DebugNames.attachment(object));
        }
        String text =
                switch (node.kind()) {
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
    public void open(DebugHierarchyNode row) {
        ESComponent component = row.resolveComponent();
        DebugContext<ESComponent> context = component == null ? null : DebugContext.of(component);
        if (context == null) {
            return;
        }
        ComponentTab tab = tabs.get(context.address());
        if (tab == null) {
            ViewContainer container = containerForNewTab();
            if (container == null) {
                return;
            }
            ComponentAddress address = context.address();
            ComponentTab opened = new ComponentTab(context, () -> forget(address));
            tab = opened;
            tabs.put(address, opened);
            container.addView(opened);
            host.docked(opened);
            retitleTabs();
        }
        if (tab.getViewContainer() != null) {
            tab.getViewContainer().selectView(tab);
        }
        bringIntoSight(tab);
        update();
    }

    /**
     * Opens the pane a tab is in if it is folded away or hidden behind another pane maximised: a double-click that
     * opened a tab nobody could see, and so was not updated, looked like one that did nothing.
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

    /** A tab closed — by its ×, or because its component is gone: let go of everything it holds. */
    private void forget(ComponentAddress address) {
        ComponentTab tab = tabs.remove(address);
        if (tab != null) {
            tab.dispose();
        }
        retitleTabs();
    }

    /** Next to the tabs already open, wherever the author has put them; else where the host says. */
    @Nullable
    private ViewContainer containerForNewTab() {
        for (ComponentTab tab : tabs.values()) {
            if (tab.getViewContainer() != null) {
                return tab.getViewContainer();
            }
        }
        return host.containerForFirstTab();
    }

    public boolean hasTabs() {
        return !tabs.isEmpty();
    }

    /**
     * Where one of its tabs goes back to from a window of its own: beside the open tabs still in {@code dock}, else
     * where the first tab goes if that is in {@code dock} too. Null for a view that is not one of its tabs, or with
     * nowhere in {@code dock} for it: the first tab's place may be in a floating window — the very one closing.
     */
    @Nullable
    public ViewContainer homeOf(View view, SplittableWindow dock) {
        if (!tabs.containsValue(view)) {
            return null;
        }
        List<View> docked = dock.getAllViews();
        for (ComponentTab tab : tabs.values()) {
            if (tab != view && docked.contains(tab)) {
                return tab.getViewContainer();
            }
        }
        ViewContainer first = host.containerForFirstTab();
        SplittableWindow pane = first == null ? null : first.getWindow();
        return pane != null && isWithin(pane, dock) ? first : null;
    }

    /** Closes every tab, as their × do. */
    public void closeTabs() {
        List.copyOf(tabs.values()).forEach(ComponentTab::close);
        // one in no pane has no × to run
        tabs.values().forEach(ComponentTab::dispose);
        tabs.clear();
    }

    /**
     * Closes every tab whose component is gone, and follows the ones whose body was replaced under the same id. Run
     * before anything is shown or updated, so a section is never asked about a component that is not there.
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
     * Names each tab by its component and, when another open tab would say the same, by as little of where it sits
     * as tells them apart: the body when they are on different ones, the mount when on one body, the object within
     * one mount. With a dozen tabs the whole path on every one did not fit the bar; the header of the tab in front
     * still says all of it. Two that still say the same (one object carrying two, or two objects of one name) are
     * numbered.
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
            boolean bodiesDiffer =
                    same.stream().map(DebugPanels::bodyKey).distinct().count() > 1;
            List<String> titles = new ArrayList<>(same.size());
            Map<String, Integer> clashes = new HashMap<>();
            for (ComponentTab tab : same) {
                StringBuilder title = new StringBuilder(group.getKey());
                if (bodiesDiffer) {
                    Entity body = tab.entity();
                    title.append(" · ")
                            .append(DebugNames.entity(body))
                            .append(" #")
                            .append(body.getId());
                }
                if (count.get(bodyKey(tab)) > 1 && count.get(mountKey(tab)) < count.get(bodyKey(tab))) {
                    title.append(" · ").append(tab.address().mountId());
                }
                // the name the tab kept, not looked up: while its mount is being built again there is nothing to look
                // it up on, and two tabs that differed only by it came to say the same
                if (count.get(mountKey(tab)) > 1 && count.get(objectKey(tab)) < count.get(mountKey(tab))) {
                    title.append(" · ").append(tab.objectName());
                }
                titles.add(title.toString());
                clashes.merge(title.toString(), 1, Integer::sum);
            }
            Map<String, Integer> numbered = new HashMap<>();
            for (int i = 0; i < same.size(); i++) {
                String title = titles.get(i);
                same.get(i)
                        .setTitle(
                                clashes.get(title) > 1 ? title + " #" + numbered.merge(title, 1, Integer::sum) : title);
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

    // ---------------------------------------------------------------------------------- lifetime

    /**
     * Every tab let go of (each on its own, so one that fails cannot keep the rest holding on) and, with none alive
     * any more, the Hierarchy's memo.
     */
    public void dispose() {
        for (ComponentTab tab : tabs.values()) {
            tab.dispose();
        }
        tabs.clear();
        LIVE.remove(this);
        if (LIVE.isEmpty()) {
            DebugHierarchyNode.forgetAll();
        }
    }

    /**
     * Once a tick, from outside every host: one not drawn tells its tabs they are out of sight, and closes the ones
     * whose component is gone; and with none updated since the last, nobody is looking at a Hierarchy and its memo
     * goes (the editor always has one, hidden behind its own Hierarchy most of the time).
     *
     * <p>From outside because a host not drawn (a minimised window, an editor put away) does not run the tick
     * {@link #update} rides: an animation blueprint's tab went on recording for as long as its window sat in the
     * taskbar, and a body that left while it was there stayed reachable from its tab.
     *
     * <p>Next to nothing with none in use: this is on every client tick of every game.
     */
    static void quietTheUnseen() {
        if (!anyUpdated) {
            DebugHierarchyNode.forgetAll();
        }
        anyUpdated = false;
        if (LIVE.isEmpty()) {
            return;
        }
        for (DebugPanels panels : List.copyOf(LIVE)) {
            if (!panels.host.onScreen()) {
                panels.goQuiet();
            }
        }
    }

    /** Every tab closed — leaving a world, whose bodies they hold. */
    static void closeEveryTab() {
        for (DebugPanels panels : List.copyOf(LIVE)) {
            panels.closeTabs();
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

    // ------------------------------------------------------------------------------------- update

    /** A tick's worth, from the host's: tabs gone closed, the ones showing brought up to date, the rows kept. */
    public void update() {
        anyUpdated = true;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        // joined before anything is read. The host's own tick is after the frame's join, but this is also called by
        // hand (a scenario, a click handled mid-frame), and a section reading a state machine while a worker
        // advances it reads a torn crossfade
        ESAnimParallel.await();
        closeTheGone();
        for (ComponentTab tab : tabs.values()) {
            boolean showing = tab.isShowing();
            tab.setShowing(showing);
            if (showing) {
                tab.update();
            }
        }
        keepWorldOpen();
        keepUnfolded();
        keepRevealing();
        relabelRows();
        applyFilter();
    }

    /**
     * Shows only the rows {@code text} finds ({@link TreeSearch}) — with everything under them and the rows above them —
     * and unfolds the way to each; "" shows all. As the Hierarchy's search does.
     */
    public void setFilter(String text) {
        filter = text.trim();
        query = TreeSearch.of(filter);
        kept = Set.of();
        keptTicks = KEPT_PERIOD;
        applyFilter();
    }

    public String filter() {
        return filter;
    }

    /**
     * Hides the rows the filter leaves out. Hidden, not taken out of the tree: a row taken out loses its selection and
     * whether it was unfolded, and typing a letter would empty the Inspector. Every tick, as rows are built afresh
     * whenever a body comes or goes; which rows are kept is worked out less often ({@link #KEPT_PERIOD}), as it walks
     * every tree to its leaves, folded or not.
     */
    private void applyFilter() {
        if (query.isEmpty() && !filtering) {
            return;
        }
        filtering = !query.isEmpty();
        DebugHierarchyNode root = hierarchy.getRoot();
        if (filtering && root != null && ++keptTicks >= KEPT_PERIOD) {
            boolean fresh = kept.isEmpty();
            keptTicks = 0;
            var result = query.run(root, DebugHierarchyNode::getChildren, DebugPanels::searchText);
            kept = result.kept();
            if (fresh) {
                // once for new text, not on every refresh: a row folded while searching stays folded
                result.found().forEach(hierarchy::expandNodeAlongPath);
            }
        }
        for (var row : hierarchy.getNodeUIs().entrySet()) {
            DebugHierarchyNode node = row.getKey();
            boolean show = !filtering || node.kind() == DebugHierarchyNode.Kind.ROOT || kept.contains(node);
            // set every time, not when isDisplayed differs: that answers from the last layout, and a filter typed
            // and cleared within one left its rows hidden. Setting a style to what it is costs nothing
            row.getValue().setDisplay(show);
        }
    }

    /**
     * What a row says to the search, as drawn — except a mount's, which says only its prefab's name: the mount point's
     * is one nearly every body shares. Null for the World and for what cannot be found this moment.
     */
    @Nullable
    private static String searchText(DebugHierarchyNode node) {
        return switch (node.kind()) {
            case ROOT -> null;
            case ENTITY -> {
                Entity entity = node.resolveEntity();
                yield (entity == null ? "" : DebugNames.entity(entity)) + "  #" + node.entityId();
            }
            case MOUNT -> {
                PrefabInstance tree = node.resolveMount();
                ResourceLocation prefab = tree == null ? null : tree.prefabRef();
                yield prefab == null ? null : PrefabLoader.displayName(prefab);
            }
            case OBJECT -> {
                ESObject object = node.resolveObject();
                yield object == null ? null : DebugNames.object(object);
            }
            case COMPONENT -> {
                ESComponent component = node.resolveComponent();
                yield component == null ? null : DebugNames.component(component);
            }
        };
    }

    /**
     * Unfolds again a row that went away and came back, which the tree list forgets: a row dropped from the model is
     * dropped with whether it was unfolded. And rows go away for a moment often: saving a prefab in the editor drops
     * every tree until the next tick, a respawned player has no mounts until they arrive, and every save folded the
     * Hierarchy shut, which is the only way to open a tab.
     *
     * <p>A row the author folds is let be: it was drawn and unfolded at the last look, and is drawn and folded now.
     * One that comes back folded was not drawn at the last look. Rows of a body that is gone are forgotten. As in
     * Unity's Hierarchy, a row folded with its parent comes back unfolded when the parent is unfolded again (the tree
     * list drops the children of a folded row with whether they were unfolded, the same as rows that went away).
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
     * Unfolds a row that came back, and the rows under it that were unfolded, now, not one level a tick as meeting
     * them in the map's order would. One that came back with nothing under it yet is tried again next time.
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
            if (Boolean.FALSE.equals(unfolded.get(child))
                    && hierarchy.getNodeUIs().containsKey(child)) {
                unfoldAgain(child);
            }
        }
    }

    /**
     * Opens the World row the first time it has anything under it. Not only when the window opens: a window opened
     * with no body in reach has a World with no children, which cannot be expanded, and a row never expanded is never
     * re-read, so the bodies that came afterwards never appeared. Once: a World the author folds stays folded.
     */
    private void keepWorldOpen() {
        DebugHierarchyNode root = hierarchy.getRoot();
        if (!worldOpened && root != null && !root.isLeaf()) {
            hierarchy.expandNode(root);
            worldOpened = hierarchy.isNodeExpanded(root);
        }
    }

    /**
     * Rewrites what the drawn rows and the tabs say, a few times a second. A row's text is set when the row is made,
     * and a row is remade only when its parent's children change, so a body given a name, a mount repointed at
     * another prefab, or a body whose prefab arrived after its row went on showing what they said first. A tab naming
     * its body is the same.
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
     * The text in a drawn row. Searched for, not taken from a fixed place: what the Hierarchy holds per node is its
     * own row (the fold arrow, then the {@link TreeList#iconTextTemplate} row with the text inside), and looking one
     * level down found nothing and relabelled nothing.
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

    /** Rewrites the rows and the tab titles now, rather than at the next quarter second. */
    public void relabelForTests() {
        lastRelabel = 0;
        relabelRows();
    }

    /** One line per open tab: its title, as the tab bar shows it. */
    public List<String> tabsForTests() {
        List<String> names = new ArrayList<>();
        for (ComponentTab tab : tabs.values()) {
            // the title the tab carries, not one made up here: composing its own "component — path" passed while two
            // tabs on screen both said only "Ability System"
            names.add(tab.getViewNameComponent().getString());
        }
        return names;
    }

    /** Whether a tab of this component is open. */
    public boolean isOpenForTests(ComponentAddress address) {
        return tabs.containsKey(address);
    }

    /** The addresses of the open tabs, in the order they were opened. */
    public Set<ComponentAddress> openForTests() {
        return Set.copyOf(tabs.keySet());
    }

    /**
     * Opens a component's tab the way double-clicking its Hierarchy row does, without the unfolding and the
     * click — for a scenario that opens every component a body has, after one opened by a real double-click.
     */
    public void openForTests(ESComponent component) {
        DebugHierarchyNode row =
                DebugHierarchyNode.of(component, hierarchy.getRoot().listing());
        if (row != null) {
            open(row);
        }
    }

    /** The section titles of one component's tab, base class first. */
    public List<String> sectionTitlesForTests(ComponentAddress address) {
        ComponentTab tab = tabs.get(address);
        return tab == null ? List.of() : tab.sectionTitlesForTests();
    }

    /** The sections of one component's tab, base class first. */
    public List<DebugSection> sectionsForTests(ComponentAddress address) {
        ComponentTab tab = tabs.get(address);
        return tab == null ? List.of() : tab.sectionsForTests();
    }

    @Nullable
    public View tabForTests(ComponentAddress address) {
        return tabs.get(address);
    }

    /** The pane one component's tab is in, or null. */
    @Nullable
    public ViewContainer containerForTests(ComponentAddress address) {
        ComponentTab tab = tabs.get(address);
        return tab == null ? null : tab.getViewContainer();
    }

    /** Whether one component's tab is the one its pane is showing. */
    public boolean isShowingForTests(ComponentAddress address) {
        ComponentTab tab = tabs.get(address);
        return tab != null && tab.isShowing();
    }

    /** Why one component's tab is not showing, for a failing check to say; "" when it is. */
    public String notShowingBecauseForTests(ComponentAddress address) {
        ComponentTab tab = tabs.get(address);
        return tab == null ? "no such tab" : tab.notShowingBecauseForTests();
    }

    /**
     * Brings one component's tab forward, as clicking it does — a tab behind another is not updated, so a
     * scenario reading a tab shows it first.
     */
    public void showForTests(ComponentAddress address) {
        ComponentTab tab = tabs.get(address);
        if (tab != null && tab.getViewContainer() != null) {
            tab.getViewContainer().selectView(tab);
        }
    }

    /** One component's tab in its pane's tab bar — what a test right-clicks. */
    @Nullable
    public UIElement tabHeaderForTests(ComponentAddress address) {
        ComponentTab tab = tabs.get(address);
        ViewContainer container = tab == null ? null : tab.getViewContainer();
        return container == null
                ? null
                : container.tabView.getTabContents().inverse().get(tab);
    }

    /** One component's tab's × — what a test presses. */
    @Nullable
    public UIElement closeButtonForTests(ComponentAddress address) {
        UIElement header = tabHeaderForTests(address);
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

    /** What is wrong with how one component's tab lays its sections out — empty when nothing is. */
    public List<String> layoutProblemsForTests(ComponentAddress address) {
        ComponentTab tab = tabs.get(address);
        return tab == null ? List.of("no tab there") : tab.layoutProblemsForTests();
    }

    /** What one component's tab says — its header and every lines-section. */
    public String tabTextForTests(ComponentAddress address) {
        ComponentTab tab = tabs.get(address);
        return tab == null ? "" : tab.textForTests();
    }

    /** Which object one component's tab is — the same one before and after its body is replaced, or not. */
    public int tabIdentityForTests(ComponentAddress address) {
        ComponentTab tab = tabs.get(address);
        return tab == null ? 0 : System.identityHashCode(tab);
    }

    /** The Hierarchy, so a scenario can walk and click it. */
    public TreeList<DebugHierarchyNode> hierarchyForTests() {
        return hierarchy;
    }

    /** Whether a row is on screen in the Hierarchy — drawn, not merely in the model. */
    public boolean showsRowForTests(DebugHierarchyNode node) {
        return hierarchy.getNodeUIs().containsKey(node);
    }

    public boolean isUnfoldedForTests(DebugHierarchyNode node) {
        return hierarchy.isNodeExpanded(node);
    }

    /** A drawn row of the Hierarchy — what a test double-clicks; null when it is not drawn. */
    @Nullable
    public UIElement rowForTests(DebugHierarchyNode node) {
        return hierarchy.getNodeUIs().get(node);
    }
}
