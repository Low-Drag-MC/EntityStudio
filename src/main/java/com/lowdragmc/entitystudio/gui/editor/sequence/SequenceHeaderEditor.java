package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackUIState;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The row a slot's tracks hang under, and the one the sequence's own do: its name, a button that adds a track of any
 * kind that may go there, and — picked — what the slot is (its kind, the prefab it is spawned from or previewed with).
 */
public final class SequenceHeaderEditor extends ClipTrackEditor {

    public static final SequenceHeaderEditor INSTANCE = new SequenceHeaderEditor();

    private SequenceHeaderEditor() {}

    private static final List<String> KINDS = List.of(
            SequenceBinding.Kind.ROLE.name(),
            SequenceBinding.Kind.SPAWN.name(),
            SequenceBinding.Kind.CAMERA.name(),
            SequenceBinding.Kind.LIGHT.name());

    @Nullable
    private static Slot slotOf(ClipTrack track) {
        return ((SequenceTracks.Header) track).slot();
    }

    @Override
    public ClipTrackUIState createState() {
        ClipTrackUIState state = new ClipTrackUIState();
        state.expanded = true;
        return state;
    }

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        Slot slot = slotOf(track);
        Component name = slot == null
                ? track.displayName()
                : Component.literal(slot.name + "  ")
                        .append(Component.translatable("es.sequence.choice." + slot.kind.name())
                                .withStyle(style -> style.withColor(ColorPattern.GRAY.color)));
        UIElement row = labelHeader(
                ctx.idPrefix() + "_group_header_" + ClipTimelineContext.safeKey(track),
                "es-clip-track-group",
                name,
                ColorPattern.WHITE.color);
        if (ctx.writable()) {
            Button add = new Button();
            add.setText("+")
                    .setOnClick(e -> {
                        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
                        addMenu(menu, ctx, track);
                        ctx.openMenu(e.x, e.y, menu);
                    })
                    .setId(ctx.idPrefix() + "_add_" + ClipTimelineContext.safeKey(track))
                    .layout(l -> {
                        l.width(11);
                        l.height(11);
                    });
            add.style(style -> style.tooltips(Component.translatable("es.sequence.timeline.add_track")));
            if (slot != null) {
                // "put it here": where the author stands in the level, keyed at the playhead
                Button key = new Button();
                key.setText("K")
                        .setOnClick(e -> keyFromView(ctx, slot))
                        .setId(ctx.idPrefix() + "_key_" + ClipTimelineContext.safeKey(track))
                        .layout(l -> {
                            l.width(11);
                            l.height(11);
                        });
                key.style(style -> style.tooltips(Component.translatable("es.sequence.timeline.key_from_view")));
                row.addChild(key);
            }
            row.addChild(add);
        }
        return row;
    }

    @Override
    public UIElement buildLane(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        UIElement lane = new UIElement();
        lane.setId(ctx.idPrefix() + "_group_lane_" + ClipTimelineContext.safeKey(track));
        lane.addClass("es-clip-lane-group");
        lane.layout(l -> {
            l.widthPercent(100);
            l.height(ClipTimelineContext.ROW_HEIGHT);
        });
        lane.setOverflowVisible(false);
        lane.addEventListener(UIEvents.MOUSE_WHEEL, ctx::zoom);
        return lane;
    }

    /**
     * Keys the slot where the author is and looks in the level, at the playhead, as one step of History. Needs the
     * preview showing: where it is laid out is what the place is measured from.
     */
    public static void keyFromView(ClipTimelineContext ctx, Slot slot) {
        if (!(ctx instanceof SequenceTimelineView timeline)) {
            return;
        }
        SequenceEditorPreview preview = timeline.preview();
        SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.key_from_view", () -> preview.keyFromView(slot));
    }

    /** The kinds of track that may be added under this header. */
    private static void addMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track) {
        Slot slot = slotOf(track);
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        for (SequenceRowType type : SequenceRowTypes.TRACKS) {
            boolean fits =
                    switch (type.where()) {
                        case SLOT -> slot != null;
                        case SEQUENCE -> slot == null;
                        case ANYWHERE -> true;
                        case CHANNEL -> false;
                    };
            if (fits) {
                menu.leaf(
                        Component.translatable(type.nameKey()),
                        () -> SequenceSettingsRowEditor.edit(
                                ctx,
                                "es.sequence.edit.add_track",
                                () -> document.addRow(slot, SequenceRowTypes.create(type))));
            }
        }
    }

    @Override
    public void buildTrackMenu(
            TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        if (!ctx.writable()) {
            return;
        }
        menu.branch(Component.translatable("es.sequence.timeline.add_track"), sub -> addMenu(sub, ctx, track));
        Slot slot = slotOf(track);
        if (slot != null) {
            SequenceDocument document = SequenceEditorState.documentOf(ctx);
            menu.leaf(
                    Component.translatable("es.sequence.menu.remove_slot"),
                    () -> SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.remove_slot", () -> {
                        ctx.dropSelections();
                        document.removeSlot(slot);
                    }));
        }
    }

    /** A slot picked: its name, what kind it is, and the prefab that goes with the kind. */
    @Override
    @Nullable
    public IConfigurable trackConfigurator(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        Slot slot = slotOf(track);
        if (slot == null) {
            return null;
        }
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        return IConfigurable.create(group -> {
            group.addConfigurator(new StringConfigurator(
                    "es.sequence.slot.name",
                    () -> slot.name,
                    value -> SequenceSettingsRowEditor.edit(
                            ctx, "es.sequence.edit.slot", () -> document.renameSlot(slot, value)),
                    slot.name,
                    false));
            SelectorConfigurator<String> kind = new SelectorConfigurator<>(
                    "es.sequence.slot.kind",
                    () -> slot.kind.name(),
                    value -> SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.slot", () -> {
                        SequenceBinding.Kind to = SequenceBinding.Kind.valueOf(value);
                        if (to != slot.kind) {
                            slot.kind = to;
                            // made by each client for itself, as the built-in kinds always are
                            slot.clientOnly = to.isBuiltIn() || to == SequenceBinding.Kind.SPAWN && slot.clientOnly;
                            slot.keep = to == SequenceBinding.Kind.SPAWN && slot.keep;
                            document.touch();
                        }
                    }),
                    slot.kind.name(),
                    true,
                    KINDS,
                    name -> Component.translatable("es.sequence.choice." + name).getString());
            kind.selector.layout(l -> l.widthPercent(100));
            kind.setTips(Component.translatable("es.sequence.slot.kind.tip"));
            group.addConfigurator(kind);
            StringConfigurator prefab = new StringConfigurator(
                    "es.sequence.slot.prefab",
                    () -> slot.prefab,
                    value -> SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.slot", () -> {
                        if (!value.equals(slot.prefab)) {
                            slot.prefab = value;
                            document.touch();
                        }
                    }),
                    slot.prefab,
                    true);
            prefab.setTips(Component.translatable("es.sequence.slot.prefab.tip"));
            group.addConfigurator(prefab);
            group.addConfigurator(new BooleanConfigurator(
                    "es.sequence.slot.client_only",
                    () -> slot.clientOnly,
                    value -> SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.slot", () -> {
                        if (slot.kind == SequenceBinding.Kind.SPAWN && value != slot.clientOnly) {
                            slot.clientOnly = value;
                            document.touch();
                        }
                    }),
                    false,
                    true));
            group.addConfigurator(new BooleanConfigurator(
                    "es.sequence.slot.keep",
                    () -> slot.keep,
                    value -> SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.slot", () -> {
                        if (slot.kind == SequenceBinding.Kind.SPAWN && value != slot.keep) {
                            slot.keep = value;
                            document.touch();
                        }
                    }),
                    false,
                    true));
        });
    }
}
