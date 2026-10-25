package com.lowdragmc.entitystudio.client.debug.statetree;

import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Event;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * <b>What one tick did</b> — Unreal's frame events tree (ue-debugger.md §3.6): the rows {@link StateTreeFrameEventRow} makes
 * of the tick's events, phases in bold, data rows dimmer, a row's long form as its tooltip; rebuilt whenever the tick looked at
 * changes, everything open but a row whose first child is its data (Unreal's rule).
 */
public final class StateTreeFrameEventsView extends UIElement {

    static final int RED = StateTreeFrameEventRow.RED;
    static final int YELLOW = StateTreeFrameEventRow.YELLOW;
    private static final int TEXT = 0xFFE6E6E6;
    private static final int SUBDUED = 0xFF8A8A8A;

    private final ScrollerView scroller = new ScrollerView();
    private final TreeList<StateTreeFrameEventRow> tree = new TreeList<>();
    private final Label empty = new Label();
    private List<Event> shown = List.of();
    @Nullable
    private StateTreeFrameEventRow root;

    public StateTreeFrameEventsView() {
        setId("es_st_debugger_events");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });
        empty.setText(Component.translatable("es.state_tree.debugger.no_events"));
        empty.textStyle(style -> style.textColor(SUBDUED).adaptiveWidth(true));
        empty.layout(l -> l.paddingAll(3));
        scroller.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        tree.setFlattenRoot(true);
        tree.setStaticTree(true);
        tree.setWidthFitsContent(true);
        tree.setNodeUISupplier(StateTreeFrameEventsView::element);
        scroller.addScrollViewChild(tree);
        addChildren(empty, scroller);
    }

    /** The events of a tick, nested — again only when they are not the ones already shown. */
    public void show(List<Event> events, Function<UUID, @Nullable Component> description) {
        if (events.equals(shown)) {
            return;
        }
        shown = List.copyOf(events);
        root = StateTreeFrameEventRow.build(shown, description);
        tree.setRoot(root);
        tree.expandAllNodesIf(root, row -> !row.children.isEmpty() && !row.children.getFirst().folded);
        empty.setDisplay(root.children.isEmpty());
    }

    /** The row of the event numbered {@code seq} — or, for one that closes a scope, the scope's — selected. */
    public void select(long seq) {
        StateTreeFrameEventRow found = root == null ? null : root.find(seq);
        if (found != null) {
            tree.expandNodeAlongPath(found.parent);
            tree.setSelected(List.of(found), false);
        }
    }

    /** For a test: the rows shown, or null. */
    @Nullable
    public StateTreeFrameEventRow rowsForTests() {
        return root;
    }

    private static UIElement element(StateTreeFrameEventRow row) {
        UIElement line = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.height(11);
            l.gapAll(2);
            l.paddingHorizontal(1);
        });
        line.setId("es_st_debugger_event_" + row.key);
        Label label = new Label();
        MutableComponent words = Component.empty();
        if (row.icon != null) {
            words.append(row.icon).append(" ");
        }
        MutableComponent body = row.text.copy();
        if (row.bold) {
            body = body.withStyle(ChatFormatting.BOLD);
        }
        words.append(body);
        label.setText(words);
        label.textStyle(style -> style.adaptiveWidth(true).textColor(row.subdued ? SUBDUED : TEXT)
                .textAlignVertical(Vertical.CENTER));
        label.layout(l -> l.heightPercent(100));
        label.style(style -> style.tooltips(row.tooltip));
        line.addChild(label);
        return line;
    }
}
