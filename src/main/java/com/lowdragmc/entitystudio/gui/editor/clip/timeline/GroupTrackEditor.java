package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import static com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext.safeKey;

import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;

/**
 * The group header rows — Notifies, Curves, Additive Layer Tracks and Sync Markers on a clip;
 * Montage, Notifies and Curves on a montage.
 *
 * <p>They carry no items of their own; they group and own the "add one" button, where Unreal puts it
 * too ({@code FAnimTimelineTrack_Notifies} owns the add-track button, {@code FAnimTimelineTrack_Curves}
 * the add-curve menu).
 */
public class GroupTrackEditor extends ClipTrackEditor {

    public static final GroupTrackEditor INSTANCE = new GroupTrackEditor();

    private GroupTrackEditor() {}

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
        UIElement row = labelHeader(
                ctx.idPrefix() + "_group_header_" + safeKey(track),
                "es-clip-track-group",
                track.displayName(),
                ColorPattern.WHITE.color);
        if (track instanceof ClipTrack.Group group && group.onAdd() != null && ctx.writable()) {
            Button add = new Button();
            add.setText("+")
                    .setOnClick(e -> group.onAdd().run())
                    .setId(ctx.idPrefix() + "_add_" + group.key())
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
        lane.setId(ctx.idPrefix() + "_group_lane_" + safeKey(track));
        lane.addClass("es-clip-lane-group");
        lane.layout(l -> {
            l.widthPercent(100);
            l.height(ClipTimelineContext.ROW_HEIGHT);
        });
        lane.setOverflowVisible(false);
        // a header's lane is a plain band: no items, but it still has to exist so the header column
        // and the lane column stay row-for-row aligned. Its colour is `.es-clip-lane-group`.
        lane.addEventListener(UIEvents.MOUSE_WHEEL, ctx::wheel);
        return lane;
    }
}
