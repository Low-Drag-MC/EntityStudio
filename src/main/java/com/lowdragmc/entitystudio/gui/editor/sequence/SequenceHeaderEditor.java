package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackUIState;
import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.PrefabRefRow;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The row a slot's tracks hang under, and the one the sequence's own do: its name, a button that adds a track of any
 * kind that may go there, and — picked — what the slot is (its kind, the prefab it is spawned from or previewed with).
 * A role's says too who plays it in this tab's preview, and has the button that begins picking a body of the level for
 * it ({@link SequenceEditorPreview#cast}).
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

    @Nullable
    private static SequenceEditorPreview previewOf(ClipTimelineContext ctx) {
        return ctx instanceof SequenceTimelineView timeline ? timeline.preview() : null;
    }

    /** The colour a body cast in a role is named in: the one the level boxes it in as it is picked. */
    private static final int CAST_COLOR = 0xFF33CCFF;

    /**
     * A slot's name and, after it, what fills it: the kind of slot it is — or, for a role cast with a body of the
     * level in this tab's preview, that body's name, in yellow when the server showing the preview could not find it.
     * A role not cast has its name alone: its row has a button the others have not, which says what it is, and takes
     * the room the word would be cut short in.
     */
    private static Component nameOf(Slot slot, @Nullable SequenceEditorPreview preview) {
        boolean role = preview != null && slot.kind == SequenceBinding.Kind.ROLE;
        Component who = role ? preview.castName(slot) : null;
        if (who == null) {
            return role
                    ? Component.literal(slot.name)
                    : Component.literal(slot.name + "  ")
                            .append(Component.translatable("es.sequence.choice." + slot.kind.name())
                                    .withStyle(style -> style.withColor(ColorPattern.GRAY.color)));
        }
        int colour = preview.isCastMissing(slot) ? ColorPattern.YELLOW.color : CAST_COLOR;
        return Component.literal(slot.name + "  ").append(who.copy().withStyle(style -> style.withColor(colour)));
    }

    /** Who a role is previewed with, as Details says it. */
    private static Component castSays(Slot slot, SequenceEditorPreview preview) {
        Component who = preview.castName(slot);
        if (who == null) {
            // a role that names no prefab has no stand-in either: it is previewed empty
            return Component.translatable(
                            slot.prefab.isEmpty() ? "es.sequence.slot.cast.nobody" : "es.sequence.slot.cast.none")
                    .withStyle(style -> style.withColor(ColorPattern.LIGHT_GRAY.color));
        }
        return preview.isCastMissing(slot)
                ? Component.translatable("es.sequence.slot.cast.missing", who)
                        .withStyle(style -> style.withColor(ColorPattern.YELLOW.color))
                : who.copy().withStyle(style -> style.withColor(CAST_COLOR));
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
        SequenceEditorPreview preview = previewOf(ctx);
        UIElement row = labelHeader(
                ctx.idPrefix() + "_group_header_" + ClipTimelineContext.safeKey(track),
                "es-clip-track-group",
                () -> slot == null ? track.displayName() : nameOf(slot, preview),
                ColorPattern.WHITE.color);
        if (slot != null && slot.kind == SequenceBinding.Kind.ROLE && preview != null) {
            // not an edit of the sequence, so there for one that cannot be written too: who fills the role in this
            // tab's preview, picked in the picture
            Button cast = new Button();
            // dark, as the letters of the buttons beside it are: the icon as it comes is white, on a light button
            cast.noText()
                    .addPreIcon(Icons.CURSOR.copy().setColor(ColorPattern.BLACK.color))
                    .setOnClick(e -> preview.toggleCasting(slot))
                    .setId(ctx.idPrefix() + "_cast_" + ClipTimelineContext.safeKey(track))
                    .layout(l -> {
                        l.width(11);
                        l.height(11);
                        l.paddingAll(0);
                    });
            cast.style(style -> style.tooltips(Component.translatable("es.sequence.timeline.cast")));
            row.addChild(cast);
        }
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
        Slot slot = slotOf(track);
        SequenceEditorPreview preview = previewOf(ctx);
        if (slot != null && slot.kind == SequenceBinding.Kind.ROLE && preview != null) {
            menu.leaf(Component.translatable("es.sequence.menu.cast"), () -> preview.beginCasting(slot));
            if (preview.isCast(slot)) {
                menu.leaf(Component.translatable("es.sequence.menu.uncast"), () -> preview.uncast(slot));
            }
        }
        if (!ctx.writable()) {
            return;
        }
        menu.branch(Component.translatable("es.sequence.timeline.add_track"), sub -> addMenu(sub, ctx, track));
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
            // picked from the prefabs there are, by searching: an id nobody is going to type from memory
            Configurator prefab = PrefabRefRow.row(
                    "es.sequence.slot.prefab",
                    () -> slot.prefab,
                    value -> SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.slot", () -> {
                        if (!value.equals(slot.prefab)) {
                            slot.prefab = value;
                            document.touch();
                        }
                    }));
            prefab.setId("es_sequence_slot_prefab");
            prefab.setTips(Component.translatable("es.sequence.slot.prefab.tip"));
            group.addConfigurator(prefab);
            SequenceEditorPreview preview = previewOf(ctx);
            if (preview != null) {
                // who fills the role in this tab's preview: the tab's, not the sequence's, so no step of History
                Label who = new Label();
                who.bindDataSource(SupplierDataSource.of(() -> castSays(slot, preview)));
                who.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER));
                who.setOverflowVisible(false);
                who.layout(l -> l.flex(1).height(14));
                // said by the name itself, not by a tips mark at the row's end: the mark's width is a name's last
                // letters
                who.style(style -> style.tooltips(Component.translatable("es.sequence.slot.cast.tip")));
                Configurator cast = new Configurator("es.sequence.slot.cast").addInlineChild(who);
                cast.setId("es_sequence_slot_cast");
                // a row of its own under it, with no name: the two things to do about it
                ButtonConfigurator pick =
                        new ButtonConfigurator("", "es.sequence.slot.cast.pick", click -> preview.beginCasting(slot));
                pick.button().setId("es_sequence_slot_cast_pick");
                ButtonConfigurator clear =
                        new ButtonConfigurator("", "es.sequence.slot.cast.clear", click -> preview.uncast(slot));
                clear.button().setId("es_sequence_slot_cast_clear");
                group.addConfigurators(cast, pick, clear);
                // a role's alone, and the kind is changed from this same pane
                Runnable shown = () -> {
                    boolean role = slot.kind == SequenceBinding.Kind.ROLE;
                    cast.setDisplay(role);
                    pick.setDisplay(role);
                    clear.setDisplay(role && preview.isCast(slot));
                };
                shown.run();
                group.addEventListener(UIEvents.TICK, e -> shown.run());
            }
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
