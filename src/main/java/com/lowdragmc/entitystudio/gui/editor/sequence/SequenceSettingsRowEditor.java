package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackUIState;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLink;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceClipBake;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A sequence row with nothing to drag: a track that is all settings (look-at, focus), one whose keys are on its
 * channels (transform, post effect), or an unknown kind. Its lane is a plain band; picking it shows its settings.
 */
public final class SequenceSettingsRowEditor extends ClipTrackEditor {

    public static final SequenceSettingsRowEditor INSTANCE = new SequenceSettingsRowEditor();

    private SequenceSettingsRowEditor() {}

    /** Starts expanded: a track's keys are on the channels under it. */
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
        marked(ctx, header, row);
        if (row.type == SequenceRowTypes.CONTROL_RIG && ctx.writable()) {
            header.addChild(SequenceControlRigs.keyButton(
                    ctx, row, ctx.idPrefix() + "_key_" + ClipTimelineContext.safeKey(track)));
        }
        return header;
    }

    /** Puts the kind's icon before the row name, with the kind's name and tips on hover. */
    static void marked(ClipTimelineContext ctx, UIElement header, Row row) {
        SequenceIcons.lead(
                header,
                SequenceIcons.of(row.type),
                Component.translatable(row.type.nameKey()),
                Component.translatable(row.type.tipsKey())
                        .withStyle(style -> style.withColor(ColorPattern.LIGHT_GRAY.color)));
        if (notWrittenBack(SequenceEditorState.documentOf(ctx), row)) {
            UIElement mark = new UIElement();
            mark.setId(header.getId() + "_not_written");
            mark.layout(l -> {
                l.width(SequenceIcons.SIZE);
                l.height(SequenceIcons.SIZE);
                l.flexShrink(0);
            });
            mark.style(style -> style.backgroundTexture(Icons.ALERT)
                    .tooltips(
                            Component.translatable("es.clip_link.not_written"),
                            Component.translatable("es.clip_link.not_written.tips")
                                    .withStyle(s -> s.withColor(ColorPattern.LIGHT_GRAY.color))));
            header.addChild(mark);
        }
    }

    /**
     * A track of the body a linked clip is baked from that the bake leaves out ({@link SequenceClipBake#bakes}): only
     * its own tracks, the channels under one go with it.
     */
    static boolean notWrittenBack(SequenceDocument document, Row row) {
        ClipLink.OnSequence link = document.clipLink();
        if (link == null) {
            return false;
        }
        Slot slot = document.slot(link.binding());
        if (slot == null || !slot.rows.contains(row)) {
            return false;
        }
        SequenceTrack track = row.opaque != null ? row.opaque : row.type.toTrack(row, document);
        return track == null || !SequenceClipBake.bakes(track);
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

    /** One change as one History step; a no-op on a read-only sequence or when nothing changed. */
    static void edit(ClipTimelineContext ctx, String key, Runnable change) {
        edit(ctx, key, null, change);
    }

    /** One step with the step before it when that came from the same {@code source}: a field dragged is one step. */
    static void edit(ClipTimelineContext ctx, String key, @Nullable Object source, Runnable change) {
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
        ctx.pushApplied(key, source, () -> restore(ctx, document, after), () -> restore(ctx, document, before));
        ctx.requestRebuild();
        ctx.refreshPreview();
    }

    static void restore(ClipTimelineContext ctx, SequenceDocument document, net.minecraft.nbt.CompoundTag snapshot) {
        document.restore(snapshot);
        // a post effect has a channel per parameter, a Control Rig row one per control, a material row one per material
        // parameter, keyed or not, but only keyed ones are saved
        SequencePostEffects.syncAll(document);
        SequenceControlRigs.syncAll(document);
        SequenceMaterialRows.syncAll(document);
        // the restore rebuilds every row: the selection and Details point at rows the document no longer has
        ctx.dropSelections();
        ctx.state().notifyReloaded();
        ctx.requestRebuild();
        ctx.refreshPreview();
    }

    /** Details for a whole row: the kind's description, then its settings. */
    @Nullable
    static IConfigurable settingsOf(ClipTimelineContext ctx, ClipTrack track, Consumer<Runnable> edit) {
        Row row = SequenceRowEditor.rowOf(track);
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        Slot slot = track instanceof SequenceTracks.TrackRow at ? at.slot() : null;
        // another effect has other parameters, another rig other controls, another renderer or slot other materials:
        // rebuild the channels under the row with it
        Consumer<Runnable> plain = row.type != SequenceRowTypes.POST_EFFECT
                        && row.type != SequenceRowTypes.CONTROL_RIG
                        && !SequenceMaterialRows.isTrack(row)
                ? edit
                : each -> {
                    edit.accept(() -> {
                        each.run();
                        SequencePostEffects.sync(row, true);
                        SequenceControlRigs.sync(row, slot);
                        SequenceMaterialRows.sync(row, slot);
                    });
                    ctx.requestRebuild();
                };
        // a control's channel switched to keyed: its keys' stand-in values for it become real ones
        Consumer<Runnable> change = !(row.type instanceof SequenceRowTypes.RigControlRow)
                ? plain
                : each -> plain.accept(() -> {
                    boolean[] before = SequenceControlRigs.keyedNow(row);
                    each.run();
                    SequenceControlRigs.keyedFromNow(row, before);
                });
        return IConfigurable.create(group -> {
            describe(group, document, row);
            // a control with no keys is not saved, and nor would its switches be
            boolean unsaved = row.type instanceof SequenceRowTypes.RigControlRow && row.points.isEmpty();
            if (row.type.editable() && !unsaved) {
                SequenceFields.add(group, row.type.settings(), row.settings, document, slot, change);
            }
            if (row.type == SequenceRowTypes.CONTROL_RIG) {
                SequenceControlRigs.addLoadClip(group, ctx, row, slot);
            }
        });
    }

    /** The kind's description; for an unkeyed post effect or material parameter, also its own value. */
    private static void describe(ConfiguratorGroup group, SequenceDocument document, Row row) {
        Label says = new Label();
        Component what = Component.translatable(row.type.tipsKey());
        Component own = row.points.isEmpty() ? ownValue(document, row) : null;
        says.setValue(own == null ? what : what.copy().append(" ").append(own));
        says.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color)
                .textWrap(TextWrap.WRAP)
                .adaptiveHeight(true));
        says.setId("es_sequence_row_says");
        group.addConfigurator(new PanelConfigurator(says));
    }

    @Nullable
    private static Component ownValue(SequenceDocument document, Row row) {
        Float effect = SequencePostEffects.ownValue(document, row);
        if (effect != null) {
            return Component.translatable("es.sequence.row.parameter.own", SequenceRowTypes.trim(effect));
        }
        float[] material = SequenceMaterialRows.ownValues(document, row);
        if (material == null) {
            return null;
        }
        List<String> numbers = new ArrayList<>();
        for (float each : material) {
            numbers.add(SequenceRowTypes.trim(each));
        }
        return Component.translatable(
                SequenceRowTypes.isMaterialChannel(row)
                        ? "es.sequence.row.material_parameter.own"
                        : "es.sequence.row.custom_data_channel.own",
                String.join(", ", numbers));
    }

    /** The menu entries every row has: Remove, unless the row is a fixed channel. */
    static void rowMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, Consumer<Runnable> edit) {
        if (!ctx.writable()) {
            return;
        }
        Row row = SequenceRowEditor.rowOf(track);
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        // A channel lives as long as its track (a transform's three, a post effect's weight and parameters). But a
        // parameter the effect or the materials do not have (keyed for another effect, or one this client cannot find)
        // keys nothing and may be removed.
        boolean fixedChannel = row.type.where() == SequenceRowType.Where.CHANNEL
                && row.type != SequenceRowTypes.UNKNOWN
                && !(row.type == SequenceRowTypes.PARAMETER && SequencePostEffects.ownValue(document, row) == null)
                && !(row.type instanceof SequenceRowTypes.RigControlRow && !SequenceControlRigs.isListed(document, row))
                && !(row.type instanceof SequenceRowTypes.ParameterChannelRow
                        && !SequenceMaterialRows.isListed(document, row));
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
