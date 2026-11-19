package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackUIState;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A row of a sequence with nothing on it to drag: a track that is all settings (a look-at, a focus), one whose keys
 * are on the channels under it (a transform, a post effect), or one of a kind nothing here can take apart. Its lane is
 * a plain band; picking the row shows its settings in the Details pane.
 */
public final class SequenceSettingsRowEditor extends ClipTrackEditor {

    public static final SequenceSettingsRowEditor INSTANCE = new SequenceSettingsRowEditor();

    private SequenceSettingsRowEditor() {}

    /** A track with channels under it starts open: the channels are where its keys are. */
    @Override
    public ClipTrackUIState createState() {
        ClipTrackUIState state = new ClipTrackUIState();
        state.expanded = true;
        return state;
    }

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        Row row = SequenceRowEditor.rowOf(track);
        UIElement header = labelHeader(
                ctx.idPrefix() + "_header_" + ClipTimelineContext.safeKey(track),
                "es-clip-track-notify",
                track.displayName(),
                row.type.editable() ? ColorPattern.LIGHT_GRAY.color : ColorPattern.GRAY.color);
        marked(header, row);
        return header;
    }

    /** Puts the mark of {@code row}'s kind before its name, saying what the kind is and does when pointed at. */
    static void marked(UIElement header, Row row) {
        SequenceIcons.lead(
                header,
                SequenceIcons.of(row.type),
                Component.translatable(row.type.nameKey()),
                Component.translatable(row.type.tipsKey())
                        .withStyle(style -> style.withColor(ColorPattern.LIGHT_GRAY.color)));
    }

    @Override
    public UIElement buildLane(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        UIElement lane = laneShell(
                ctx,
                track,
                ctx.idPrefix() + "_lane_" + ClipTimelineContext.safeKey(track),
                (graphics, x, y, w, h) -> {});
        lane.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                ctx.selectTrack(track);
            }
        });
        return lane;
    }

    @Override
    public float contentEnd(ClipTimelineContext ctx, ClipTrack track) {
        return SequenceRowEditor.rowOf(track).end();
    }

    @Override
    @Nullable
    public IConfigurable trackConfigurator(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return settingsOf(ctx, track, change -> edit(ctx, "es.sequence.edit.setting", change));
    }

    @Override
    public void buildTrackMenu(
            TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        rowMenu(menu, ctx, track, change -> edit(ctx, "es.sequence.edit.remove_track", change));
    }

    /** One change to the document as one step of History; nothing on a sequence that cannot be written. */
    static void edit(ClipTimelineContext ctx, String key, Runnable change) {
        if (!ctx.writable()) {
            return;
        }
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        var before = document.snapshot();
        int version = document.version();
        change.run();
        if (document.version() == version) {
            return;
        }
        var after = document.snapshot();
        ctx.pushApplied(key, () -> restore(ctx, document, after), () -> restore(ctx, document, before));
        ctx.requestRebuild();
        ctx.refreshPreview();
    }

    static void restore(ClipTimelineContext ctx, SequenceDocument document, net.minecraft.nbt.CompoundTag snapshot) {
        document.restore(snapshot);
        // a post effect has a channel for each of its numbers, keyed or not, and only the keyed ones are saved
        SequencePostEffects.syncAll(document);
        // the restore makes every row again: what is selected and what the Details pane shows are rows the
        // document no longer has
        ctx.dropSelections();
        ctx.state().notifyReloaded();
        ctx.requestRebuild();
        ctx.refreshPreview();
    }

    /**
     * What the Details pane shows for a row picked whole: what a row of its kind does, said in a line or two, and
     * under that its kind's settings.
     */
    @Nullable
    static IConfigurable settingsOf(ClipTimelineContext ctx, ClipTrack track, Consumer<Runnable> edit) {
        Row row = SequenceRowEditor.rowOf(track);
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        Slot slot = track instanceof SequenceTracks.TrackRow at ? at.slot() : null;
        // an effect picked is another effect's numbers: the channels under the row are made over with it
        Consumer<Runnable> change = row.type != SequenceRowTypes.POST_EFFECT
                ? edit
                : each -> {
                    edit.accept(() -> {
                        each.run();
                        SequencePostEffects.sync(row, true);
                    });
                    ctx.requestRebuild();
                };
        return IConfigurable.create(group -> {
            describe(group, document, row);
            if (row.type.editable()) {
                SequenceFields.add(group, row.type.settings(), row.settings, document, slot, change);
            }
        });
    }

    /**
     * What a row of {@code row}'s kind does, across the top of Details — and for one of a post effect's numbers with
     * no key on it, what the effect itself has the number at.
     */
    private static void describe(ConfiguratorGroup group, SequenceDocument document, Row row) {
        Label says = new Label();
        Float own = row.points.isEmpty() ? SequencePostEffects.ownValue(document, row) : null;
        Component what = Component.translatable(row.type.tipsKey());
        says.setValue(
                own == null
                        ? what
                        : what.copy()
                                .append(" ")
                                .append(Component.translatable(
                                        "es.sequence.row.parameter.own", SequenceRowTypes.trim(own))));
        says.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color)
                .textWrap(TextWrap.WRAP)
                .adaptiveHeight(true));
        says.setId("es_sequence_row_says");
        group.addConfigurator(new PanelConfigurator(says));
    }

    /** The entries every row's menu has: take the row away, where a row of its kind can be. */
    static void rowMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, Consumer<Runnable> edit) {
        if (!ctx.writable()) {
            return;
        }
        Row row = SequenceRowEditor.rowOf(track);
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        // A channel is its track's, there for as long as the track is — a transform's three, a post effect's weight
        // and each of its effect's numbers. But one for a number the effect has not got (keyed for another effect,
        // or for one this client cannot find) keys nothing, and may go.
        boolean fixedChannel = row.type.where() == SequenceRowType.Where.CHANNEL
                && row.type != SequenceRowTypes.UNKNOWN
                && !(row.type == SequenceRowTypes.PARAMETER && SequencePostEffects.ownValue(document, row) == null);
        if (!fixedChannel) {
            menu.leaf(
                    Component.translatable("es.sequence.menu.remove_track"),
                    () -> edit.accept(() -> {
                        ctx.dropSelections();
                        document.removeRow(row);
                    }));
        }
    }
}
