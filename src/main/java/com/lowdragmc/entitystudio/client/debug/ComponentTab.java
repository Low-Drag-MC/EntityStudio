package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.DebugLine;
import com.lowdragmc.entitystudio.runtime.debug.DebugReadings;
import com.lowdragmc.entitystudio.runtime.debug.DebugReceiver;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * <b>One component's tab</b> in the debugger window: where it is, whether the server has answered, and
 * then every {@link ComponentDebugger} on its class chain, base class first, each under a foldable title —
 * the way Unity's Inspector shows a component whose editor extends another's.
 *
 * <p>⚠️ Built once and then <b>updated</b>, not rebuilt: a reading arrives five times a second, and a
 * section may be a whole graph. Following the crosshair to another body of the same prefab
 * {@link #retarget retargets} the tab in place; only a section that cannot carry on is rebuilt.
 *
 * <p>⚠️ <b>Every call into a section is guarded.</b> Sections are other mods' code, and this runs in the
 * window's tick: one that threw used to escape into the window manager, which closes a window after a few
 * failures — every other tab with it. A section that throws is replaced by a line saying why, once.
 */
final class ComponentTab extends View {

    /** Where a tab sits on a body, whatever body that is — what makes a tab "the same tab" on the next. */
    record Place(String mountId, UUID object, UUID component) {

        static Place of(ComponentAddress address) {
            return new Place(address.mountId(), address.object(), address.component());
        }
    }

    /** One debugger's part of the tab: its foldout, and the section in it (replaced if it fails). */
    private static final class Built {
        final ComponentDebugger<?> debugger;
        final ConfiguratorGroup group;
        DebugSection section;

        Built(ComponentDebugger<?> debugger, ConfiguratorGroup group, DebugSection section) {
            this.debugger = debugger;
            this.group = group;
            this.section = section;
        }
    }

    private final DebugContext<ESComponent> context;
    private final Class<?> componentClass;
    private final Label where = new Label();
    private final Label status = new Label();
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

    ComponentTab(DebugContext<ESComponent> context) {
        super("", iconOf(context.local()));
        this.context = context;
        ESComponent local = context.local();
        this.componentClass = local == null ? ESComponent.class : local.getClass();
        String name = local == null ? "?" : DebugNames.component(local);
        setDynamicName(() -> Component.literal(name));
        setFloatable(false);
        layout(l -> l.flexDirection(FlexDirection.COLUMN));

        where.layout(l -> l.height(LinesSection.ROW_HEIGHT).paddingHorizontal(2));
        where.textStyle(style -> style.textColor(DebugLine.DIM));
        status.layout(l -> l.height(LinesSection.ROW_HEIGHT).paddingHorizontal(2));
        addChildren(where, status);

        sectionColumn.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN).gapAll(2));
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
            // ⚠️ A section that fills does its own scrolling; wrapped in the tab's scroller it would
            // be given all the height it asked for, which is "all of it", and never shrink.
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
        // ⚠️ Not flex 0 for one that does not fill: in this layout that is a basis of 0 that may shrink, and
        // the foldout came out a sliver with its lines spilling out below it, the next foldout drawn over
        // it, and the scroller seeing nothing to scroll. Auto = as tall as what is in it.
        if (fills) {
            built.group.layout(l -> l.flex(1));
            built.group.configuratorContainer.layout(l -> l.flex(1));
        } else {
            built.group.layout(l -> l.flexAuto());
            built.group.configuratorContainer.layout(l -> l.flexAuto());
        }
        return fills;
    }

    // ------------------------------------------------------------------------------------- state

    ComponentAddress address() {
        return context.address();
    }

    Place place() {
        return Place.of(context.address());
    }

    /** Whether this is the tab its container is showing. */
    boolean isShowing() {
        return getViewContainer() != null && getViewContainer().isViewSelected(this);
    }

    /** Tells the sections when the tab comes to the front and when it goes behind — every tick, cheaply. */
    void setShowing(boolean now) {
        if (now == showing) {
            return;
        }
        showing = now;
        for (Built built : sections) {
            run(built, now ? "come forward" : "go behind", now ? built.section::onShown : built.section::onHidden);
        }
    }

    /** One tick's worth: ask the server again, say where things stand, bring every section up to date. */
    void update() {
        context.want();
        writeHeader();
        for (Built built : sections) {
            run(built, "update", built.section::update);
        }
    }

    private void writeHeader() {
        ESComponent local = context.local();
        String text;
        int colour;
        if (local == null) {
            text = "this client has no such component any more";
            colour = DebugLine.BAD;
        } else {
            switch (context.serverState()) {
                case WAITING -> {
                    text = "waiting for the server's reading…";
                    colour = DebugLine.DIM;
                }
                case NOT_FOUND -> {
                    // see ComponentAddress: something built at runtime has a different id on each side
                    text = "the server has no such component — only this client's copy is shown";
                    colour = DebugLine.BAD;
                }
                case REFUSED -> {
                    text = "the server will not say: debugging needs a singleplayer world or operator permission";
                    colour = DebugLine.BAD;
                }
                case FOUND -> {
                    DebugReadings readings = DebugReceiver.latest(context.address());
                    boolean said = readings != null && !readings.readings().isEmpty();
                    // ⚠️ found, with nothing in it: every reading threw or had nothing to say — not the
                    // same as a reading of something quiet, and the server's log has the why
                    text = said ? "server reading" : "the server found it, but no reading had anything to say";
                    colour = said ? DebugLine.SERVER_ONLY : DebugLine.DIM;
                }
                default -> {
                    text = "this client's copy";
                    colour = DebugLine.DIM;
                }
            }
        }
        String path = local == null ? "" : DebugNames.path(local);
        // ⚠️ written only when they change: setting a label re-lays the tab out, and this runs every tick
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

    /**
     * Moves the tab to the same place on another body.
     *
     * @return false when that body has nothing there, and the tab should go
     */
    boolean retarget(Entity other) {
        if (!context.retarget(other)) {
            return false;
        }
        for (Built built : sections) {
            Boolean carried = guarded(built, "move to another body", () -> built.section.retarget());
            if (!Boolean.TRUE.equals(carried)) {
                run(built, "let go", built.section::dispose);
                built.section = ComponentDebuggers.createSection(built.debugger, context);
                place(built);
                if (showing) {
                    run(built, "come forward", built.section::onShown);
                }
            }
        }
        writeHeader();
        return true;
    }

    /** Every section let go of — each on its own, so one that fails cannot keep the rest holding on. */
    void dispose() {
        for (Built built : sections) {
            if (showing) {
                run(built, "go behind", built.section::onHidden);
            }
            run(built, "let go", built.section::dispose);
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
     * Calls into a section; on a throw, replaces it with a line saying what failed and carries on. The
     * failure line is a plain lines section, which has nothing left to throw.
     */
    @Nullable
    private <T> T guarded(Built built, String doing, Supplier<T> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            WarnOnce.warn("debug-section-" + built.debugger.getClass().getName() + "-" + doing,
                    "the debugger '{}' failed to {} for {}: {}", built.debugger.titleKey(), doing,
                    context.address(), e);
            DebugSection failed = LinesSection.failed("this section failed to " + doing + ": " + e);
            built.section = failed;
            built.group.configuratorContainer.clearAllChildren();
            built.group.configuratorContainer.addChild(failed.element());
            return null;
        }
    }

    // -------------------------------------------------------------------------------- for a test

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
     * What is wrong with how the sections are laid out, as drawn — empty when nothing is: each section inside
     * its foldout's frame, no foldout over the one before it, the column around all of them, and a scroll bar
     * exactly when they are taller than the tab. The first version of this tab got all four wrong at once
     * and every text check on it still passed.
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
                        + scroller.viewPort.getContentHeight() + ", scroll bar shown " + scroller.verticalScroller.isDisplayed());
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
            }
        }
        return text.toString();
    }
}
