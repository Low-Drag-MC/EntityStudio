package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.DebugLine;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.ui.View;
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

/**
 * <b>One component's tab</b> in the debugger window: where it is, whether the server has answered, and
 * then every {@link ComponentDebugger} on its class chain, base class first, each under a foldable title —
 * the way Unity's Inspector shows a component whose editor extends another's.
 *
 * <p>⚠️ Built once and then <b>updated</b>, not rebuilt: a reading arrives five times a second, and a
 * section may be a whole graph. Following the crosshair to another body of the same prefab
 * {@link #retarget retargets} the tab in place; only a section that cannot carry on is rebuilt.
 */
final class ComponentTab extends View {

    /** Where a tab sits on a body, whatever body that is — what makes a tab "the same tab" on the next. */
    record Place(String mountId, UUID object, UUID component) {

        static Place of(ComponentAddress address) {
            return new Place(address.mountId(), address.object(), address.component());
        }
    }

    private record Built(ComponentDebugger<?> debugger, ConfiguratorGroup group, DebugSection section) {
    }

    private final DebugContext<ESComponent> context;
    private final Class<?> componentClass;
    private final Label where = new Label();
    private final Label status = new Label();
    /** The sections' parent — the tab itself when one of them fills, else a scroller's content. */
    private final UIElement sectionColumn = new UIElement();
    private final List<Built> sections = new ArrayList<>();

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

    private static com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture iconOf(@Nullable ESComponent component) {
        return component == null ? com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture.EMPTY
                : ComponentIcons.of(ESComponents.of(component.type()));
    }

    private void buildSections() {
        boolean fills = false;
        for (ComponentDebuggers.Entry entry : ComponentDebuggers.chain(componentClass)) {
            DebugSection section = ComponentDebuggers.createSection(entry.debugger(), context);
            ConfiguratorGroup group = new ConfiguratorGroup(entry.debugger().titleKey(), false);
            group.configuratorContainer.addChild(section.element());
            if (section.fills()) {
                fills = true;
                group.layout(l -> l.flex(1));
                group.configuratorContainer.layout(l -> l.flex(1));
            }
            sectionColumn.addChild(group);
            sections.add(new Built(entry.debugger(), group, section));
        }
        if (fills) {
            // ⚠️ A section that fills does its own scrolling; wrapped in the tab's scroller it would
            // be given all the height it asked for, which is "all of it", and never shrink.
            sectionColumn.layout(l -> l.flex(1));
            addChild(sectionColumn);
        } else {
            ScrollerView scroller = new ScrollerView();
            scroller.layout(l -> l.widthPercent(100).flex(1));
            scroller.addScrollViewChild(sectionColumn);
            addChild(scroller);
        }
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

    /** One tick's worth: ask the server again, say where things stand, bring every section up to date. */
    void update() {
        context.want();
        writeHeader();
        for (Built built : sections) {
            built.section().update();
        }
    }

    private void writeHeader() {
        ESComponent local = context.local();
        where.setValue(Component.literal(local == null ? "" : DebugNames.path(local)));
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
                    // see ComponentAddress: an object built at runtime has a different id on each side
                    text = "the server has no such component — only this client's copy is shown";
                    colour = DebugLine.BAD;
                }
                case FOUND -> {
                    text = "server reading";
                    colour = DebugLine.SERVER_ONLY;
                }
                default -> {
                    text = "this client's copy";
                    colour = DebugLine.DIM;
                }
            }
        }
        status.setValue(Component.literal(text));
        status.textStyle(style -> style.textColor(colour));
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
        for (int i = 0; i < sections.size(); i++) {
            Built built = sections.get(i);
            if (!built.section().retarget()) {
                built.section().dispose();
                DebugSection rebuilt = ComponentDebuggers.createSection(built.debugger(), context);
                built.group().configuratorContainer.clearAllChildren();
                built.group().configuratorContainer.addChild(rebuilt.element());
                sections.set(i, new Built(built.debugger(), built.group(), rebuilt));
            }
        }
        writeHeader();
        return true;
    }

    void dispose() {
        for (Built built : sections) {
            built.section().dispose();
        }
    }

    // -------------------------------------------------------------------------------- for a test

    /** Each section's title key, in the order shown. */
    List<String> sectionTitlesForTests() {
        List<String> titles = new ArrayList<>();
        for (Built built : sections) {
            titles.add(built.debugger().titleKey());
        }
        return titles;
    }

    /** The sections themselves, in the order shown. */
    List<DebugSection> sectionsForTests() {
        List<DebugSection> found = new ArrayList<>();
        for (Built built : sections) {
            found.add(built.section());
        }
        return found;
    }

    /** The header's two lines and every lines-section's text. */
    String textForTests() {
        StringBuilder text = new StringBuilder();
        text.append(where.getValue() == null ? "" : where.getValue().getString()).append('\n');
        text.append(status.getValue() == null ? "" : status.getValue().getString()).append('\n');
        for (Built built : sections) {
            if (built.section() instanceof LinesSection<?> lines) {
                text.append(lines.textForTests());
            }
        }
        return text.toString();
    }
}
