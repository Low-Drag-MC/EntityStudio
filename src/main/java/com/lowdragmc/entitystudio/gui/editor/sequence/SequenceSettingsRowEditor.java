package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackUIState;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.ArrayList;
import java.util.List;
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
        boolean known = SequenceRowEditor.rowOf(track).type.editable();
        return labelHeader(
                ctx.idPrefix() + "_header_" + ClipTimelineContext.safeKey(track),
                "es-clip-track-notify",
                track.displayName(),
                known ? ColorPattern.LIGHT_GRAY.color : ColorPattern.GRAY.color);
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

    private static void restore(
            ClipTimelineContext ctx, SequenceDocument document, net.minecraft.nbt.CompoundTag snapshot) {
        document.restore(snapshot);
        // the restore makes every row again: what is selected and what the Details pane shows are rows the
        // document no longer has
        ctx.dropSelections();
        ctx.state().notifyReloaded();
        ctx.requestRebuild();
        ctx.refreshPreview();
    }

    /** What the Details pane shows for a row picked whole: its kind's settings, and the name of a named channel. */
    @Nullable
    static IConfigurable settingsOf(ClipTimelineContext ctx, ClipTrack track, Consumer<Runnable> edit) {
        Row row = SequenceRowEditor.rowOf(track);
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        if (!row.type.editable()) {
            return null;
        }
        boolean named = row.type == SequenceRowTypes.PARAMETER;
        if (!named && row.type.settings().isEmpty()) {
            return null;
        }
        return IConfigurable.create(group -> {
            List<String> numbers = named ? numbersOf(document, row) : List.of();
            if (named && !numbers.isEmpty()) {
                // the effect says what numbers it has: one of those, rather than a name typed and hoped to match
                List<String> offered = new ArrayList<>(numbers);
                if (!offered.contains(row.label)) {
                    offered.add(0, row.label);
                }
                SelectorConfigurator<String> picker = new SelectorConfigurator<>(
                        "es.sequence.field.parameter",
                        () -> row.label,
                        value -> {
                            if (value != null && !value.equals(row.label) && !isTaken(document, row, value)) {
                                edit.accept(() -> {
                                    row.label = value;
                                    document.touch();
                                });
                            }
                        },
                        row.label,
                        false,
                        offered,
                        name -> name);
                picker.selector.layout(l -> l.widthPercent(100));
                group.addConfigurator(picker);
            } else if (named) {
                group.addConfigurator(new StringConfigurator(
                        "es.sequence.field.parameter",
                        () -> row.label,
                        value -> {
                            // one channel a parameter: a second of the same name would be lost as the track is made
                            if (!value.isBlank() && !value.trim().equals(row.label) && !isTaken(document, row, value)) {
                                edit.accept(() -> {
                                    row.label = value.trim();
                                    document.touch();
                                });
                            }
                        },
                        row.label,
                        false));
            }
            SequenceFields.add(group, row.type.settings(), row.settings, document, edit);
        });
    }

    /** A name for a new channel of {@code track} that none of its channels has, starting from {@code wanted}. */
    private static String freeName(Row track, String wanted) {
        String name = wanted;
        for (int n = 2; named(track, name, null); n++) {
            name = wanted + " " + n;
        }
        return name;
    }

    private static boolean named(Row track, String name, @Nullable Row but) {
        for (Row channel : track.children) {
            if (channel != but && channel.label.equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** The numbers the post effect a parameter channel is under has; empty when the effect says none. */
    private static List<String> numbersOf(SequenceDocument document, Row channel) {
        for (Row track : document.allRows()) {
            if (track.children.contains(channel)) {
                return FxPickers.postEffectNumbers(track.text("effect"));
            }
        }
        return List.of();
    }

    /** The name a new parameter channel of {@code track} starts with: the effect's first number not yet keyed. */
    private static String newParameterName(Row track) {
        for (String number : FxPickers.postEffectNumbers(track.text("effect"))) {
            if (!named(track, number, null)) {
                return number;
            }
        }
        return freeName(track, "Amount");
    }

    /** Whether another channel of the same track is already called {@code name}. */
    private static boolean isTaken(SequenceDocument document, Row channel, String name) {
        for (Row track : document.allRows()) {
            if (track.children.contains(channel)) {
                return named(track, name.trim(), channel);
            }
        }
        return false;
    }

    /** The entries every row's menu has: take the row away, and for a post effect, give it another number to key. */
    static void rowMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, Consumer<Runnable> edit) {
        if (!ctx.writable()) {
            return;
        }
        Row row = SequenceRowEditor.rowOf(track);
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        if (row.type == SequenceRowTypes.POST_EFFECT) {
            menu.leaf(
                    Component.translatable("es.sequence.menu.add_parameter"),
                    () -> edit.accept(
                            () -> document.addChannel(row, SequenceRowTypes.parameter(newParameterName(row)))));
        }
        boolean fixedChannel = row.type.where() == SequenceRowType.Where.CHANNEL
                && row.type != SequenceRowTypes.PARAMETER
                && row.type != SequenceRowTypes.UNKNOWN;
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
