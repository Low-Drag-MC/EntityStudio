package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;

/**
 * The three header rows — "Notifies", "Curves", "Additive Layer Tracks".
 *
 * <p>They carry no items of their own; they group and they own the "add one" button, which is where
 * Unreal puts it too ({@code FAnimTimelineTrack_Notifies} owns the add-track button,
 * {@code AnimTimelineTrack_Notifies.cpp:42/90}; {@code FAnimTimelineTrack_Curves} owns the
 * add-curve menu, {@code AnimTimelineTrack_Curves.cpp:158-292}).
 */
public class GroupTrackEditor extends ClipTrackEditor {

    public static final GroupTrackEditor INSTANCE = new GroupTrackEditor();

    private GroupTrackEditor() {
    }

    /**
     * Open on arrival — Unreal shows all three of its root rows expanded.
     *
     * <p>Through the editor rather than as one global default, because the answer differs by row
     * kind: a group starts open, a curve's graph starts closed. A clip with twenty curves that
     * opened as twenty graphs would be unusable the moment it loaded.
     */
    @Override
    public ClipTrackUIState createState() {
        ClipTrackUIState state = new ClipTrackUIState();
        state.expanded = true;
        return state;
    }

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        UIElement row = new UIElement();
        row.setId("es.clip.timeline.groupHeader");
        row.addClass("es-clip-track-group");
        row.layout(l -> {
            l.flex(1);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
        });

        Label label = new Label();
        label.setValue(track.displayName());
        label.textStyle(style -> style.textColor(ColorPattern.WHITE.color));
        ClipTimelineContext.styleLabel(label);
        label.layout(l -> l.flex(1).heightPercent(100));
        row.addChild(label);

        if (track instanceof ClipTrack.Group group && group.onAdd() != null && ctx.writable()) {
            Button add = new Button();
            add.setText("+")
                    .setOnClick(e -> group.onAdd().run())
                    .setId("es_clip_add_" + group.key())
                    .layout(l -> {
                        l.width(11);
                        l.height(11);
                    });
            add.style(style -> style.tooltips(Component.translatable(group.addLabelKey())));
            row.addChild(add);
        }
        return row;
    }

    @Override
    public UIElement buildLane(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        UIElement lane = new UIElement();
        lane.setId("es.clip.timeline.groupLane");
        lane.addClass("es-clip-lane-group");
        lane.layout(l -> {
            l.widthPercent(100);
            l.height(ClipTimelineContext.ROW_HEIGHT);
        });
        lane.setOverflowVisible(false);
        // a header's lane is a plain band: no items, but it still has to exist so the header column
        // and the lane column stay row-for-row aligned. Its colour is `.es-clip-lane-group`.
        lane.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.MOUSE_WHEEL, ctx::zoom);
        return lane;
    }
}
