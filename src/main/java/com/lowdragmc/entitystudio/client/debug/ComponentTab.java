package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.lowdraglib2.client.window.OsWindowManager;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.floating.FloatingViewWindow;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * One component's tab in the debugger window, opened from the Hierarchy: which body and where on it, whether the
 * server has answered, then every {@link ComponentDebugger} on its class chain, base class first, each under a
 * foldable title — the way Unity's Inspector shows a component whose editor extends another's.
 *
 * <p>Built once and then updated, not rebuilt: a reading arrives five times a second, and a section may be a whole
 * graph. It asks every tick whether its component is still there ({@link #check}) and the window closes it when not;
 * a component replaced at the same place (its mount rebuilt, its body respawned) it follows, rebuilding its sections
 * against the new one.
 *
 * <p>Every call into a section is guarded. Sections are other mods' code and this runs in the window's tick: one that
 * threw used to escape into the window manager, which closes a window after a few failures, every other tab with it.
 * A section that throws is replaced by a line saying why, once.
 */
final class ComponentTab extends View {

    /** One debugger's part of the tab: its foldout, and the section in it (replaced if it fails). */
    private static final class Built {
        final ComponentDebugger<?> debugger;
        final ConfiguratorGroup group;
        DebugSection section;
        /** Whether the section was last told it is in sight: the tab in front and its foldout open. */
        boolean shown;
        /** Whether it takes the rest of the tab's height, and whether it was last laid out folded. */
        boolean fills;

        boolean laidOutFolded;

        Built(ComponentDebugger<?> debugger, ConfiguratorGroup group, DebugSection section) {
            this.debugger = debugger;
            this.group = group;
            this.section = section;
        }
    }

    private final DebugContext<ESComponent> context;
    private final Class<?> componentClass;
    /** What its kind of component is called — fixed by its class, so said while its mount is being rebuilt too. */
    private final String componentName;

    private String objectName = "?";
    private final Label where = new Label();
    private final Label status = new Label();
    private String titleText = "";
    private Component title = Component.empty();
    private String whereText = "";
    private String statusText = "";
    private int statusColour;
    /** The sections' parent — the tab itself when one of them fills, else a scroller's content. */
    private final UIElement sectionColumn = new UIElement();

    private final List<Built> sections = new ArrayList<>();
    /** What scrolls the sections, when none of them fills — null when one does. */
    @Nullable
    private ScrollerView scroller;
    /** Whether the tab was in front at the last tick — what {@link DebugSection#onShown} is told against. */
    private boolean showing;

    ComponentTab(DebugContext<ESComponent> context, Runnable onClosed) {
        super("", iconOf(context.local()));
        this.context = context;
        ESComponent local = context.local();
        this.componentClass = local == null ? ESComponent.class : local.getClass();
        this.componentName = local == null ? "?" : DebugNames.component(local);
        objectName();
        setTitle(componentName);
        setDynamicName(() -> title);
        // its × closes it; the window lets go of it (onRemove runs before it leaves the pane)
        setCanRemove(true);
        setOnRemove(onClosed);
        layout(l -> l.flexDirection(FlexDirection.COLUMN));

        where.layout(l -> l.height(DebugLinesView.ROW_HEIGHT).paddingHorizontal(2));
        where.textStyle(style -> style.textColor(DebugLine.DIM));
        status.layout(l -> l.height(DebugLinesView.ROW_HEIGHT).paddingHorizontal(2));
        addChildren(where, status);

        sectionColumn.layout(
                l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN).gapAll(2));
        buildSections();
        writeHeader();
    }

    private static IGuiTexture iconOf(@Nullable ESComponent component) {
        return component == null ? IGuiTexture.EMPTY : ComponentIcons.of(ESComponents.of(component.type()));
    }

    private void buildSections() {
        boolean anyFills = false;
        for (ComponentDebuggers.Entry entry : ComponentDebuggers.chain(componentClass)) {
            DebugSection section = ComponentDebuggers.createSection(entry.debugger(), context);
            ConfiguratorGroup group = new ConfiguratorGroup(entry.debugger().titleKey(), false);
            Built built = new Built(entry.debugger(), group, section);
            anyFills |= place(built);
            sectionColumn.addChild(group);
            sections.add(built);
        }
        if (anyFills) {
            // a section that fills does its own scrolling; wrapped in the tab's scroller it would be given all the
            // height it asked for, which is "all of it", and never shrink
            sectionColumn.layout(l -> l.flex(1));
            addChild(sectionColumn);
        } else {
            scroller = new ScrollerView();
            scroller.layout(l -> l.widthPercent(100).flex(1));
            scroller.addScrollViewChild(sectionColumn);
            addChild(scroller);
        }
    }

    /** Puts a section in its foldout, laid out as it asks; whether it fills. */
    private boolean place(Built built) {
        UIElement element = guarded(built, "lay out", () -> built.section.element());
        if (element == null) {
            element = built.section.element();
        }
        built.group.configuratorContainer.clearAllChildren();
        built.group.configuratorContainer.addChild(element);
        boolean fills = Boolean.TRUE.equals(guarded(built, "lay out", () -> built.section.fills()));
        built.fills = fills;
        built.laidOutFolded = built.group.isCollapse();
        layOut(built);
        return fills;
    }

    /**
     * A section that fills takes the rest of the tab's height while it is open, and only its title while folded: two
     * of them on one tab share the height, and folding one gives the other all of it rather than leaving an empty
     * half behind.
     */
    private static void layOut(Built built) {
        // not flex 0 for one that does not fill: in this layout that is a basis of 0 that may shrink, and the
        // foldout came out a sliver, its lines spilling below it under the next foldout, and the scroller saw
        // nothing to scroll. Auto = as tall as what is in it
        if (built.fills && !built.laidOutFolded) {
            built.group.layout(l -> l.flex(1));
            built.group.configuratorContainer.layout(l -> l.flex(1));
        } else {
            built.group.layout(l -> l.flexAuto());
            built.group.configuratorContainer.layout(l -> l.flexAuto());
        }
    }

    // ------------------------------------------------------------------------------------- state

    ComponentAddress address() {
        return context.address();
    }

    /** The body it is on — this client's copy, followed onto a replacement under the same id. */
    Entity entity() {
        return context.entity();
    }

    /** This client's copy of the component, or null when it is gone. */
    @Nullable
    ESComponent local() {
        return context.local();
    }

    /** What its kind of component is called. */
    String componentName() {
        return componentName;
    }

    /** What the object it sits on is called — the last name seen, so said while its mount is being rebuilt too. */
    String objectName() {
        ESComponent local = context.local();
        if (local != null && local.owner() != null) {
            objectName = DebugNames.object(local.owner());
        }
        return objectName;
    }

    /** What the tab says — the window decides, as only it knows which other tabs would say the same. */
    void setTitle(String text) {
        if (!text.equals(titleText)) {
            titleText = text;
            title = Component.literal(text);
        }
    }

    /**
     * Closed at once, without the editor's "close this view?" — a tab here holds nothing that could be lost, and
     * reopening it is a double-click.
     */
    @Override
    protected void onClose() {
        closeImmediately();
    }

    /** Closes it as its × does — what the window does to a tab whose component is gone. */
    void close() {
        closeImmediately();
    }

    /**
     * Whether its component is still there — asked every tick. Replaced at the same place, the tab follows:
     * every section is let go of and built again against the new one.
     *
     * @return false when it is gone, and the tab should close
     */
    boolean check() {
        return switch (context.hold()) {
            case SAME, BUILDING -> true;
            case REBOUND -> {
                rebuild();
                yield true;
            }
            case GONE -> false;
        };
    }

    private void rebuild() {
        for (Built built : sections) {
            release(built, built.section);
            built.section = ComponentDebuggers.createSection(built.debugger, context);
            place(built);
            if (built.shown) {
                run(built, "come forward", built.section::onShown);
            }
        }
        writeHeader();
    }

    /**
     * Float offered only where a window of the system's own can be opened (not a fullscreen game). Where none can,
     * LDLib2 floats a view into an in-game panel that is no pane and no part of the editor: a tab there would never
     * read as in front, so never be updated, and closing it would leave the panel open and empty. Set as the menu is
     * built: LDLib2's menu reads the field, and whether a window can be opened changes with the game's fullscreen.
     */
    @Override
    protected TreeBuilder.Menu createTabMenu() {
        setFloatable(OsWindowManager.isAvailable());
        return super.createTabMenu();
    }

    /**
     * Whether this tab is on screen: the one its pane is showing, and that pane not hidden. Not only "selected": a
     * pane folded by its collapse button, or hidden behind another pane maximised, keeps its selected tab, which went
     * on updating, being read by the server and recording a blueprint with nobody able to see it. Both hide by
     * {@code display: none} somewhere above the tab.
     *
     * <p>Above it, not the tab itself: {@code isDisplayed} answers from the last layout pass, and a tab selected this
     * moment is shown from the next one, so a tab just brought forward read as hidden and was not updated. Being
     * selected is the tab's own answer; its pane folding or another maximising happened frames ago.
     */
    boolean isShowing() {
        if (getViewContainer() == null || !getViewContainer().isViewSelected(this) || inMinimisedWindow()) {
            return false;
        }
        for (UIElement at = getParent(); at != null; at = at.getParent()) {
            if (!at.isDisplayed()) {
                return false;
            }
        }
        return true;
    }

    /** Floated into a window of its own, and that window minimised: its elements are all still displayed. */
    private boolean inMinimisedWindow() {
        Editor editor = getEditor();
        FloatingViewWindow window =
                editor == null ? null : editor.getFloatingViews().windowOf(this);
        return window != null && window.isOpen() && window.window().isIconified();
    }

    /**
     * Tells each section whether it is in sight, every tick, cheaply. In sight = the tab in front and its own foldout
     * open: a folded section is as out of sight as a tab behind another (the blueprint's went on recording its
     * instance folded away).
     */
    void setShowing(boolean now) {
        showing = now;
        for (Built built : sections) {
            if (built.fills && built.group.isCollapse() != built.laidOutFolded) {
                built.laidOutFolded = built.group.isCollapse();
                layOut(built);
            }
            boolean inSight = now && !built.group.isCollapse();
            if (inSight != built.shown) {
                built.shown = inSight;
                run(
                        built,
                        inSight ? "come forward" : "go behind",
                        inSight ? built.section::onShown : built.section::onHidden);
            }
        }
    }

    /**
     * One tick's worth: ask the server again, say where things stand, bring every section in sight up to date —
     * but not while its mount is being built again: there is nothing for them to read until it is.
     */
    void update() {
        context.want();
        writeHeader();
        if (context.local() == null) {
            return;
        }
        for (Built built : sections) {
            if (built.shown) {
                run(built, "update", built.section::update);
            }
        }
    }

    private void writeHeader() {
        ESComponent local = context.local();
        // without its component only while its mount is being built again: gone, the tab is closed
        DebugLine state = local == null
                ? new DebugLine("its mount is being built again on this client…", DebugLine.DIM)
                : context.serverStateLine();
        String text = state.text();
        int colour = state.colour();
        // which body as well as where on it: tabs of several bodies are open at once
        Entity body = context.entity();
        String path = local == null
                ? whereText
                : DebugNames.entity(body) + "  #" + body.getId() + DebugNames.STEP + DebugNames.path(local);
        // written only when they change: setting a label re-lays the tab out, and this runs every tick
        if (!path.equals(whereText)) {
            whereText = path;
            where.setValue(Component.literal(path));
        }
        if (!text.equals(statusText) || colour != statusColour) {
            statusText = text;
            statusColour = colour;
            status.setValue(Component.literal(text));
            status.textStyle(style -> style.textColor(colour));
        }
    }

    /** Every section let go of — each on its own, so one that fails cannot keep the rest holding on. */
    void dispose() {
        for (Built built : sections) {
            release(built, built.section);
            built.shown = false;
        }
        showing = false;
    }

    // ------------------------------------------------------------------------------ the guarding

    private void run(Built built, String doing, Runnable call) {
        guarded(built, doing, () -> {
            call.run();
            return Boolean.TRUE;
        });
    }

    /**
     * Calls into a section; on a throw, replaces it with a line saying what failed (a plain lines section, with
     * nothing left to throw) and carries on.
     *
     * <p>And lets go of the one that threw, as if the tab had closed on it: a section that started something (the
     * blueprint's switches its instance's recording on when it first shows) and then threw would otherwise keep it
     * going for as long as the body lives, with nobody left to stop it.
     *
     * <p>{@link LinkageError} too: a section that reaches for a class this install lacks would otherwise escape into
     * the window manager, which closes the window after a few.
     */
    @Nullable
    private <T> T guarded(Built built, String doing, Supplier<T> call) {
        try {
            return call.get();
        } catch (Exception | LinkageError e) {
            warn(built, doing, e);
            DebugSection broken = built.section;
            built.section = LinesSection.failed("this section failed to " + doing + ": " + e);
            place(built);
            release(built, broken);
            return null;
        }
    }

    /**
     * Lets go of a section the way the tab's end does — told it went behind if it was in front, then disposed
     * — whether the tab is closing, moving to a body the section cannot follow to, or replacing one that
     * threw. One way, so a section that pairs its work on {@code onShown}/{@code onHidden} is stopped on all
     * three. Each call guarded on its own and nothing replaced: the section is going anyway.
     */
    private void release(Built built, DebugSection section) {
        if (built.shown) {
            quietly(built, "go behind", section::onHidden);
        }
        quietly(built, "let go", section::dispose);
    }

    private void quietly(Built built, String doing, Runnable call) {
        try {
            call.run();
        } catch (Exception | LinkageError e) {
            warn(built, doing, e);
        }
    }

    private void warn(Built built, String doing, Throwable e) {
        WarnOnce.warn(
                "debug-section-" + built.debugger.getClass().getName() + "-" + doing,
                "the debugger '{}' failed to {} for {}: {}",
                built.debugger.titleKey(),
                doing,
                context.address(),
                e);
    }

    // -------------------------------------------------------------------------------- for a test

    /** Why it is not showing — not in a pane, not the pane's selected tab, or what above it is hidden; "" if it is. */
    String notShowingBecauseForTests() {
        if (getViewContainer() == null) {
            return "in no pane";
        }
        if (!getViewContainer().isViewSelected(this)) {
            return "not its pane's selected tab";
        }
        for (UIElement at = getParent(); at != null; at = at.getParent()) {
            if (!at.isDisplayed()) {
                return "hidden: " + at.getClass().getSimpleName();
            }
        }
        return "";
    }

    /** Each section's title key, in the order shown. */
    List<String> sectionTitlesForTests() {
        List<String> titles = new ArrayList<>();
        for (Built built : sections) {
            titles.add(built.debugger.titleKey());
        }
        return titles;
    }

    /** The sections themselves, in the order shown. */
    List<DebugSection> sectionsForTests() {
        List<DebugSection> found = new ArrayList<>();
        for (Built built : sections) {
            found.add(built.section);
        }
        return found;
    }

    /**
     * What is wrong with how the sections are laid out, as drawn — empty when nothing is: each section inside its
     * foldout's frame, no foldout over the one before it, the column around all of them, and a scroll bar exactly
     * when they are taller than the tab. The first version of this tab got all four wrong while every text check on
     * it passed.
     */
    List<String> layoutProblemsForTests() {
        List<String> problems = new ArrayList<>();
        Built previous = null;
        for (Built built : sections) {
            String title = built.debugger.titleKey();
            UIElement box = built.group.configuratorContainer;
            UIElement element = built.section.element();
            if (!built.group.isCollapse() && bottom(element) > bottom(box) + 0.5f) {
                problems.add(title + " spills out of its foldout: ends at " + bottom(element) + ", the frame at "
                        + bottom(box));
            }
            if (previous != null && built.group.getPositionY() < bottom(previous.group) - 0.5f) {
                problems.add(title + " is drawn over " + previous.debugger.titleKey() + ": starts at "
                        + built.group.getPositionY() + ", that ends at " + bottom(previous.group));
            }
            if (bottom(built.group) > bottom(sectionColumn) + 0.5f) {
                problems.add(title + " ends below the column around it: " + bottom(built.group) + " > "
                        + bottom(sectionColumn));
            }
            previous = built;
        }
        if (scroller != null) {
            boolean taller = scroller.getContainerHeight() > scroller.viewPort.getContentHeight() + 0.5f;
            if (taller != scroller.verticalScroller.isDisplayed()) {
                problems.add("content " + scroller.getContainerHeight() + " in a view of "
                        + scroller.viewPort.getContentHeight() + ", scroll bar shown "
                        + scroller.verticalScroller.isDisplayed());
            }
        }
        return problems;
    }

    private static float bottom(UIElement element) {
        return element.getPositionY() + element.getSizeHeight();
    }

    /** The header's two lines and every lines-section's text. */
    String textForTests() {
        StringBuilder text = new StringBuilder();
        text.append(whereText).append('\n');
        text.append(statusText).append('\n');
        for (Built built : sections) {
            if (built.section instanceof LinesSection<?> lines) {
                text.append(lines.textForTests());
            } else {
                // a view of its own (a graph, a UI debugger) is not text: that it was built is what it says here
                text.append(built.debugger.titleKey()).append('\n');
            }
        }
        return text.toString();
    }
}
